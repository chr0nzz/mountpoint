import Foundation

struct M3UEntry: Hashable, Sendable {
    var path: String
    var title: String? = nil
    var seconds = -1
}

enum M3U {
    static let extensions: Set<String> = ["m3u", "m3u8"]

    static func isPlaylist(_ name: String) -> Bool { extensions.contains((name as NSString).pathExtension.lowercased()) }

    static func decode(_ data: Data) -> String {
        var body = data
        if body.starts(with: [0xEF, 0xBB, 0xBF]) { body = body.dropFirst(3) }
        return String(data: body, encoding: .utf8) ?? String(data: body, encoding: .isoLatin1) ?? ""
    }

    static func parse(_ text: String) -> [M3UEntry] {
        var out: [M3UEntry] = []
        var title: String?
        var seconds = -1
        for raw in text.split(omittingEmptySubsequences: false, whereSeparator: \.isNewline) {
            let line = raw.trimmingCharacters(in: .whitespaces).trimmingCharacters(in: CharacterSet(charactersIn: "\u{FEFF}"))
            if line.isEmpty { continue }
            if line.uppercased().hasPrefix("#EXTINF:") {
                let body = line.dropFirst(8)
                if let comma = body.firstIndex(of: ",") {
                    seconds = Double(body[..<comma].trimmingCharacters(in: .whitespaces).split(separator: " ").first ?? "").map { Int($0) } ?? -1
                    let t = body[body.index(after: comma)...].trimmingCharacters(in: .whitespaces)
                    title = t.isEmpty ? nil : t
                } else {
                    seconds = Double(body.trimmingCharacters(in: .whitespaces)).map { Int($0) } ?? -1
                    title = nil
                }
                continue
            }
            if line.hasPrefix("#") { continue }
            out.append(M3UEntry(path: line, title: title, seconds: seconds))
            title = nil
            seconds = -1
        }
        return out
    }

    static func write(_ entries: [M3UEntry]) -> String {
        var s = "#EXTM3U\n"
        for e in entries {
            if e.title != nil || e.seconds >= 0 { s += "#EXTINF:\(e.seconds),\((e.title ?? "").replacingOccurrences(of: "\n", with: " "))\n" }
            s += e.path + "\n"
        }
        return s
    }

    static func resolve(playlist: String, entry: String) -> String? {
        var p = entry.trimmingCharacters(in: .whitespaces)
        if p.lowercased().hasPrefix("file://") {
            guard let decoded = String(p.dropFirst(7)).removingPercentEncoding else { return nil }
            p = decoded
        } else if p.contains("://") {
            return nil
        }
        p = p.replacingOccurrences(of: "\\", with: "/")
        if p.range(of: "^[A-Za-z]:/", options: .regularExpression) != nil { return nil }
        let base = p.hasPrefix("/") ? [] : playlist.split(separator: "/", omittingEmptySubsequences: false).dropLast().map(String.init)
        return normalize(base + p.split(separator: "/", omittingEmptySubsequences: false).map(String.init))
    }

    static func relative(playlist: String, target: String) -> String {
        let from = playlist.split(separator: "/").dropLast().map(String.init)
        let to = target.split(separator: "/").map(String.init)
        var common = 0
        while common < from.count, common < to.count - 1, from[common].caseInsensitiveCompare(to[common]) == .orderedSame { common += 1 }
        return (Array(repeating: "..", count: from.count - common) + to.dropFirst(common)).joined(separator: "/")
    }

    private static func normalize(_ parts: [String]) -> String? {
        var out: [String] = []
        for s in parts {
            switch s {
            case "", ".": continue
            case "..":
                if out.isEmpty { return nil }
                out.removeLast()
            default: out.append(s)
            }
        }
        return out.isEmpty ? nil : out.joined(separator: "/")
    }
}
