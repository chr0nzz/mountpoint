import BackgroundTasks
import Foundation
import GRDB
import Observation
import Photos

struct Pick: Hashable, Sendable {
    var server: Server
    var location: Location
    var file: RemoteFile
}

enum TransferTarget: Hashable, Sendable {
    case photos, files, share, offline
    case copy(Server, Location)
    case upload(Server, Location)

    var verb: String {
        switch self {
        case .photos: "Saved to Photos"
        case .files: "Saved to Files"
        case .share: "Shared"
        case .offline: "Kept offline"
        case let .copy(server, _): "Copied to \(server.name)"
        case let .upload(server, _): "Uploaded to \(server.name)"
        }
    }

    var doing: String {
        switch self {
        case .photos: "Saving to Photos"
        case .files: "Preparing for Files"
        case .share: "Preparing to share"
        case .offline: "Keeping offline"
        case let .copy(server, _): "Copying to \(server.name)"
        case let .upload(server, _): "Uploading to \(server.name)"
        }
    }
}

enum JobState: Sendable { case queued, running, done, failed, cancelled }

struct TransferJob: Identifiable, Sendable {
    var id: String
    var title: String
    var target: TransferTarget
    var picks: [Pick]
    var sources: [URL] = []
    var state: JobState = .queued
    var bytes: Int64 = 0
    var total: Int64 = 0
    var files = 0
    var fileCount = 0
    var skipped = 0
    var message = ""

    var fraction: Double { total > 0 ? min(1, Double(bytes) / Double(total)) : 0 }
    var active: Bool { state == .queued || state == .running }
}

struct ExportRequest: Identifiable {
    enum Kind { case files, share }
    var id = UUID()
    var kind: Kind
    var urls: [URL]
}

enum TransferPlan {
    static let photoTypes: Set<String> = ["jpg", "jpeg", "png", "gif", "heic", "heif", "webp", "tif", "tiff", "dng", "avif"]
    static let videoTypes: Set<String> = ["mp4", "mov", "m4v"]

    static func title(_ picks: [Pick]) -> String {
        if picks.count == 1 { return picks[0].file.name }
        let kinds = Set(picks.map(\.file.kind))
        let noun = switch kinds {
        case [.image]: "photos"
        case [.video]: "videos"
        case [.audio]: "songs"
        case [.folder]: "folders"
        default: "items"
        }
        return "\(picks.count) \(noun)"
    }

    static func photoResource(_ name: String) -> PHAssetResourceType? {
        let ext = (name as NSString).pathExtension.lowercased()
        if photoTypes.contains(ext) { return .photo }
        if videoTypes.contains(ext) { return .video }
        return nil
    }

    static func offlineURL(root: URL, _ location: Location) -> URL {
        let parts = [location.serverId, location.share] + location.path.split(separator: "/").map(String.init)
        return parts.filter { !$0.isEmpty && $0 != "." && $0 != ".." }.reduce(root) { $0.appendingPathComponent($1, isDirectory: false) }
    }
}

@MainActor
@Observable
final class TransferManager {
    private(set) var jobs: [TransferJob] = []
    private(set) var history: [TransferRecord] = []
    private(set) var offline: [OfflineFile] = []
    var export: ExportRequest?

    @ObservationIgnored private let smb: SMBService
    @ObservationIgnored private let db: DatabaseQueue
    @ObservationIgnored private var queue: [String] = []
    @ObservationIgnored private var worker: Task<Void, Never>?
    @ObservationIgnored private var current: (id: String, task: Task<Void, Never>)?
    @ObservationIgnored private var observers: [AnyDatabaseCancellable] = []
    @ObservationIgnored private var background: [String: BGContinuedProcessingTask] = [:]
    @ObservationIgnored private var lastTick: [String: Date] = [:]

    static let taskPrefix = "dev.xyzlab.mountpoint.transfers."

    let offlineRoot: URL
    let tempRoot: URL

