import AVFoundation
import MediaPlayer
import Observation
import UIKit

struct Track: Identifiable, Hashable, Sendable {
    var server: Server
    var location: Location
    var file: RemoteFile
    var local: URL? = nil
    var cover: RemoteFile? = nil
    var folderName = ""
    var title: String? = nil
    var id: String { location.serverId + "/" + location.share + "/" + location.path }
    var folderKey: String { location.serverId + "/" + location.share + "/" + (location.parent?.path ?? "") + "|" + (cover?.path ?? "") }
    var label: String { title ?? MediaNames.title(file.name) }
    var isBook: Bool { (file.name as NSString).pathExtension.lowercased() == "m4b" }
}

struct BookChapter: Hashable, Sendable {
    var start: TimeInterval
    var title: String
}

enum BookSkip {
    static let back: TimeInterval = 15
    static let forward: TimeInterval = 30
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
    private(set) var speed: Float = 1
    private(set) var sleepUntil: Date?
    private(set) var sleepAtEndOfSong = false
    private(set) var chapters: [BookChapter] = []
    var isBook: Bool { current?.isBook == true }
    var chapterIndex: Int? { chapters.lastIndex { $0.start <= elapsed + 0.25 } }
    @ObservationIgnored private var sleepTask: Task<Void, Never>?
    static let speeds: [Float] = [0.75, 1, 1.25, 1.5, 1.75, 2, 2.5]
    static let sleepChoices = [15, 30, 45, 60]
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
    @ObservationIgnored private var loadedFolder: String?
    @ObservationIgnored private var localFiles: [String: URL] = [:]
    @ObservationIgnored private var siblings: [RemoteFile] = []
    @ObservationIgnored private var remote: RemoteTarget?
    @ObservationIgnored private var remotePoll: Task<Void, Never>?
    var isRemote: Bool { remote != nil }
    @ObservationIgnored var onChange: (() -> Void)?

    var playOrder: [Track] { order.compactMap { queue.indices.contains($0) ? queue[$0] : nil } }

    var upNext: [(id: String, title: String)] {
        guard order.indices.contains(position) else { return [] }
        return order[(position + 1)...].prefix(50).map { (queue[$0].id, queue[$0].label) }
    }
    @ObservationIgnored private var artworkSource: UIImage?
    @ObservationIgnored private var nowArtwork: MPMediaItemArtwork?

