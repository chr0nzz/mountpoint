import AVKit
import GRDB
import MobileVLCKit
import QuickLook
import SwiftUI
import UIKit

struct OpenRequest: Identifiable {
    var server: Server
    var location: Location
    var file: RemoteFile
    var siblings: [RemoteFile]
    var local: [String: URL] = [:]
    var id: String { location.serverId + location.share + location.path }
    var isLocal: Bool { !local.isEmpty }
}

struct AVVideoView: UIViewControllerRepresentable {
    var player: AVPlayer

    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let vc = AVPlayerViewController()
        vc.player = player
        vc.allowsPictureInPicturePlayback = true
        vc.canStartPictureInPictureAutomaticallyFromInline = true
        vc.entersFullScreenWhenPlaybackBegins = false
        return vc
    }

    func updateUIViewController(_ vc: AVPlayerViewController, context: Context) {}
}

final class VLCHost: UIView {}

struct VLCVideoView: UIViewRepresentable {
    var player: VLCMediaPlayer
    func makeUIView(context: Context) -> VLCHost {
        let v = VLCHost()
        v.backgroundColor = .black
        player.drawable = v
        return v
    }
    func updateUIView(_ uiView: VLCHost, context: Context) {}
}

@MainActor
@Observable
final class VideoSession {
    enum Engine { case av(AVPlayer), vlc(VLCMediaPlayer) }
    var engine: Engine?
    var error: String?
    var elapsed: TimeInterval = 0
    var duration: TimeInterval = 0
    var playing = false
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var external: NSKeyValueObservation?
    @ObservationIgnored private var onLAN = false
    @ObservationIgnored private let request: OpenRequest
    @ObservationIgnored private let model: AppModel

    init(_ request: OpenRequest, model: AppModel) {
        self.request = request
        self.model = model
    }

    func start() async {
        do {
            try AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
            try AVAudioSession.sharedInstance().setActive(true)
            model.music.pausePlayback()
            let url = if let local = request.local[request.file.path] { local } else { try await model.media.url(for: request.server, request.location) }
            let saved = (try? await model.db.read { try PlaybackPosition.fetchOne($0, key: Resume.key(request.location)) })
            let resume = Resume.start(saved: Double(saved?.positionMs ?? 0) / 1000, duration: Double(saved?.durationMs ?? 0) / 1000)
            if MediaNames.needsVLC(request.file, siblings: request.siblings) {
                let p = VLCMediaPlayer()
                p.media = VLCMedia(url: url)
                engine = .vlc(p)
                p.play()
                let subs = await subtitleFiles()
                for (i, file) in subs.enumerated() {
                    _ = p.addPlaybackSlave(file, type: .subtitle, enforce: i == 0)
                }
                if resume > 0 { p.time = VLCTime(int: Int32(resume * 1000)) }
            } else {
                let p = AVPlayer(url: url)
                p.allowsExternalPlayback = true
                engine = .av(p)
                if resume > 0 { await p.seek(to: CMTime(seconds: resume, preferredTimescale: 600)) }
                p.play()
                if request.local.isEmpty {
                    external = p.observe(\.isExternalPlaybackActive) { [weak self] player, _ in
                        guard player.isExternalPlaybackActive else { return }
                        Task { @MainActor in await self?.useLAN(player) }
                    }
                }
            }
            timer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: true) { [weak self] _ in MainActor.assumeIsolated { self?.tick() } }
        } catch {
            self.error = "Can't play this file"
        }
    }

    private func useLAN(_ p: AVPlayer) async {
        guard !onLAN, let url = try? await model.media.lanURL(for: request.server, request.location) else { return }
        onLAN = true
        let at = p.currentTime()
        let playing = p.timeControlStatus != .paused
        p.replaceCurrentItem(with: AVPlayerItem(url: url))
        await p.seek(to: at)
        if playing { p.play() }
    }

    private func subtitleFiles() async -> [URL] {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("subtitles", isDirectory: true)
        try? FileManager.default.removeItem(at: dir)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var out: [URL] = []
        for sub in MediaNames.subtitles(for: request.file, in: request.siblings) {
            if let local = request.local[sub.path] { out.append(local); continue }
            guard let data = try? await model.smb.data(request.server, request.location.with(path: sub.path), limit: 4 * 1024 * 1024) else { continue }
            let url = dir.appendingPathComponent(sub.name)
            if (try? data.write(to: url)) != nil { out.append(url) }
        }
        return out
    }

    private func tick() {
        switch engine {
        case let .av(p):
            elapsed = p.currentTime().seconds.isFinite ? p.currentTime().seconds : 0
            if let d = p.currentItem?.duration.seconds, d.isFinite { duration = d }
            playing = p.timeControlStatus != .paused
            if p.currentItem?.status == .failed { error = "Can't play this file" }
        case let .vlc(p):
            elapsed = Double(p.time.intValue) / 1000
            duration = Double(p.media?.length.intValue ?? 0) / 1000
            playing = p.isPlaying
            if p.state == .error { error = "Can't play this file" }
        case nil: break
        }
    }

    func toggle() {
        switch engine {
        case let .vlc(p): p.isPlaying ? p.pause() : p.play()
        case let .av(p): p.timeControlStatus == .paused ? p.play() : p.pause()
        case nil: break
        }
    }

    func seek(_ seconds: TimeInterval) {
        if case let .vlc(p) = engine { p.time = VLCTime(int: Int32(max(0, seconds) * 1000)) }
    }

    func tracks(_ subtitles: Bool) -> [(Int32, String)] {
        guard case let .vlc(p) = engine else { return [] }
        let names = (subtitles ? p.videoSubTitlesNames : p.audioTrackNames) as? [String] ?? []
        let ids = (subtitles ? p.videoSubTitlesIndexes : p.audioTrackIndexes) as? [NSNumber] ?? []
        return zip(ids, names).map { ($0.int32Value, $1) }
    }

    func select(_ id: Int32, subtitles: Bool) {
        guard case let .vlc(p) = engine else { return }
        if subtitles { p.currentVideoSubTitleIndex = id } else { p.currentAudioTrackIndex = id }
    }

    func stop() {
        timer?.invalidate()
        external = nil
        let key = Resume.key(request.location)
        let position = elapsed, length = duration
        Task { [model] in
            _ = try? await model.db.write { db in
                if Resume.start(saved: position, duration: length) == 0 {
                    try PlaybackPosition.deleteOne(db, key: key)
                } else {
                    try PlaybackPosition(key: key, positionMs: Int64(position * 1000), durationMs: Int64(length * 1000)).save(db)
                }
            }
        }
        switch engine {
        case let .vlc(p): p.stop()
        case let .av(p): p.pause()
        case nil: break
        }
        engine = nil
    }
}

