import Foundation
import Network

enum XMLText {
    static func escape(_ s: String) -> String {
        s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;").replacingOccurrences(of: ">", with: "&gt;")
            .replacingOccurrences(of: "\"", with: "&quot;").replacingOccurrences(of: "'", with: "&apos;")
    }

    static func unescape(_ s: String) -> String {
        var out = s.replacingOccurrences(of: "&lt;", with: "<").replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&quot;", with: "\"").replacingOccurrences(of: "&apos;", with: "'")
        let numeric = try! NSRegularExpression(pattern: "&#(x?)([0-9a-fA-F]+);")
        for m in numeric.matches(in: out, range: NSRange(out.startIndex..., in: out)).reversed() {
            guard let whole = Range(m.range, in: out), let hexR = Range(m.range(at: 1), in: out), let numR = Range(m.range(at: 2), in: out) else { continue }
            let value = UInt32(out[numR], radix: out[hexR].isEmpty ? 10 : 16)
            if let value, let scalar = Unicode.Scalar(value) { out.replaceSubrange(whole, with: String(Character(scalar))) }
        }
        return out.replacingOccurrences(of: "&amp;", with: "&")
    }

    private static func pattern(_ tag: String) -> NSRegularExpression {
        try! NSRegularExpression(pattern: "<(?:[A-Za-z0-9_]+:)?\(tag)(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_]+:)?\(tag)>", options: .dotMatchesLineSeparators)
    }

    static func first(_ xml: String, _ tag: String) -> String? {
        guard let m = pattern(tag).firstMatch(in: xml, range: NSRange(xml.startIndex..., in: xml)), let r = Range(m.range(at: 1), in: xml) else { return nil }
        return unescape(String(xml[r]).trimmingCharacters(in: .whitespacesAndNewlines))
    }

    static func blocks(_ xml: String, _ tag: String) -> [String] {
        pattern(tag).matches(in: xml, range: NSRange(xml.startIndex..., in: xml)).compactMap { m in Range(m.range(at: 1), in: xml).map { String(xml[$0]) } }
    }
}

struct Renderer: Hashable, Sendable, Identifiable {
    var id: String
    var name: String
    var manufacturer: String
    var model: String
    var location: String
    var avTransport: URL
    var rendering: URL?

    var sonos: Bool { manufacturer.localizedCaseInsensitiveContains("sonos") }
    var kind: String { sonos ? "Sonos" : "DLNA" }
    var tv: Bool { model.localizedCaseInsensitiveContains("tv") }

    static func parse(_ xml: String, location: String) -> Renderer? {
        let base = XMLText.first(xml, "URLBase").flatMap { $0.hasPrefix("http") ? URL(string: $0) : nil } ?? URL(string: location)
        guard let base else { return nil }
        let services = XMLText.blocks(xml, "service").map { (XMLText.first($0, "serviceType") ?? "", XMLText.first($0, "controlURL") ?? "") }
        guard let av = services.first(where: { $0.0.hasPrefix("urn:schemas-upnp-org:service:AVTransport:") })?.1, !av.isEmpty,
              let avURL = URL(string: av, relativeTo: base)?.absoluteURL else { return nil }
        let rc = services.first(where: { $0.0.hasPrefix("urn:schemas-upnp-org:service:RenderingControl:") })?.1
        return Renderer(
            id: XMLText.first(xml, "UDN") ?? location,
            name: XMLText.first(xml, "roomName") ?? XMLText.first(xml, "friendlyName") ?? "Speaker",
            manufacturer: XMLText.first(xml, "manufacturer") ?? "",
            model: XMLText.first(xml, "modelName") ?? "",
            location: location,
            avTransport: avURL,
            rendering: rc.flatMap { $0.isEmpty ? nil : URL(string: $0, relativeTo: base)?.absoluteURL }
        )
    }
}

enum SSDP {
    static let target = "urn:schemas-upnp-org:device:MediaRenderer:1"

