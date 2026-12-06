import ImageIO
import SwiftUI
import UIKit

enum Route: Hashable {
    case shares(String)
    case folder(Location)
    case playlist(Location)
}

enum Prefs {
    static let themeMode = "themeMode"
    static let accent = "accent"
    static let fileColors = "fileColors"
    static let showHidden = "showHidden"
    static let sort = "sort"
    static let descending = "descending"
    static let view = "view"
    static let matchIcon = "matchIcon"
}

struct KindTile: View {
    var kind: FileKind
    var size: CGFloat = 34
    var name: String? = nil
    @AppStorage(Prefs.accent, store: AppGroup.defaults) private var accent = Accent.default.rawValue
    @AppStorage(Prefs.fileColors, store: AppGroup.defaults) private var fileColors = true

    var body: some View {
        let type = kind == .folder ? FolderType.of(name) : nil
        let tint = (type?.kind ?? kind).tint(accent: Accent(stored: accent), colored: fileColors)
        Image(systemName: type?.symbol ?? kind.symbol)
            .font(.system(size: size * 0.48, weight: .medium))
            .foregroundStyle(tint)
            .frame(width: size, height: size)
            .background(tint.opacity(0.15), in: .rect(cornerRadius: size * 0.3))
    }
}

struct StatusDot: View {
    var online: Bool?
    var body: some View {
        Circle()
            .fill(online == true ? Color.green : online == false ? Color.secondary : Color.secondary.opacity(0.4))
            .frame(width: 7, height: 7)
    }
}

struct UsageBar: View {
    var fraction: Double
    var body: some View {
        GeometryReader { g in
            ZStack(alignment: .leading) {
                Capsule().fill(.quaternary)
                Capsule().fill(.tint).frame(width: g.size.width * min(max(fraction, 0), 1))
            }
        }
        .frame(height: 4)
    }
}

actor Thumbnails {
    static let maxBytes: Int64 = 60 * 1024 * 1024
    private let cache = NSCache<NSString, UIImage>()
    private var inflight: [String: Task<UIImage?, Never>] = [:]

    init() { cache.countLimit = 400 }

    func image(_ smb: SMBService, server: Server, location: Location, modified: Date, pixels: CGFloat) async -> UIImage? {
        let key = "\(server.id)/\(location.share)/\(location.path)@\(modified.timeIntervalSince1970)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        if let task = inflight[key as String] { return await task.value }
        let task = Task<UIImage?, Never> {
            guard let data = try? await smb.data(server, location, limit: Self.maxBytes) else { return nil }
            return Self.downsample(data, pixels: pixels)
        }
        inflight[key as String] = task
        let image = await task.value
        inflight[key as String] = nil
        if let image { cache.setObject(image, forKey: key) }
        return image
    }

    nonisolated static func downsample(_ data: Data, pixels: CGFloat) -> UIImage? {
        guard let src = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else { return nil }
        let opts: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: pixels,
        ]
        guard let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary) else { return nil }
        return UIImage(cgImage: cg)
    }
}

struct Thumbnail: View {
    @Environment(AppModel.self) private var model
    @Environment(\.displayScale) private var scale
    var server: Server
    var location: Location
    var file: RemoteFile
    @State private var image: UIImage?

    static let shared = Thumbnails()

    var body: some View {
        Rectangle()
            .fill(.quaternary)
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    KindTile(kind: file.kind, size: 34, name: file.name)
                }
            }
            .clipped()
            .task(id: file.path) {
                image = await Self.shared.image(model.smb, server: server, location: location, modified: file.modified, pixels: 240 * scale)
            }
    }
}

struct EmptyState: View {
    var symbol: String
    var title: String
    var message: String
    var body: some View {
        ContentUnavailableView(title, systemImage: symbol, description: Text(message))
    }
}

extension Date {
    var short: String { formatted(date: .abbreviated, time: .omitted) }
}

@MainActor
enum AppIconSwitcher {
    static func apply(accent: Accent, match: Bool) {
        let wanted = match ? accent.iconName : nil
        let app = UIApplication.shared
        guard app.supportsAlternateIcons, app.alternateIconName != wanted else { return }
        app.setAlternateIconName(wanted) { _ in }
    }
}
