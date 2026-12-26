import Foundation
import PassManagerKit

/// Attachments, one file each, named by a random identifier; everything else about one is inside its seal.
final class BlobStore: NSObject, BlobFileStore {

    private let directory: URL

    override init() {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        directory = base.appendingPathComponent("blobs", isDirectory: true)
        super.init()
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        BackupExclusion.apply(to: directory)
    }

    func list() -> [String] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        return names.filter(Self.isIdentifier)
    }

    func read(id: String) -> KotlinByteArray {
        guard let data = try? Data(contentsOf: file(id)) else { return Data().kotlinBytes }
        return data.kotlinBytes
    }

    func readPrefix(id: String, maxBytes: Int32) -> KotlinByteArray {
        guard let handle = try? FileHandle(forReadingFrom: file(id)) else {
            return Data().kotlinBytes
        }
        defer { try? handle.close() }
        let prefix = (try? handle.read(upToCount: Int(maxBytes))) ?? Data()
        return prefix.kotlinBytes
    }

    func write(id: String, bytes: KotlinByteArray) {
        let temporary = directory.appendingPathComponent(id + Self.writing)
        try? FileManager.default.removeItem(at: temporary)

        // The protection class is set at creation, because the move carries it onto the destination.
        guard FileManager.default.createFile(
            atPath: temporary.path,
            contents: nil,
            attributes: [.protectionKey: FileProtectionType.completeUnlessOpen]
        ), let handle = try? FileHandle(forWritingTo: temporary) else { return }

        do {
            try handle.write(contentsOf: bytes.swiftData)
            try handle.synchronize()
            try handle.close()
            BackupExclusion.apply(to: temporary)
            _ = try FileManager.default.replaceItemAt(file(id), withItemAt: temporary)
            BackupExclusion.apply(to: file(id))
        } catch {
            try? handle.close()
            try? FileManager.default.removeItem(at: temporary)
        }
    }

    func delete(id: String) {
        try? FileManager.default.removeItem(at: file(id))
    }

    func sweepUnfinished() {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for name in names where name.hasSuffix(Self.writing) {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        }
    }

    /// Traps on anything but a bare identifier: one like `../Preferences/x`, from a crafted file, would
    /// read or delete outside this directory.
    private func file(_ id: String) -> URL {
        precondition(Self.isIdentifier(id), "an attachment identifier is lower-case hexadecimal")
        return directory.appendingPathComponent(id)
    }

    private static func isIdentifier(_ name: String) -> Bool {
        !name.isEmpty && name.allSatisfy { $0.isHexDigit && !$0.isUppercase }
    }

    private static let writing = ".writing"
}
