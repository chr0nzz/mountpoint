import Foundation
import UIKit
import WidgetKit

@MainActor
final class WidgetPublisher {
    private weak var music: MusicPlayer?
    private weak var playOn: PlayOn?
    private var signature = ""
    private var artIdentity: ObjectIdentifier?
    private var lastPosition: TimeInterval = 0
    private var lastAt = Date.distantPast
    private var lastPlaying = false
    private var artVersion = 0
    private var pending: Task<Void, Never>?
    var isFavorite: () -> (on: Bool, possible: Bool) = { (false, false) }

    init(music: MusicPlayer, playOn: PlayOn) {
        self.music = music
        self.playOn = playOn
    }

    func flush() {
        pending?.cancel()
        pending = nil
        changed()
        pending?.cancel()
        pending = nil
        write()
    }

    func changed() {
        guard let music else { return }
        let output = playOn?.activeName ?? "iPhone"
        let art = music.artwork.map(ObjectIdentifier.init)
        let sig = [music.current?.id ?? "", music.title, music.artist, music.album, String(music.playing), output, String(music.position), art.map { "\($0.hashValue)" } ?? "", String(music.duration.rounded()), music.upNext.map { $0.id }.joined(separator: ","), String(isFavorite().on)].joined(separator: "|")
        let expected = lastPlaying ? lastPosition + Date.now.timeIntervalSince(lastAt) : lastPosition
        let jumped = abs(expected - music.elapsed) > 2.5
        guard sig != signature || jumped else { return }
        signature = sig
        lastPosition = music.elapsed
        lastAt = .now
        lastPlaying = music.playing
        if art != artIdentity {
            artIdentity = art
            artVersion += 1
            WidgetStore.saveArt(music.artwork)
        }
        pending?.cancel()
        pending = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled, let self else { return }
            self.write()
        }
    }

    private func write() {
        guard let music else { return }
        let accent = AppGroup.defaults.string(forKey: "accent") ?? Accent.default.rawValue
        var snap = NowPlayingSnapshot()
        snap.hasMedia = music.active
        snap.title = music.title
        snap.artist = music.artist
        snap.album = music.album
        snap.format = music.current.map { ($0.file.name as NSString).pathExtension.uppercased() } ?? ""
        snap.playing = music.playing
        snap.position = music.elapsed
        snap.duration = music.duration
        snap.updatedAt = .now
        if let playOn {
            snap.output = playOn.isRemote ? (playOn.activeName ?? "Speaker") : "iPhone"
            let active = playOn.outputs.first { $0.id == playOn.active }
            snap.outputKind = active.map { o in o.kind == .phone ? "phone" : (o.tv ? "tv" : "speaker") } ?? "phone"
            snap.outputs = playOn.outputs.prefix(4).map { o in
                WidgetOutputInfo(id: o.id, name: o.kind == .phone ? Device.thisOne : o.name, detail: o.kind == .phone ? "" : o.detail, kind: o.kind == .phone ? "phone" : (o.tv ? "tv" : "speaker"), active: o.id == playOn.active)
            }
        }
        snap.upNext = music.upNext.map { WidgetQueueItem(id: $0.id, title: $0.title) }
        let fav = isFavorite()
        snap.favorite = fav.on
        snap.canFavorite = fav.possible
        snap.book = music.isBook
        if music.isBook { snap.upNext = [] }
        snap.accent = accent
        snap.artVersion = artVersion
        WidgetStore.write(snap)
        WidgetCenter.shared.reloadAllTimelines()
    }

    func clear() {
        signature = ""
        WidgetStore.write(NowPlayingSnapshot())
        WidgetStore.saveArt(nil)
        WidgetCenter.shared.reloadAllTimelines()
    }
}
