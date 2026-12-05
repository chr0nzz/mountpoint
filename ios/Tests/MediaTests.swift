import Foundation
import Testing
@testable import Mountpoint

struct MediaTests {
    private func file(_ name: String) -> RemoteFile {
        RemoteFile(name: name, path: "Movies/" + name, isDirectory: false, size: 1, modified: .now, hidden: false)
    }

    @Test func parsesRanges() {
        #expect(ByteRange.parse(nil, size: 100) == .some(nil))
        #expect(ByteRange.parse("bytes=0-9", size: 100) == ByteRange(start: 0, end: 9))
        #expect(ByteRange.parse("bytes=90-", size: 100) == ByteRange(start: 90, end: 99))
        #expect(ByteRange.parse("bytes=-10", size: 100) == ByteRange(start: 90, end: 99))
        #expect(ByteRange.parse("bytes=-500", size: 100) == ByteRange(start: 0, end: 99))
        #expect(ByteRange.parse("bytes=50-5000", size: 100) == ByteRange(start: 50, end: 99))
        #expect(ByteRange.parse("bytes=0-9", size: 100)??.length == 10)
    }

    @Test func rejectsBadRanges() {
        #expect(ByteRange.parse("bytes=100-", size: 100) == nil)
        #expect(ByteRange.parse("bytes=9-3", size: 100) == nil)
        #expect(ByteRange.parse("bytes=0-1,4-5", size: 100) == nil)
        #expect(ByteRange.parse("items=0-1", size: 100) == nil)
        #expect(ByteRange.parse("bytes=-0", size: 100) == nil)
        #expect(ByteRange.parse("bytes=abc", size: 100) == nil)
    }

    @Test func parsesRequests() {
        let raw = "GET /tok/id/Clip.mp4 HTTP/1.1\r\nHost: 127.0.0.1\r\nRange: bytes=0-1\r\n\r\n"
        let r = HTTPRequest.parse(Data(raw.utf8))
        #expect(r?.method == "GET")
        #expect(r?.path == "/tok/id/Clip.mp4")
        #expect(r?.headers["range"] == "bytes=0-1")
        #expect(HTTPRequest.parse(Data("nonsense\r\n\r\n".utf8)) == nil)
    }

    @Test func parsesLyrics() {
        let text = "[ar:Someone]\n[00:01.00]one\n[00:03.5]three\n[00:02.250][00:04.00]two and four\n[00:05]\nplain"
        let lines = Lyrics.parse(text)
        #expect(lines.map(\.text) == ["one", "two and four", "three", "two and four", ""])
        #expect(lines[1].time == 2.25)
        #expect(lines[2].time == 3.5)
        #expect(Lyrics.current(lines, at: 0.5) == nil)
        #expect(Lyrics.current(lines, at: 2.3) == 1)
        #expect(Lyrics.current(lines, at: 99) == 4)
        #expect(Lyrics.parse("[offset:+500]\n[00:01.00]x").first?.time == 1.5)
        #expect(Lyrics.sidecar("01 Song.flac") == "01 Song.lrc")
    }

    @Test func namesMedia() {
        #expect(MediaNames.title("01 - Song.flac") == "Song")
        #expect(MediaNames.title("02.Other.mp3") == "Other")
        #expect(MediaNames.title("1999.mp3") == "1999")
        let art = [file("a.jpg"), file("Folder.png"), file("cover.jpg")]
        #expect(MediaNames.cover(art)?.name == "cover.jpg")
        #expect(MediaNames.cover([file("z.jpg"), file("b.jpg")])?.name == "b.jpg")
    }

    @Test func picksVideoEngine() {
        let mp4 = file("Clip.mp4"), mkv = file("Arrival.mkv"), mov = file("Trip.mov")
        let siblings = [mp4, mkv, mov, file("Clip.en.srt"), file("Clip.de.vtt"), file("Other.srt")]
        #expect(MediaNames.subtitles(for: mp4, in: siblings).map(\.name) == ["Clip.de.vtt", "Clip.en.srt"])
        #expect(MediaNames.needsVLC(mp4, siblings: siblings))
        #expect(MediaNames.needsVLC(mkv, siblings: siblings))
        #expect(!MediaNames.needsVLC(mov, siblings: siblings))
    }

    private func flac(_ comments: [String], picture: [UInt8]? = nil) -> Data {
        func le(_ v: Int) -> [UInt8] { [UInt8(v & 0xFF), UInt8(v >> 8 & 0xFF), UInt8(v >> 16 & 0xFF), UInt8(v >> 24 & 0xFF)] }
        func be(_ v: Int) -> [UInt8] { [UInt8(v >> 24 & 0xFF), UInt8(v >> 16 & 0xFF), UInt8(v >> 8 & 0xFF), UInt8(v & 0xFF)] }
        func header(_ type: UInt8, _ len: Int, last: Bool) -> [UInt8] { [(last ? 0x80 : 0) | type, UInt8(len >> 16 & 0xFF), UInt8(len >> 8 & 0xFF), UInt8(len & 0xFF)] }
        var out: [UInt8] = Array("fLaC".utf8)
        out += header(0, 34, last: false) + [UInt8](repeating: 0, count: 34)
        var vc = le(3) + Array("abc".utf8) + le(comments.count)
        for c in comments { vc += le(c.utf8.count) + Array(c.utf8) }
        out += header(4, vc.count, last: picture == nil) + vc
        if let picture {
            let mime = Array("image/png".utf8)
            let block = be(3) + be(mime.count) + mime + be(0) + be(1) + be(1) + be(24) + be(0) + be(picture.count) + picture
            out += header(6, block.count, last: true) + block
        }
        return Data(out + [0xFF, 0xF8])
    }

