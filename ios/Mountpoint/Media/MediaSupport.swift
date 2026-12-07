import Foundation
import GRDB

struct LyricLine: Equatable, Sendable {
    var time: TimeInterval
    var text: String
}

enum Lyrics {
    private static let tag = try! NSRegularExpression(pattern: #"\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?\]"#)
    private static let offset = try! NSRegularExpression(pattern: #"\[offset:\s*([+-]?\d+)\]"#, options: .caseInsensitive)

    static func parse(_ text: String) -> [LyricLine] {
        let ns = text as NSString
        var shift: TimeInterval = 0
        if let m = offset.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)), let v = Double(ns.substring(with: m.range(at: 1))) { shift = v / 1000 }
        var out: [LyricLine] = []
        for raw in text.components(separatedBy: .newlines) {
            let line = raw as NSString
            let matches = tag.matches(in: raw, range: NSRange(location: 0, length: line.length))
            guard let last = matches.last else { continue }
            let words = line.substring(from: last.range.upperBound).trimmingCharacters(in: .whitespaces)
            for m in matches {
                let min = Double(line.substring(with: m.range(at: 1))) ?? 0
                let sec = Double(line.substring(with: m.range(at: 2))) ?? 0
                var frac: Double = 0
                if m.range(at: 3).location != NSNotFound {
                    let f = line.substring(with: m.range(at: 3))
                    frac = (Double(f) ?? 0) / pow(10, Double(f.count))
                }
                let t = min * 60 + sec + frac + shift
                if t >= 0 { out.append(LyricLine(time: t, text: words)) }
            }
        }
        if !out.isEmpty { return out.sorted { $0.time < $1.time } }
        var plain = text.components(separatedBy: .newlines)
            .map { $0.hasPrefix("[--]") ? String($0.dropFirst(4)).trimmingCharacters(in: .whitespaces) : $0.trimmingCharacters(in: .whitespaces) }
            .filter { $0.range(of: #"^\[[a-zA-Z]+:.*\]$"#, options: .regularExpression) == nil }
        while plain.first?.isEmpty == true { plain.removeFirst() }
        while plain.last?.isEmpty == true { plain.removeLast() }
        return plain.map { LyricLine(time: -1, text: $0) }
    }

    static func synced(_ lines: [LyricLine]) -> Bool { lines.contains { $0.time >= 0 } }

    static func current(_ lines: [LyricLine], at time: TimeInterval) -> Int? {
        var lo = 0, hi = lines.count - 1
        var found: Int?
        while lo <= hi {
            let mid = (lo + hi) / 2
            if lines[mid].time <= time { found = mid; lo = mid + 1 } else { hi = mid - 1 }
        }
        return found
    }

    static func sidecar(_ name: String) -> String { ((name as NSString).deletingPathExtension) + ".lrc" }
}

enum MediaNames {
    private static let coverNames = ["cover", "folder", "front", "album", "albumart"]

    static func title(_ name: String) -> String {
        let base = (name as NSString).deletingPathExtension
        let stripped = base.replacingOccurrences(of: #"^\d{1,3}\s*[-._ ]\s*"#, with: "", options: .regularExpression)
        return stripped.isEmpty ? base : stripped
    }

    static func cover(_ files: [RemoteFile]) -> RemoteFile? {
        let images = files.filter { $0.kind == .image }
        for n in coverNames {
            if let hit = images.first(where: { ($0.name as NSString).deletingPathExtension.lowercased() == n }) { return hit }
        }
        return images.min { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }

    static let avPlayable: Set<String> = ["mp4", "m4v", "mov"]

    static func needsVLC(_ video: RemoteFile, siblings: [RemoteFile]) -> Bool {
        let ext = (video.name as NSString).pathExtension.lowercased()
        return !avPlayable.contains(ext) || !subtitles(for: video, in: siblings).isEmpty
    }

    static func subtitles(for video: RemoteFile, in siblings: [RemoteFile]) -> [RemoteFile] {
        let base = (video.name as NSString).deletingPathExtension
        return siblings.filter { f in
            let ext = (f.name as NSString).pathExtension.lowercased()
            return f.name != video.name && f.name.hasPrefix(base) && ["srt", "vtt", "ass", "ssa", "sub"].contains(ext)
        }.sorted { $0.name < $1.name }
    }
}

struct FlacTags: Equatable, Sendable {
    static let headLimit: Int64 = 2 * 1024 * 1024
    var title: String?
    var artist: String?
    var album: String?
    var picture: Data?

    static func parse(_ data: Data) -> FlacTags? {
        let bytes = [UInt8](data)
        guard bytes.count >= 8, bytes[0...3] == [0x66, 0x4C, 0x61, 0x43] else { return nil }
        var tags = FlacTags()
        var found = false
        var i = 4
        while i + 4 <= bytes.count {
            let last = bytes[i] & 0x80 != 0
            let type = bytes[i] & 0x7F
            let length = Int(bytes[i + 1]) << 16 | Int(bytes[i + 2]) << 8 | Int(bytes[i + 3])
            let start = i + 4
            guard start + length <= bytes.count else { break }
            let block = Array(bytes[start..<(start + length)])
            if type == 4 { found = comments(block, into: &tags) || found }
            if type == 6, tags.picture == nil { tags.picture = picture(block); found = found || tags.picture != nil }
            if last { break }
            i = start + length
        }
        return found ? tags : nil
    }

    private static func le32(_ b: [UInt8], _ at: Int) -> Int? {
        guard at + 4 <= b.count else { return nil }
        return Int(b[at]) | Int(b[at + 1]) << 8 | Int(b[at + 2]) << 16 | Int(b[at + 3]) << 24
    }

    private static func be32(_ b: [UInt8], _ at: Int) -> Int? {
        guard at + 4 <= b.count else { return nil }
        return Int(b[at]) << 24 | Int(b[at + 1]) << 16 | Int(b[at + 2]) << 8 | Int(b[at + 3])
    }

    private static func comments(_ b: [UInt8], into tags: inout FlacTags) -> Bool {
        guard let vendor = le32(b, 0), let count = le32(b, 4 + vendor) else { return false }
        var at = 8 + vendor
        var any = false
        for _ in 0..<min(count, 10_000) {
            guard let len = le32(b, at), at + 4 + len <= b.count else { break }
            let entry = String(decoding: b[(at + 4)..<(at + 4 + len)], as: UTF8.self)
            at += 4 + len
            guard let eq = entry.firstIndex(of: "=") else { continue }
            let key = entry[..<eq].uppercased()
            let value = String(entry[entry.index(after: eq)...]).trimmingCharacters(in: .whitespaces)
            guard !value.isEmpty else { continue }
            switch key {
            case "TITLE" where tags.title == nil: tags.title = value; any = true
            case "ARTIST" where tags.artist == nil: tags.artist = value; any = true
            case "ALBUM" where tags.album == nil: tags.album = value; any = true
            default: break
            }
        }
        return any
    }

    private static func picture(_ b: [UInt8]) -> Data? {
        guard let mime = be32(b, 4), let desc = be32(b, 8 + mime) else { return nil }
        let lenAt = 8 + mime + 4 + desc + 16
        guard let len = be32(b, lenAt), lenAt + 4 + len <= b.count, len > 0 else { return nil }
        return Data(b[(lenAt + 4)..<(lenAt + 4 + len)])
    }
}

enum Resume {
    static func start(saved: TimeInterval, duration: TimeInterval) -> TimeInterval {
        if saved < 10 || (duration > 0 && saved > duration - 15) { return 0 }
        return saved
    }

    static func key(_ l: Location) -> String { "\(l.serverId)/\(l.share)/\(l.path)" }
}

struct PlaybackPosition: Codable, FetchableRecord, PersistableRecord, Sendable {
    static let databaseTableName = "positions"
    var key: String
    var positionMs: Int64
    var durationMs: Int64
    var updatedAt: Date = .now
}

func clock(_ seconds: TimeInterval) -> String {
    let total = max(0, Int(seconds.isFinite ? seconds : 0))
    let h = total / 3600, m = total % 3600 / 60, s = total % 60
    return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
}
