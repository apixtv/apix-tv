import Foundation
import Security

/// One device ID per iPhone/iPad, kept in the Keychain so it survives deleting and reinstalling
/// the app (iOS keeps Keychain items of a deleted app as long as the new install is signed by
/// the same team). It is generated only when the Keychain really has no item: a temporary
/// read failure (device locked, early launch) never produces a new ID.
enum KeychainDeviceID {
    private static let service = "com.apix.app.ios"
    private static let account = "device_uuid"
    private static let mirrorKey = "apix_device_uuid_mirror"
    private static var cached: String?
    private static let lock = NSLock()

    static func get() -> String {
        lock.lock()
        defer { lock.unlock() }
        if let cached { return cached }
        let mirror = UserDefaults.standard.string(forKey: mirrorKey)
        switch read() {
        case .found(let value):
            if mirror != value { UserDefaults.standard.set(value, forKey: mirrorKey) }
            cached = value
            return value
        case .unavailable:
            // Keychain temporarily unreadable: reuse the last known ID instead of minting one.
            if let mirror, !mirror.isEmpty { cached = mirror; return mirror }
            let value = UUID().uuidString.lowercased()
            UserDefaults.standard.set(value, forKey: mirrorKey)
            cached = value
            return value
        case .missing:
            // Keychain lost the item but this install still remembers it: restore, don't replace.
            let value = (mirror?.isEmpty == false ? mirror! : UUID().uuidString.lowercased())
            save(value)
            UserDefaults.standard.set(value, forKey: mirrorKey)
            cached = value
            return value
        }
    }

    private enum ReadResult { case found(String), missing, unavailable }

    private static func read() -> ReadResult {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: kSecAttrSynchronizableAny,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        switch status {
        case errSecSuccess:
            guard let data = item as? Data,
                  let value = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !value.isEmpty else { return .missing }
            return .found(value)
        case errSecItemNotFound:
            return .missing
        default:
            return .unavailable
        }
    }

    private static func save(_ value: String) {
        let data = Data(value.utf8)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            // Readable after the first unlock (background launches too); not synced to iCloud,
            // so every device keeps its own ID.
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlock
        ]
        let status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var insert = query
            attributes.forEach { insert[$0.key] = $0.value }
            SecItemAdd(insert as CFDictionary, nil)
        }
    }
}
