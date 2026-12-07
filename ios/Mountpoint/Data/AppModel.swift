import Foundation
import GRDB
import Observation

enum Status: Equatable, Sendable {
    case checking
    case online(address: String, space: Space?)
    case offline(String)
}

struct SearchState: Sendable {
    var query = ""
    var running = false
    var folders = 0
    var results: [(Location, RemoteFile)] = []
}

@MainActor
@Observable
final class AppModel {
    let db: DatabaseQueue
    let secrets: SecretStore
    let smb: SMBService
    let discovery = Discovery()
    let transfers: TransferManager
    let media: MediaServer
    let music: MusicPlayer
    let playOn: PlayOn
    @ObservationIgnored private var widgets: WidgetPublisher?
    var opened: OpenRequest?
    var showMusic = false
    var showPlayOn = false
    var incoming: [URL] = []
    var quickLook: URL?
    var preparing: String?
    var notice: String?
    var selection: FileSelection?
    var showInspector = true
    var regularWidth = false
    var showQueue = false
    var pendingFolder: Location?

    private(set) var servers: [Server] = []
    private(set) var favorites: [Favorite] = []
    private(set) var recents: [Recent] = []
    private(set) var playlists: [PlaylistRef] = []
    private(set) var favoriteSongs: [FavoriteSong] = []
    private(set) var localPlaylists: [LocalPlaylist] = []
    private(set) var books: [BookProgress] = []
    @ObservationIgnored var savedBookKey = ""
    private(set) var status: [String: Status] = [:]
    var search = SearchState()

    @ObservationIgnored private var observers: [AnyDatabaseCancellable] = []
    @ObservationIgnored private var searchTask: Task<Void, Never>?
    @ObservationIgnored var savedQueueKey = ""

    static let maxFolders = 2000

    init(db: DatabaseQueue, secrets: SecretStore) {
        self.db = db
        self.secrets = secrets
        self.smb = SMBService(secrets: secrets)
        self.transfers = TransferManager(smb: smb, db: db)
        self.media = MediaServer(smb: smb)
        self.music = MusicPlayer(smb: smb, server: media)
        self.playOn = PlayOn()
        playOn.attach = { [weak music] in music?.attach($0) }
        let publisher = WidgetPublisher(music: music, playOn: playOn)
        publisher.isFavorite = { [weak self] in
            guard let self, let current = self.music.current else { return (false, false) }
            return (self.isFavoriteSong(current), current.local == nil)
        }
        widgets = publisher
        music.onChange = { [weak publisher, weak self] in
            publisher?.changed()
            self?.rememberQueue()
            self?.rememberBook()
        }
        playOn.onChange = { [weak publisher] in publisher?.changed() }
        WidgetBridge.handler = { [weak self] command in await self?.handleWidget(command) }
        observe()
        restoreQueue()
    }

    static func live() -> AppModel {
        #if DEBUG
        if let target = ProcessInfo.processInfo.environment["MOUNTPOINT_UITEST_SERVER"] {
            if let accent = ProcessInfo.processInfo.environment["MOUNTPOINT_UITEST_ACCENT"] { AppGroup.defaults.set(accent, forKey: Prefs.accent) }
            let db = try! AppDatabase.open(at: nil)
            let parts = target.split(separator: ":")
            let model = AppModel(db: db, secrets: KeychainStore(service: "dev.xyzlab.mountpoint.uitests"))
            _ = try? model.save(Server(id: "uitest", name: ProcessInfo.processInfo.environment["MOUNTPOINT_UITEST_NAME"] ?? "Test NAS", host: String(parts[0]), port: Int(parts.last ?? "445") ?? 445, username: "tester"), password: "mountpoint-test")
            return model
        }
        #endif
        let db = (try? AppDatabase.open(at: AppDatabase.defaultURL)) ?? (try! AppDatabase.open(at: nil))
        return AppModel(db: db, secrets: KeychainStore())
    }

