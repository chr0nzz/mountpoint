import Foundation
import GoogleCast
import Observation

struct RemoteMedia: Sendable {
    var url: URL
    var mime: String
    var title: String
    var artist: String?
    var album: String?
    var art: URL?
    var video: Bool
    var subtitles: [(url: URL, language: String, name: String)] = []
}

struct RemoteStatus: Sendable {
    var position: TimeInterval
    var duration: TimeInterval
    var playing: Bool
    var ended: Bool
}

@MainActor
protocol RemoteTarget: AnyObject {
    var id: String { get }
    func load(_ media: RemoteMedia, start: TimeInterval, autoplay: Bool) async throws
    func play() async
    func pause() async
    func seek(_ seconds: TimeInterval) async
    func stop() async
    func status() async -> RemoteStatus?
    func volume() async -> Int?
    func setVolume(_ level: Int) async
}

@MainActor
final class UpnpTarget: RemoteTarget {
    let renderer: Renderer
    private let control: UpnpControl
    private var sawPlaying = false
    var id: String { "upnp:" + renderer.id }

    init(_ renderer: Renderer) {
        self.renderer = renderer
        control = UpnpControl(renderer: renderer)
    }

    func load(_ media: RemoteMedia, start: TimeInterval, autoplay: Bool) async throws {
        sawPlaying = false
        try? await control.stop()
        try await control.load(media.url, metadata: DIDL.item(url: media.url, mime: media.mime, title: media.title, artist: media.artist, album: media.album, art: media.art, video: media.video))
        if autoplay { try await control.play() }
        if start > 1 {
            for _ in 0..<20 {
                let s = (try? await control.state()) ?? ""
                if s == "PLAYING" || s == "PAUSED_PLAYBACK" { break }
                try? await Task.sleep(for: .milliseconds(250))
            }
            try? await control.seek(start)
        }
    }

    func play() async { try? await control.play() }
    func pause() async { try? await control.pause() }
    func seek(_ seconds: TimeInterval) async { try? await control.seek(seconds) }
    func stop() async { try? await control.stop() }

    func status() async -> RemoteStatus? {
        guard let state = try? await control.state(), let pos = try? await control.position() else { return nil }
        let playing = state == "PLAYING"
        if playing { sawPlaying = true }
        let ended = sawPlaying && (state == "STOPPED" || state == "NO_MEDIA_PRESENT")
        if ended { sawPlaying = false }
        return RemoteStatus(position: pos.position, duration: pos.duration, playing: playing, ended: ended)
    }

    func volume() async -> Int? { try? await control.volume() }
    func setVolume(_ level: Int) async { try? await control.setVolume(level) }
}

@MainActor
final class CastTarget: RemoteTarget {
    private let session: GCKCastSession
    private var loaded = false
    var id: String { "cast:" + (session.device.deviceID) }

    init(_ session: GCKCastSession) { self.session = session }

    func load(_ media: RemoteMedia, start: TimeInterval, autoplay: Bool) async throws {
        guard let client = session.remoteMediaClient else { throw UpnpError(message: "Not connected") }
        let meta = GCKMediaMetadata(metadataType: media.video ? .movie : .musicTrack)
        meta.setString(media.title, forKey: kGCKMetadataKeyTitle)
        if let a = media.artist { meta.setString(a, forKey: kGCKMetadataKeyArtist) }
        if let a = media.album { meta.setString(a, forKey: kGCKMetadataKeyAlbumTitle) }
        if let art = media.art { meta.addImage(GCKImage(url: art, width: 600, height: 600)) }
        let tracks = media.subtitles.enumerated().compactMap { i, s in
            GCKMediaTrack(identifier: i + 1, contentIdentifier: s.url.absoluteString, contentType: "text/vtt", type: .text, textSubtype: .subtitles, name: s.name, languageCode: s.language, customData: nil)
        }
        let builder = GCKMediaInformationBuilder(contentURL: media.url)
        builder.streamType = .buffered
        builder.contentType = media.mime
        builder.metadata = meta
        builder.mediaTracks = tracks
        let request = GCKMediaLoadRequestDataBuilder()
        request.mediaInformation = builder.build()
        request.autoplay = NSNumber(value: autoplay)
        request.startTime = start
        if !tracks.isEmpty { request.activeTrackIDs = [1] }
        client.loadMedia(with: request.build())
        loaded = true
    }