    static func searchMessage(mx: Int = 2) -> String {
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: \(mx)\r\nST: \(target)\r\n\r\n"
    }

    static func location(_ response: String) -> String? {
        for line in response.components(separatedBy: .newlines) where line.lowercased().hasPrefix("location:") {
            let value = line.dropFirst("location:".count).trimmingCharacters(in: .whitespaces)
            return value.hasPrefix("http://") ? value : nil
        }
        return nil
    }

    static func search(timeout: TimeInterval = 2.5) async -> Set<String> {
        await withCheckedContinuation { (cont: CheckedContinuation<Set<String>, Never>) in
            DispatchQueue.global(qos: .utility).async {
                cont.resume(returning: searchBlocking(timeout: timeout))
            }
        }
    }

    private static func searchBlocking(timeout: TimeInterval) -> Set<String> {
        let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        guard fd >= 0 else { return [] }
        defer { close(fd) }
        var tv = timeval(tv_sec: 0, tv_usec: 400_000)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
        var addr = sockaddr_in()
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = in_port_t(1900).bigEndian
        addr.sin_addr.s_addr = inet_addr("239.255.255.250")
        let msg = Array(searchMessage().utf8)
        for _ in 0..<2 {
            _ = withUnsafePointer(to: &addr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sendto(fd, msg, msg.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
            }
        }
        var found = Set<String>()
        var buf = [UInt8](repeating: 0, count: 4096)
        let until = Date().addingTimeInterval(timeout)
        while Date() < until {
            let n = recv(fd, &buf, buf.count, 0)
            if n > 0, let loc = location(String(decoding: buf[0..<n], as: UTF8.self)) { found.insert(loc) }
        }
        return found
    }
}

struct UpnpError: Error, LocalizedError {
    var message: String
    var errorDescription: String? { message }
}

struct UpnpControl: Sendable {
    static let av = "urn:schemas-upnp-org:service:AVTransport:1"
    static let rc = "urn:schemas-upnp-org:service:RenderingControl:1"

    var renderer: Renderer
    var session: URLSession = .shared

    struct Position: Sendable {
        var position: TimeInterval
        var duration: TimeInterval
    }

    func call(_ service: String, _ url: URL, _ action: String, _ args: [(String, String)]) async throws -> String {
        var body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>"
        body += "<u:\(action) xmlns:u=\"\(service)\">"
        for (k, v) in args { body += "<\(k)>\(XMLText.escape(v))</\(k)>" }
        body += "</u:\(action)></s:Body></s:Envelope>"
        var req = URLRequest(url: url, timeoutInterval: 6)
        req.httpMethod = "POST"
        req.setValue("text/xml; charset=\"utf-8\"", forHTTPHeaderField: "Content-Type")
        req.setValue("\"\(service)#\(action)\"", forHTTPHeaderField: "SOAPACTION")
        req.httpBody = Data(body.utf8)
        let (data, response) = try await session.data(for: req)
        let text = String(decoding: data, as: UTF8.self)
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw UpnpError(message: "\(action) failed: " + (XMLText.first(text, "errorDescription") ?? XMLText.first(text, "errorCode") ?? "no reply"))
        }
        return text
    }

    private func transport(_ action: String, _ args: [(String, String)] = []) async throws -> String {
        try await call(Self.av, renderer.avTransport, action, [("InstanceID", "0")] + args)
    }

    func load(_ url: URL, metadata: String) async throws { _ = try await transport("SetAVTransportURI", [("CurrentURI", url.absoluteString), ("CurrentURIMetaData", metadata)]) }
    func play() async throws { _ = try await transport("Play", [("Speed", "1")]) }
    func pause() async throws { _ = try await transport("Pause") }
    func stop() async throws { _ = try await transport("Stop") }
    func seek(_ seconds: TimeInterval) async throws { _ = try await transport("Seek", [("Unit", "REL_TIME"), ("Target", Self.clock(seconds))]) }
    func state() async throws -> String { XMLText.first(try await transport("GetTransportInfo"), "CurrentTransportState") ?? "NO_MEDIA_PRESENT" }

