import Foundation
import Testing
@testable import Mountpoint

struct SMBTests {
    static let target = ProcessInfo.processInfo.environment["MOUNTPOINT_SMB_TEST"] ?? ""
    static var enabled: Bool { !target.isEmpty }

    private static var host: String { String(target.split(separator: ":").first ?? "") }
    private static var port: Int { Int(target.split(separator: ":").last ?? "445") ?? 445 }

    private func make(_ id: String = UUID().uuidString, host: String = SMBTests.host, alt: String = "", user: String = "tester", password: String? = "mountpoint-test") throws -> (SMBService, Server) {
        let secrets = MemorySecrets()
        if let password { try secrets.set(password, for: id) }
        return (SMBService(secrets: secrets, connectTimeout: 4), Server(id: id, name: id, host: host, altHost: alt, port: Self.port, username: user))
    }

    @Test(.enabled(if: SMBTests.enabled)) func listsShares() async throws {
        let (smb, s) = try make()
        let names = try await smb.shares(s).map(\.name)
        #expect(Set(["Media", "Photos", "Public"]).isSubset(of: Set(names)))
        #expect(!names.contains { $0.hasSuffix("$") })
    }

    @Test(.enabled(if: SMBTests.enabled)) func listsFoldersAndHiddenFiles() async throws {
        let (smb, s) = try make()
        let root = try await smb.list(s, Location(serverId: s.id, share: "Photos"))
        #expect(root.first { $0.name == "Banff" }?.isDirectory == true)
        #expect(root.first { $0.name == ".hidden" }?.hidden == true)
        let banff = try await smb.list(s, Location(serverId: s.id, share: "Photos", path: "Banff"))
        #expect(banff.map(\.name).sorted() == ["IMG_0001.jpg", "IMG_0002.jpg", "IMG_0003.jpg", "clip.mov"])
        #expect((banff.first { $0.name == "IMG_0001.jpg" }?.size ?? 0) > 1000)
        #expect(banff.first { $0.name == "clip.mov" }?.path == "Banff/clip.mov")
    }

    @Test(.enabled(if: SMBTests.enabled)) func readsFiles() async throws {
        let (smb, s) = try make()
        let data = try await smb.data(s, Location(serverId: s.id, share: "Media", path: "Music/Album/01 Song.lrc"), limit: 1024)
        #expect(String(decoding: data, as: UTF8.self).hasPrefix("[00:00.50]first line"))
        await #expect(throws: SMBError.self) {
            try await smb.data(s, Location(serverId: s.id, share: "Media", path: "Movies/Arrival.mkv"), limit: 10)
        }
    }

    @Test(.enabled(if: SMBTests.enabled)) func reportsSpace() async throws {
        let (smb, s) = try make()
        let space = try await smb.space(s, share: "Media")
        #expect(space.total > 0)
        #expect((0...1).contains(space.fraction))
    }

    @Test(.enabled(if: SMBTests.enabled)) func guestOpensPublic() async throws {
        let (smb, s) = try make(user: "", password: nil)
        #expect(try await smb.list(s, Location(serverId: s.id, share: "Public")).map(\.name) == ["readme.txt"])
    }

    @Test(.enabled(if: SMBTests.enabled)) func wrongPasswordFails() async throws {
        let (smb, s) = try make(password: "wrong")
        await #expect(throws: SMBError.self) { try await smb.list(s, Location(serverId: s.id, share: "Media")) }
    }

    @Test(.enabled(if: SMBTests.enabled)) func fallsBackToAlternateAddress() async throws {
        let (smb, s) = try make(host: "mountpoint-nowhere.invalid", alt: SMBTests.host)
        _ = try await smb.list(s, Location(serverId: s.id, share: "Media"))
        #expect(await smb.addressInUse(s.id) == SMBTests.host)
    }

    @Test(.enabled(if: SMBTests.enabled)) func testConnectionChecksTheShare() async throws {
        let (smb, s) = try make()
        var withShare = s
        withShare.share = "Media"
        #expect(try await smb.test(withShare, secret: "mountpoint-test") == SMBTests.host)
        withShare.share = "Nope"
        await #expect(throws: SMBError.self) { try await smb.test(withShare, secret: "mountpoint-test") }
    }

    @Test(.enabled(if: SMBTests.enabled)) func shareListFailuresDoNotCrash() async throws {
        let (bad, s) = try make(password: "wrong")
        await #expect(throws: SMBError.self) { try await bad.shares(s) }
        let (smb, nowhere) = try make(host: "mountpoint-nowhere.invalid")
        await #expect(throws: SMBError.self) { try await smb.shares(nowhere) }
        let (ok, good) = try make()
        async let a = ok.shares(good)
        async let b = ok.shares(good)
        async let c = ok.space(good, share: "Media")
        let (x, y, _) = try await (a, b, c)
        #expect(x.count == y.count)
    }
}
