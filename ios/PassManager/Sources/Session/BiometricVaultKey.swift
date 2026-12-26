import Foundation
import LocalAuthentication
import PassManagerKit
import Security

/// The vault key in the Keychain, behind Face ID or Touch ID: a second way in beside the passphrase.
///
/// The Keychain makes the check, not this code: it returns no bytes until the system has authenticated
/// the user. `kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly` keeps the key out of backups and off
/// other devices, and removing the passcode destroys it.
///
/// `.biometryCurrentSet`, never `.biometryAny`: enrolling a face or fingerprint destroys the key, so
/// someone who knows the device passcode cannot add their own face and open the vault.
enum BiometricVaultKey {

    private static let service = "com.passmanager.ios.vault"
    private static let account = "biometric-vault-key"

    /// Not in the Keychain: reading the protected item to see if it exists would ask for a face.
    private static let enabledKey = "biometric-unlock-enabled"

    enum Failure: Error, Equatable {
        case unavailable
        case notEnrolled
        /// Too many failed attempts; the system wants the device passcode first.
        case lockedOut
        /// A face or fingerprint was added or removed, which destroyed the stored key.
        case enrolmentChanged
        case cancelled
        case notStored
        case keychain(OSStatus)

        var message: String {
            switch self {
            case .unavailable:
                return "This device cannot use biometric unlock."
            case .notEnrolled:
                return "No face or fingerprint is set up on this device."
            case .lockedOut:
                return "Too many attempts. Unlock the device with its passcode first."
            case .enrolmentChanged:
                return "Face or fingerprint enrolment changed, so the saved key was discarded. Unlock with your passphrase to set it up again."
            case .cancelled:
                return ""
            case .notStored:
                return "Biometric unlock is not set up for this vault."
            case .keychain(let status):
                return "The keychain refused the request (\(status))."
            }
        }
    }

    static var isAvailable: Bool {
        var error: NSError?
        return LAContext().canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: &error)
    }

    static var name: String {
        let context = LAContext()
        _ = context.canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: nil)
        switch context.biometryType {
        case .faceID: return "Face ID"
        case .touchID: return "Touch ID"
        default: return "Biometrics"
        }
    }

    static var isEnabled: Bool {
        UserDefaults.standard.bool(forKey: enabledKey)
    }

    /// Replaces any key already there.
    static func store(_ vaultKey: Secret) -> Result<Void, Failure> {
        var accessError: Unmanaged<CFError>?
        guard let access = SecAccessControlCreateWithFlags(
            nil,
            kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly,
            .biometryCurrentSet,
            &accessError
        ) else {
            return .failure(.unavailable)
        }

        remove()

        var data = vaultKey.toByteArray().swiftData
        defer {
            // The Keychain has its own copy by now.
            data.resetBytes(in: 0..<data.count)
        }

        let attributes: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecValueData as String: data,
            kSecAttrAccessControl as String: access,
        ]

        let status = SecItemAdd(attributes as CFDictionary, nil)
        guard status == errSecSuccess else { return .failure(.keychain(status)) }

        UserDefaults.standard.set(true, forKey: enabledKey)
        return .success(())
    }

    /// Prompts for biometry. The caller must destroy the key.
    static func load() -> Result<Secret, Failure> {
        guard isEnabled else { return .failure(.notStored) }

        let context = LAContext()
        context.localizedReason = "Unlock your vault"
        // No device passcode as a fallback: whoever knows it could open the vault without its
        // passphrase.
        context.localizedFallbackTitle = ""

        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
            kSecUseAuthenticationContext as String: context,
        ]

        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)

        switch status {
        case errSecSuccess:
            guard let data = result as? Data else { return .failure(.keychain(status)) }
            return .success(Secret.companion.adopt(bytes: data.kotlinBytes))
        case errSecItemNotFound:
            // The flag is set but the item is gone: enrolment changed and the system destroyed it.
            forget()
            return .failure(.enrolmentChanged)
        case errSecUserCanceled:
            return .failure(.cancelled)
        case errSecAuthFailed:
            return .failure(.lockedOut)
        default:
            return .failure(.keychain(status))
        }
    }

    static func remove() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(query as CFDictionary)
        forget()
    }

    private static func forget() {
        UserDefaults.standard.set(false, forKey: enabledKey)
    }
}