    func play() async { session.remoteMediaClient?.play() }
    func pause() async { session.remoteMediaClient?.pause() }
    func stop() async { session.remoteMediaClient?.stop() }

    func seek(_ seconds: TimeInterval) async {
        let options = GCKMediaSeekOptions()
        options.interval = seconds
        session.remoteMediaClient?.seek(with: options)
    }

    func status() async -> RemoteStatus? {
        guard let client = session.remoteMediaClient, let st = client.mediaStatus else { return nil }
        let ended = loaded && st.playerState == .idle && st.idleReason == .finished
        if ended { loaded = false }
        return RemoteStatus(
            position: client.approximateStreamPosition(),
            duration: st.mediaInformation?.streamDuration.isFinite == true ? st.mediaInformation!.streamDuration : 0,
            playing: st.playerState == .playing || st.playerState == .buffering || st.playerState == .loading,
            ended: ended
        )
    }

    func volume() async -> Int? { Int((session.currentDeviceVolume * 100).rounded()) }
    func setVolume(_ level: Int) async { session.setDeviceVolume(Float(min(100, max(0, level))) / 100) }
}

struct Output: Identifiable, Hashable {
    enum Kind { case phone, cast, upnp }
    var id: String
    var name: String
    var detail: String
    var kind: Kind
    var tv: Bool = false

    var symbol: String {
        switch kind {
        case .phone: "iphone"
        case .cast: tv ? "tv" : "hifispeaker"
        case .upnp: tv ? "tv" : "hifispeaker"
        }
    }
}

@MainActor
@Observable
final class PlayOn: NSObject {
    static let phone = "phone"

    private(set) var outputs: [Output] = [Output(id: PlayOn.phone, name: Device.thisOne, detail: "AirPlay and Bluetooth through Control Center", kind: .phone)]
    private(set) var active = PlayOn.phone
    private(set) var searching = false
    private(set) var connecting: String?
    private(set) var volume: Int?

    @ObservationIgnored private var renderers: [String: Renderer] = [:]
    @ObservationIgnored private var described: [String: Renderer] = [:]
    @ObservationIgnored private var castDevices: [GCKDevice] = []
    @ObservationIgnored private var watchers = 0
    @ObservationIgnored private var loop: Task<Void, Never>?
    @ObservationIgnored private let sonos = SonosBrowser()
    @ObservationIgnored private var pendingCast: (() -> Void)?
    @ObservationIgnored var attach: (RemoteTarget?) -> Void = { _ in }
    @ObservationIgnored var onChange: (() -> Void)?
    @ObservationIgnored private var debugRenderers: [String] = []

    var isRemote: Bool { active != PlayOn.phone }
    var activeName: String? { active == PlayOn.phone ? nil : outputs.first { $0.id == active }?.name }

    override init() {
        super.init()
        let criteria = GCKDiscoveryCriteria(applicationID: kGCKDefaultMediaReceiverApplicationID)
        let options = GCKCastOptions(discoveryCriteria: criteria)
        options.physicalVolumeButtonsWillControlDeviceVolume = true
        options.suspendSessionsWhenBackgrounded = false
        if !GCKCastContext.isSharedInstanceInitialized() { GCKCastContext.setSharedInstanceWith(options) }
        GCKCastContext.sharedInstance().discoveryManager.add(self)
        GCKCastContext.sharedInstance().sessionManager.add(self)
        #if DEBUG
        if let r = ProcessInfo.processInfo.environment["MOUNTPOINT_UITEST_RENDERER"] { debugRenderers = [r] }
        #endif
    }

    func watch() {
        watchers += 1
        guard watchers == 1 else { return }
        GCKCastContext.sharedInstance().discoveryManager.startDiscovery()
        sonos.start { [weak self] loc in Task { @MainActor in await self?.describe([loc]) } }
        loop = Task { [weak self] in
            while !Task.isCancelled {
                await self?.search()
                try? await Task.sleep(for: .seconds(12))
            }
        }
        publish()
    }

