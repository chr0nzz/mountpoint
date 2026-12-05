import Foundation
import Security

protocol SecretStore: Sendable {
    func set(_ secret: String, for id: String) throws
    func get(_ id: String) -> String?
    func remove(_ id: String)
}

struct KeychainError: Error, Equatable {
    let status: OSStatus
}

struct KeychainStore: SecretStore {
    var service = "dev.xyzlab.mountpoint.servers"

    private func base(_ id: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: id,
            kSecAttrSynchronizable as String: false,
            kSecUseDataProtectionKeychain as String: true,
        ]
    }

    func set(_ secret: String, for id: String) throws {
        let data = Data(secret.utf8)
        let update: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        let status = SecItemUpdate(base(id) as CFDictionary, update as CFDictionary)
        if status == errSecItemNotFound {
            var add = base(id)
            add.merge(update) { $1 }
            let added = SecItemAdd(add as CFDictionary, nil)
            guard added == errSecSuccess else { throw KeychainError(status: added) }
        } else if status != errSecSuccess {
            throw KeychainError(status: status)
        }
    }

    func get(_ id: String) -> String? {
        var query = base(id)
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func remove(_ id: String) {
        SecItemDelete(base(id) as CFDictionary)
    }
}