struct VideoPlayerView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var request: OpenRequest
    @State private var session: VideoSession?
    @State private var chrome = true
    @State private var scrub: Double?
    @State private var playOnOpen = false

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if let session {
                switch session.engine {
                case let .av(p):
                    AVVideoView(player: p).ignoresSafeArea()
                case let .vlc(p):
                    VLCVideoView(player: p).ignoresSafeArea().onTapGesture { withAnimation { chrome.toggle() } }
                    if chrome { vlcControls(session) }
                case nil:
                    ProgressView().tint(.white)
                }
                if let error = session.error {
                    ContentUnavailableView(error, systemImage: "film", description: Text(request.file.name)).foregroundStyle(.white)
                }
            }
            VStack {
                HStack {
                    Button("Close", systemImage: "xmark") { close() }
                        .labelStyle(.iconOnly).font(.title3).padding(12)
                        .glassEffect(.regular.interactive(), in: .circle)
                    Spacer()
                    if !request.isLocal {
                        Button("Play On", systemImage: "airplay.video") { playOnOpen = true }
                            .labelStyle(.iconOnly).font(.title3).padding(12)
                            .glassEffect(.regular.interactive(), in: .circle)
                    }
                }
                .padding()
                Spacer()
            }
            .opacity(chrome || isAV ? 1 : 0)
        }
        .preferredColorScheme(.dark)
        .statusBarHidden(!chrome)
        .task {
            let s = VideoSession(request, model: model)
            session = s
            await s.start()
        }
        .onDisappear { session?.stop() }
        .sheet(isPresented: $playOnOpen) { PlayOnSheet(subtitle: request.file.name) { send(to: $0) } }
    }

    private var isAV: Bool { if case .av = session?.engine { true } else { false } }

    private func close() {
        dismiss()
    }

    private func send(to output: Output) {
        playOnOpen = false
        guard output.kind != .phone else { return }
        let start = session?.elapsed ?? 0
        session?.stop()
        let request = request
        let model = model
        dismiss()
        model.playOn.select(output.id) {
            model.music.playVideo(request, at: start)
            Task { @MainActor in
                try? await Task.sleep(for: .milliseconds(500))
                model.showMusic = true
            }
        }
    }

    @ViewBuilder
    private func vlcControls(_ s: VideoSession) -> some View {
        VStack(spacing: 12) {
            Spacer()
            HStack(spacing: 36) {
                Button("Back 10 Seconds", systemImage: "gobackward.10") { s.seek(s.elapsed - 10) }
                Button(s.playing ? "Pause" : "Play", systemImage: s.playing ? "pause.fill" : "play.fill") { s.toggle() }.font(.largeTitle)
                Button("Forward 10 Seconds", systemImage: "goforward.10") { s.seek(s.elapsed + 10) }
            }
            .labelStyle(.iconOnly).font(.title2).foregroundStyle(.white)
            Spacer()
            VStack(spacing: 6) {
                HStack {
                    Text(request.file.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                    Spacer()
                    Menu("Subtitles", systemImage: "captions.bubble") {
                        Button("Off") { s.select(-1, subtitles: true) }
                        ForEach(s.tracks(true).filter { $0.0 >= 0 }, id: \.0) { t in Button(t.1) { s.select(t.0, subtitles: true) } }
                    }
                    Menu("Audio", systemImage: "speaker.wave.2") {
                        ForEach(s.tracks(false).filter { $0.0 >= 0 }, id: \.0) { t in Button(t.1) { s.select(t.0, subtitles: false) } }
                    }
                }
                .labelStyle(.iconOnly)
                Slider(value: Binding(get: { scrub ?? s.elapsed }, set: { scrub = $0 }), in: 0...max(1, s.duration)) { editing in
                    if !editing, let v = scrub { s.seek(v); scrub = nil }
                }
                HStack {
                    Text(clock(scrub ?? s.elapsed))
                    Spacer()
                    Text("-" + clock(max(0, s.duration - (scrub ?? s.elapsed))))
                }
                .font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
            .foregroundStyle(.white)
            .padding(.horizontal, 20).padding(.vertical, 12)
            .glassEffect(.regular, in: .rect(cornerRadius: 26))
            .padding(.horizontal)
            .padding(.bottom, 8)
        }
    }
}

struct PhotoViewer: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.displayScale) private var scale
    var request: OpenRequest
    @State private var selection: String = ""
    @State private var chrome = true
    @State private var info = false
    @State private var sharing: URL?

    private var photos: [RemoteFile] {
        request.siblings.filter { !request.isLocal || request.local[$0.path] != nil }.filter { $0.kind == .image }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }

    private var folder: Location { request.location.parent ?? request.location.with(path: "") }

    var body: some View {
        let current = photos.first { $0.path == selection } ?? request.file
        NavigationStack {
            TabView(selection: $selection) {
                ForEach(photos) { f in
                    ZoomablePhoto(server: request.server, location: folder.with(path: f.path), file: f, local: request.local[f.path], pixels: 2400 * min(scale, 2)) { withAnimation { chrome.toggle() } }
                        .tag(f.path)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .background(Color.black)
            .ignoresSafeArea()
            .navigationTitle(current.name)
            .navigationSubtitle("\((photos.firstIndex(of: current) ?? 0) + 1) of \(photos.count)")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar(chrome ? .visible : .hidden, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } }
                ToolbarItem(placement: .topBarTrailing) { Button("Info", systemImage: "info.circle") { info.toggle() } }
            }
            .safeAreaInset(edge: .bottom) {
                if chrome {
                    VStack(spacing: 10) {
                        if info {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("\(Listing.size(current.size)) · \(current.modified.formatted(date: .abbreviated, time: .shortened))")
                                Text(([model.server(request.server.id)?.name ?? ""] + folder.crumbs).joined(separator: " › ")).foregroundStyle(.secondary)
                            }
                            .font(.footnote).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal)
                        }
                        ScrollViewReader { proxy in
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 3) {
                                    ForEach(photos) { f in
                                        Group {
                                            if let local = request.local[f.path] { LocalThumbnail(url: local) } else { Thumbnail(server: request.server, location: folder.with(path: f.path), file: f) }
                                        }
                                            .frame(width: f.path == selection ? 48 : 32, height: 48)
                                            .clipShape(.rect(cornerRadius: 5))
                                            .overlay { if f.path == selection { RoundedRectangle(cornerRadius: 5).stroke(.white, lineWidth: 2) } }
                                            .id(f.path)
                                            .onTapGesture { withAnimation { selection = f.path } }
                                    }
                                }
                                .padding(.horizontal)
                            }
                            .onChange(of: selection) { withAnimation { proxy.scrollTo(selection, anchor: .center) } }
                        }
                        let pick = [Pick(server: request.server, location: folder.with(path: current.path), file: current)]
                        GlassEffectContainer {
                            HStack(spacing: 4) {
                                if let local = request.local[current.path] {
                                    Button("Share", systemImage: "square.and.arrow.up") { sharing = local }
                                    Button("Remove from iPhone", systemImage: "trash") { model.transfers.removeOffline(path: current.path, in: request.location); dismiss() }
                                } else {
                                    Button("Share", systemImage: "square.and.arrow.up") { _ = model.transfers.enqueue(.share, pick) }
                                    Button("Save to Photos", systemImage: "square.and.arrow.down") { _ = model.transfers.enqueue(.photos, pick) }
                                    Button("Keep Offline", systemImage: "checkmark.circle") { _ = model.transfers.enqueue(.offline, pick) }
                                }
                            }
                            .labelStyle(.iconOnly).font(.title3).frame(height: 48).padding(.horizontal, 16)
                            .glassEffect(.regular.interactive(), in: .capsule)
                        }
                    }
                    .padding(.bottom, 8)
                }
            }
        }
        .preferredColorScheme(.dark)
        .sheet(item: $sharing) { url in ActivitySheet(items: [url]) { sharing = nil }.presentationDetents([.medium]) }
        .onAppear { if selection.isEmpty { selection = request.file.path } }
        .onChange(of: selection) { if !request.isLocal { model.touch(folder.with(path: selection), isDirectory: false) } }
    }
}

