import AMSMB2
import Foundation

struct ShareEntry: Hashable, Identifiable, Sendable {
    var name: String
    var remark: String
    var id: String { name }
}

struct Space: Hashable, Sendable {
    var total: Int64
    var free: Int64
    var used: Int64 { max(0, total - free) }
    var fraction: Double { total > 0 ? Double(used) / Double(total) : 0 }
}

struct SMBError: LocalizedError, Equatable {
    var message: String
    var errorDescription: String? { message }

    static func describe(_ error: Error?) -> SMBError {
        if let e = error as? SMBError { return e }
        guard let error else { return SMBError(message: "Could not connect") }
        let ns = error as NSError
        if ns.domain == NSPOSIXErrorDomain, let code = POSIXErrorCode(rawValue: Int32(ns.code)) {
            switch code {
            case .EACCES, .EPERM: return SMBError(message: ns.localizedDescription.lowercased().contains("logon") ? "Wrong username or password" : "Access denied")
            case .ENOENT: return SMBError(message: "Not found")
            case .ENODEV, .ENXIO: return SMBError(message: "Share not found")
            case .ETIMEDOUT: return SMBError(message: "Server did not answer")
            case .ECONNREFUSED: return SMBError(message: "Connection refused")
            case .EHOSTUNREACH, .ENETUNREACH, .EHOSTDOWN: return SMBError(message: "Server not reachable")
            default: break
            }
        }
        let text = String(describing: error) + " " + ns.localizedDescription
        if text.contains("LOGON_FAILURE") || text.lowercased().contains("logon failure") { return SMBError(message: "Wrong username or password") }
        if text.contains("BAD_NETWORK_NAME") { return SMBError(message: "Share not found") }
        if text.contains("ACCESS_DENIED") { return SMBError(message: "Access denied") }
        if text.lowercased().contains("resolve") || text.contains("getaddrinfo") { return SMBError(message: "Address not found") }
        return SMBError(message: "Could not connect")
    }
}

enum AddressOrder {
    static func candidates(_ addresses: [String], preferred: String?) -> [String] {
        guard let preferred, addresses.contains(preferred) else { return addresses }
        return [preferred] + addresses.filter { $0 != preferred }
    }
}

