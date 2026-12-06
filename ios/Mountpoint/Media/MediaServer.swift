import Foundation
import Network
import os
import UniformTypeIdentifiers

struct ByteRange: Equatable, Sendable {
    var start: Int64
    var end: Int64

    var length: Int64 { end - start + 1 }

    static func parse(_ header: String?, size: Int64) -> ByteRange?? {
        guard let header, size > 0 else { return .some(nil) }
        let value = header.trimmingCharacters(in: .whitespaces)
        guard value.lowercased().hasPrefix("bytes="), !value.contains(",") else { return nil }
        let spec = value.dropFirst(6)
        let parts = spec.split(separator: "-", maxSplits: 1, omittingEmptySubsequences: false)
        guard parts.count == 2 else { return nil }
        let a = parts[0].trimmingCharacters(in: .whitespaces)
        let b = parts[1].trimmingCharacters(in: .whitespaces)
        if a.isEmpty {
            guard let suffix = Int64(b), suffix > 0 else { return nil }
            return ByteRange(start: max(0, size - suffix), end: size - 1)
        }
        guard let start = Int64(a), start < size else { return nil }
        let end = b.isEmpty ? size - 1 : min(Int64(b) ?? -1, size - 1)
        guard end >= start else { return nil }
        return ByteRange(start: start, end: end)
    }
}

struct HTTPRequest: Equatable, Sendable {
    var method: String
    var path: String
    var headers: [String: String]

    static func parse(_ data: Data) -> HTTPRequest? {
        guard let text = String(data: data, encoding: .utf8), let head = text.components(separatedBy: "\r\n\r\n").first else { return nil }
        var lines = head.components(separatedBy: "\r\n")
        guard !lines.isEmpty else { return nil }
        let first = lines.removeFirst().split(separator: " ")
        guard first.count >= 2 else { return nil }
        var headers: [String: String] = [:]
        for line in lines {
            guard let i = line.firstIndex(of: ":") else { continue }
            headers[line[..<i].trimmingCharacters(in: .whitespaces).lowercased()] = line[line.index(after: i)...].trimmingCharacters(in: .whitespaces)
        }
        return HTTPRequest(method: String(first[0]), path: String(first[1]), headers: headers)
    }
}

final class MediaServer: @unchecked Sendable {
    private struct Route {
        var server: Server
        var location: Location
        var vtt: Bool
    }

    private let smb: SMBService
    private let queue = DispatchQueue(label: "dev.xyzlab.mountpoint.media-server")
    private var listener: NWListener?
    private var lanListener: NWListener?
    private var routes: [String: Route] = [:]
    private var reverse: [String: Location] = [:]
    private var images: [(id: String, data: Data)] = []
    private let token: String
    private(set) var port: UInt16 = 0
    private(set) var lanPort: UInt16 = 0
    private var lanHost: String?
    private let lock = NSLock()

    static let chunk: Int64 = 512 * 1024
    static let maxSubtitle: Int64 = 4 * 1024 * 1024
    static let maxImages = 4

    init(smb: SMBService) {
        self.smb = smb
        var bytes = [UInt8](repeating: 0, count: 24)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        token = bytes.map { String(format: "%02x", $0) }.joined()
    }