struct ZoomablePhoto: View {
    @Environment(AppModel.self) private var model
    var server: Server
    var location: Location
    var file: RemoteFile
    var local: URL? = nil
    var pixels: CGFloat
    var tap: () -> Void
    @State private var image: UIImage?
    @State private var zoom: CGFloat = 1
    @State private var base: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var baseOffset: CGSize = .zero

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.black
                if let image {
                    Image(uiImage: image).resizable().scaledToFit()
                        .scaleEffect(zoom).offset(offset)
                        .gesture(MagnifyGesture().onChanged { zoom = max(1, min(6, base * $0.magnification)) }.onEnded { _ in base = zoom; if zoom == 1 { offset = .zero; baseOffset = .zero } })
                        .simultaneousGesture(zoom > 1 ? DragGesture().onChanged { offset = CGSize(width: baseOffset.width + $0.translation.width, height: baseOffset.height + $0.translation.height) }.onEnded { _ in baseOffset = offset } : nil)
                        .onTapGesture(count: 2) { withAnimation { if zoom > 1 { zoom = 1; base = 1; offset = .zero; baseOffset = .zero } else { zoom = 2.5; base = 2.5 } } }
                        .onTapGesture { tap() }
                } else {
                    ProgressView().tint(.white)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .task(id: file.path) {
            if let local {
                image = await Self.decode(local, pixels: pixels)
                return
            }
            guard let data = try? await model.smb.data(server, location, limit: 80 * 1024 * 1024) else { return }
            image = Thumbnails.downsample(data, pixels: pixels)
        }
    }