    init(smb: SMBService, db: DatabaseQueue, offlineRoot: URL? = nil, tempRoot: URL? = nil) {
        self.smb = smb
        self.db = db
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        self.offlineRoot = offlineRoot ?? support.appendingPathComponent("Offline", isDirectory: true)
        self.tempRoot = tempRoot ?? FileManager.default.temporaryDirectory.appendingPathComponent("Transfers", isDirectory: true)
        try? FileManager.default.createDirectory(at: self.offlineRoot, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var root = self.offlineRoot
        try? root.setResourceValues(values)
        observers.append(ValueObservation.tracking { try TransferRecord.order(Column("finishedAt").desc).limit(50).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.history = $0 })
        observers.append(ValueObservation.tracking { try OfflineFile.order(Column("savedAt").desc).fetchAll($0) }
            .start(in: db, scheduling: .immediate, onError: { _ in }) { [weak self] in self?.offline = $0 })
    }

    @discardableResult
    func enqueue(_ target: TransferTarget, _ picks: [Pick]) -> String? {
        guard !picks.isEmpty else { return nil }
        let id = UUID().uuidString
        let job = TransferJob(id: id, title: TransferPlan.title(picks), target: target, picks: picks)
        jobs.append(job)
        queue.append(id)
        startBackground(job)
        if worker == nil { worker = Task { await drain() } }
        return id
    }

    var changed: (location: Location, stamp: UUID)?

    func upload(_ server: Server, to folder: Location, files: [URL]) {
        guard !files.isEmpty else { return }
        let id = UUID().uuidString
        let title = files.count == 1 ? files[0].lastPathComponent : "\(files.count) files"
        let job = TransferJob(id: id, title: title, target: .upload(server, folder), picks: [], sources: files)
        jobs.append(job)
        queue.append(id)
        startBackground(job)
        if worker == nil { worker = Task { await drain() } }
    }

    private func runUpload(_ job: TransferJob, server: Server, folder: Location) async throws {
        let sizes = job.sources.map { url -> Int64 in
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            return Int64((try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0)
        }
        update(job.id) {
            $0.total = sizes.reduce(0, +)
            $0.fileCount = job.sources.count
        }
        var taken = Set(try await smb.list(server, folder, lane: "transfer").map { $0.name.lowercased() })
        var base: Int64 = 0
        for (url, size) in zip(job.sources, sizes) {
            try Task.checkCancellation()
            let name = RemotePath.uniqueName(FileNames.clean(url.lastPathComponent)) { taken.contains($0.lowercased()) }
            taken.insert(name.lowercased())
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard FileManager.default.isReadableFile(atPath: url.path) else { throw SMBError(message: "Could not read \(url.lastPathComponent). Share it again.") }
            try await smb.upload(server, from: url, to: try folder.child(name), progress: progress(job.id, base: base))
            base += size
            update(job.id) {
                $0.bytes = base
                $0.files += 1
            }
        }
        changed = (folder, UUID())
    }

    func cancel(_ id: String) {
        if current?.id == id { current?.task.cancel() } else if let i = jobs.firstIndex(where: { $0.id == id }) {
            jobs[i].state = .cancelled
            queue.removeAll { $0 == id }
            finish(jobs[i])
        }
    }

    func clearHistory() {
        _ = try? db.write { try TransferRecord.deleteAll($0) }
    }

    func removeOffline(_ file: OfflineFile) {
        let rootPath = offlineRoot.standardizedFileURL.path
        let url = URL(fileURLWithPath: file.localPath).standardizedFileURL
        if url.path.hasPrefix(rootPath + "/") {
            try? FileManager.default.removeItem(at: url)
            var dir = url.deletingLastPathComponent()
            while dir.path.hasPrefix(rootPath + "/"), (try? FileManager.default.contentsOfDirectory(atPath: dir.path))?.isEmpty == true {
                try? FileManager.default.removeItem(at: dir)
                dir = dir.deletingLastPathComponent()
            }
        }
        _ = try? db.write { try OfflineFile.deleteOne($0, key: file.id) }
    }

    func removeOffline(_ files: [OfflineFile]) {
        files.forEach { removeOffline($0) }
    }

    func removeOffline(path: String, in location: Location) {
        offline.filter { $0.serverId == location.serverId && $0.share == location.share && $0.path == path }.forEach { removeOffline($0) }
    }

    var uploadRoot: URL { FileManager.default.temporaryDirectory.appendingPathComponent("Uploads", isDirectory: true) }

    func clearTemp() {
        try? FileManager.default.removeItem(at: tempRoot)
    }

    private func update(_ id: String, _ change: (inout TransferJob) -> Void) {
        guard let i = jobs.firstIndex(where: { $0.id == id }) else { return }
        change(&jobs[i])
        if let task = background[id] {
            task.progress.totalUnitCount = 1000
            task.progress.completedUnitCount = Int64(jobs[i].fraction * 1000)
        }
    }

    private func job(_ id: String) -> TransferJob? { jobs.first { $0.id == id } }

    private func drain() async {
        while !queue.isEmpty {
            let id = queue.removeFirst()
            guard let job = job(id), job.state == .queued else { continue }
            let task = Task { await run(job) }
            current = (id, task)
            await task.value
            current = nil
        }
        worker = nil
    }

    private struct Planned: Sendable {
        var pick: Pick
        var location: Location
        var relative: String
        var file: RemoteFile
    }

    private func plan(_ job: TransferJob) async throws -> [Planned] {
        var out: [Planned] = []
        for pick in job.picks {
            if pick.file.isDirectory {
                for (rel, f) in try await smb.walk(pick.server, pick.location) {
                    out.append(Planned(pick: pick, location: pick.location.with(path: f.path), relative: pick.file.name + "/" + rel, file: f))
                }
            } else {
                out.append(Planned(pick: pick, location: pick.location, relative: pick.file.name, file: pick.file))
            }
        }
        return out
    }

    private func progress(_ id: String, base: Int64) -> @Sendable (Int64) -> Void {
        { [weak self] n in
            Task { @MainActor in
                guard let self else { return }
                let now = Date()
                if let last = self.lastTick[id], now.timeIntervalSince(last) < 0.15 { return }
                self.lastTick[id] = now
                self.update(id) { $0.bytes = base + n }
            }
        }
    }

    private func run(_ job: TransferJob) async {
        update(job.id) { $0.state = .running }
        do {
            if case let .upload(server, folder) = job.target {
                try await runUpload(job, server: server, folder: folder)
                update(job.id) {
                    $0.state = .done
                    $0.bytes = $0.total
                }
                if let done = self.job(job.id) { finish(done) }
                return
            }
            let planned = try await plan(job)
            let usable = job.target == .photos ? planned.filter { TransferPlan.photoResource($0.file.name) != nil } : planned
            update(job.id) {
                $0.total = usable.reduce(0) { $0 + $1.file.size }
                $0.fileCount = usable.count
                $0.skipped = planned.count - usable.count
            }
            if usable.isEmpty { throw SMBError(message: job.target == .photos ? "No photos or videos to save" : "Nothing to transfer") }
            if job.target == .photos {
                let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
                guard status == .authorized || status == .limited else { throw SMBError(message: "Mountpoint isn't allowed to add to Photos. Turn it on in Settings.") }
            }
            let staging = tempRoot.appendingPathComponent(job.id, isDirectory: true)
            try FileManager.default.createDirectory(at: staging, withIntermediateDirectories: true)
            var base: Int64 = 0
            for p in usable {
                try Task.checkCancellation()
                switch job.target {
                case .photos: try await toPhotos(p, staging: staging, id: job.id, base: base)
                case .files, .share: try await toStaging(p, staging: staging, id: job.id, base: base)
                case let .copy(server, folder): try await toServer(server, folder, p, staging: staging, id: job.id, base: base)
                case .offline: try await toOffline(p, id: job.id, base: base)
                case .upload: break
                }
                base += p.file.size
                update(job.id) {
                    $0.bytes = base
                    $0.files += 1
                }
            }
            switch job.target {
            case .files, .share:
                let tops = Set(usable.map { String($0.relative.split(separator: "/").first ?? "") })
                let urls = tops.sorted().map { staging.appendingPathComponent($0) }
                export = ExportRequest(kind: job.target == .files ? .files : .share, urls: urls)
            default:
                try? FileManager.default.removeItem(at: staging)
            }
            update(job.id) {
                $0.state = .done
                $0.bytes = $0.total
            }
        } catch is CancellationError {
            update(job.id) { $0.state = .cancelled }
        } catch {
            update(job.id) {
                $0.state = .failed
                $0.message = SMBError.describe(error).message
            }
        }
        if let done = self.job(job.id) { finish(done) }
    }

    private func finish(_ job: TransferJob) {
        let detail: String
        switch job.state {
        case .done: detail = job.target.verb + (job.skipped > 0 ? ", \(job.skipped) skipped" : "")
        case .cancelled: detail = "Cancelled"
        default: detail = job.message
        }
        _ = try? db.write { try TransferRecord(id: job.id, title: job.title, detail: detail, ok: job.state == .done, bytes: job.bytes).save($0) }
        jobs.removeAll { $0.id == job.id }
        lastTick[job.id] = nil
        if let task = background.removeValue(forKey: job.id) { task.setTaskCompleted(success: job.state == .done) }
        if job.target != .files, job.target != .share {
            try? FileManager.default.removeItem(at: tempRoot.appendingPathComponent(job.id))
        }
        if case .upload = job.target {
            for url in job.sources where url.path.hasPrefix(uploadRoot.path) || url.path.contains("/Inbox/") {
                try? FileManager.default.removeItem(at: url)
            }
        }
    }

    private func toStaging(_ p: Planned, staging: URL, id: String, base: Int64) async throws {
        let dest = p.relative.split(separator: "/").map(String.init).reduce(staging) { $0.appendingPathComponent($1) }
        try FileManager.default.createDirectory(at: dest.deletingLastPathComponent(), withIntermediateDirectories: true)
        try await smb.download(p.pick.server, p.location, to: dest, progress: progress(id, base: base))
    }

    private func toPhotos(_ p: Planned, staging: URL, id: String, base: Int64) async throws {
        let dest = staging.appendingPathComponent(UUID().uuidString + "." + (p.file.name as NSString).pathExtension)
        try await smb.download(p.pick.server, p.location, to: dest, progress: progress(id, base: base))
        guard let type = TransferPlan.photoResource(p.file.name) else { return }
        try await Self.addToPhotos(dest, type: type, name: p.file.name)
    }

    nonisolated private static func addToPhotos(_ url: URL, type: PHAssetResourceType, name: String) async throws {
        try await PHPhotoLibrary.shared().performChanges {
            let options = PHAssetResourceCreationOptions()
            options.originalFilename = name
            options.shouldMoveFile = true
            PHAssetCreationRequest.forAsset().addResource(with: type, fileURL: url, options: options)
        }
    }

    private func toServer(_ server: Server, _ folder: Location, _ p: Planned, staging: URL, id: String, base: Int64) async throws {
        let relDir = p.relative.split(separator: "/").dropLast().map(String.init)
        var target = folder
        for part in relDir { target = try target.child(part) }
        if !relDir.isEmpty { try await smb.mkdirs(server, target) }
        let taken = Set(try await smb.list(server, target, lane: "transfer").map(\.name))
        let name = RemotePath.uniqueName(p.file.name) { taken.contains($0) }
        let temp = staging.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: temp) }
        let half = progress(id, base: base)
        let size = p.file.size
        try await smb.download(p.pick.server, p.location, to: temp) { half($0 / 2) }
        try await smb.upload(server, from: temp, to: try target.child(name)) { half(size / 2 + $0 / 2) }
    }

