import Foundation
import GRDB
import Testing
@testable import Mountpoint

final class MemorySecrets: SecretStore, @unchecked Sendable {
    private var items: [String: String] = [:]
    private let lock = NSLock()
    func set(_ secret: String, for id: String) throws { lock.withLock { items[id] = secret } }
    func get(_ id: String) -> String? { lock.withLock { items[id] } }
    func remove(_ id: String) { lock.withLock { items[id] = nil } }
}

@MainActor
struct StoreTests {
    @Test func keychainRoundTrips() throws {
        let store = KeychainStore(service: "dev.xyzlab.mountpoint.tests.\(UUID().uuidString)")
        defer { store.remove("a") }
        #expect(store.get("a") == nil)
        try store.set("first", for: "a")
        #expect(store.get("a") == "first")
        try store.set("second ünïcode", for: "a")
        #expect(store.get("a") == "second ünïcode")
        store.remove("a")
        #expect(store.get("a") == nil)
    }

    @Test func keychainItemsStayOnThisDevice() throws {
        let store = KeychainStore(service: "dev.xyzlab.mountpoint.tests.\(UUID().uuidString)")
        defer { store.remove("a") }
        try store.set("pw", for: "a")
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: store.service,
            kSecAttrAccount as String: "a",
            kSecReturnAttributes as String: true,
            kSecUseDataProtectionKeychain as String: true,
        ]
        var out: CFTypeRef?
        #expect(SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess)
        let attrs = try #require(out as? [String: Any])
        #expect(attrs[kSecAttrAccessible as String] as? String == kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly as String)
        #expect((attrs[kSecAttrSynchronizable as String] as? Bool) != true)
    }

    @Test func savingKeepsPasswordsOutOfTheDatabase() throws {
        let secrets = MemorySecrets()
        let model = AppModel(db: try AppDatabase.open(at: nil), secrets: secrets)
        let saved = try model.save(Server(id: "", name: "Home", host: "nas.local", username: "me"), password: "s3cret")
        #expect(!saved.id.isEmpty)
        #expect(secrets.get(saved.id) == "s3cret")
        let dump = try model.db.read { db in try String.fetchAll(db, sql: "SELECT quote(id) || quote(name) || quote(host) || quote(username) FROM servers") }
        #expect(!dump.joined().contains("s3cret"))
    }

    @Test func guestServersHaveNoPassword() throws {
        let secrets = MemorySecrets()
        let model = AppModel(db: try AppDatabase.open(at: nil), secrets: secrets)
        try secrets.set("old", for: "x")
        try model.save(Server(id: "x", name: "Pub", host: "nas"), password: "ignored")
        #expect(secrets.get("x") == nil)
    }

    @Test func favoritesAndRecentsFollowTheServer() throws {
        let secrets = MemorySecrets()
        let model = AppModel(db: try AppDatabase.open(at: nil), secrets: secrets)
        let s = try model.save(Server(id: "", name: "Home", host: "nas", username: "me"), password: "pw")
        let loc = Location(serverId: s.id, share: "Photos", path: "Banff")
        model.toggleFavorite(loc)
        model.touch(loc, isDirectory: true)
        model.touch(loc, isDirectory: true)
        func counts() throws -> [Int] {
            try model.db.read { db in [try Server.fetchCount(db), try Favorite.fetchCount(db), try Recent.fetchCount(db)] }
        }
        #expect(try counts() == [1, 1, 1])
        model.toggleFavorite(loc)
        #expect(try counts() == [1, 0, 1])
        model.toggleFavorite(loc)
        model.delete(s.id)
        #expect(try counts() == [0, 0, 0])
        #expect(secrets.get(s.id) == nil)
    }

    @Test func iconIsStored() throws {
        let model = AppModel(db: try AppDatabase.open(at: nil), secrets: MemorySecrets())
        let saved = try model.save(Server(id: "", name: "PC", host: "pc", icon: "desktop"), password: nil)
        let loaded = try model.db.read { try Server.fetchOne($0, key: saved.id) }
        #expect(loaded?.icon == "desktop")
    }
}