    @concurrent nonisolated static func decode(_ url: URL, pixels: CGFloat) async -> UIImage? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return Thumbnails.downsample(data, pixels: pixels)
    }
}

struct LocalThumbnail: View {
    var url: URL
    @Environment(\.displayScale) private var scale
    @State private var image: UIImage?

    var body: some View {
        Rectangle().fill(.quaternary)
            .overlay { if let image { Image(uiImage: image).resizable().scaledToFill() } }
            .clipped()
            .task(id: url) { image = await ZoomablePhoto.decode(url, pixels: 160 * scale) }
    }
}

struct MiniPlayer: View {
    @Environment(AppModel.self) private var model
    var open: () -> Void

    var body: some View {
        let m = model.music
        HStack(spacing: 10) {
            Artwork(image: m.artwork).frame(width: 34, height: 34).clipShape(.circle)
            VStack(alignment: .leading, spacing: 0) {
                Text(m.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                Text(m.artist.isEmpty ? m.album : m.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }
            Spacer(minLength: 4)
            Button(m.playing ? "Pause" : "Play", systemImage: m.playing ? "pause.fill" : "play.fill") { m.toggle() }
            Button("Next", systemImage: "forward.fill") { m.next() }
        }
        .labelStyle(.iconOnly)
        .padding(.horizontal, 14)
        .contentShape(.rect)
        .onTapGesture(perform: open)
    }
}

struct Artwork: View {
    var image: UIImage?
    var body: some View {
        Color.clear
            .overlay {
                ZStack {
                    LinearGradient(colors: [.indigo, .purple.opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing)
                    if let image { Image(uiImage: image).resizable().scaledToFill() } else { Image(systemName: "music.note").font(.title).foregroundStyle(.white.opacity(0.8)) }
                }
            }
            .clipped()
    }
}

struct MusicView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var panel = 0
    @State private var playOnOpen = false
    @State private var scrub: Double?
    @State private var savingQueue: [Track]?
    @State private var swipe: CGFloat = 0

    var body: some View {
        let m = model.music
        VStack(spacing: 0) {
            Capsule().fill(.white.opacity(0.4)).frame(width: 40, height: 5).padding(.top, 10)
            Group {
                switch panel {
                case 1:
                    if m.isBook {
                        ChapterPanel(chapters: m.chapters, current: m.chapterIndex) { m.seek($0) }
                    } else {
                        LyricsPanel(lines: m.lyrics, time: m.elapsed) { m.seek($0) }
                    }
                case 2:
                    QueueList { savingQueue = m.playOrder }
                default:
                    Artwork(image: m.artwork).aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 14)).shadow(radius: 30, y: 20).padding(.horizontal, 28).padding(.top, 24)
                        .offset(x: swipe)
                        .gesture(
                            DragGesture(minimumDistance: 20)
                                .onChanged { swipe = $0.translation.width }
                                .onEnded { v in
                                    if v.translation.width < -90 { m.next() } else if v.translation.width > 90 { m.previous() }
                                    withAnimation(.spring) { swipe = 0 }
                                }
                        )
                        .accessibilityAction(named: "Next Song") { m.next() }
                        .accessibilityAction(named: "Previous Song") { m.previous() }
                }
            }
            .frame(maxHeight: .infinity)
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    VStack(alignment: .leading) {
                        Text(m.title).font(.title2.bold()).lineLimit(1)
                        Button { model.openFolder(of: m.current) } label: {
                            Text([m.artist, m.album].filter { !$0.isEmpty }.joined(separator: " · ")).font(.title3).foregroundStyle(.white.opacity(0.65)).lineLimit(1)
                        }
                        .buttonStyle(.plain)
                        .accessibilityHint("Opens the folder")
                    }
                    Spacer()
                    FavoriteButton().font(.title2).padding(.trailing, 6)
                    Menu {
                        Section("Sleep Timer") {
                            ForEach(MusicPlayer.sleepChoices, id: \.self) { mins in
                                Button("\(mins) Minutes") { m.sleep(minutes: mins) }
                            }
                            if m.sleepAtEndOfSong {
                                Button("End of Song", systemImage: "checkmark") { m.sleepAtEnd() }
                            } else {
                                Button("End of Song") { m.sleepAtEnd() }
                            }
                            if m.sleepUntil != nil || m.sleepAtEndOfSong { Button("Turn Off Timer") { m.cancelSleep() } }
                        }
                        Section("Speed") {
                            Picker("Speed", selection: Binding(get: { m.speed }, set: { m.setSpeed($0) })) {
                                ForEach(MusicPlayer.speeds, id: \.self) { Text(speedLabel($0)).tag($0) }
                            }
                        }
                    } label: {
                        Image(systemName: m.sleepUntil != nil || m.sleepAtEndOfSong ? "moon.zzz.fill" : "ellipsis")
                            .padding(10)
                            .glassEffect(.regular.interactive(), in: .circle)
                    }
                    .accessibilityLabel("More")
                    Button("Stop", systemImage: "xmark") { m.stop(); dismiss() }.labelStyle(.iconOnly).padding(10).glassEffect(.regular.interactive(), in: .circle)
                }
                if m.isBook, let i = m.chapterIndex, m.chapters.indices.contains(i) {
                    Text("Chapter \(i + 1) of \(m.chapters.count) · \(m.chapters[i].title)").font(.subheadline.weight(.semibold)).foregroundStyle(.tint).lineLimit(1)
                }
                if let e = m.error { Text(e).font(.footnote).foregroundStyle(.red) }
                VStack(spacing: 4) {
                    Slider(value: Binding(get: { scrub ?? m.elapsed }, set: { scrub = $0 }), in: 0...max(1, m.duration)) { editing in
                        if !editing, let v = scrub { m.seek(v); scrub = nil }
                    }
                    HStack {
                        Text(clock(scrub ?? m.elapsed))
                        Spacer()
                        Text("-" + clock(max(0, m.duration - (scrub ?? m.elapsed))))
                    }
                    .font(.caption.monospacedDigit()).foregroundStyle(.white.opacity(0.6))
                }
                HStack {
                    Spacer()
                    if m.isBook {
                        Button("Back 15 Seconds", systemImage: "gobackward.15") { m.skipBack() }.font(.largeTitle)
                    } else {
                        Button("Previous", systemImage: "backward.fill") { m.previous() }.font(.largeTitle)
                    }
                    Spacer()
                    Button(m.playing ? "Pause" : "Play", systemImage: m.playing ? "pause.fill" : "play.fill") { m.toggle() }.font(.system(size: 46))
                    Spacer()
                    if m.isBook {
                        Button("Forward 30 Seconds", systemImage: "goforward.30") { m.skipForward() }.font(.largeTitle)
                    } else {
                        Button("Next", systemImage: "forward.fill") { m.next() }.font(.largeTitle)
                    }
                    Spacer()
                }
                .labelStyle(.iconOnly)
                GlassEffectContainer {
                    if m.isBook {
                        HStack {
                            Button("Chapters", systemImage: "list.bullet") { panel = panel == 1 ? 0 : 1 }.foregroundStyle(panel == 1 ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                            Spacer()
                            Button("Play On", systemImage: model.playOn.isRemote ? "airplay.audio.circle.fill" : "airplay.audio") { playOnOpen = true }
                                .foregroundStyle(model.playOn.isRemote ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                            Spacer()
                            Button {
                                let all = MusicPlayer.speeds
                                let i = all.firstIndex { abs($0 - m.speed) < 0.01 } ?? 1
                                m.setSpeed(all[(i + 1) % all.count])
                            } label: {
                                Text(speedLabel(m.speed)).font(.headline).monospacedDigit()
                            }
                            .accessibilityLabel("Speed \(speedLabel(m.speed))")
                        }
                        .labelStyle(.iconOnly).font(.title3)
                        .padding(.horizontal, 22).frame(height: 50)
                        .glassEffect(.regular.interactive(), in: .capsule)
                    } else {
                    HStack {
                        Button("Shuffle", systemImage: "shuffle") { m.toggleShuffle() }.foregroundStyle(m.shuffle ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                        Spacer()
                        Button("Lyrics", systemImage: "quote.bubble") { panel = panel == 1 ? 0 : 1 }.foregroundStyle(panel == 1 ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                        Spacer()
                        Button("Play On", systemImage: model.playOn.isRemote ? "airplay.audio.circle.fill" : "airplay.audio") { playOnOpen = true }
                            .foregroundStyle(model.playOn.isRemote ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                        Spacer()
                        Button("Queue", systemImage: "list.bullet") { panel = panel == 2 ? 0 : 2 }.foregroundStyle(panel == 2 ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                        Spacer()
                        Button("Repeat", systemImage: m.repeatMode == .one ? "repeat.1" : "repeat") { m.cycleRepeat() }.foregroundStyle(m.repeatMode != .off ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                    }
                    .labelStyle(.iconOnly).font(.title3)
                    .padding(.horizontal, 22).frame(height: 50)
                    .glassEffect(.regular.interactive(), in: .capsule)
                    }
                }
                if panel != 2 && !m.isBook {
                    let next = m.upNext.prefix(2)
                    if !next.isEmpty {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Up Next").font(.caption.weight(.semibold)).foregroundStyle(.tint)
                            ForEach(Array(next.enumerated()), id: \.offset) { _, item in
                                Button { m.jump(id: item.id) } label: {
                                    Text(item.title).font(.subheadline).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 3).contentShape(.rect)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                if let until = m.sleepUntil {
                    Text("Stops at \(until.formatted(date: .omitted, time: .shortened))").font(.caption).foregroundStyle(.tint).frame(maxWidth: .infinity)
                } else if m.sleepAtEndOfSong {
                    Text("Stops at the end of this song").font(.caption).foregroundStyle(.tint).frame(maxWidth: .infinity)
                }
                Text(model.playOn.activeName.map { "Playing on \($0)" } ?? "Playing from \(m.album)").font(.caption).foregroundStyle(.white.opacity(0.5)).frame(maxWidth: .infinity)
            }
            .padding(.horizontal, 24).padding(.bottom, 12)
        }
        .foregroundStyle(.white)
        .background {
            ZStack {
                Color.black
                if let art = m.artwork { Image(uiImage: art).resizable().scaledToFill().blur(radius: 60).opacity(0.7) }
                LinearGradient(colors: [.clear, .black.opacity(0.6)], startPoint: .top, endPoint: .bottom)
            }
            .ignoresSafeArea()
        }
        .preferredColorScheme(.dark)
        .sheet(isPresented: $playOnOpen) { PlayOnSheet(subtitle: [m.title, m.artist].filter { !$0.isEmpty }.joined(separator: " · ")) }
        .newPlaylistPrompt($savingQueue)
        .onAppear {
            if model.showPlayOn { model.showPlayOn = false; playOnOpen = true }
            if model.showQueue { model.showQueue = false; panel = 2 }
        }
        .onChange(of: model.showQueue) { if model.showQueue { model.showQueue = false; panel = 2 } }
        .onChange(of: model.showPlayOn) { if model.showPlayOn { model.showPlayOn = false; playOnOpen = true } }
    }
}

struct LyricsPanel: View {
    var lines: [LyricLine]
    var time: TimeInterval
    var seek: (TimeInterval) -> Void

    var body: some View {
        if lines.isEmpty {
            ContentUnavailableView("No Lyrics", systemImage: "quote.bubble", description: Text("None found online, and there's no .lrc file next to the song."))
        } else {
            let synced = Lyrics.synced(lines)
            let current = synced ? Lyrics.current(lines, at: time) : nil
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        ForEach(Array(lines.enumerated()), id: \.offset) { i, line in
                            Text(line.text.isEmpty ? "♪" : line.text)
                                .font(i == current ? .title2.bold() : .title3.weight(.semibold))
                                .opacity(i == current || !synced ? 1 : 0.4)
                                .id(i)
                                .onTapGesture { if line.time >= 0 { seek(line.time) } }
                        }
                    }
                    .padding(28)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .onChange(of: current) { if let current { withAnimation { proxy.scrollTo(current, anchor: .center) } } }
            }
        }
    }
}

struct AirPlayButton: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let v = AVRoutePickerView()
        v.tintColor = .white
        v.prioritizesVideoDevices = false
        return v
    }
    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}

struct QuickLookItem: Identifiable {
    var url: URL
    var id: String { url.path }
}

func speedLabel(_ s: Float) -> String {
    (s == s.rounded() ? String(Int(s)) : String(format: "%g", s)) + "×"
}

struct ChapterPanel: View {
    var chapters: [BookChapter]
    var current: Int?
    var seek: (TimeInterval) -> Void

    var body: some View {
        if chapters.isEmpty {
            ContentUnavailableView("No Chapters", systemImage: "list.bullet", description: Text("This book has no chapter list."))
        } else {
            ScrollViewReader { proxy in
                List {
                    ForEach(Array(chapters.enumerated()), id: \.offset) { i, c in
                        Button { seek(c.start) } label: {
                            HStack {
                                Text("\(i + 1)").foregroundStyle(.secondary).frame(width: 28, alignment: .leading)
                                Text(c.title).fontWeight(i == current ? .semibold : .regular).lineLimit(1)
                                Spacer()
                                Text(clock(c.start)).font(.caption.monospacedDigit()).foregroundStyle(.secondary)
                            }
                            .foregroundStyle(.white)
                        }
                        .listRowBackground(i == current ? Color.white.opacity(0.12) : Color.clear)
                        .id(i)
                    }
                }
                .scrollContentBackground(.hidden)
                .onAppear { if let current { proxy.scrollTo(current, anchor: .center) } }
            }
        }
    }
}