    func position() async throws -> Position {
        let x = try await transport("GetPositionInfo")
        return Position(position: Self.parseClock(XMLText.first(x, "RelTime")), duration: Self.parseClock(XMLText.first(x, "TrackDuration")))
    }

    func volume() async throws -> Int? {
        guard let url = renderer.rendering else { return nil }
        return Int(XMLText.first(try await call(Self.rc, url, "GetVolume", [("InstanceID", "0"), ("Channel", "Master")]), "CurrentVolume") ?? "")
    }

    func setVolume(_ v: Int) async throws {
        guard let url = renderer.rendering else { return }
        _ = try await call(Self.rc, url, "SetVolume", [("InstanceID", "0"), ("Channel", "Master"), ("DesiredVolume", String(min(100, max(0, v))))])
    }

    static func clock(_ seconds: TimeInterval) -> String {
        let t = max(0, Int(seconds.isFinite ? seconds : 0))
        return String(format: "%d:%02d:%02d", t / 3600, t % 3600 / 60, t % 60)
    }

    static func parseClock(_ s: String?) -> TimeInterval {
        guard let s, !s.hasPrefix("NOT_IMPLEMENTED") else { return 0 }
        let parts = s.split(separator: ":")
        guard parts.count == 3, let h = Double(parts[0]), let m = Double(parts[1]), let sec = Double(parts[2]) else { return 0 }
        return h * 3600 + m * 60 + sec
    }
}

enum DIDL {
    static func item(url: URL, mime: String, title: String, artist: String?, album: String?, art: URL?, video: Bool) -> String {
        let cls = video ? "object.item.videoItem.movie" : "object.item.audioItem.musicTrack"
        var s = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">"
        s += "<item id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>\(XMLText.escape(title))</dc:title>"
        if let artist, !artist.isEmpty { s += "<upnp:artist>\(XMLText.escape(artist))</upnp:artist><dc:creator>\(XMLText.escape(artist))</dc:creator>" }
        if let album, !album.isEmpty { s += "<upnp:album>\(XMLText.escape(album))</upnp:album>" }
        if let art { s += "<upnp:albumArtURI>\(XMLText.escape(art.absoluteString))</upnp:albumArtURI>" }
        s += "<upnp:class>\(cls)</upnp:class>"
        s += "<res protocolInfo=\"http-get:*:\(mime):DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\">\(XMLText.escape(url.absoluteString))</res>"
        s += "</item></DIDL-Lite>"
        return s
    }
}

final class SonosBrowser: @unchecked Sendable {
    private var browser: NWBrowser?
    private let queue = DispatchQueue(label: "dev.xyzlab.mountpoint.sonos")

    func start(found: @escaping @Sendable (String) -> Void) {
        let b = NWBrowser(for: .bonjour(type: "_sonos._tcp", domain: nil), using: .tcp)
        b.browseResultsChangedHandler = { [queue] results, _ in
            for r in results {
                let c = NWConnection(to: r.endpoint, using: .tcp)
                c.stateUpdateHandler = { state in
                    switch state {
                    case .ready:
                        if case let .hostPort(host, _)? = c.currentPath?.remoteEndpoint {
                            var ip = "\(host)"
                            if let pct = ip.firstIndex(of: "%") { ip = String(ip[..<pct]) }
                            if !ip.contains(":") { found("http://\(ip):1400/xml/device_description.xml") }
                        }
                        c.cancel()
                    case .failed, .waiting:
                        c.cancel()
                    default: break
                    }
                }
                c.start(queue: queue)
            }
        }
        b.start(queue: queue)
        browser = b
    }

    func stop() {
        browser?.cancel()
        browser = nil
    }
}
