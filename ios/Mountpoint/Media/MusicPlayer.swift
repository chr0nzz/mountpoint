import AVFoundation
import MediaPlayer
import Observation
import UIKit

struct Track: Identifiable, Hashable, Sendable {
    var server: Server
    var location: Location
    var file: RemoteFile
    var local: URL? = nil
    var id: String { location.serverId + "/" + location.share + "/" + location.path }
}

enum RepeatMode: Sendable { case off, all, one }

@MainActor
@Observable
final class MusicPlayer {
    private(set) var queue: [Track] = []
    private(set) var order: [Int] = []
    private(set) var position = 0
    private(set) var playing = false
    private(set) var elapsed: TimeInterval = 0
    private(set) var duration: TimeInterval = 0
    private(set) var title = ""
    private(set) var artist = ""
    private(set) var album = ""
    private(set) var artwork: UIImage?
    private(set) var lyrics: [LyricLine] = []
    private(set) var error: String?
    private(set) var shuffle = false
    var repeatMode: RepeatMode = .off

    var current: Track? { order.indices.contains(position) ? queue[order[position]] : nil }
    var active: Bool { current != nil }

    @ObservationIgnored private let smb: SMBService
    @ObservationIgnored private let server: MediaServer
    @ObservationIgnored private let player = AVPlayer()
    @ObservationIgnored private var timeObserver: Any?
    @ObservationIgnored private var endObserver: NSObjectProtocol?
    @ObservationIgnored private var statusObserver: NSKeyValueObservation?
    @ObservationIgnored private var loadTask: Task<Void, Never>?
    @ObservationIgnored private var cover: RemoteFile?
    @ObservationIgnored private var folderName = ""
    @ObservationIgnored private var localFiles: [String: URL] = [:]
    @ObservationIgnored private var artworkSource: UIImage?
    @ObservationIgnored private var nowArtwork: MPMediaItemArtwork?

