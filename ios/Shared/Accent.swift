import SwiftUI

enum Accent: String, CaseIterable, Identifiable, Sendable {
    case mint, blue, indigo, violet, coral, amber, lime, graphite

    static let `default` = Accent.mint

    var id: String { rawValue }

    var label: String { rawValue.capitalized }

    var darkHex: UInt32 {
        switch self {
        case .mint: 0x5EEAD4
        case .blue: 0x4DA3FF
        case .indigo: 0x8B9BFF
        case .violet: 0xC3A3FF
        case .coral: 0xFF8F80
        case .amber: 0xFFC53D
        case .lime: 0xB8E65A
        case .graphite: 0xE4E6EA
        }
    }

    var lightHex: UInt32 {
        switch self {
        case .mint: 0x0D9488
        case .blue: 0x0A6CFF
        case .indigo: 0x4F46E5
        case .violet: 0x7C3AED
        case .coral: 0xE5484D
        case .amber: 0xB45309
        case .lime: 0x4D7C0F
        case .graphite: 0x1F2328
        }
    }

    var color: Color {
        Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(hex: darkHex) : UIColor(hex: lightHex) })
    }

    init(stored: String?) {
        self = stored.flatMap(Accent.init(rawValue:)) ?? .default
    }

    var iconName: String? { self == .default ? nil : "AppIcon-\(rawValue.capitalized)" }
}

enum ThemeMode: String, CaseIterable, Identifiable, Sendable {
    case system, light, dark

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: "Automatic"
        case .light: "Light"
        case .dark: "Dark"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    init(stored: String?) {
        self = stored.flatMap(ThemeMode.init(rawValue:)) ?? .system
    }
}

enum FileKind: String, Sendable, CaseIterable {
    case folder, image, video, audio, playlist, document, archive, other

    var symbol: String {
        switch self {
        case .folder: "folder.fill"
        case .image: "photo"
        case .video: "film"
        case .audio: "music.note"
        case .playlist: "music.note.list"
        case .document: "doc.text"
        case .archive: "doc.zipper"
        case .other: "doc"
        }
    }

    var hex: (dark: UInt32, light: UInt32)? {
        switch self {
        case .image: (0xF472B6, 0xDB2777)
        case .video: (0xA78BFA, 0x7C3AED)
        case .audio, .playlist: (0xFBBF24, 0xD97706)
        case .document: (0x60A5FA, 0x2563EB)
        case .archive: (0x94A3B8, 0x64748B)
        case .folder, .other: nil
        }
    }

    func tint(accent: Accent, colored: Bool) -> Color {
        if self == .folder { return accent.color }
        guard colored, let hex else { return .secondary }
        return Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(hex: hex.dark) : UIColor(hex: hex.light) })
    }
}

enum FolderType: CaseIterable, Sendable {
    case music, movies, tv, photos, downloads, documents, books, backups, games

    var names: Set<String> {
        switch self {
        case .music: ["music", "audio", "songs", "podcasts", "podcast", "albums", "mp3", "flac"]
        case .movies: ["movies", "movie", "films", "film", "videos", "video"]
        case .tv: ["tv", "tv shows", "shows", "series", "anime", "television"]
        case .photos: ["photos", "photo", "pictures", "pics", "images", "camera", "dcim", "screenshots", "wallpapers"]
        case .downloads: ["downloads", "download"]
        case .documents: ["documents", "document", "docs", "papers"]
        case .books: ["books", "ebooks", "comics", "audiobooks"]
        case .backups: ["backups", "backup", "time machine"]
        case .games: ["games", "roms", "emulation"]
        }
    }

    var symbol: String {
        switch self {
        case .music: "music.note"
        case .movies: "film"
        case .tv: "tv"
        case .photos: "photo"
        case .downloads: "arrow.down.circle"
        case .documents: "doc.text"
        case .books: "book.closed"
        case .backups: "archivebox"
        case .games: "gamecontroller"
        }
    }

    var kind: FileKind? {
        switch self {
        case .music: .audio
        case .movies, .tv: .video
        case .photos: .image
        case .documents, .books: .document
        case .backups: .archive
        case .downloads, .games: nil
        }
    }

    static func of(_ name: String?) -> FolderType? {
        guard let name else { return nil }
        let n = name.lowercased()
            .replacingOccurrences(of: #"[_.\-]+"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
        guard !n.isEmpty else { return nil }
        if let hit = allCases.first(where: { $0.names.contains(n) }) { return hit }
        let words = n.split(separator: " ").map(String.init)
        if let first = words.first, let hit = allCases.first(where: { $0.names.contains(first) }) { return hit }
        if let last = words.last, let hit = allCases.first(where: { $0.names.contains(last) }) { return hit }
        return nil
    }
}

extension UIColor {
    convenience init(hex: UInt32) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}

enum AppGroup {
    static let id = "group.dev.xyzlab.mountpoint"
    static var defaults: UserDefaults { UserDefaults(suiteName: id) ?? .standard }
}

extension FileKind {
    private static let imageExtensions: Set<String> = ["jpg", "jpeg", "png", "gif", "heic", "heif", "webp", "avif", "bmp", "tif", "tiff", "dng", "raw", "cr2", "cr3", "nef", "arw"]
    private static let videoExtensions: Set<String> = ["mp4", "m4v", "mov", "mkv", "avi", "webm", "wmv", "ts", "m2ts", "mpg", "mpeg", "3gp", "flv"]
    private static let audioExtensions: Set<String> = ["mp3", "m4a", "m4b", "aac", "flac", "alac", "wav", "aiff", "aif", "ogg", "oga", "opus", "wma", "dsf", "ape"]
    private static let documentExtensions: Set<String> = ["pdf", "txt", "md", "rtf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "csv", "json", "xml", "html", "epub", "srt", "vtt", "ass", "lrc", "pages", "numbers", "key"]
    private static let archiveExtensions: Set<String> = ["zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "dmg"]

    static func of(name: String, isDirectory: Bool) -> FileKind {
        if isDirectory { return .folder }
        let ext = (name as NSString).pathExtension.lowercased()
        if imageExtensions.contains(ext) { return .image }
        if videoExtensions.contains(ext) { return .video }
        if audioExtensions.contains(ext) { return .audio }
        if ext == "m3u" || ext == "m3u8" { return .playlist }
        if documentExtensions.contains(ext) { return .document }
        if archiveExtensions.contains(ext) { return .archive }
        return .other
    }
}
