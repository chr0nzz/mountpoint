import Foundation
import Testing
@testable import Mountpoint

struct OfflineTreeTests {
    private static func f(_ id: Int64, _ path: String, _ root: String?, share: String = "Media") -> OfflineFile {
        OfflineFile(id: id, serverId: "s", share: share, path: path, name: String(path.split(separator: "/").last ?? ""), size: 10, modified: .now, localPath: "/x/" + path, root: root)
    }

    let files = [
        f(1, "Music/Album/01 Song.flac", "Music/Album"),
        f(2, "Music/Album/02 Song.flac", "Music/Album"),
        f(3, "Music/Album/cover.jpg", "Music/Album"),
        f(4, "Music/Album/Disc 2/01 Bonus.flac", "Music/Album"),
        f(5, "Movies/Clip.mp4", "Movies/Clip.mp4"),
        f(6, "Docs/old.pdf", nil),
        f(7, "Banff/IMG_0001.jpg", "", share: "Photos"),
        f(8, "Banff/IMG_0002.jpg", "", share: "Photos"),
    ]

    @Test func keptFoldersStayFolders() {
        let top = OfflineTree.top(files)
        #expect(top.map(\.name) == ["Album", "Photos", "Clip.mp4", "old.pdf"])
        guard case let .folder(album, items) = top[0] else { Issue.record("Album is not a folder"); return }
        #expect(album.path == "Music/Album")
        #expect(items.count == 4)
        #expect(top[0].size == 40)
        #expect(!top[2].isFolder)
    }

    @Test func browsesInsideFolders() {
        let inside = OfflineTree.children(files, in: OfflineFolder(serverId: "s", share: "Media", path: "Music/Album"))
        #expect(inside.map(\.name) == ["Disc 2", "01 Song.flac", "02 Song.flac", "cover.jpg"])
        #expect(OfflineTree.children(files, in: OfflineFolder(serverId: "s", share: "Media", path: "Music/Album/Disc 2")).map(\.name) == ["01 Bonus.flac"])
        #expect(OfflineTree.children(files, in: OfflineFolder(serverId: "s", share: "Photos", path: "")).map(\.name) == ["Banff"])
    }

    @Test func siblingsShareAFolder() {
        #expect(OfflineTree.siblings(files, of: files[1]).map(\.name) == ["01 Song.flac", "02 Song.flac", "cover.jpg"])
    }

    @Test func legacyRowsShowAsFiles() {
        #expect(OfflineTree.top([Self.f(1, "A/one.mp3", nil), Self.f(2, "A/two.mp3", nil)]).map(\.name) == ["one.mp3", "two.mp3"])
        #expect(OfflineTree.top([Self.f(3, "B/x.mp3", "Elsewhere")]).map(\.name) == ["x.mp3"])
    }
}