    @Test func readsFlacTags() {
        let tags = FlacTags.parse(flac(["title=Song 1", "ARTIST=Test Artist", "Album=Test Album", "TRACKNUMBER=1", "broken"], picture: [1, 2, 3]))
        #expect(tags == FlacTags(title: "Song 1", artist: "Test Artist", album: "Test Album", picture: Data([1, 2, 3])))
        #expect(FlacTags.parse(flac(["COMMENT=x"])) == nil)
        #expect(FlacTags.parse(Data("ID3xxxxxxx".utf8)) == nil)
        #expect(FlacTags.parse(flac(["TITLE=Cut"]).prefix(50)) == nil)
    }

    @Test(.enabled(if: SMBTests.enabled)) func readsFlacTagsFromSMB() async throws {
        let target = SMBTests.target
        let secrets = MemorySecrets()
        try secrets.set("mountpoint-test", for: "tags")
        let smb = SMBService(secrets: secrets, connectTimeout: 4)
        let server = Server(id: "tags", name: "tags", host: String(target.split(separator: ":")[0]), port: Int(target.split(separator: ":").last ?? "445") ?? 445, username: "tester")
        let head = try await smb.read(server, Location(serverId: "tags", share: "Media", path: "Music/Album/01 Song.flac"), offset: 0, length: FlacTags.headLimit)
        let tags = try #require(FlacTags.parse(head))
        #expect(tags.title == "Song 1")
        #expect(tags.artist == "Test Artist")
        #expect(tags.album == "Test Album")
    }

    @Test func resumes() {
        #expect(Resume.start(saved: 5, duration: 600) == 0)
        #expect(Resume.start(saved: 590, duration: 600) == 0)
        #expect(Resume.start(saved: 120, duration: 600) == 120)
        #expect(Resume.start(saved: 120, duration: 0) == 120)
        #expect(Resume.key(Location(serverId: "s", share: "Media", path: "a/b.mkv")) == "s/Media/a/b.mkv")
        #expect(clock(65) == "1:05")
        #expect(clock(3725) == "1:02:05")
        #expect(clock(.nan) == "0:00")
    }

    @Test func mimeTypes() {
        #expect(MediaServer.mime("a.mkv") == "video/x-matroska")
        #expect(MediaServer.mime("a.mp4") == "video/mp4")
        #expect(MediaServer.mime("a.flac").hasPrefix("audio/"))
        #expect(MediaServer.mime("a.unknownext") == "application/octet-stream")
    }

    @Test(.enabled(if: SMBTests.enabled)) func servesRangesFromSMB() async throws {
        let target = SMBTests.target
        let secrets = MemorySecrets()
        try secrets.set("mountpoint-test", for: "media")
        let smb = SMBService(secrets: secrets, connectTimeout: 4)
        let server = Server(id: "media", name: "media", host: String(target.split(separator: ":")[0]), port: Int(target.split(separator: ":").last ?? "445") ?? 445, username: "tester")
        let location = Location(serverId: "media", share: "Media", path: "Movies/Clip.mp4")
        let media = MediaServer(smb: smb)
        defer { media.stop() }
        let url = try await media.url(for: server, location)
        #expect(url.host() == "127.0.0.1")
        #expect(url.lastPathComponent == "Clip.mp4")

        let size = try await smb.size(server, location)
        var request = URLRequest(url: url)
        request.setValue("bytes=10-1033", forHTTPHeaderField: "Range")
        let (part, response) = try await URLSession.shared.data(for: request)
        let http = try #require(response as? HTTPURLResponse)
        #expect(http.statusCode == 206)
        #expect(http.value(forHTTPHeaderField: "Content-Range") == "bytes 10-1033/\(size)")
        #expect(part == (try await smb.read(server, location, offset: 10, length: 1024)))

        let (whole, full) = try await URLSession.shared.data(from: url)
        #expect((full as? HTTPURLResponse)?.statusCode == 200)
        #expect(Int64(whole.count) == size)

        var bad = URLRequest(url: url)
        bad.setValue("bytes=\(size)-", forHTTPHeaderField: "Range")
        #expect((try await URLSession.shared.data(for: bad).1 as? HTTPURLResponse)?.statusCode == 416)

        let wrong = URL(string: "http://127.0.0.1:\(url.port ?? 0)/nottoken/\(url.pathComponents[2])/Clip.mp4")!
        #expect((try await URLSession.shared.data(from: wrong).1 as? HTTPURLResponse)?.statusCode == 404)
    }
}
