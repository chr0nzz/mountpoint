import CryptoKit
import Foundation

enum LrcLib {
    static let agent = "Mountpoint (https://mountpoint.xyzlab.dev)"
    static let enabledKey = "lyricsOnline"

    static var enabled: Bool { AppGroup.defaults.object(forKey: enabledKey) as? Bool ?? true }

    struct Hit: Decodable {
        var duration: Double?
        var syncedLyrics: String?
        var plainLyrics: String?
    }

    static func text(_ hit: Hit) -> String? {
        if let s = hit.syncedLyrics, !s.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return s }
        if let p = hit.plainLyrics, !p.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return p.components(separatedBy: .newlines).map { "[--]" + $0 }.joined(separator: "\n") }
        return nil
    }

    static func pick(_ hits: [Hit], seconds: Int) -> String? {
        let close = hits.filter { seconds <= 0 || abs(($0.duration ?? -1) - Double(seconds)) <= 3 }
        if let synced = close.first(where: { !($0.syncedLyrics ?? "").trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }) { return text(synced) }
        return close.lazy.compactMap { text($0) }.first
    }

    static func find(title: String, artist: String, album: String?, seconds: Int) async -> String? {
        let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("lyrics", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let name = Insecure.SHA1.hash(data: Data("\(artist)|\(title)|\(seconds)".utf8)).map { String(format: "%02x", $0) }.joined()
        let hit = dir.appendingPathComponent(name + ".lrc")
        let miss = dir.appendingPathComponent(name + ".none")
        if let text = try? String(contentsOf: hit, encoding: .utf8) { return text }
        if let date = (try? miss.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate, Date.now.timeIntervalSince(date) < 7 * 86_400 { return nil }
        guard let found = await lookup(title: title, artist: artist, album: album, seconds: seconds) else {
            if !Task.isCancelled { try? Data().write(to: miss) }
            return nil
        }
        try? found.write(to: hit, atomically: true, encoding: .utf8)
        try? FileManager.default.removeItem(at: miss)
        return found
    }

    private static func lookup(title: String, artist: String, album: String?, seconds: Int) async -> String? {
        var get = URLComponents(string: "https://lrclib.net/api/get")!
        get.queryItems = [URLQueryItem(name: "track_name", value: title), URLQueryItem(name: "artist_name", value: artist)]
            + (album.map { [URLQueryItem(name: "album_name", value: $0)] } ?? [])
            + (seconds > 0 ? [URLQueryItem(name: "duration", value: String(seconds))] : [])
        if let url = get.url, let data = await fetch(url), let hit = try? JSONDecoder().decode(Hit.self, from: data), let text = text(hit) { return text }
        var search = URLComponents(string: "https://lrclib.net/api/search")!
        search.queryItems = [URLQueryItem(name: "track_name", value: title), URLQueryItem(name: "artist_name", value: artist)]
        guard let url = search.url, let data = await fetch(url), let hits = try? JSONDecoder().decode([Hit].self, from: data) else { return nil }
        return pick(hits, seconds: seconds)
    }

    private static func fetch(_ url: URL) async -> Data? {
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        guard let (data, response) = try? await URLSession.shared.data(for: request), (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        return data
    }
}
