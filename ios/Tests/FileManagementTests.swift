import Foundation
import Testing
@testable import Mountpoint

@MainActor
struct FileManagementTests {
    @Test func checksNames() {
        #expect(FileNames.problem("Holiday 2026") == nil)
        #expect(FileNames.problem("  ") == "Enter a name")
        #expect(FileNames.problem("..") == "That name isn't allowed")
        #expect(FileNames.problem("a:b") == "Names can't contain \\ / : * ? \" < > |")
        #expect(FileNames.problem("name.") == "Names can't end with a dot")
        #expect(FileNames.problem(String(repeating: "x", count: 256)) == "That name is too long")
        #expect(FileNames.clean("a/b:c.jpg") == "a_b_c.jpg")
        #expect(FileNames.clean("...") == "file")
    }

    private func make() throws -> (SMBService, Server) {
        let target = SMBTests.target
        let secrets = MemorySecrets()
        try secrets.set("mountpoint-test", for: "fm")
        return (SMBService(secrets: secrets, connectTimeout: 4), Server(id: "fm", name: "fm", host: String(target.split(separator: ":")[0]), port: Int(target.split(separator: ":").last ?? "445") ?? 445, username: "tester"))
    }

    @Test(.enabled(if: SMBTests.enabled)) func createsRenamesAndDeletes() async throws {
        let (smb, s) = try make()
        let root = Location(serverId: "fm", share: "Media", path: "ios-edit-\(UUID().uuidString.prefix(8))")
        try await smb.mkdirs(s, root)
        let made = try await smb.createFolder(s, in: root, name: " Holiday 2026 ")
        #expect(made.path == root.path + "/Holiday 2026")
        await #expect(throws: SMBError.self) { try await smb.createFolder(s, in: root, name: "Holiday 2026") }
        await #expect(throws: SMBError.self) { try await smb.createFolder(s, in: root, name: "a/b") }
        let cased = try await smb.rename(s, made, to: "holiday 2026")
        #expect(try await smb.list(s, root).map(\.name) == ["holiday 2026"])
        let temp = FileManager.default.temporaryDirectory.appendingPathComponent("fm-\(UUID().uuidString).txt")
        try Data("hello".utf8).write(to: temp)
        try await smb.upload(s, from: temp, to: try cased.child("note.txt")) { _ in }
        let renamed = try await smb.rename(s, try cased.child("note.txt"), to: "notes.txt")
        #expect(try await smb.exists(s, renamed))
        try await smb.delete(s, root)
        #expect(try await !smb.exists(s, root))
    }

    @Test(.enabled(if: SMBTests.enabled)) func uploadsWithoutOverwriting() async throws {
        let (smb, s) = try make()
        let db = try AppDatabase.open(at: nil)
        let manager = TransferManager(smb: smb, db: db, offlineRoot: FileManager.default.temporaryDirectory.appendingPathComponent("off-\(UUID().uuidString)"))
        let folder = Location(serverId: "fm", share: "Media", path: "ios-up-\(UUID().uuidString.prefix(8))")
        try await smb.mkdirs(s, folder)
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let a = dir.appendingPathComponent("photo.jpg")
        try Data(repeating: 7, count: 2048).write(to: a)
        try await smb.upload(s, from: a, to: try folder.child("photo.jpg")) { _ in }
        manager.upload(s, to: folder, files: [a])
        for _ in 0..<100 where manager.changed == nil { try await Task.sleep(for: .milliseconds(100)) }
        #expect(manager.changed?.location == folder)
        #expect(try await smb.list(s, folder).map(\.name).sorted() == ["photo (1).jpg", "photo.jpg"])
        try await smb.delete(s, folder)
    }
}