    init(smb: SMBService, server: MediaServer) {
        self.smb = smb
        self.server = server
        player.automaticallyWaitsToMinimizeStalling = true
        timeObserver = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600), queue: .main) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self else { return }
                self.elapsed = time.seconds.isFinite ? time.seconds : 0
                if let d = self.player.currentItem?.duration.seconds, d.isFinite { self.duration = d }
                self.playing = self.player.timeControlStatus != .paused
                self.updateNowPlaying()
            }
        }
        endObserver = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
            let item = ObjectIdentifier(note.object as AnyObject)
            MainActor.assumeIsolated {
                guard let self, let current = self.player.currentItem, ObjectIdentifier(current) == item else { return }
                self.finished()
            }
        }
        setupRemote()
    }

    func play(folder: Location, files: [RemoteFile], start: RemoteFile, server: Server, local: [String: URL] = [:]) {
        localFiles = local
        let songs = files.filter { $0.kind == .audio }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        queue = songs.map { Track(server: server, location: folder.with(path: $0.path), file: $0, local: local[$0.path]) }
        cover = MediaNames.cover(files)
        folderName = folder.name
        order = Array(queue.indices)
        if shuffle { reshuffle(keeping: songs.firstIndex(of: start) ?? 0) } else { position = songs.firstIndex(of: start) ?? 0 }
        artwork = nil
        loadArtwork()
        load(autoplay: true)
    }

    private func reshuffle(keeping index: Int) {
        var rest = Array(queue.indices).filter { $0 != index }
        rest.shuffle()
        order = [index] + rest
        position = 0
    }

    func toggleShuffle() {
        shuffle.toggle()
        let currentIndex = order.indices.contains(position) ? order[position] : 0
        if shuffle { reshuffle(keeping: currentIndex) } else { order = Array(queue.indices); position = currentIndex }
    }

    func cycleRepeat() {
        repeatMode = switch repeatMode {
        case .off: .all
        case .all: .one
        case .one: .off
        }
    }

    func toggle() {
        if player.timeControlStatus == .paused { player.play() } else { player.pause() }
        playing = player.timeControlStatus != .paused
        updateNowPlaying()
    }

    func next() {
        guard !order.isEmpty else { return }
        if position + 1 < order.count { position += 1 } else if repeatMode == .all { position = 0 } else { return }
        load(autoplay: true)
    }

    func previous() {
        if elapsed > 3 || position == 0 { seek(0); return }
        position -= 1
        load(autoplay: true)
    }

    func jump(_ index: Int) {
        guard order.indices.contains(index) else { return }
        position = index
        load(autoplay: true)
    }

    func seek(_ seconds: TimeInterval) {
        player.seek(to: CMTime(seconds: seconds, preferredTimescale: 600))
        elapsed = seconds
        updateNowPlaying()
    }

    func pausePlayback() {
        guard playing else { return }
        player.pause()
        playing = false
    }

    func stop() {
        loadTask?.cancel()
        player.pause()
        player.replaceCurrentItem(with: nil)
        queue = []
        order = []
        playing = false
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
    }

    private func finished() {
        if repeatMode == .one { seek(0); player.play(); return }
        if position + 1 < order.count || repeatMode == .all { next() } else { playing = false; updateNowPlaying() }
    }

    private func load(autoplay: Bool) {
        guard let track = current else { return }
        loadTask?.cancel()
        error = nil
        title = MediaNames.title(track.file.name)
        artist = ""
        album = folderName
        lyrics = []
        elapsed = 0
        duration = 0
        loadTask = Task { [weak self] in
            guard let self else { return }
            do {
                try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
                try AVAudioSession.sharedInstance().setActive(true)
                let url = if let local = track.local { local } else { try await self.server.url(for: track.server, track.location) }
                guard !Task.isCancelled else { return }
                let item = AVPlayerItem(url: url)
                self.statusObserver = item.observe(\.status) { [weak self] item, _ in
                    if item.status == .failed { Task { @MainActor in self?.error = "Can't play this file" } }
                }
                self.player.replaceCurrentItem(with: item)
                if autoplay { self.player.play() }
                self.playing = autoplay
                self.updateNowPlaying()
                await self.loadMetadata(item.asset, for: track)
                await self.loadLyrics(track)
            } catch {
                self.error = "Can't play this file"
            }
        }
    }

    private func loadMetadata(_ asset: AVAsset, for track: Track) async {
        guard let items = try? await asset.load(.commonMetadata) else { return }
        for item in items {
            guard current?.id == track.id, let key = item.commonKey else { continue }
            switch key {
            case .commonKeyTitle: if let v = try? await item.load(.stringValue), !v.isEmpty { title = v }
            case .commonKeyArtist: if let v = try? await item.load(.stringValue) { artist = v }
            case .commonKeyAlbumName: if let v = try? await item.load(.stringValue), !v.isEmpty { album = v }
            case .commonKeyArtwork where cover == nil:
                if let data = try? await item.load(.dataValue), let img = UIImage(data: data) { artwork = img }
            default: break
            }
        }
        if (track.file.name as NSString).pathExtension.lowercased() == "flac",
           let head = try? await data(track.server, track.location, limit: FlacTags.headLimit, prefix: true),
           let tags = FlacTags.parse(head), current?.id == track.id {
            if let v = tags.title { title = v }
            if let v = tags.artist { artist = v }
            if let v = tags.album { album = v }
            if cover == nil, let picture = tags.picture, let img = Thumbnails.downsample(picture, pixels: 1200) { artwork = img }
        }
        updateNowPlaying()
    }

    private func loadLyrics(_ track: Track) async {
        let lrc = track.location.with(path: (track.location.parent?.path).map { $0.isEmpty ? Lyrics.sidecar(track.file.name) : $0 + "/" + Lyrics.sidecar(track.file.name) } ?? Lyrics.sidecar(track.file.name))
        guard let data = try? await self.data(track.server, lrc, limit: 512 * 1024), let text = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) else { return }
        if current?.id == track.id { lyrics = Lyrics.parse(text) }
    }

    private func loadArtwork() {
        guard let cover, let track = current else { return }
        Task { [weak self] in
            guard let self, let data = try? await self.data(track.server, track.location.with(path: cover.path), limit: 30 * 1024 * 1024) else { return }
            self.artwork = Thumbnails.downsample(data, pixels: 1200)
            self.updateNowPlaying()
        }
    }

    private func data(_ server: Server, _ location: Location, limit: Int64, prefix: Bool = false) async throws -> Data {
        if let url = localFiles[location.path] { return try await Self.readLocal(url, limit: limit) }
        if prefix { return try await smb.read(server, location, offset: 0, length: limit) }
        return try await smb.data(server, location, limit: limit)
    }

    nonisolated static func readLocal(_ url: URL, limit: Int64) async throws -> Data {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        return try handle.read(upToCount: Int(limit)) ?? Data()
    }

    nonisolated private static func makeArtwork(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { _ in image }
    }

    private func updateNowPlaying() {
        guard current != nil else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: artist,
            MPMediaItemPropertyAlbumTitle: album,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: elapsed,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyPlaybackRate: playing ? 1.0 : 0.0,
            MPNowPlayingInfoPropertyPlaybackQueueIndex: position,
            MPNowPlayingInfoPropertyPlaybackQueueCount: order.count,
        ]
        if let artwork {
            if artworkSource !== artwork {
                artworkSource = artwork
                nowArtwork = Self.makeArtwork(artwork)
            }
            info[MPMediaItemPropertyArtwork] = nowArtwork
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func setupRemote() {
        let c = MPRemoteCommandCenter.shared()
        c.playCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.player.play() }; return .success }
        c.pauseCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.player.pause() }; return .success }
        c.togglePlayPauseCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.toggle() }; return .success }
        c.nextTrackCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.next() }; return .success }
        c.previousTrackCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.previous() }; return .success }
        c.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            MainActor.assumeIsolated { self?.seek(e.positionTime) }
            return .success
        }
    }
}
