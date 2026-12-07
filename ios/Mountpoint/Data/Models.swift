import Foundation
import GRDB

struct Server: Codable, Hashable, Identifiable, Sendable, FetchableRecord, PersistableRecord {
    static let databaseTableName = "servers"

    var id: String
    var name: String
    var host: String
    var altHost: String = ""
    var port: Int = 445
    var username: String = ""
    var domain: String = ""
    var share: String = ""
    var encrypt: Bool = false
    var icon: String = ServerIcon.default.rawValue
    var createdAt: Date = .now

    var guest: Bool { username.trimmingCharacters(in: .whitespaces).isEmpty }

    var addresses: [String] {
        var seen = Set<String>()
        return [host, altHost]
            .map { $0.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty && seen.insert($0).inserted }
    }
}

enum ServerIcon: String, CaseIterable, Identifiable, Sendable {
    case nas, rack, desktop, laptop, mac, drive, router, board, cloud, tv, home

    static let `default` = ServerIcon.nas

    var id: String { rawValue }

    var label: String {
        switch self {
        case .nas: "NAS"
        case .rack: "Server"
        case .desktop: "PC"
        case .laptop: "Laptop"
        case .mac: "Mac"
        case .drive: "Drive"
        case .router: "Router"
        case .board: "Pi"
        case .cloud: "Cloud"
        case .tv: "TV Box"
        case .home: "Home"
        }
    }

    var symbol: String {
        switch self {
        case .nas: "externaldrive.connected.to.line.below"
        case .rack: "server.rack"
        case .desktop: "desktopcomputer"
        case .laptop: "laptopcomputer"
        case .mac: "macmini"
        case .drive: "internaldrive"
        case .router: "wifi.router"
        case .board: "cpu"
        case .cloud: "cloud"
        case .tv: "appletv"
        case .home: "house"
        }
    }

    init(stored: String?) {
        self = stored.flatMap { ServerIcon(rawValue: $0.lowercased()) } ?? .default
    }
}

struct BookProgress: Codable, Hashable, Identifiable, Sendable, FetchableRecord, PersistableRecord {
    static let databaseTableName = "books"

    var serverId: String
    var share: String
    var path: String
    var title: String
    var author = ""
    var cover: String?
    var size: Int64 = 0
    var position: Double = 0
    var duration: Double = 0
    var speed: Double = 1
    var updatedAt = Date.now

    var id: String { serverId + "/" + share + "/" + path }
    var location: Location { Location(serverId: serverId, share: share, path: path) }
    var fraction: Double { duration > 0 ? min(max(position / duration, 0), 1) : 0 }
    var finished: Bool { duration > 0 && duration - position < min(60, duration / 50) }
}

struct LocalItem: Codable, Hashable, Sendable {
    var serverId: String
    var share: String
    var path: String
    var title: String
    var artist = ""
    var album = ""
    var cover: String?
    var size: Int64 = 0

    var location: Location { Location(serverId: serverId, share: share, path: path) }
}

struct LocalPlaylist: Codable, Hashable, Identifiable, Sendable, FetchableRecord, PersistableRecord {
    static let databaseTableName = "local_playlists"

    var id: String
    var name: String
    var items: String
    var count: Int
    var updatedAt = Date.now

    var songs: [LocalItem] { (try? JSONDecoder().decode([LocalItem].self, from: Data(items.utf8))) ?? [] }

    static func encode(_ songs: [LocalItem]) -> String {
        (try? JSONEncoder().encode(songs)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"
    }
}

struct FavoriteSong: Codable, Hashable, Identifiable, Sendable, FetchableRecord, PersistableRecord {
    static let databaseTableName = "favorite_songs"

    var serverId: String
    var share: String
    var path: String
    var title: String
    var artist = ""
    var album = ""
    var cover: String?
    var size: Int64 = 0
    var addedAt = Date.now

    var id: String { serverId + "/" + share + "/" + path }
    var location: Location { Location(serverId: serverId, share: share, path: path) }
}

struct PlaylistRef: Codable, Hashable, Identifiable, Sendable, FetchableRecord, PersistableRecord {
    static let databaseTableName = "playlists"

    var serverId: String
    var share: String
    var path: String
    var name: String
    var count: Int
    var openedAt = Date.now

    var id: String { serverId + "/" + share + "/" + path }
    var location: Location { Location(serverId: serverId, share: share, path: path) }
}

struct Favorite: Codable, Hashable, Identifiable, Sendable, FetchableRecord, MutablePersistableRecord {
    static let databaseTableName = "favorites"

    var id: Int64?
    var serverId: String
    var share: String
    var path: String
    var name: String

    var location: Location { Location(serverId: serverId, share: share, path: path) }

    mutating func didInsert(_ inserted: InsertionSuccess) { id = inserted.rowID }
}

struct Recent: Codable, Hashable, Identifiable, Sendable, FetchableRecord, MutablePersistableRecord {
    static let databaseTableName = "recents"

    var id: Int64?
    var serverId: String
    var share: String
    var path: String
    var name: String
    var isDirectory: Bool
    var openedAt: Date = .now

    var location: Location { Location(serverId: serverId, share: share, path: path) }

    mutating func didInsert(_ inserted: InsertionSuccess) { id = inserted.rowID }
}

struct Location: Codable, Hashable, Sendable {
    var serverId: String
    var share: String
    var path: String = ""

    var name: String { path.isEmpty ? share : String(path.split(separator: "/").last ?? Substring(share)) }

    var crumbs: [String] { [share] + path.split(separator: "/").map(String.init) }

