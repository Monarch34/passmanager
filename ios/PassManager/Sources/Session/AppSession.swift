import Foundation
import PassManagerKit
import SwiftUI
import UniformTypeIdentifiers

/// The open vault and what the screens show of it. Everything about a vault itself is `core:vault`'s.
@MainActor
final class AppSession: ObservableObject {

    enum Phase: Equatable {
        case empty
        case locked
        case unlocked
    }

    @Published private(set) var phase: Phase
    @Published private(set) var items: [VaultItem] = []
    @Published var failure: String?

    /// Set while an export, an import or a passphrase change derives its key off the main thread.
    @Published private(set) var busy = false

    /// A sealed export waiting for the user to choose where it goes.
    @Published var pendingExport: Data?
    /// Damaged attachments the pending export does not carry.
    private var attachmentsLeftOut = 0

    /// An import that has been read and waits to be agreed to or refused.
    @Published private(set) var pendingImport: ImportReadReady?

    private let files = VaultFile()
    private let blobs = BlobStore()

    /// Held only while unlocked; locking it destroys the key.
    private var session: VaultSession?

    var biometricsEnabled: Bool { BiometricVaultKey.isEnabled }
    var biometricsAvailable: Bool { BiometricVaultKey.isAvailable }
    var biometricName: String { BiometricVaultKey.name }

    init() {
        phase = VaultFile().exists() ? .locked : .empty
    }

    func create(passphrase: String) {
        let secret = Secret.companion.ofUtf8(text: passphrase)
        defer { secret.destroy() }
        // Throws only for a passphrase under the core's floor, which the screen has already refused.
        do {
            adopt(try Vault.shared.create(
                store: files,
                blobs: blobs,
                passphrase: secret,
                parameters: Argon2Parameters(memoryKib: 64 * 1024, iterations: 3, parallelism: 1)
            ))
        } catch {
            failure = error.localizedDescription
        }
    }

    func unlock(passphrase: String) {
        let secret = Secret.companion.ofUtf8(text: passphrase)
        defer { secret.destroy() }
        handle(Vault.shared.unlock(store: files, blobs: blobs, passphrase: secret))
    }

    /// Skips the key derivation, not the verification: the file is still parsed and authenticated.
    func unlockWithBiometrics() {
        switch BiometricVaultKey.load() {
        case .success(let key):
            let result = Vault.shared.unlockWithVaultKey(store: files, blobs: blobs, vaultKey: key)
            if result is UnlockResultUnlocked {
                handle(result)
            } else {
                key.destroy()
                // It would fail every later attempt too.
                BiometricVaultKey.remove()
                failure = "The saved key does not open this vault. Use your passphrase."
            }
        case .failure(let reason):
            if reason != .cancelled { failure = reason.message }
        }
    }

    func enableBiometrics() {
        guard let session else { return }
        // useVaultKey's result crosses the Objective-C bridge as `Any?`, so the outcome is captured.
        var outcome: Result<Void, BiometricVaultKey.Failure>?
        _ = session.useVaultKey { key in
            outcome = BiometricVaultKey.store(key)
            return nil
        }
        if case .failure(let reason) = outcome { failure = reason.message }
    }

    func disableBiometrics() {
        BiometricVaultKey.remove()
    }

    func lock() {
        // Both hold vault contents outside the vault, and neither may outlive the key.
        discardImport()
        pendingExport = nil
        // Before the key: locking destroys every secret field (ADR-0013 §3), and a view still drawing
        // one would read it.
        items = []
        session?.lock()
        session = nil
        failure = nil
        phase = .locked
    }

    /// Deletes the vault; nothing here can open one without its key.
    func startOver() {
        session?.lock()
        session = nil
        items = []
        Vault.shared.destroy(store: files, blobs: blobs)
        // It would outlive the vault it opens.
        BiometricVaultKey.remove()
        failure = nil
        phase = .empty
    }

    func save(_ item: VaultItem) {
        guard let session else { return }
        session.save(item: item)
        items = session.items
    }

    func search(_ query: String) -> [VaultItem] {
        guard let session, !session.isLocked else { return [] }
        return session.search(query: query)
    }

    func delete(_ item: VaultItem) {
        guard let session else { return }
        session.delete(id: item.id, now: Int64(Date().timeIntervalSince1970 * 1000))
        items = session.items
    }

    func attachments(of item: VaultItem) -> [Attachment] {
        session?.attachments(itemId: item.id) ?? []
    }

    /// Seals a picked file onto an item.
    func attach(_ url: URL, to item: VaultItem) {
        guard let session else { return }
        // A picked file is outside the sandbox and is only readable inside this scope.
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }

        guard let data = try? Data(contentsOf: url) else {
            failure = "That file could not be read."
            return
        }
        guard data.count <= Int(PmBlob.shared.MaxContentSize) else {
            failure = "Attachments are limited to 5 MB."
            return
        }

