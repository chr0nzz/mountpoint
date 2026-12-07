import Foundation
import Testing
@testable import Mountpoint

@MainActor
struct QueueTests {
    private let server = Server(id: "q", name: "Q", host: "192.0.2.1")

    private func track(_ name: String, folder: String = "Music/Album") -> Track {
        let file = RemoteFile(name: name + ".flac", path: folder + "/" + name + ".flac", isDirectory: false, size: 10, modified: .now, hidden: false)
        return Track(server: server, location: Location(serverId: "q", share: "Media", path: file.path), file: file, folderName: (folder as NSString).lastPathComponent)
    }

    private func player() -> MusicPlayer {
        let smb = SMBService(secrets: MemorySecrets(), connectTimeout: 1)
        return MusicPlayer(smb: smb, server: MediaServer(smb: smb))
    }

    private func names(_ m: MusicPlayer) -> [String] { m.playOrder.map { $0.label } }

    @Test func enqueuesNextAndLast() {
        let m = player()
        m.play(tracks: [track("a"), track("b"), track("c")], start: 0)
        m.enqueue([track("d", folder: "Music/Other")], next: true)
        #expect(names(m) == ["a", "d", "b", "c"])
        m.enqueue([track("e")], next: false)
        #expect(names(m) == ["a", "d", "b", "c", "e"])
        #expect(m.upNext.map { $0.title } == ["d", "b", "c", "e"])
        #expect(m.current?.label == "a")
        m.stop()
    }

    @Test func movesRemovesAndClears() {
        let m = player()
        m.play(tracks: [track("a"), track("b"), track("c"), track("d")], start: 1)
        m.move(from: 3, to: 0)
        #expect(names(m) == ["d", "a", "b", "c"])
        #expect(m.current?.label == "b")
        m.move(from: 2, to: 3)
        #expect(names(m) == ["d", "a", "c", "b"])
        #expect(m.current?.label == "b")
        m.remove(at: 3)
        #expect(names(m).count == 4)
        m.remove(at: 0)
        #expect(names(m) == ["a", "c", "b"])
        #expect(m.current?.label == "b")
        m.jump(id: track("a").id)
        #expect(m.current?.label == "a")
        m.clearUpNext()
        #expect(names(m) == ["a"])
        m.stop()
    }

    @Test func emptyQueueStartsPlaying() {
        let m = player()
        m.enqueue([track("x"), track("y")], next: true)
        #expect(names(m) == ["x", "y"])
        #expect(m.current?.label == "x")
        m.stop()
    }

    @Test func restoresPausedAtTheSavedSong() {
        let m = player()
        m.restore(tracks: [track("a"), track("b"), track("c")], position: 1, elapsed: 42)
        #expect(m.current?.label == "b")
        #expect(!m.playing)
        m.restore(tracks: [track("x")], position: 0, elapsed: 0)
        #expect(m.current?.label == "b")
        m.stop()
    }

    @Test func savedQueueRoundTrips() throws {
        let q = SavedQueue(tracks: [SavedTrack(serverId: "q", share: "Media", path: "Music/a.flac", name: "a.flac", size: 3, modified: Date(timeIntervalSince1970: 100), cover: "Music/cover.jpg", folderName: "Music", title: "A")], position: 0, elapsed: 12.5)
        let back = try JSONDecoder().decode(SavedQueue.self, from: JSONEncoder().encode(q))
        #expect(back == q)
    }

    @Test func sleepTimerAndSpeed() {
        let m = player()
        m.sleep(minutes: 15)
        #expect(m.sleepUntil != nil)
        #expect(!m.sleepAtEndOfSong)
        m.sleepAtEnd()
        #expect(m.sleepUntil == nil)
        #expect(m.sleepAtEndOfSong)
        m.cancelSleep()
        #expect(!m.sleepAtEndOfSong)
        m.setSpeed(1.5)
        #expect(m.speed == 1.5)
        #expect(speedLabel(1.5) == "1.5×")
        #expect(speedLabel(2) == "2×")
    }
}