    private func listen(on host: NWEndpoint.Host) async throws -> NWListener {
        let params = NWParameters.tcp
        params.requiredLocalEndpoint = .hostPort(host: host, port: .any)
        params.allowLocalEndpointReuse = true
        let l = try NWListener(using: params)
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            let resumed = OSAllocatedUnfairLock(initialState: false)
            l.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    guard resumed.withLock({ let was = $0; $0 = true; return !was }) else { return }
                    cont.resume()
                case let .failed(error):
                    guard resumed.withLock({ let was = $0; $0 = true; return !was }) else { return }
                    cont.resume(throwing: error)
                default: break
                }
            }
            l.newConnectionHandler = { [weak self] c in self?.accept(c) }
            l.start(queue: queue)
        }
        return l
    }

    func start() async throws {
        if lock.withLock({ listener != nil && port != 0 }) { return }
        let l = try await listen(on: .ipv4(.loopback))
        lock.withLock {
            listener = l
            port = l.port?.rawValue ?? 0
        }
    }

    func startLAN() async throws -> Bool {
        if lock.withLock({ lanListener != nil && lanPort != 0 }) { return true }
        guard let ip = Self.wifiAddress(), let v4 = IPv4Address(ip) else { return false }
        let l = try await listen(on: .ipv4(v4))
        lock.withLock {
            lanListener = l
            lanPort = l.port?.rawValue ?? 0
            lanHost = ip
        }
        return true
    }

    func stop() {
        lock.withLock {
            listener?.cancel()
            listener = nil
            port = 0
            lanListener?.cancel()
            lanListener = nil
            lanPort = 0
            routes = [:]
            reverse = [:]
        }
    }

    func stopLAN() {
        lock.withLock {
            lanListener?.cancel()
            lanListener = nil
            lanPort = 0
            images.removeAll()
        }
    }

    private func register(_ server: Server, _ location: Location, vtt: Bool) -> (String, String) {
        let id = UUID().uuidString
        var name = location.name
        if vtt { name = (name as NSString).deletingPathExtension + ".vtt" }
        let encoded = name.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed.subtracting(CharacterSet(charactersIn: "/"))) ?? "file"
        lock.withLock { routes[id] = Route(server: server, location: location, vtt: vtt) }
        return (id, encoded)
    }

    func url(for server: Server, _ location: Location) async throws -> URL {
        try await start()
        let (id, name) = register(server, location, vtt: false)
        return URL(string: "http://127.0.0.1:\(lock.withLock { port })/\(token)/\(id)/\(name)")!
    }

    func lanURL(for server: Server, _ location: Location, vtt: Bool = false) async throws -> URL? {
        guard try await startLAN() else { return nil }
        let (id, name) = register(server, location, vtt: vtt)
        let (host, p) = lock.withLock { (lanHost ?? "", lanPort) }
        guard let url = URL(string: "http://\(host):\(p)/\(token)/\(id)/\(name)") else { return nil }
        lock.withLock { reverse[url.absoluteString] = location }
        return url
    }

    func lanURL(image: Data) async throws -> URL? {
        guard try await startLAN() else { return nil }
        let id = UUID().uuidString
        let (host, p) = lock.withLock {
            images.append((id, image))
            if images.count > Self.maxImages { images.removeFirst(images.count - Self.maxImages) }
            return (lanHost ?? "", lanPort)
        }
        return URL(string: "http://\(host):\(p)/\(token)/\(id)/cover")
    }

    func location(for url: String) -> Location? { lock.withLock { reverse[url] } }

    private func image(_ path: String) -> Data? {
        let parts = path.split(separator: "?").first.map { $0.split(separator: "/").map(String.init) } ?? []
        guard parts.count >= 2, parts[0] == token else { return nil }
        return lock.withLock { images.first { $0.id == parts[1] }?.data }
    }

    static func imageType(_ data: Data) -> String {
        if data.starts(with: [0x89, 0x50, 0x4E, 0x47]) { return "image/png" }
        if data.count > 11, data[data.startIndex + 8 ..< data.startIndex + 12].elementsEqual("WEBP".utf8) { return "image/webp" }
        return "image/jpeg"
    }

    private func route(_ path: String) -> Route? {
        let parts = path.split(separator: "?").first.map { $0.split(separator: "/").map(String.init) } ?? []
        guard parts.count >= 2, parts[0] == token else { return nil }
        return lock.withLock { routes[parts[1]] }
    }

    static func wifiAddress() -> String? {
        var head: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&head) == 0, let first = head else { return nil }
        defer { freeifaddrs(head) }
        var found: String?
        for ptr in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let ifa = ptr.pointee
            guard let addr = ifa.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET), String(cString: ifa.ifa_name) == "en0" else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                found = String(decoding: host.prefix { $0 != 0 }.map { UInt8(bitPattern: $0) }, as: UTF8.self)
                break
            }
        }
        return found
    }

    static func srtToVtt(_ srt: String) -> String {
        var body = srt.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
        if body.hasPrefix("\u{FEFF}") { body.removeFirst() }
        if body.hasPrefix("WEBVTT") { return body }
        body = body.replacingOccurrences(of: #"(\d{1,2}:\d{2}:\d{2}),(\d{3})"#, with: "$1.$2", options: .regularExpression)
        return "WEBVTT\n\n" + body.trimmingCharacters(in: .whitespacesAndNewlines) + "\n"
    }

    static let common = "Accept-Ranges: bytes\r\nAccess-Control-Allow-Origin: *\r\nCache-Control: no-store\r\ntransferMode.dlna.org: Streaming\r\ncontentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000\r\nConnection: close\r\n\r\n"

    static func mime(_ name: String) -> String {
        let ext = (name as NSString).pathExtension
        if ext.lowercased() == "mkv" { return "video/x-matroska" }
        return UTType(filenameExtension: ext)?.preferredMIMEType ?? "application/octet-stream"
    }

    private func accept(_ c: NWConnection) {
        c.start(queue: queue)
        receiveHead(c, buffer: Data())
    }

    private func receiveHead(_ c: NWConnection, buffer: Data) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 16 * 1024) { [weak self] data, _, done, error in
            guard let self, error == nil else { return c.cancel() }
            var buf = buffer
            if let data { buf.append(data) }
            if buf.range(of: Data("\r\n\r\n".utf8)) != nil {
                Task { await self.respond(c, HTTPRequest.parse(buf)) }
            } else if done || buf.count > 64 * 1024 {
                c.cancel()
            } else {
                self.receiveHead(c, buffer: buf)
            }
        }
    }

    private func send(_ c: NWConnection, _ data: Data) async -> Bool {
        await withCheckedContinuation { cont in
            c.send(content: data, completion: .contentProcessed { cont.resume(returning: $0 == nil) })
        }
    }

    private func status(_ c: NWConnection, _ code: Int, _ text: String) async {
        _ = await send(c, Data("HTTP/1.1 \(code) \(text)\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".utf8))
        c.cancel()
    }

    private func respond(_ c: NWConnection, _ request: HTTPRequest?) async {
        guard let request, request.method == "GET" || request.method == "HEAD" else { return await status(c, 405, "Method Not Allowed") }
        if let image = image(request.path) {
            let head = "HTTP/1.1 200 OK\r\nContent-Type: \(Self.imageType(image))\r\nContent-Length: \(image.count)\r\n\(Self.common)"
            guard await send(c, Data(head.utf8)), request.method == "GET" else { return c.cancel() }
            _ = await send(c, image)
            return c.cancel()
        }
        guard let route = route(request.path) else { return await status(c, 404, "Not Found") }
        let server = route.server, location = route.location
        if route.vtt {
            guard let data = try? await smb.data(server, location, limit: Self.maxSubtitle) else { return await status(c, 404, "Not Found") }
            let body = Data(Self.srtToVtt(String(data: data, encoding: .utf8) ?? String(decoding: data, as: UTF8.self)).utf8)
            let head = "HTTP/1.1 200 OK\r\nContent-Type: text/vtt; charset=utf-8\r\nContent-Length: \(body.count)\r\n\(Self.common)"
            guard await send(c, Data(head.utf8)), request.method == "GET" else { return c.cancel() }
            _ = await send(c, body)
            return c.cancel()
        }
        guard let size = try? await smb.size(server, location) else { return await status(c, 404, "Not Found") }
        guard let parsed = ByteRange.parse(request.headers["range"], size: size) else {
            _ = await send(c, Data("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */\(size)\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".utf8))
            return c.cancel()
        }
        let range = parsed ?? ByteRange(start: 0, end: max(0, size - 1))
        var head = parsed == nil ? "HTTP/1.1 200 OK\r\n" : "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes \(range.start)-\(range.end)/\(size)\r\n"
        head += "Content-Type: \(Self.mime(location.name))\r\nContent-Length: \(size == 0 ? 0 : range.length)\r\n\(Self.common)"
        guard await send(c, Data(head.utf8)), request.method == "GET", size > 0 else { return c.cancel() }
        var offset = range.start
        while offset <= range.end {
            let length = min(Self.chunk, range.end - offset + 1)
            guard let data = try? await smb.read(server, location, offset: offset, length: length), !data.isEmpty else { break }
            guard await send(c, data) else { break }
            offset += Int64(data.count)
        }
        c.cancel()
    }
}
