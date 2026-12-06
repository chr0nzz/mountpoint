import Foundation
import Testing
@testable import Mountpoint

@MainActor
struct WidgetDataTests {
    @Test func projectsLivePosition() {
        var s = NowPlayingSnapshot.sample
        s.updatedAt = Date(timeIntervalSince1970: 1000)
        s.position = 100
        s.duration = 300
        #expect(s.position(at: Date(timeIntervalSince1970: 1010)) == 110)
        #expect(s.position(at: Date(timeIntervalSince1970: 2000)) == 300)
        #expect(s.startedAt == Date(timeIntervalSince1970: 900))
        #expect(s.endsAt == Date(timeIntervalSince1970: 1200))
        s.playing = false
        #expect(s.position(at: Date(timeIntervalSince1970: 1010)) == 100)
    }

    @Test func picksTheLyricLine() {
        var s = NowPlayingSnapshot.sample
        s.updatedAt = Date(timeIntervalSince1970: 0)
        s.position = 0
        s.playing = true
        #expect(s.lyricIndex(at: Date(timeIntervalSince1970: 50)) == nil)
        #expect(s.lyricIndex(at: Date(timeIntervalSince1970: 105)) == 0)
        #expect(s.lyricIndex(at: Date(timeIntervalSince1970: 115)) == 1)
        #expect(s.lyricIndex(at: Date(timeIntervalSince1970: 500)) == 2)
    }

    @Test func roundTripsThroughJSON() throws {
        let s = NowPlayingSnapshot.sample
        let back = try JSONDecoder().decode(NowPlayingSnapshot.self, from: JSONEncoder().encode(s))
        #expect(back == s)
        #expect(s.outputs.first { $0.active }?.symbol == "hifispeaker")
    }

    @Test func storesInTheAppGroup() throws {
        guard WidgetStore.directory != nil else { return }
        let before = WidgetStore.read()
        defer { WidgetStore.write(before) }
        var s = NowPlayingSnapshot.sample
        s.title = "Stored"
        WidgetStore.write(s)
        #expect(WidgetStore.read().title == "Stored")
    }

    @Test func widgetCommandsWithoutMediaAreSafe() async throws {
        let model = AppModel(db: try AppDatabase.open(at: nil), secrets: MemorySecrets())
        await model.handleWidget(.toggle)
        await model.handleWidget(.next)
        #expect(!model.music.active)
    }
}