actor SMBService {
    private let secrets: SecretStore
    private let connectTimeout: TimeInterval
    private var managers: [String: SMB2Manager] = [:]
    private var preferred: [String: String] = [:]

    init(secrets: SecretStore, connectTimeout: TimeInterval = 6) {
        self.secrets = secrets
        self.connectTimeout = connectTimeout
    }

    func addressInUse(_ serverId: String) -> String? { preferred[serverId] }

    private func credential(_ server: Server, secret: String?) -> URLCredential? {
        server.guest ? nil
            : URLCredential(user: server.username.trimmingCharacters(in: .whitespaces), password: secret ?? "", persistence: .forSession)
    }

    private func url(_ address: String, port: Int) -> URL? {
        let host = address.contains(":") && !address.hasPrefix("[") ? "[\(address)]" : address
        return URL(string: "smb://\(host):\(port)")
    }

    private func attempt<T: Sendable>(_ server: Server, secret: String?, _ body: (SMB2Manager) async throws -> T) async throws -> (T, String, SMB2Manager) {
        var last: Error?
        for address in AddressOrder.candidates(server.addresses, preferred: preferred[server.id]) {
            guard let url = url(address, port: server.port),
                  let manager = SMB2Manager(url: url, domain: server.domain, credential: credential(server, secret: secret)) else { continue }
            manager.timeout = connectTimeout
            do {
                let value = try await body(manager)
                manager.timeout = 60
                return (value, address, manager)
            } catch {
                last = error
                try? await manager.disconnectShare()
            }
        }
        throw SMBError.describe(last)
    }

    private func manager(_ server: Server, share: String, lane: String = "browse") async throws -> SMB2Manager {
        let key = server.id + "/" + share + "#" + lane
        if let m = managers[key] { return m }
        let (_, address, m) = try await attempt(server, secret: secrets.get(server.id)) { m in
            try await m.connectShare(name: share, encrypted: server.encrypt)
        }
        preferred[server.id] = address
        managers[key] = m
        return m
    }

    private func retrying<T: Sendable>(_ server: Server, share: String, lane: String = "browse", _ body: (SMB2Manager) async throws -> T) async throws -> T {
        do {
            return try await body(try await manager(server, share: share, lane: lane))
        } catch let e as SMBError {
            throw e
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            drop(server.id, share: share, lane: lane)
            do {
                return try await body(try await manager(server, share: share, lane: lane))
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                drop(server.id, share: share, lane: lane)
                throw SMBError.describe(error)
            }
        }
    }

    func test(_ server: Server, secret: String?) async throws -> String {
        let (_, address, m) = try await attempt(server, secret: secret) { m in
            if server.share.isEmpty {
                _ = try await m.listShares()
            } else {
                try await m.connectShare(name: server.share, encrypted: server.encrypt)
            }
        }
        try? await m.disconnectShare()
        return address
    }

    func shares(_ server: Server) async throws -> [ShareEntry] {
        try await shares(server, secret: secrets.get(server.id))
    }

    func shares(_ server: Server, secret: String?) async throws -> [ShareEntry] {
        let (list, address, _) = try await attempt(server, secret: secret) { m in
            try await m.listShares()
        }
        if !server.id.isEmpty { preferred[server.id] = address }
        return list
            .filter { !$0.name.hasSuffix("$") }
            .map { ShareEntry(name: $0.name, remark: $0.comment) }
            .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }

    func list(_ server: Server, _ location: Location, lane: String = "browse") async throws -> [RemoteFile] {
        try await retrying(server, share: location.share, lane: lane) { m in
            let items = try await m.contentsOfDirectory(atPath: location.path)
            return items.compactMap { item -> RemoteFile? in
                guard let name = item[.nameKey] as? String, name != ".", name != "..",
                      let path = try? RemotePath.join(location.path, name) else { return nil }
                return RemoteFile(
                    name: name,
                    path: path,
                    isDirectory: (item[.isDirectoryKey] as? Bool) ?? false,
                    size: (item[.fileSizeKey] as? NSNumber)?.int64Value ?? 0,
                    modified: (item[.contentModificationDateKey] as? Date) ?? .distantPast,
                    hidden: ((item[.isHiddenKey] as? Bool) ?? false) || name.hasPrefix(".")
                )
            }
        }
    }

    func space(_ server: Server, share: String) async throws -> Space {
        try await retrying(server, share: share) { m in
            let attrs = try await m.attributesOfFileSystem(forPath: "/")
            return Space(
                total: (attrs[.systemSize] as? NSNumber)?.int64Value ?? 0,
                free: (attrs[.systemFreeSize] as? NSNumber)?.int64Value ?? 0
            )
        }
    }

    func data(_ server: Server, _ location: Location, limit: Int64) async throws -> Data {
        try await retrying(server, share: location.share, lane: "thumbs") { m in
            let attrs = try await m.attributesOfItem(atPath: location.path)
            let size = (attrs[.fileSizeKey] as? NSNumber)?.int64Value ?? 0
            guard size <= limit else { throw SMBError(message: "File is too large") }
            var out = Data()
            for try await chunk in m.contents(atPath: location.path, range: 0..<UInt64(size)) { out.append(chunk) }
            return out
        }
    }

    func size(_ server: Server, _ location: Location) async throws -> Int64 {
        try await retrying(server, share: location.share, lane: "media") { m in
            let attrs = try await m.attributesOfItem(atPath: location.path)
            return (attrs[.fileSizeKey] as? NSNumber)?.int64Value ?? 0
        }
    }

    func read(_ server: Server, _ location: Location, offset: Int64, length: Int64) async throws -> Data {
        try await retrying(server, share: location.share, lane: "media") { m in
            var out = Data()
            for try await chunk in m.contents(atPath: location.path, range: UInt64(offset)..<UInt64(offset + length)) { out.append(chunk) }
            return out
        }
    }

    func walk(_ server: Server, _ root: Location, includeHidden: Bool = false, limit: Int = 20_000) async throws -> [(String, RemoteFile)] {
        var out: [(String, RemoteFile)] = []
        var queue: [(String, String)] = [(root.path, "")]
        while !queue.isEmpty {
            try Task.checkCancellation()
            let (path, relative) = queue.removeFirst()
            for f in try await list(server, root.with(path: path), lane: "transfer") {
                if f.hidden && !includeHidden { continue }
                let rel = relative.isEmpty ? f.name : relative + "/" + f.name
                if f.isDirectory { queue.append((f.path, rel)) } else { out.append((rel, f)) }
                if out.count >= limit { throw SMBError(message: "Too many files, over \(limit)") }
            }
        }
        return out
    }

    func download(_ server: Server, _ location: Location, to url: URL, progress: @escaping @Sendable (Int64) -> Void) async throws {
        try await retrying(server, share: location.share, lane: "transfer") { m in
            try? FileManager.default.removeItem(at: url)
            try await m.downloadItem(atPath: location.path, to: url) { bytes, _ in
                progress(bytes)
                return !Task.isCancelled
            }
        }
        try Task.checkCancellation()
    }

    func upload(_ server: Server, from url: URL, to location: Location, progress: @escaping @Sendable (Int64) -> Void) async throws {
        do {
            try await retrying(server, share: location.share, lane: "transfer") { m in
                try await m.uploadItem(at: url, toPath: location.path) { bytes in
                    progress(bytes)
                    return !Task.isCancelled
                }
            }
            try Task.checkCancellation()
        } catch {
            try? await delete(server, location)
            throw error
        }
    }

    func write(_ server: Server, _ location: Location, data: Data) async throws {
        try await retrying(server, share: location.share) { m in
            try await m.write(data: data, toPath: location.path, progress: { _ in true })
        }
    }

    func exists(_ server: Server, _ location: Location) async throws -> Bool {
        try await retrying(server, share: location.share, lane: "transfer") { m in
            do {
                _ = try await m.attributesOfItem(atPath: location.path)
                return true
            } catch {
                let ns = error as NSError
                if ns.domain == NSPOSIXErrorDomain, ns.code == Int(POSIXErrorCode.ENOENT.rawValue) { return false }
                throw error
            }
        }
    }

    func mkdirs(_ server: Server, _ location: Location) async throws {
        var path = ""
        for part in location.path.split(separator: "/") {
            path = try RemotePath.join(path, String(part))
            let current = location.with(path: path)
            if try await exists(server, current) { continue }
            try await retrying(server, share: location.share, lane: "transfer") { m in try await m.createDirectory(atPath: current.path) }
        }
    }

    func createFolder(_ server: Server, in parent: Location, name: String) async throws -> Location {
        if let problem = FileNames.problem(name) { throw SMBError(message: problem) }
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        let target = try parent.child(trimmed)
        if try await exists(server, target) { throw SMBError(message: "Something called \(trimmed) is already here") }
        try await retrying(server, share: parent.share, lane: "transfer") { m in try await m.createDirectory(atPath: target.path) }
        return target
    }

    func rename(_ server: Server, _ location: Location, to name: String) async throws -> Location {
        if let problem = FileNames.problem(name) { throw SMBError(message: problem) }
        guard let parent = location.parent else { throw SMBError(message: "A share can't be renamed") }
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        let target = try parent.child(trimmed)
        if target.path == location.path { return location }
        if target.path.lowercased() != location.path.lowercased(), try await exists(server, target) {
            throw SMBError(message: "Something called \(trimmed) is already here")
        }
        try await retrying(server, share: location.share, lane: "transfer") { m in try await m.moveItem(atPath: location.path, toPath: target.path) }
        return target
    }

    func delete(_ server: Server, _ location: Location) async throws {
        try await retrying(server, share: location.share, lane: "transfer") { m in try await m.removeItem(atPath: location.path) }
    }

    func drop(_ serverId: String, share: String, lane: String = "browse") {
        if let m = managers.removeValue(forKey: serverId + "/" + share + "#" + lane) {
            Task { try? await m.disconnectShare() }
        }
    }

    func forget(_ serverId: String) {
        for key in managers.keys where key.hasPrefix(serverId + "/") {
            if let m = managers.removeValue(forKey: key) { Task { try? await m.disconnectShare() } }
        }
        preferred[serverId] = nil
    }

    func closeAll() {
        for m in managers.values { Task { try? await m.disconnectShare() } }
        managers.removeAll()
    }
}
