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
    private let smb: SMBService
    private let queue = DispatchQueue(label: "dev.xyzlab.mountpoint.media-server")
    private var listener: NWListener?
    private var routes: [String: (Server, Location)] = [:]
    private let token: String
    private(set) var port: UInt16 = 0
    private let lock = NSLock()

    static let chunk: Int64 = 512 * 1024

    init(smb: SMBService) {
        self.smb = smb
        var bytes = [UInt8](repeating: 0, count: 24)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        token = bytes.map { String(format: "%02x", $0) }.joined()
    }

    func start() async throws {
        if lock.withLock({ listener != nil && port != 0 }) { return }
        let params = NWParameters.tcp
        params.requiredLocalEndpoint = .hostPort(host: .ipv4(.loopback), port: .any)
        params.allowLocalEndpointReuse = true
        let l = try NWListener(using: params)
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            let resumed = OSAllocatedUnfairLock(initialState: false)
            l.stateUpdateHandler = { [weak self] state in
                switch state {
                case .ready:
                    guard resumed.withLock({ let was = $0; $0 = true; return !was }) else { return }
                    self?.lock.withLock { self?.port = l.port?.rawValue ?? 0 }
                    cont.resume()
                case let .failed(error):
                    guard resumed.withLock({ let was = $0; $0 = true; return !was }) else { return }
                    cont.resume(throwing: error)
                default: break
                }
            }
            l.newConnectionHandler = { [weak self] c in self?.accept(c) }
            l.start(queue: queue)
            lock.withLock { listener = l }
        }
    }

    func stop() {
        lock.withLock {
            listener?.cancel()
            listener = nil
            port = 0
            routes = [:]
        }
    }

    func url(for server: Server, _ location: Location) async throws -> URL {
        try await start()
        let id = UUID().uuidString
        let name = location.name.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed.subtracting(CharacterSet(charactersIn: "/"))) ?? "file"
        let port = lock.withLock {
            routes[id] = (server, location)
            return self.port
        }
        return URL(string: "http://127.0.0.1:\(port)/\(token)/\(id)/\(name)")!
    }

    private func route(_ path: String) -> (Server, Location)? {
        let parts = path.split(separator: "/").map(String.init)
        guard parts.count >= 2, parts[0] == token else { return nil }
        return lock.withLock { routes[parts[1]] }
    }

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
        guard let (server, location) = route(request.path) else { return await status(c, 404, "Not Found") }
        guard let size = try? await smb.size(server, location) else { return await status(c, 404, "Not Found") }
        guard let parsed = ByteRange.parse(request.headers["range"], size: size) else {
            _ = await send(c, Data("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */\(size)\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".utf8))
            return c.cancel()
        }
        let range = parsed ?? ByteRange(start: 0, end: max(0, size - 1))
        var head = parsed == nil ? "HTTP/1.1 200 OK\r\n" : "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes \(range.start)-\(range.end)/\(size)\r\n"
        head += "Content-Type: \(Self.mime(location.name))\r\nContent-Length: \(size == 0 ? 0 : range.length)\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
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