    func unwatch() {
        watchers = max(0, watchers - 1)
        guard watchers == 0 else { return }
        loop?.cancel()
        loop = nil
        sonos.stop()
        GCKCastContext.sharedInstance().discoveryManager.stopDiscovery()
    }

    private func search() async {
        searching = true
        let found = await SSDP.search()
        await describe(Array(found) + debugRenderers)
        searching = false
        publish()
    }

    private func describe(_ locations: [String]) async {
        for loc in locations where described[loc] == nil {
            guard let url = URL(string: loc) else { continue }
            var req = URLRequest(url: url, timeoutInterval: 3)
            req.httpMethod = "GET"
            guard let (data, response) = try? await URLSession.shared.data(for: req), (response as? HTTPURLResponse)?.statusCode == 200,
                  let r = Renderer.parse(String(decoding: data, as: UTF8.self), location: loc) else { continue }
            described[loc] = r
            renderers[r.id] = r
        }
        publish()
    }

    private func publish() {
        var list = [Output(id: PlayOn.phone, name: Device.thisOne, detail: "AirPlay and Bluetooth through Control Center", kind: .phone)]
        let dm = GCKCastContext.sharedInstance().discoveryManager
        castDevices = (0..<dm.deviceCount).map { dm.device(at: $0) }
        for d in castDevices {
            list.append(Output(id: "cast:" + d.deviceID, name: d.friendlyName ?? "Chromecast", detail: d.modelName ?? "Chromecast", kind: .cast, tv: d.hasCapabilities(.videoOut)))
        }
        for r in renderers.values.sorted(by: { $0.name.localizedStandardCompare($1.name) == .orderedAscending }) {
            list.append(Output(id: "upnp:" + r.id, name: r.name, detail: r.kind, kind: .upnp, tv: r.tv))
        }
        outputs = list
        onChange?()
    }

    func select(_ id: String, then handoff: (() -> Void)? = nil) {
        guard id != active else { handoff?(); return }
        if active.hasPrefix("cast:") {
            GCKCastContext.sharedInstance().sessionManager.endSessionAndStopCasting(true)
        }
        if id == PlayOn.phone {
            active = PlayOn.phone
            attach(nil)
            volume = nil
        } else if id.hasPrefix("upnp:"), let r = renderers[String(id.dropFirst(5))] {
            active = id
            let target = UpnpTarget(r)
            attach(target)
            handoff?()
            Task { volume = await target.volume() }
        } else if id.hasPrefix("cast:"), let device = castDevices.first(where: { "cast:" + $0.deviceID == id }) {
            connecting = id
            pendingCast = handoff
            GCKCastContext.sharedInstance().sessionManager.startSession(with: device)
        }
        publish()
    }

    func setLevel(_ level: Int) {
        volume = level
    }
}

extension PlayOn: GCKDiscoveryManagerListener {
    nonisolated func didUpdateDeviceList() {
        MainActor.assumeIsolated { publish() }
    }
}

extension PlayOn: GCKSessionManagerListener {
    nonisolated func sessionManager(_ sessionManager: GCKSessionManager, didStart session: GCKCastSession) {
        nonisolated(unsafe) let started = session
        MainActor.assumeIsolated {
            connecting = nil
            active = "cast:" + started.device.deviceID
            let target = CastTarget(started)
            attach(target)
            pendingCast?()
            pendingCast = nil
            Task { volume = await target.volume() }
            publish()
        }
    }

    nonisolated func sessionManager(_ sessionManager: GCKSessionManager, didEnd session: GCKCastSession, withError error: (any Error)?) {
        MainActor.assumeIsolated {
            guard active.hasPrefix("cast:") else { return }
            active = PlayOn.phone
            attach(nil)
            publish()
        }
    }

    nonisolated func sessionManager(_ sessionManager: GCKSessionManager, didFailToStart session: GCKCastSession, withError error: any Error) {
        MainActor.assumeIsolated {
            connecting = nil
            pendingCast = nil
            publish()
        }
    }
}
