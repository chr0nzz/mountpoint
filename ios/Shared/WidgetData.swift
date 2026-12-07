import Foundation
import UIKit

struct WidgetOutputInfo: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var detail: String
    var kind: String
    var active: Bool

    var symbol: String {
        switch kind {
        case "tv": "tv"
        case "speaker": "hifispeaker"
        case "airplay": "airplay.audio"
        default: "iphone"
        }
    }
}

@MainActor
enum Device {
    static var thisOne: String { UIDevice.current.userInterfaceIdiom == .pad ? "This iPad" : "This iPhone" }
    static var here: String { UIDevice.current.userInterfaceIdiom == .pad ? "On This iPad" : "On This iPhone" }
}

struct WidgetQueueItem: Codable, Hashable, Sendable, Identifiable {
    var id: String
    var title: String
}

struct NowPlayingSnapshot: Codable, Hashable, Sendable {
    var hasMedia = false
    var title = ""
    var artist = ""
    var album = ""
    var format = ""
    var playing = false
    var position: TimeInterval = 0
    var duration: TimeInterval = 0
    var updatedAt = Date.distantPast
    var output = "iPhone"
    var outputKind = "phone"
    var outputs: [WidgetOutputInfo] = []
    var upNext: [WidgetQueueItem] = []
    var favorite = false
    var canFavorite = false
    var book = false
    var accent = Accent.default.rawValue
    var artVersion = 0

    var startedAt: Date { updatedAt.addingTimeInterval(-position) }
    var endsAt: Date { startedAt.addingTimeInterval(max(duration, 1)) }

    func position(at date: Date) -> TimeInterval {
        guard playing else { return position }
        return min(max(0, date.timeIntervalSince(updatedAt) + position), max(duration, 0))
    }

    static let sample = NowPlayingSnapshot(
        hasMedia: true, title: "Paper Moons", artist: "The Night Office", album: "Small Hours", format: "FLAC",
        playing: true, position: 114, duration: 237, updatedAt: .now, output: "Kitchen", outputKind: "speaker",
        outputs: [
            WidgetOutputInfo(id: "phone", name: "This iPhone", detail: "", kind: "phone", active: false),
            WidgetOutputInfo(id: "upnp:k", name: "Kitchen", detail: "Sonos", kind: "speaker", active: true),
        ],
        upNext: ["Porch Light", "Slow Signal", "Last Train", "Northern Line", "Quiet Rooms", "Harbour Lights", "Late Bloom"].enumerated().map { WidgetQueueItem(id: "sample\($0.offset)", title: $0.element) },
        favorite: true, canFavorite: true
    )
}

enum WidgetStore {
    static var directory: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: AppGroup.id)?.appendingPathComponent("Widget", isDirectory: true)
    }

    static func read() -> NowPlayingSnapshot {
        guard let url = directory?.appendingPathComponent("state.json"), let data = try? Data(contentsOf: url),
              let s = try? JSONDecoder().decode(NowPlayingSnapshot.self, from: data) else { return NowPlayingSnapshot() }
        return s
    }

    static func write(_ snapshot: NowPlayingSnapshot) {
        guard let dir = directory else { return }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        try? data.write(to: dir.appendingPathComponent("state.json"), options: .atomic)
    }

    static func art() -> UIImage? {
        guard let url = directory?.appendingPathComponent("art.jpg") else { return nil }
        return UIImage(contentsOfFile: url.path)
    }

    static func saveArt(_ image: UIImage?) {
        guard let dir = directory else { return }
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let url = dir.appendingPathComponent("art.jpg")
        guard let image else { try? FileManager.default.removeItem(at: url); return }
        let side: CGFloat = 600
        let scale = side / max(image.size.width, image.size.height, 1)
        let size = CGSize(width: image.size.width * min(scale, 1), height: image.size.height * min(scale, 1))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let resized = UIGraphicsImageRenderer(size: size, format: format).image { _ in image.draw(in: CGRect(origin: .zero, size: size)) }
        try? resized.jpegData(compressionQuality: 0.85)?.write(to: url, options: .atomic)
    }
}
