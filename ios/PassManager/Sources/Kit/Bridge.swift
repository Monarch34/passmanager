import Foundation
import PassManagerKit

extension Data {
    /// No cast: Swift bridges `NSData` to `Data` here by itself, and spelling it out does not compile.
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
/// The mark is on the file, not on its path: set it again after every write that replaces the file.
enum BackupExclusion {
    static func apply(to url: URL) {
        var url = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }
}

/// The vault file. It is written whole to a temporary file, forced to the device and moved into place,
/// so a crash leaves the old vault or the new one.
///
/// The protection class is set when the temporary file is created, because the move carries it along.
/// `completeUnlessOpen`, since the stricter class would fail a save when the device locks.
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
        // A name of this write's own: two writers sharing one could move each other's half-written
        // bytes into place (ADR-0006 P2).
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
            // Before the move and after it, so the vault is never in place without the mark.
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

    /// `flock` on `vault.lock` next to the vault. It belongs to the open file, so a second open in this
    /// process is refused too, and the system drops it if the app dies. The lock file is never deleted.
    ///
    /// A lock file that cannot be opened counts as a timeout, which the core shows as "the vault is busy".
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

    /// A writer that died leaves its temporary file; call this only while holding the lock.
    private static func sweepTemporaries() {
        let directory = url.deletingLastPathComponent()
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for name in names where name.hasPrefix("vault.pmvault.") && name.hasSuffix(".writing") {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        }
    }

    private static func temporaryId() -> String {
        (0..<8).map { _ in String(format: "%02x", UInt8.random(in: 0...255)) }.joined()
    }
}

/// Released once: a second release could close a descriptor that is someone else's by then.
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