    private func observe() {
        observers.append(ValueObservation.tracking { try Server.order(Column("createdAt")).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.servers = $0 })
        observers.append(ValueObservation.tracking { try Favorite.order(Column("name").collating(.localizedCaseInsensitiveCompare)).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.favorites = $0 })
        observers.append(ValueObservation.tracking { try FavoriteSong.order(Column("addedAt").desc).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in
                self?.favoriteSongs = $0
                self?.widgets?.changed()
            })
        observers.append(ValueObservation.tracking { try BookProgress.order(Column("updatedAt").desc).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.books = $0 })
        observers.append(ValueObservation.tracking { try LocalPlaylist.order(Column("updatedAt").desc).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.localPlaylists = $0 })
        observers.append(ValueObservation.tracking { try PlaylistRef.order(Column("openedAt").desc).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.playlists = $0 })
        observers.append(ValueObservation.tracking { try Recent.order(Column("openedAt").desc).limit(100).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.recents = $0 })
    }

    func server(_ id: String) -> Server? { servers.first { $0.id == id } }

    func hasPassword(_ id: String) -> Bool { secrets.get(id) != nil }

    func refreshStatus() async {
        await withTaskGroup(of: Void.self) { group in
            for s in servers { group.addTask { await self.check(s) } }
        }
    }

    func check(_ server: Server) async {
        status[server.id] = .checking
        do {
            var space: Space?
            if server.share.isEmpty {
                if let first = try await smb.shares(server).first { space = try? await smb.space(server, share: first.name) }
            } else {
                space = try await smb.space(server, share: server.share)
            }
            let address = await smb.addressInUse(server.id) ?? server.host
            status[server.id] = .online(address: address, space: space)
        } catch {
            status[server.id] = .offline(SMBError.describe(error).message)
        }
    }

    func test(_ server: Server, password: String?) async -> Result<String, SMBError> {
        let secret = password ?? (server.id.isEmpty ? nil : secrets.get(server.id))
        do { return .success(try await smb.test(server, secret: secret)) } catch { return .failure(SMBError.describe(error)) }
    }

    @discardableResult
    func save(_ server: Server, password: String?) throws -> Server {
        var saved = server
        if saved.id.isEmpty { saved.id = UUID().uuidString }
        if saved.guest { secrets.remove(saved.id) } else if let password { try secrets.set(password, for: saved.id) }
        try db.write { try saved.save($0) }
        let id = saved.id
        Task {
            await smb.forget(id)
            await check(saved)
        }
        return saved
    }

    func delete(_ id: String) {
        for file in transfers.offline where file.serverId == id { transfers.removeOffline(file) }
        secrets.remove(id)
        _ = try? db.write { try Server.deleteOne($0, key: id) }
        status[id] = nil
        Task { await smb.forget(id) }
    }

    func shares(_ server: Server, password: String?) async -> Result<[ShareEntry], SMBError> {
        let secret = password ?? (server.id.isEmpty ? nil : secrets.get(server.id))
        do { return .success(try await smb.shares(server, secret: secret)) } catch { return .failure(SMBError.describe(error)) }
    }

    func shares(_ server: Server) async -> Result<[ShareEntry], SMBError> {
        do { return .success(try await smb.shares(server)) } catch { return .failure(SMBError.describe(error)) }
    }

    func list(_ server: Server, _ location: Location) async -> Result<[RemoteFile], SMBError> {
        do { return .success(try await smb.list(server, location)) } catch { return .failure(SMBError.describe(error)) }
    }

    func isFavorite(_ location: Location) -> Bool { favorites.contains { $0.location == location } }

    func toggleFavorite(_ location: Location) {
        _ = try? db.write { db in
            if try Favorite.filter(Column("serverId") == location.serverId && Column("share") == location.share && Column("path") == location.path).deleteAll(db) == 0 {
                var f = Favorite(id: nil, serverId: location.serverId, share: location.share, path: location.path, name: location.name)
                try f.insert(db)
            }
        }
    }

    func touch(_ location: Location, isDirectory: Bool) {
        _ = try? db.write { db in
            var r = try Recent.filter(Column("serverId") == location.serverId && Column("share") == location.share && Column("path") == location.path).fetchOne(db)
                ?? Recent(id: nil, serverId: location.serverId, share: location.share, path: location.path, name: location.name, isDirectory: isDirectory)
            r.openedAt = .now
            try r.save(db)
        }
    }

