import Foundation
import GRDB
import Testing
@testable import Mountpoint

@MainActor
struct TransferTests {
    nonisolated static var enabled: Bool { SMBTests.enabled }

    private func setup() throws -> (AppModel, Server, URL) {
        let secrets = MemorySecrets()
        let db = try AppDatabase.open(at: nil)
        let model = AppModel(db: db, secrets: secrets)
        let parts = SMBTests.target.split(separator: ":")
        let server = try model.save(Server(id: "", name: "Test", host: String(parts[0]), port: Int(parts[1]) ?? 445, username: "tester"), password: "mountpoint-test")
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("mp-tests-\(UUID().uuidString)")
        return (model, server, root)
    }

    private func until(_ condition: () -> Bool) async throws {
        for _ in 0..<100 where !condition() { try await Task.sleep(for: .milliseconds(50)) }
    }

    private func wait(_ t: TransferManager) async throws {
        for _ in 0..<300 where !t.jobs.isEmpty { try await Task.sleep(for: .milliseconds(100)) }
        #expect(t.jobs.isEmpty)
    }

    private func pick(_ server: Server, _ share: String, _ path: String, dir: Bool = false, size: Int64 = 0) -> Pick {
        let name = String(path.split(separator: "/").last ?? "")
        return Pick(server: server, location: Location(serverId: server.id, share: share, path: path), file: RemoteFile(name: name, path: path, isDirectory: dir, size: size, modified: .now, hidden: false))
    }

    @Test func titlesAndPaths() {
        let s = Server(id: "s", name: "n", host: "h")
        #expect(TransferPlan.title([pick(s, "P", "a.jpg"), pick(s, "P", "b.heic")]) == "2 photos")
        #expect(TransferPlan.title([pick(s, "P", "A", dir: true)]) == "A")
        #expect(TransferPlan.photoResource("x.MOV") == .video)
        #expect(TransferPlan.photoResource("x.mkv") == nil)
        let root = URL(fileURLWithPath: "/tmp/off")
        #expect(TransferPlan.offlineURL(root: root, Location(serverId: "s", share: "P", path: "../../etc/passwd")).path.hasPrefix("/tmp/off/"))
        #expect(RemotePath.uniqueName("a.jpg") { ["a.jpg", "a (1).jpg"].contains($0) } == "a (2).jpg")
        #expect(RemotePath.uniqueName("notes") { $0 == "notes" } == "notes (1)")
    }

    @Test(.enabled(if: TransferTests.enabled)) func keepsFolderOffline() async throws {
        let (model, server, _) = try setup()
        let t = model.transfers
        t.enqueue(.offline, [pick(server, "Photos", "Banff", dir: true)])
        try await wait(t)
        try await until { t.offline.count == 4 }
        #expect(t.history.first?.ok == true)
        #expect(t.offline.count == 4)
        for f in t.offline { #expect(FileManager.default.fileExists(atPath: f.localPath)) }
        let jpg = try #require(t.offline.first { $0.name == "IMG_0001.jpg" })
        #expect((try FileManager.default.attributesOfItem(atPath: jpg.localPath)[.size] as? Int64) == jpg.size)
        for f in t.offline { t.removeOffline(f) }
        try await until { t.offline.isEmpty }
        #expect(t.offline.isEmpty)
    }

    @Test(.enabled(if: TransferTests.enabled)) func copiesBetweenShares() async throws {
        let (model, server, _) = try setup()
        let t = model.transfers
        let dest = Location(serverId: server.id, share: "Media", path: "ios-copy-\(UUID().uuidString.prefix(8))")
        try await model.smb.mkdirs(server, dest)
        t.enqueue(.copy(server, dest), [pick(server, "Photos", "Banff", dir: true)])
        try await wait(t)
        try await until { !t.history.isEmpty }
        #expect(t.history.first?.ok == true, "\(t.history.first?.detail ?? "")")
        let copied = try await model.smb.list(server, try dest.child("Banff")).map(\.name).sorted()
        #expect(copied == ["IMG_0001.jpg", "IMG_0002.jpg", "IMG_0003.jpg", "clip.mov"])
        t.enqueue(.copy(server, try dest.child("Banff")), [pick(server, "Photos", "Banff/IMG_0001.jpg", size: 1)])
        try await wait(t)
        #expect(try await model.smb.list(server, try dest.child("Banff")).contains { $0.name == "IMG_0001 (1).jpg" })
        try await model.smb.delete(server, dest)
        #expect(try await model.smb.exists(server, dest) == false)
    }

    @Test(.enabled(if: TransferTests.enabled)) func stagesFilesForExport() async throws {
        let (model, server, _) = try setup()
        let t = model.transfers
        t.enqueue(.files, [pick(server, "Media", "Music/Album/01 Song.lrc"), pick(server, "Photos", "Banff", dir: true)])
        try await wait(t)
        let export = try #require(t.export)
        #expect(export.kind == .files)
        #expect(export.urls.map(\.lastPathComponent).sorted() == ["01 Song.lrc", "Banff"])
        #expect(FileManager.default.fileExists(atPath: export.urls.first { $0.lastPathComponent == "Banff" }!.appendingPathComponent("clip.mov").path))
        t.clearTemp()
    }

    @Test(.enabled(if: TransferTests.enabled)) func reportsFailuresAndCancels() async throws {
        let (model, server, _) = try setup()
        let t = model.transfers
        t.enqueue(.offline, [pick(server, "Photos", "Nope/missing.jpg", size: 1)])
        try await wait(t)
        try await until { !t.history.isEmpty }
        #expect(t.history.first?.ok == false)
        let id = try #require(t.enqueue(.offline, [pick(server, "Photos", "Banff", dir: true)]))
        t.cancel(id)
        try await wait(t)
        try await until { t.history.contains { $0.id == id } }
        #expect(t.history.first { $0.id == id }?.detail == "Cancelled")
    }
}