    private func toOffline(_ p: Planned, id: String, base: Int64) async throws {
        let dest = TransferPlan.offlineURL(root: offlineRoot, p.location)
        try FileManager.default.createDirectory(at: dest.deletingLastPathComponent(), withIntermediateDirectories: true)
        let part = dest.appendingPathExtension("part")
        defer { try? FileManager.default.removeItem(at: part) }
        try await smb.download(p.pick.server, p.location, to: part, progress: progress(id, base: base))
        try? FileManager.default.removeItem(at: dest)
        try FileManager.default.moveItem(at: part, to: dest)
        let loc = p.location
        try await db.write { db in
            var row = try OfflineFile.filter(Column("serverId") == loc.serverId && Column("share") == loc.share && Column("path") == loc.path).fetchOne(db)
                ?? OfflineFile(id: nil, serverId: loc.serverId, share: loc.share, path: loc.path, name: p.file.name, size: p.file.size, modified: p.file.modified, localPath: dest.path)
            row.size = p.file.size
            row.modified = p.file.modified
            row.localPath = dest.path
            row.savedAt = .now
            let picked = p.pick.location.path
            if let r = row.root, r.isEmpty || picked == r || picked.hasPrefix(r + "/") {} else { row.root = picked }
            try row.save(db)
        }
    }

    private func startBackground(_ job: TransferJob) {
        let identifier = Self.taskPrefix + job.id
        let registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: nil) { [weak self] task in
            guard let task = task as? BGContinuedProcessingTask else { return task.setTaskCompleted(success: false) }
            Task { @MainActor in
                guard let self, self.job(job.id) != nil else { return task.setTaskCompleted(success: true) }
                self.background[job.id] = task
                task.expirationHandler = { [weak self] in Task { @MainActor in self?.cancel(job.id) } }
                self.update(job.id) { _ in }
            }
        }
        guard registered else { return }
        let request = BGContinuedProcessingTaskRequest(identifier: identifier, title: job.title, subtitle: job.target.doing)
        request.strategy = .queue
        try? BGTaskScheduler.shared.submit(request)
    }
}
