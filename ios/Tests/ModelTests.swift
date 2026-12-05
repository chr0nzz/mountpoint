import Foundation
import Testing
@testable import Mountpoint

struct ModelTests {
    private func f(_ name: String, dir: Bool = false, size: Int64 = 0, hidden: Bool = false) -> RemoteFile {
        RemoteFile(name: name, path: name, isDirectory: dir, size: size, modified: .distantPast, hidden: hidden)
    }

    @Test func kindsFollowExtensions() {
        #expect(FileKind.of(name: "IMG_1.HEIC", isDirectory: false) == .image)
        #expect(FileKind.of(name: "a.MkV", isDirectory: false) == .video)
        #expect(FileKind.of(name: "01 Song.flac", isDirectory: false) == .audio)
        #expect(FileKind.of(name: "lease.pdf", isDirectory: false) == .document)
        #expect(FileKind.of(name: "x.tar.gz", isDirectory: false) == .archive)
        #expect(FileKind.of(name: "README", isDirectory: false) == .other)
        #expect(FileKind.of(name: "photos.jpg", isDirectory: true) == .folder)
    }

    @Test func foldersFirstThenSort() {
        let files = [f("b.jpg", size: 3), f("Zed", dir: true), f("a.jpg", size: 9), f("alpha", dir: true)]
        #expect(Listing.arrange(files, sort: .name, descending: false, showHidden: true, filter: .all).map(\.name) == ["alpha", "Zed", "a.jpg", "b.jpg"])
        #expect(Listing.arrange(files, sort: .name, descending: true, showHidden: true, filter: .all).map(\.name) == ["Zed", "alpha", "b.jpg", "a.jpg"])
        #expect(Listing.arrange(files, sort: .size, descending: false, showHidden: true, filter: .all).map(\.name) == ["alpha", "Zed", "b.jpg", "a.jpg"])
    }

    @Test func hiddenAndFilters() {
        let files = [f(".secret", hidden: true), f("song.mp3"), f("pic.png"), f("Folder", dir: true)]
        #expect(Listing.arrange(files, sort: .name, descending: false, showHidden: false, filter: .all).map(\.name) == ["Folder", "pic.png", "song.mp3"])
        #expect(Listing.arrange(files, sort: .name, descending: false, showHidden: false, filter: .audio).map(\.name) == ["Folder", "song.mp3"])
        #expect(Listing.arrange(files, sort: .name, descending: false, showHidden: true, filter: .all).contains { $0.name == ".secret" })
    }

    @Test func locationsNavigate() throws {
        let root = Location(serverId: "s", share: "Photos")
        let banff = try root.child("Banff")
        #expect(banff.path == "Banff")
        #expect(try banff.child("x").path == "Banff/x")
        #expect(banff.parent == root)
        #expect(root.parent == nil)
        #expect(banff.crumbs == ["Photos", "Banff"])
        #expect(root.name == "Photos")
    }

    @Test(arguments: ["..", ".", "a/b", "a\\b", ""])
    func pathsRejectTraversal(_ bad: String) {
        #expect(throws: RemotePath.BadName.self) { try RemotePath.join("x", bad) }
    }

    @Test func serverAddresses() {
        #expect(Server(id: "1", name: "n", host: " nas.local ", altHost: "100.1.2.3").addresses == ["nas.local", "100.1.2.3"])
        #expect(Server(id: "1", name: "n", host: "nas.local", altHost: "nas.local").addresses == ["nas.local"])
        #expect(Server(id: "1", name: "n", host: "h").guest)
        #expect(!Server(id: "1", name: "n", host: "h", username: "me").guest)
    }

    @Test func addressOrder() {
        #expect(AddressOrder.candidates(["a", "b"], preferred: "b") == ["b", "a"])
        #expect(AddressOrder.candidates(["a", "b"], preferred: nil) == ["a", "b"])
        #expect(AddressOrder.candidates(["a", "b"], preferred: "gone") == ["a", "b"])
    }

    @Test func serverForm() {
        for ok in ["nas.local", "192.168.1.20", "nas.tail3f2a.ts.net", "fe80::1"] {
            #expect(ServerForm.validate(name: "", host: ok, port: "445") == nil)
        }
        #expect(ServerForm.validate(name: "", host: " ", port: "445") != nil)
        #expect(ServerForm.validate(name: "", host: "nas/share", port: "445") != nil)
        #expect(ServerForm.validate(name: "", host: "nas", port: "0") != nil)
        #expect(ServerForm.validate(name: "", host: "nas", port: "70000") != nil)
        #expect(ServerForm.validate(name: String(repeating: "x", count: 61), host: "nas", port: "445") != nil)
        #expect(ServerForm.cleanHost(" smb://nas.local/ ") == "nas.local")
    }

    @Test func errorsReadPlainly() {
        #expect(SMBError.describe(POSIXError(.ETIMEDOUT)).message == "Server did not answer")
        #expect(SMBError.describe(POSIXError(.ECONNREFUSED)).message == "Connection refused")
        #expect(SMBError.describe(nil).message == "Could not connect")
    }

    @Test func serverIconsRoundTrip() {
        for icon in ServerIcon.allCases { #expect(ServerIcon(stored: icon.rawValue) == icon) }
        #expect(ServerIcon(stored: nil) == .nas)
        #expect(ServerIcon(stored: "toaster") == .nas)
        #expect(Server(id: "1", name: "n", host: "h").icon == "nas")
    }
}
