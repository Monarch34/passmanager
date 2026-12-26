import Foundation
import PassManagerKit

/// The seam between Swift and the Kotlin core.
///
/// Everything that knows how a `KotlinByteArray` differs from `Data` lives here. What a
/// vault *is* — opening it, searching it, saving an item, attaching a file — is not here at
/// all: that is `core:vault`, shared with Android, and this app calls it rather than
/// reimplementing it.
extension Data {
    /// Copies into a Kotlin array in one `memcpy`.
    ///
    /// This used to walk the bytes one at a time, each crossing the Objective-C bridge as a
    /// message send, defended on the grounds that it happened "on unlock, on save and on
    /// attach — not in a loop". Export and import are that loop: they walk every attachment
    /// in a vault, and at five megabytes each the element-at-a-time version was millions of
    /// calls per file. `Bytes` pins the Kotlin array and copies whole.
    ///
    /// No cast either way: Kotlin declares these as `NSData`, and Swift bridges `NSData` to
    /// `Data` automatically in an imported Objective-C signature. Spelling the cast out is
    /// what fails to compile, not what makes it work.
    var kotlinBytes: KotlinByteArray {
        Bytes.shared.fromData(data: self)
    }
}

extension KotlinByteArray {
    var swiftData: Data {
        Bytes.shared.toData(bytes: self)
    }
}

/// Keeps a file or a directory out of iCloud and Finder backups.
///
/// Android already refuses every backup route in its manifest; on iOS the same decision has to
/// be made per file, because Application Support is backed up unless a file says otherwise. A
/// vault in a backup is a vault on Apple's servers and on any Mac the phone was ever plugged
/// into — sealed, but there, and subject to whatever happens to those copies for years after
/// the passphrase that protects them was chosen. Export exists for the owner who wants a copy.
///
/// The flag is an attribute of the file, not of its path, so a write that replaces the file
/// has to set it again: callers do it after every write, not once.
enum BackupExclusion {
    static func apply(to url: URL) {
        var url = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }
}

/// The vault file, in the application's own storage.
///
/// The write is atomic and durable, in that order: whole file to a temporary name, forced to
/// the device, then moved into place. A crash leaves either the previous vault or the new
/// one, never half of either — which is how a password manager usually loses everything.
///
/// The protection class is set **at creation**, on the temporary file, because a move carries
/// the source's class onto the destination. Set afterwards, the first save would silently and
/// permanently downgrade the vault. `completeUnlessOpen` rather than the strict class, which
/// would make an open handle fail the moment the device locks — mid-save.
final class VaultFile: NSObject, VaultFileStore {

    static var url: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base.appendingPathComponent("vault.pmvault")
    }

    func exists() -> Bool {
        FileManager.default.fileExists(atPath: Self.url.path)
    }

    func read() -> KotlinByteArray {
        ((try? Data(contentsOf: Self.url)) ?? Data()).kotlinBytes
    }

    func write(bytes: KotlinByteArray) {
        let url = Self.url
        // A name of this write's own: two writers sharing one temporary file could each move
        // the other's half-written bytes into place (ADR-0006 P2).
        let temporary = url.deletingLastPathComponent()
            .appendingPathComponent("vault.pmvault.\(Self.temporaryId()).writing")

        guard FileManager.default.createFile(
            atPath: temporary.path,
            contents: nil,
            attributes: [.protectionKey: FileProtectionType.completeUnlessOpen]
        ), let handle = try? FileHandle(forWritingTo: temporary) else { return }

        do {
            try handle.write(contentsOf: bytes.swiftData)
            try handle.synchronize()
            try handle.close()
            // Before the move as well as after it: whichever file's attributes the replace
            // keeps, there is no moment at which the vault is in place and backed up.
            BackupExclusion.apply(to: temporary)
            _ = try FileManager.default.replaceItemAt(url, withItemAt: temporary)
            BackupExclusion.apply(to: url)
        } catch {
            try? handle.close()
            try? FileManager.default.removeItem(at: temporary)
        }
    }

    func delete() {
        try? FileManager.default.removeItem(at: Self.url)
        Self.sweepTemporaries()
    }

    /// `vault.lock` next to the vault, held with `flock`. The lock belongs to the open file, so
    /// a second open in this process is refused like another process would be, and the system
    /// drops it if the app dies. The lock file is empty and never deleted.
    ///
    /// A lock file that cannot be opened is reported as a timeout: the port has no third
    /// answer, Swift cannot throw into it, and the core turns a timeout into a visible
    /// "the vault is busy" failure rather than a silent write.
    func lock(timeoutMillis: Int64) -> VaultLockAttempt {
        let path = Self.url.deletingLastPathComponent().appendingPathComponent("vault.lock").path
        let fd = open(path, O_CREAT | O_RDWR | O_NOFOLLOW | O_CLOEXEC, 0o600)
        guard fd >= 0 else { return VaultLockAttemptTimedOut.shared }

        let deadline = Date().addingTimeInterval(Double(timeoutMillis) / 1000)
        while flock(fd, LOCK_EX | LOCK_NB) != 0 {
            if errno != EWOULDBLOCK || Date() >= deadline {
                close(fd)
                return VaultLockAttemptTimedOut.shared
            }
            usleep(10_000)
        }
        Self.sweepTemporaries()
        return VaultLockAttemptAcquired(lock: FlockLock(fd: fd))
    }

    /// A writer that died mid-write leaves its temporary file; only the lock holder removes it.
    private static func sweepTemporaries() {
        let directory = url.deletingLastPathComponent()
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for name in names where name.hasPrefix("vault.pmvault.") && name.hasSuffix(".writing") {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        }
    }

    /// Sixteen hex digits, drawn fresh for each write.
    private static func temporaryId() -> String {
        (0..<8).map { _ in String(format: "%02x", UInt8.random(in: 0...255)) }.joined()
    }
}

/// A held `flock`. Released once, by the core, which always pairs it with the acquire.
private final class FlockLock: NSObject, VaultFileLock {
    private let fd: Int32

    init(fd: Int32) {
        self.fd = fd
    }

    func release() {
        flock(fd, LOCK_UN)
        close(fd)
    }
}