        // Before sealing: afterwards it would mean decrypting the attachment again.
        let thumbnail = Thumbnails.of(data)
        let content = Secret.companion.adopt(bytes: data.kotlinBytes)
        defer { content.destroy() }
        session.attach(
            itemId: item.id,
            filename: url.lastPathComponent,
            mimeType: Self.mimeType(of: url),
            content: content,
            createdAt: Int64(Date().timeIntervalSince1970 * 1000),
            thumbnail: thumbnail?.kotlinBytes
        )
    }

    /// Decrypts an attachment for the viewer. It is `Data` because no decoder takes a `Secret`; it must
    /// never be written to a file or handed to another application.
    func openAttachment(_ id: String) -> Data? {
        guard let session, let secret = session.openAttachment(id: id) else { return nil }
        defer { secret.destroy() }
        var data: Data?
        // Borrows the live array rather than copying it.
        _ = secret.reveal { bytes in
            data = bytes.swiftData
            return nil
        }
        return data
    }


    /// Asks for the current passphrase although the vault is open: an unlocked phone left on a desk
    /// must not be enough to lock its owner out.
    func changePassphrase(current: String, next: String, onChanged: @escaping (Bool) -> Void) {
        guard let session else { return }
        busy = true
        let a = Secret.companion.ofUtf8(text: current)
        let b = Secret.companion.ofUtf8(text: next)
        DispatchQueue.global(qos: .userInitiated).async {
            // Throws only for a new passphrase under the core's floor, before anything is written.
            let changed: Bool
            let refusal: String?
            do {
                changed = try session.changePassphrase(
                    current: a,
                    next: b,
                    parameters: Argon2Parameters.companion.Default
                )
                refusal = nil
            } catch {
                changed = false
                refusal = error.localizedDescription
            }
            a.destroy()
            b.destroy()
            Task { @MainActor in
                self.busy = false
                if !changed { self.failure = refusal ?? "That is not your current passphrase." }
                onChanged(changed)
            }
        }
    }

    /// Seals the whole vault into one file under a passphrase chosen now.
    func export(passphrase: String) {
        guard let session else { return }
        busy = true
        let secret = Secret.companion.ofUtf8(text: passphrase)
        DispatchQueue.global(qos: .userInitiated).async {
            // Throws only for a passphrase under the core's floor, before anything is sealed.
            let data: Data?
            let leftOut: Int
            let refusal: String?
            do {
                let exported = try session.export(
                    passphrase: secret,
                    parameters: Argon2Parameters.companion.Export
                )
                data = exported.file.swiftData
                leftOut = Int(exported.attachmentsLeftOut)
                refusal = nil
            } catch {
                data = nil
                leftOut = 0
                refusal = error.localizedDescription
            }
            secret.destroy()
            Task { @MainActor in
                self.busy = false
                if let data {
                    self.attachmentsLeftOut = leftOut
                    self.pendingExport = data
                } else {
                    self.failure = refusal ?? "The export could not be written."
                }
            }
        }
    }

    /// Says so when attachments were left out: the file itself never will (R-EXPORT-01).
    func exportFinished(saved: Bool) {
        pendingExport = nil
        guard saved, attachmentsLeftOut > 0 else { return }
        failure = attachmentsLeftOut == 1
            ? "The export was saved without 1 damaged attachment that can't be read."
            : "The export was saved without \(attachmentsLeftOut) damaged attachments that can't be read."
    }

    /// Says what importing the file would do, and changes nothing.
    func readImport(_ file: Data, passphrase: String) {
        guard let session else { return }
        busy = true
        let secret = Secret.companion.ofUtf8(text: passphrase)
        let bytes = file.kotlinBytes
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        DispatchQueue.global(qos: .userInitiated).async {
            let outcome = session.read(file: bytes, passphrase: secret, now: now)
            secret.destroy()
            Task { @MainActor in
                self.busy = false
                self.receive(outcome)
            }
        }
    }

    var importPreview: ImportPreview? { pendingImport?.preview }

    func applyImport() {
        pendingImport?.apply()
        pendingImport = nil
        items = session?.items ?? []
    }

    func discardImport() {
        pendingImport?.discard()
        pendingImport = nil
    }

    private func receive(_ outcome: ImportRead) {
        switch outcome {
        case let ready as ImportReadReady:
            pendingImport = ready
        case let damaged as ImportReadDamaged:
            failure = "This file is damaged at byte \(damaged.offset): \(damaged.what)."
        case is ImportReadUnsupported:
            failure = "This file was written by a newer version of the app."
        case is ImportReadNotAVault:
            failure = "That is not a PassManager vault file."
        case is ImportReadIncomplete:
            failure = "This file is missing attachments it says it carries, so importing it "
                + "would quietly lose them. Use an unaltered copy."
        case let asked as ImportReadNeedsConsent:
            // iOS cannot ask about a costly file yet (ADR-0010 §5), so it refuses one before
            // anything is derived.
            failure = "This file asks for a slower unlock than this app's exports "
                + "(\(asked.cost.memoryKib / 1024) MB, \(asked.cost.iterations) passes). "
                + "This version cannot open it."
        default:
            // An edited file ends here too: see `handle`.
            failure = "That passphrase does not open this file."
        }
    }

    private static func mimeType(of url: URL) -> String {
        let type = (try? url.resourceValues(forKeys: [.contentTypeKey]).contentType)
            ?? UTType(filenameExtension: url.pathExtension)
        return type?.preferredMIMEType ?? "application/octet-stream"
    }

    func deleteAttachment(_ id: String) {
        session?.deleteAttachment(id: id)
    }

    private func handle(_ result: UnlockResult) {
        switch result {
        case let unlocked as UnlockResultUnlocked:
            adopt(unlocked.session)
        case let damaged as UnlockResultDamaged:
            failure = "This vault is damaged at byte \(damaged.offset): \(damaged.what)."
        case is UnlockResultUnsupported:
            failure = "This vault was written by a newer version of the app."
        case is UnlockResultNotAVault:
            failure = "That file is not a PassManager vault."
        case is UnlockResultNoVault:
            phase = .empty
        default:
            // A wrong passphrase and a tampered file are one outcome: telling them apart would tell
            // an attacker whether a forgery was structurally correct.
            failure = "That passphrase does not open this vault."
        }
    }

    private func adopt(_ opened: VaultSession) {
        // An interrupted delete leaves files that nothing points at.
        opened.sweepOrphanedAttachments()
        session = opened
        items = opened.items
        failure = nil
        phase = .unlocked
    }
}
