import Foundation

struct OfflineFolder: Hashable, Sendable {
    var serverId: String
    var share: String
    var path: String

    var name: String { path.split(separator: "/").last.map(String.init) ?? share }
}

enum OfflineNode: Identifiable, Hashable, Sendable {
    case folder(OfflineFolder, [OfflineFile])
    case file(OfflineFile)

    var id: String {
        switch self {
        case let .folder(f, _): "d:\(f.serverId)/\(f.share)/\(f.path)"
        case let .file(f): "f:\(f.id ?? 0)"
        }
    }

    var name: String {
        switch self {
        case let .folder(f, _): f.name
        case let .file(f): f.name
        }
    }

    var files: [OfflineFile] {
        switch self {
        case let .folder(_, files): files
        case let .file(f): [f]
        }
    }

    var size: Int64 { files.reduce(0) { $0 + $1.size } }

    var isFolder: Bool { if case .folder = self { true } else { false } }
}

enum OfflineTree {
    static func root(of f: OfflineFile) -> String {
        if let r = f.root, r.isEmpty || f.path == r || f.path.hasPrefix(r + "/") { return r }
        return f.path
    }

    private static func ordered(_ nodes: [OfflineNode]) -> [OfflineNode] {
        nodes.sorted { a, b in
            if a.isFolder != b.isFolder { return a.isFolder }
            return a.name.localizedStandardCompare(b.name) == .orderedAscending
        }
    }

    static func top(_ files: [OfflineFile]) -> [OfflineNode] {
        let groups = Dictionary(grouping: files) { OfflineFolder(serverId: $0.serverId, share: $0.share, path: root(of: $0)) }
        return ordered(groups.map { key, group in
            if group.count == 1, group[0].path == key.path { return .file(group[0]) }
            return .folder(key, group)
        })
    }

    static func children(_ files: [OfflineFile], in folder: OfflineFolder) -> [OfflineNode] {
        let prefix = folder.path.isEmpty ? "" : folder.path + "/"
        let inside = files.filter { $0.serverId == folder.serverId && $0.share == folder.share && $0.path.hasPrefix(prefix) && $0.path != folder.path }
        var direct: [OfflineNode] = []
        var sub: [String: [OfflineFile]] = [:]
        for f in inside {
            let rest = String(f.path.dropFirst(prefix.count))
            if let slash = rest.firstIndex(of: "/") {
                sub[prefix + rest[..<slash], default: []].append(f)
            } else {
                direct.append(.file(f))
            }
        }
        let folders = sub.map { OfflineNode.folder(OfflineFolder(serverId: folder.serverId, share: folder.share, path: $0.key), $0.value) }
        return ordered(folders + direct)
    }

    static func siblings(_ files: [OfflineFile], of file: OfflineFile) -> [OfflineFile] {
        let parent = file.location.parent?.path ?? ""
        return files.filter { $0.serverId == file.serverId && $0.share == file.share && ($0.location.parent?.path ?? "") == parent }
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }
}