    init(smb: SMBService, server: MediaServer) {
        self.smb = smb
        self.server = server
        player.automaticallyWaitsToMinimizeStalling = true
        timeObserver = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600), queue: .main) { [weak self] time in
            MainActor.assumeIsolated {
                guard let self, self.remote == nil else { return }
                self.elapsed = time.seconds.isFinite ? time.seconds : 0
                if let d = self.player.currentItem?.duration.seconds, d.isFinite { self.duration = d }
                self.playing = self.player.timeControlStatus != .paused
                self.updateNowPlaying()
            }
        }
        endObserver = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
            let item = ObjectIdentifier(note.object as AnyObject)
            MainActor.assumeIsolated {
                guard let self, self.remote == nil, let current = self.player.currentItem, ObjectIdentifier(current) == item else { return }
                self.finished()
            }
        }
        setupRemote()
    }

    func play(folder: Location, files: [RemoteFile], start: RemoteFile, server: Server, local: [String: URL] = [:]) {
        localFiles = local
        siblings = files
        let songs = files.filter { $0.kind == .audio && ($0.name as NSString).pathExtension.lowercased() != "m4b" }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        let cover = MediaNames.cover(files)
        queue = songs.map { Track(server: server, location: folder.with(path: $0.path), file: $0, local: local[$0.path], cover: cover, folderName: folder.name) }
        order = Array(queue.indices)
        if shuffle { reshuffle(keeping: songs.firstIndex(of: start) ?? 0) } else { position = songs.firstIndex(of: start) ?? 0 }
        loadedFolder = nil
        load(autoplay: true)
    }

    func play(tracks: [Track], start: Int, shuffled: Bool = false) {
        guard !tracks.isEmpty else { return }
        localFiles = [:]
        siblings = []
        queue = tracks
        order = Array(queue.indices)
        let first = min(max(start, 0), tracks.count - 1)
        shuffle = shuffled
        if shuffled { reshuffle(keeping: Int.random(in: tracks.indices)) } else { position = first }
        loadedFolder = nil
        load(autoplay: true)
    }

    func restore(tracks: [Track], position start: Int, elapsed: TimeInterval) {
        guard !tracks.isEmpty, current == nil else { return }
        localFiles = [:]
        siblings = []
        queue = tracks
        order = Array(queue.indices)
        position = min(max(start, 0), tracks.count - 1)
        loadedFolder = nil
        load(autoplay: false, start: elapsed)
    }

    func enqueue(_ tracks: [Track], next: Bool) {
        guard !tracks.isEmpty else { return }
        guard current != nil else { play(tracks: tracks, start: 0); return }
        let added = Array(queue.count..<(queue.count + tracks.count))
        queue += tracks
        order.insert(contentsOf: added, at: next ? position + 1 : order.count)
        onChange?()
    }

    private func flatten() {
        queue = playOrder
        order = Array(queue.indices)
    }

    func move(from: Int, to: Int) {
        guard order.indices.contains(from), order.indices.contains(to), from != to else { return }
        flatten()
        let item = queue.remove(at: from)
        queue.insert(item, at: to)
        order = Array(queue.indices)
        if from == position { position = to } else if from < position && to >= position { position -= 1 } else if from > position && to <= position { position += 1 }
        onChange?()
    }

    func remove(at index: Int) {
        guard order.indices.contains(index), index != position else { return }
        flatten()
        queue.remove(at: index)
        order = Array(queue.indices)
        if index < position { position -= 1 }
        onChange?()
    }

    func clearUpNext() {
        guard order.indices.contains(position) else { return }
        flatten()
        queue.removeSubrange((position + 1)...)
        order = Array(queue.indices)
        onChange?()
    }

    func jump(id: String) {
        guard let i = playOrder.firstIndex(where: { $0.id == id }) else { return }
        jump(i)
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

    func playVideo(_ request: OpenRequest, at start: TimeInterval) {
        localFiles = request.local
        siblings = request.siblings
        queue = [Track(server: request.server, location: request.location, file: request.file, local: request.local[request.file.path], folderName: request.location.parent?.name ?? "")]
        order = [0]
        position = 0
        loadedFolder = nil
        load(autoplay: true, start: start)
    }

    func playBook(_ track: Track, at start: TimeInterval, speed value: Float) {
        localFiles = [:]
        siblings = []
        queue = [track]
        order = [0]
        position = 0
        shuffle = false
        repeatMode = .off
        loadedFolder = nil
        setSpeed(value)
        load(autoplay: true, start: start)
    }

    func skipBack() { seek(max(0, elapsed - BookSkip.back)) }

    func skipForward() { seek(duration > 0 ? min(duration - 1, elapsed + BookSkip.forward) : elapsed + BookSkip.forward) }

    func setSpeed(_ value: Float) {
        speed = value
        player.defaultRate = value
        if player.timeControlStatus != .paused { player.rate = value }
    }

    func sleep(minutes: Int) {
        sleepAtEndOfSong = false
        let until = Date.now.addingTimeInterval(TimeInterval(minutes * 60))
        sleepUntil = until
        sleepTask?.cancel()
        sleepTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(until.timeIntervalSinceNow))
            guard !Task.isCancelled, let self else { return }
            if self.playing { self.toggle() }
            self.sleepUntil = nil
        }
    }

    func sleepAtEnd() {
        sleepTask?.cancel()
        sleepUntil = nil
        sleepAtEndOfSong = true
    }

    func cancelSleep() {
        sleepTask?.cancel()
        sleepUntil = nil
        sleepAtEndOfSong = false
    }

    func toggle() {
        if let remote {
            playing.toggle()
            let play = playing
            Task { if play { await remote.play() } else { await remote.pause() } }
            updateNowPlaying()
            return
        }
        if player.timeControlStatus == .paused { player.play() } else { player.pause() }
        playing = player.timeControlStatus != .paused
        updateNowPlaying()
    }

    func attach(_ target: RemoteTarget?) {
        let start = elapsed
        let resume = playing
        let old = remote
        remote = target
        remotePoll?.cancel()
        remotePoll = nil
        if let old { Task { await old.stop() } }
        guard current != nil else { return }
        if target != nil {
            player.pause()
            player.replaceCurrentItem(with: nil)
        }
        load(autoplay: resume, start: start)
    }

    func setRemoteVolume(_ level: Int) {
        guard let remote else { return }
        Task { await remote.setVolume(level) }
    }

    private func poll() {
        remotePoll?.cancel()
        remotePoll = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self, let remote = self.remote, let st = await remote.status(), !Task.isCancelled, remote === self.remote else { continue }
                self.elapsed = st.position
                if st.duration > 0 { self.duration = st.duration }
                self.playing = st.playing
                self.updateNowPlaying()
                if st.ended { self.finished() }
            }
        }
    }

    private func remoteMedia(_ t: Track) async -> RemoteMedia? {
        guard t.local == nil, let url = try? await server.lanURL(for: t.server, t.location) else { return nil }
        var art: URL?
        if let cover = t.cover {
            art = try? await server.lanURL(for: t.server, t.location.with(path: cover.path))
        } else if current?.id == t.id, let data = artwork?.jpegData(compressionQuality: 0.85) {
            art = try? await server.lanURL(image: data)
        }
        var subs: [(url: URL, language: String, name: String)] = []
        if t.file.kind == .video {
            let base = (t.file.name as NSString).deletingPathExtension
            for sub in MediaNames.subtitles(for: t.file, in: siblings) {
                guard let u = try? await server.lanURL(for: t.server, t.location.with(path: sub.path), vtt: true) else { continue }
                let lang = (sub.name as NSString).deletingPathExtension.dropFirst(base.count).trimmingCharacters(in: CharacterSet(charactersIn: "._- "))
                subs.append((u, lang.isEmpty ? "und" : lang, lang.isEmpty ? "Subtitles" : lang.uppercased()))
            }
        }
        return RemoteMedia(url: url, mime: MediaServer.mime(t.file.name), title: title, artist: artist.isEmpty ? nil : artist, album: album.isEmpty ? nil : album, art: art, video: t.file.kind == .video, subtitles: subs)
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
        if let remote {
            elapsed = seconds
            Task { await remote.seek(seconds) }
            updateNowPlaying()
            return
        }
        player.seek(to: CMTime(seconds: seconds, preferredTimescale: 600))
        elapsed = seconds
        updateNowPlaying()
    }

    func pausePlayback() {
        guard playing, remote == nil else { return }
        player.pause()
        playing = false
    }

    func stop() {
        loadTask?.cancel()
        if let remote { Task { await remote.stop() } }
        player.pause()
        player.replaceCurrentItem(with: nil)
        queue = []
        order = []
        playing = false
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        onChange?()
    }

    private func finished() {
        if sleepAtEndOfSong {
            sleepAtEndOfSong = false
            if remote != nil, playing { toggle() }
            playing = false
            seek(0)
            updateNowPlaying()
            return
        }
        if repeatMode == .one {
            if remote != nil { load(autoplay: true) } else { seek(0); player.play() }
            return
        }
        if position + 1 < order.count || repeatMode == .all { next() } else { playing = false; updateNowPlaying() }
    }

    private func load(autoplay: Bool, start: TimeInterval = 0) {
        guard let track = current else { return }
        loadTask?.cancel()
        error = nil
        title = track.label
        artist = ""
        album = track.folderName
        chapters = []
        let commands = MPRemoteCommandCenter.shared()
        commands.skipBackwardCommand.isEnabled = track.isBook
        commands.skipForwardCommand.isEnabled = track.isBook
        commands.nextTrackCommand.isEnabled = !track.isBook
        commands.previousTrackCommand.isEnabled = !track.isBook
        if track.folderKey != loadedFolder {
            loadedFolder = track.folderKey
            artwork = nil
            loadArtwork()
        }
        lyrics = []
        elapsed = 0
        duration = 0
        loadTask = Task { [weak self] in
            guard let self else { return }
            do {
                try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
                try AVAudioSession.sharedInstance().setActive(true)
                if let remote = self.remote {
                    if track.local == nil, let url = try? await self.server.url(for: track.server, track.location) {
                        await self.loadMetadata(AVURLAsset(url: url), for: track)
                    }
                    guard let media = await self.remoteMedia(track), !Task.isCancelled else {
                        if !Task.isCancelled { self.error = track.local != nil ? "Files kept offline play on this iPhone only" : "Connect to Wi-Fi to play on speakers and TVs" }
                        return
                    }
                    try await remote.load(media, start: start, autoplay: autoplay)
                    self.elapsed = start
                    self.playing = autoplay
                    self.updateNowPlaying()
                    self.poll()
                    await self.loadLyrics(track)
                    return
                }
                let url = if let local = track.local { local } else { try await self.server.url(for: track.server, track.location) }
                guard !Task.isCancelled else { return }
                let item = AVPlayerItem(url: url)
                self.statusObserver = item.observe(\.status) { [weak self] item, _ in
                    if item.status == .failed { Task { @MainActor in self?.error = "Can't play this file" } }
                }
                self.player.replaceCurrentItem(with: item)
                if start > 0 { await self.player.seek(to: CMTime(seconds: start, preferredTimescale: 600)) }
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

    private func loadChapters(_ asset: AVAsset, for track: Track) async {
        guard track.isBook, let url = (asset as? AVURLAsset)?.url else { return }
        let found = await Self.chapters(url)
        if current?.id == track.id { chapters = found }
    }

    nonisolated static func chapters(_ url: URL) async -> [BookChapter] {
        let asset = AVURLAsset(url: url)
        var groups = (try? await asset.loadChapterMetadataGroups(bestMatchingPreferredLanguages: Locale.preferredLanguages)) ?? []
        if groups.isEmpty, let locales = try? await asset.load(.availableChapterLocales) {
            for locale in locales {
                groups = (try? await asset.loadChapterMetadataGroups(withTitleLocale: locale, containingItemsWithCommonKeys: [])) ?? []
                if !groups.isEmpty { break }
            }
        }
        var found: [BookChapter] = []
        for (i, g) in groups.enumerated() {
            var name = ""
            if let item = AVMetadataItem.metadataItems(from: g.items, filteredByIdentifier: .commonIdentifierTitle).first, let v = try? await item.load(.stringValue) { name = v }
            found.append(BookChapter(start: g.timeRange.start.seconds.isFinite ? g.timeRange.start.seconds : 0, title: name.isEmpty ? "Chapter \(i + 1)" : name))
        }
        return found
    }

    private func loadMetadata(_ asset: AVAsset, for track: Track) async {
        await loadChapters(asset, for: track)
        guard let items = try? await asset.load(.commonMetadata) else { return }
        for item in items {
            guard current?.id == track.id, let key = item.commonKey else { continue }
            switch key {
            case .commonKeyTitle: if let v = try? await item.load(.stringValue), !v.isEmpty { title = v }
            case .commonKeyArtist: if let v = try? await item.load(.stringValue) { artist = v }
            case .commonKeyAlbumName: if let v = try? await item.load(.stringValue), !v.isEmpty { album = v }
            case .commonKeyArtwork where track.cover == nil:
                if let data = try? await item.load(.dataValue), let img = UIImage(data: data) { artwork = img }
            default: break
            }
        }
        await loadTags(track)
        updateNowPlaying()
    }

    private func loadTags(_ track: Track) async {
        if (track.file.name as NSString).pathExtension.lowercased() == "flac",
           let head = try? await data(track.server, track.location, limit: FlacTags.headLimit, prefix: true),
           let tags = FlacTags.parse(head), current?.id == track.id {
            if let v = tags.title { title = v }
            if let v = tags.artist { artist = v }
            if let v = tags.album { album = v }
            if track.cover == nil, let picture = tags.picture, let img = Thumbnails.downsample(picture, pixels: 1200) { artwork = img }
        }
        updateNowPlaying()
    }

    private func loadLyrics(_ track: Track) async {
        let lrc = track.location.with(path: (track.location.parent?.path).map { $0.isEmpty ? Lyrics.sidecar(track.file.name) : $0 + "/" + Lyrics.sidecar(track.file.name) } ?? Lyrics.sidecar(track.file.name))
        if let data = try? await self.data(track.server, lrc, limit: 512 * 1024), let text = String(data: data, encoding: .utf8) ?? String(data: data, encoding: .isoLatin1) {
            if current?.id == track.id { lyrics = Lyrics.parse(text) }
            return
        }
        guard LrcLib.enabled, current?.id == track.id, !title.isEmpty, !artist.isEmpty else { return }
        let seconds = duration > 0 ? Int(duration.rounded()) : 0
        guard let text = await LrcLib.find(title: title, artist: artist, album: album.isEmpty ? nil : album, seconds: seconds), current?.id == track.id, lyrics.isEmpty else { return }
        lyrics = Lyrics.parse(text)
    }

    private func loadArtwork() {
        guard let track = current, let cover = track.cover else { return }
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
        onChange?()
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
        c.playCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { if self?.playing == false { self?.toggle() } }; return .success }
        c.pauseCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { if self?.playing == true { self?.toggle() } }; return .success }
        c.togglePlayPauseCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.toggle() }; return .success }
        c.nextTrackCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.next() }; return .success }
        c.previousTrackCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.previous() }; return .success }
        c.skipBackwardCommand.preferredIntervals = [NSNumber(value: BookSkip.back)]
        c.skipForwardCommand.preferredIntervals = [NSNumber(value: BookSkip.forward)]
        c.skipBackwardCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.skipBack() }; return .success }
        c.skipForwardCommand.addTarget { [weak self] _ in MainActor.assumeIsolated { self?.skipForward() }; return .success }
        c.skipBackwardCommand.isEnabled = false
        c.skipForwardCommand.isEnabled = false
        c.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let e = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            MainActor.assumeIsolated { self?.seek(e.positionTime) }
            return .success
        }
    }
}