    func child(_ name: String) throws -> Location {
        var copy = self
        copy.path = try RemotePath.join(path, name)
        return copy
    }

    var parent: Location? {
        guard !path.isEmpty else { return nil }
        var copy = self
        copy.path = path.split(separator: "/").dropLast().joined(separator: "/")
        return copy
    }
}

enum RemotePath {
    struct BadName: Error {}

    static func uniqueName(_ name: String, taken: (String) -> Bool) -> String {
        guard taken(name) else { return name }
        let ns = name as NSString
        let ext = ns.pathExtension
        let base = ext.isEmpty || name.hasPrefix(".") && ns.deletingPathExtension.isEmpty ? name : ns.deletingPathExtension
        let suffix = base == name ? "" : "." + ext
        var i = 1
        while true {
            let candidate = "\(base) (\(i))\(suffix)"
            if !taken(candidate) { return candidate }
            i += 1
        }
    }

    static func join(_ parent: String, _ name: String) throws -> String {
        guard !name.isEmpty, name != ".", name != "..", !name.contains("/"), !name.contains("\\") else { throw BadName() }
        return parent.isEmpty ? name : parent + "/" + name
    }
}

enum FileNames {
    private static let forbidden: Set<Character> = ["\\", "/", ":", "*", "?", "\"", "<", ">", "|"]

    static func problem(_ name: String) -> String? {
        let n = name.trimmingCharacters(in: .whitespaces)
        if n.isEmpty { return "Enter a name" }
        if n == "." || n == ".." { return "That name isn't allowed" }
        if n.contains(where: { forbidden.contains($0) || ($0.asciiValue ?? 32) < 32 }) { return "Names can't contain \\ / : * ? \" < > |" }
        if n.hasSuffix(".") { return "Names can't end with a dot" }
        if n.count > 255 { return "That name is too long" }
        return nil
    }

    static func clean(_ name: String) -> String {
        var n = String(name.map { forbidden.contains($0) || ($0.asciiValue ?? 32) < 32 ? "_" : $0 }).trimmingCharacters(in: .whitespaces)
        while n.hasSuffix(".") { n.removeLast() }
        return n.isEmpty ? "file" : String(n.prefix(255))
    }
}

struct RemoteFile: Hashable, Identifiable, Sendable {
    var name: String
    var path: String
    var isDirectory: Bool
    var size: Int64
    var modified: Date
    var hidden: Bool

    var id: String { path }
    var kind: FileKind { FileKind.of(name: name, isDirectory: isDirectory) }
}

enum SortOrder: String, CaseIterable, Identifiable, Sendable {
    case name, date, size, kind
    var id: String { rawValue }
    var label: String { rawValue.capitalized }
}

enum ViewMode: String, Sendable {
    case list, grid
}

enum KindFilter: String, CaseIterable, Identifiable, Sendable {
    case all, images, video, audio, docs
    var id: String { rawValue }

    var label: String {
        switch self {
        case .all: "All"
        case .images: "Images"
        case .video: "Video"
        case .audio: "Audio"
        case .docs: "Docs"
        }
    }

    var kinds: Set<FileKind>? {
        switch self {
        case .all: nil
        case .images: [.image]
        case .video: [.video]
        case .audio: [.audio, .playlist]
        case .docs: [.document, .archive, .other]
        }
    }
}

enum Listing {
    static func arrange(_ files: [RemoteFile], sort: SortOrder, descending: Bool, showHidden: Bool, filter: KindFilter) -> [RemoteFile] {
        let visible = files.filter { (showHidden || !$0.hidden) && (filter.kinds == nil || $0.isDirectory || filter.kinds!.contains($0.kind)) }
        func ordered(_ a: RemoteFile, _ b: RemoteFile) -> Bool {
            let byName = a.name.localizedStandardCompare(b.name)
            switch sort {
            case .name: return byName == .orderedAscending
            case .date: return a.modified == b.modified ? byName == .orderedAscending : a.modified < b.modified
            case .size: return a.size == b.size ? byName == .orderedAscending : a.size < b.size
            case .kind:
                let ka = FileKind.allCases.firstIndex(of: a.kind) ?? 0
                let kb = FileKind.allCases.firstIndex(of: b.kind) ?? 0
                return ka == kb ? byName == .orderedAscending : ka < kb
            }
        }
        return visible.sorted { a, b in
            if a.isDirectory != b.isDirectory { return a.isDirectory }
            return descending ? ordered(b, a) : ordered(a, b)
        }
    }

    static func size(_ bytes: Int64) -> String {
        ByteCountFormatter.string(fromByteCount: bytes, countStyle: .decimal)
    }
}

struct OfflineFile: Codable, Hashable, Identifiable, Sendable, FetchableRecord, MutablePersistableRecord {
    static let databaseTableName = "offline"

    var id: Int64?
    var serverId: String
    var share: String
    var path: String
    var name: String
    var size: Int64
    var modified: Date
    var localPath: String
    var savedAt: Date = .now
    var root: String? = nil

    var location: Location { Location(serverId: serverId, share: share, path: path) }

    mutating func didInsert(_ inserted: InsertionSuccess) { id = inserted.rowID }
}

struct TransferRecord: Codable, Hashable, Identifiable, Sendable, FetchableRecord, PersistableRecord {
    static let databaseTableName = "transfers"

    var id: String
    var title: String
    var detail: String
    var ok: Bool
    var bytes: Int64
    var finishedAt: Date = .now
}

extension Location {
    func with(path: String) -> Location {
        var copy = self
        copy.path = path
        return copy
    }
}
