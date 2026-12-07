import Foundation

struct SavedTrack: Codable, Hashable, Sendable {
    var serverId: String
    var share: String
    var path: String
    var name: String
    var size: Int64
    var modified: Date
    var cover: String?
    var folderName: String
    var title: String?
}

struct SavedQueue: Codable, Hashable, Sendable {
    var tracks: [SavedTrack]
    var position: Int
    var elapsed: TimeInterval
}

enum QueueStore {
    static var url: URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?.appendingPathComponent("queue.json")
    }

    static func save(_ queue: SavedQueue?) {
        guard let url else { return }
        guard let queue, !queue.tracks.isEmpty else { try? FileManager.default.removeItem(at: url); return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        guard let data = try? JSONEncoder().encode(queue) else { return }
        try? data.write(to: url, options: .atomic)
    }

    static func load() -> SavedQueue? {
        guard let url, let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(SavedQueue.self, from: data)
    }
}

extension AppModel {
    func rememberQueue() {
        let order = music.playOrder
        let tracks = order.filter { $0.local == nil }
        guard !tracks.isEmpty, let current = music.current, current.local == nil else {
            if order.isEmpty { QueueStore.save(nil); savedQueueKey = "" }
            return
        }
        let start = max(0, music.position - 1000)
        let window = Array(order[start..<min(order.count, start + 2000)]).filter { $0.local == nil }
        let position = window.firstIndex { $0.id == current.id } ?? 0
        let key = window.map(\.id).joined(separator: "|") + "#\(position)#\(Int(music.elapsed / 10))#\(music.playing)"
        guard key != savedQueueKey else { return }
        savedQueueKey = key
        let saved = SavedQueue(
            tracks: window.map { SavedTrack(serverId: $0.server.id, share: $0.location.share, path: $0.location.path, name: $0.file.name, size: $0.file.size, modified: $0.file.modified, cover: $0.cover?.path, folderName: $0.folderName, title: $0.title) },
            position: position,
            elapsed: music.elapsed
        )
        Task.detached(priority: .utility) { QueueStore.save(saved) }
    }

    func restoreQueue() {
        guard !music.active, let saved = QueueStore.load() else { return }
        let tracks = saved.tracks.compactMap { s -> Track? in
            guard let server = server(s.serverId) else { return nil }
            let file = RemoteFile(name: s.name, path: s.path, isDirectory: false, size: s.size, modified: s.modified, hidden: false)
            let cover = s.cover.map { RemoteFile(name: ($0 as NSString).lastPathComponent, path: $0, isDirectory: false, size: 0, modified: .distantPast, hidden: false) }
            return Track(server: server, location: Location(serverId: s.serverId, share: s.share, path: s.path), file: file, cover: cover, folderName: s.folderName, title: s.title)
        }
        guard !tracks.isEmpty else { return }
        music.restore(tracks: tracks, position: min(saved.position, tracks.count - 1), elapsed: saved.elapsed)
    }
}