    func open(_ server: Server, _ location: Location, _ file: RemoteFile, siblings: [RemoteFile]) {
        touch(location, isDirectory: false)
        let folder = location.parent ?? location.with(path: "")
        switch file.kind {
        case .image, .video:
            opened = OpenRequest(server: server, location: location, file: file, siblings: siblings.isEmpty ? [file] : siblings)
        case .audio where (file.name as NSString).pathExtension.lowercased() == "m4b":
            openBook(server, location, file, siblings: siblings)
        case .audio:
            music.play(folder: folder, files: siblings.isEmpty ? [file] : siblings, start: file, server: server)
            if regularWidth { selection = nil } else { showMusic = true }
        default:
            preview(server, location, file)
        }
    }

    func handleWidget(_ command: WidgetCommand) async {
        defer { widgets?.flush() }
        switch command {
        case .toggle:
            if !music.active { restoreQueue() }
            if music.active { music.toggle() }
        case .next: if music.isBook { music.skipForward() } else { music.next() }
        case .previous: if music.isBook { music.skipBack() } else { music.previous() }
        case .shuffle: music.toggleShuffle()
        case .cycleRepeat: music.cycleRepeat()
        case let .jump(id): music.jump(id: id)
        case .favorite:
            if !music.active { restoreQueue() }
            toggleFavoriteSong(music.current)
        case let .output(id):
            if !playOn.outputs.contains(where: { $0.id == id }) {
                playOn.watch()
                try? await Task.sleep(for: .seconds(4))
                playOn.unwatch()
            }
            playOn.select(id)
        }
    }

    func openOffline(_ file: OfflineFile) {
        let url = URL(fileURLWithPath: file.localPath)
        guard FileManager.default.fileExists(atPath: url.path) else { return }
        let siblings = OfflineTree.siblings(transfers.offline, of: file).filter { FileManager.default.fileExists(atPath: $0.localPath) }
        let remote = siblings.map { RemoteFile(name: $0.name, path: $0.path, isDirectory: false, size: $0.size, modified: $0.modified, hidden: false) }
        let local = Dictionary(siblings.map { ($0.path, URL(fileURLWithPath: $0.localPath)) }, uniquingKeysWith: { a, _ in a })
        let server = self.server(file.serverId) ?? Server(id: file.serverId, name: "", host: "")
        let me = RemoteFile(name: file.name, path: file.path, isDirectory: false, size: file.size, modified: file.modified, hidden: false)
        switch me.kind {
        case .image, .video:
            opened = OpenRequest(server: server, location: file.location, file: me, siblings: remote, local: local)
        case .audio:
            music.play(folder: file.location.parent ?? file.location.with(path: ""), files: remote, start: me, server: server, local: local)
            showMusic = true
        default:
            quickLook = url
        }
    }

    private func preview(_ server: Server, _ location: Location, _ file: RemoteFile) {
        preparing = file.name
        Task {
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("preview", isDirectory: true)
            try? FileManager.default.removeItem(at: dir)
            try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let url = dir.appendingPathComponent(file.name)
            do {
                try await smb.download(server, location, to: url) { _ in }
                if preparing == file.name { quickLook = url }
            } catch {}
            preparing = nil
        }
    }

    func clearRecents() {
        _ = try? db.write { try Recent.deleteAll($0) }
    }

    func startSearch(_ server: Server, root: Location, query: String) {
        searchTask?.cancel()
        let q = query.trimmingCharacters(in: .whitespaces)
        guard !q.isEmpty else { search = SearchState(); return }
        search = SearchState(query: q, running: true)
        searchTask = Task {
            var queue = [root]
            var scanned = 0
            while !queue.isEmpty, !Task.isCancelled, scanned < Self.maxFolders {
                let folder = queue.removeFirst()
                scanned += 1
                let items = (try? await smb.list(server, folder)) ?? []
                guard !Task.isCancelled else { break }
                var hits: [(Location, RemoteFile)] = []
                for item in items {
                    var loc = folder
                    loc.path = item.path
                    if item.name.localizedCaseInsensitiveContains(q) { hits.append((loc, item)) }
                    if item.isDirectory, !item.hidden { queue.append(loc) }
                }
                search.results += hits
                search.folders = scanned
            }
            search.running = false
        }
    }

    func stopSearch() {
        searchTask?.cancel()
        search.running = false
    }

    func clearSearch() {
        searchTask?.cancel()
        search = SearchState()
    }
}
