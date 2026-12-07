import Foundation
import Testing
@testable import Mountpoint

struct M3UTests {
    @Test func parsesExtendedAndPlainLists() {
        let text = "\u{FEFF}#EXTM3U\r\n#EXTINF:237,The Night Office - Paper Moons\r\n../Album/01 Paper Moons.flac\r\n\r\n# a comment\r\nLoose.mp3\r\n#EXTINF:-1,\r\nhttp://radio/stream\r\n"
        let e = M3U.parse(text)
        #expect(e.count == 3)
        #expect(e[0] == M3UEntry(path: "../Album/01 Paper Moons.flac", title: "The Night Office - Paper Moons", seconds: 237))
        #expect(e[1] == M3UEntry(path: "Loose.mp3"))
        #expect(e[2] == M3UEntry(path: "http://radio/stream", title: nil, seconds: -1))
    }

    @Test func resolvesPaths() {
        let list = "Music/Playlists/Road.m3u8"
        #expect(M3U.resolve(playlist: list, entry: "../Album/01.flac") == "Music/Album/01.flac")
        #expect(M3U.resolve(playlist: list, entry: "a.mp3") == "Music/Playlists/a.mp3")
        #expect(M3U.resolve(playlist: list, entry: "..\\Album\\02.flac") == "Music/Album/02.flac")
        #expect(M3U.resolve(playlist: list, entry: "/Other/x.mp3") == "Other/x.mp3")
        #expect(M3U.resolve(playlist: list, entry: "file:///Music/Album/a%20b.flac") == "Music/Album/a b.flac")
        #expect(M3U.resolve(playlist: list, entry: "../../../x.mp3") == nil)
        #expect(M3U.resolve(playlist: list, entry: "http://radio/stream") == nil)
        #expect(M3U.resolve(playlist: list, entry: "C:\\Music\\x.mp3") == nil)
        #expect(M3U.resolve(playlist: "Top.m3u", entry: "x.mp3") == "x.mp3")
    }

    @Test func writesRelativePathsThatResolveBack() {
        let list = "Music/Playlists/Road.m3u8"
        for target in ["Music/Album/01.flac", "Music/Playlists/a.mp3", "Other/x.mp3", "top.mp3"] {
            #expect(M3U.resolve(playlist: list, entry: M3U.relative(playlist: list, target: target)) == target)
        }
        #expect(M3U.relative(playlist: list, target: "Music/Album/01.flac") == "../Album/01.flac")
        #expect(M3U.relative(playlist: "Road.m3u8", target: "Album/01.flac") == "Album/01.flac")
        let text = M3U.write([M3UEntry(path: "../Album/01.flac", title: "Artist - Song", seconds: 200), M3UEntry(path: "b.mp3")])
        #expect(text == "#EXTM3U\n#EXTINF:200,Artist - Song\n../Album/01.flac\nb.mp3\n")
        #expect(M3U.parse(text) == [M3UEntry(path: "../Album/01.flac", title: "Artist - Song", seconds: 200), M3UEntry(path: "b.mp3")])
    }

    @Test func decodesUTF8AndLatin1() {
        #expect(M3U.decode(Data("Café.mp3".utf8)) == "Café.mp3")
        #expect(M3U.decode(Data([0xEF, 0xBB, 0xBF]) + Data("Café.mp3".utf8)) == "Café.mp3")
        #expect(M3U.decode("Café.mp3".data(using: .isoLatin1)!) == "Café.mp3")
        #expect(M3U.isPlaylist("Road.M3U8"))
        #expect(!M3U.isPlaylist("Road.txt"))
        #expect(FileKind.of(name: "Mix.m3u", isDirectory: false) == .playlist)
    }
}

struct LyricsLookupTests {
    @Test func picksSyncedLyricsCloseToTheSongLength() {
        let hits = [LrcLib.Hit(duration: 300, syncedLyrics: "[00:01.00]wrong"), LrcLib.Hit(duration: 201, syncedLyrics: nil, plainLyrics: "a\nb"), LrcLib.Hit(duration: 199, syncedLyrics: "[00:02.00]right")]
        #expect(LrcLib.pick(hits, seconds: 200) == "[00:02.00]right")
        let plain = LrcLib.text(LrcLib.Hit(duration: 1, syncedLyrics: "", plainLyrics: "one\ntwo"))!
        let lines = Lyrics.parse(plain)
        #expect(lines.map(\.text) == ["one", "two"])
        #expect(!Lyrics.synced(lines))
        #expect(Lyrics.synced(Lyrics.parse("[00:01.00]hi")))
    }
}
