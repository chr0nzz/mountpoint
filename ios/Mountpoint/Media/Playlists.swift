import Foundation
import GRDB

struct PlaylistSong: Identifiable, Hashable, Sendable {
    let id = UUID()
    var entry: M3UEntry
    var location: Location?
    var file: RemoteFile?

    var found: Bool { file != nil }
    var title: String { entry.title ?? MediaNames.title(location?.name ?? (entry.path as NSString).lastPathComponent) }
}

struct PlaylistDoc: Sendable {
    var server: Server
    var location: Location
    var songs: [PlaylistSong]
    var folders: [String: [RemoteFile]] = [:]

    var name: String { (location.name as NSString).deletingPathExtension }
}

extension AppModel {
    func notify(_ text: String) {
        notice = text
        let shown = text
        Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(2.5))
            if self?.notice == shown { self?.notice = nil }
        }
    }

    func openPlaylist(_ server: Server, _ location: Location) async throws -> PlaylistDoc {
        let data: Data
        do {
            data = try await smb.data(server, location, limit: 8 * 1024 * 1024)
        } catch {
            if (try? await smb.exists(server, location)) == false {
                forgetPlaylist(location)
                throw SMBError(message: "This playlist was moved or deleted")
            }
            throw error
        }
        let entries = M3U.parse(M3U.decode(data))
        let resolved = entries.map { ($0, M3U.resolve(playlist: location.path, entry: $0.path)) }
        let dirs = Set(resolved.compactMap { $0.1.map { ($0 as NSString).deletingLastPathComponent } })
        var folders: [String: [RemoteFile]] = [:]
        await withTaskGroup(of: (String, [RemoteFile]).self) { group in
            for dir in dirs {
                group.addTask { [smb] in (dir.lowercased(), (try? await smb.list(server, location.with(path: dir))) ?? []) }
            }
            for await (key, files) in group { folders[key] = files }
        }
        let songs = resolved.map { entry, path -> PlaylistSong in
            let file = path.flatMap { p in folders[(p as NSString).deletingLastPathComponent.lowercased()]?.first { !$0.isDirectory && $0.path.caseInsensitiveCompare(p) == .orderedSame } }
            return PlaylistSong(entry: entry, location: path.map { location.with(path: file?.path ?? $0) }, file: file)
        }
        rememberPlaylist(location, count: songs.count)
        return PlaylistDoc(server: server, location: location, songs: songs, folders: folders)
    }

    func tracks(_ doc: PlaylistDoc) -> [(song: Int, track: Track)] {
        doc.songs.enumerated().compactMap { i, s -> (song: Int, track: Track)? in
            guard let file = s.file else { return nil }
            let dir = (file.path as NSString).deletingLastPathComponent
            let folder = doc.location.with(path: dir)
            let cover = MediaNames.cover(doc.folders[dir.lowercased()] ?? [])
            var title = s.entry.title
            if let t = title, let dash = t.range(of: " - ") { title = String(t[dash.upperBound...]) }
            return (song: i, track: Track(server: doc.server, location: doc.location.with(path: file.path), file: file, cover: cover, folderName: folder.name, title: title))
        }
    }

    func playPlaylist(_ doc: PlaylistDoc, from song: Int = 0, shuffled: Bool = false) {
        let list = tracks(doc)
        guard !list.isEmpty else { notify("None of these songs were found"); return }
        let start = list.firstIndex { $0.song >= song } ?? 0
        music.play(tracks: list.map(\.track), start: start, shuffled: shuffled)
        if regularWidth { selection = nil } else { showMusic = true }
    }

    func enqueuePlaylist(_ doc: PlaylistDoc, next: Bool) {
        let list = tracks(doc).map(\.track)
        guard !list.isEmpty else { notify("None of these songs were found"); return }
        music.enqueue(list, next: next)
        notify(next ? "Playing next: \(doc.name)" : "Added to queue: \(doc.name)")
    }

    func savePlaylist(_ doc: PlaylistDoc, songs: [PlaylistSong]) async throws -> PlaylistDoc {
        let entries = songs.map { s -> M3UEntry in
            guard let l = s.location else { return s.entry }
            var e = s.entry
            e.path = M3U.relative(playlist: doc.location.path, target: l.path)
            return e
        }
        try await smb.write(doc.server, doc.location, data: Data(M3U.write(entries).utf8))
        rememberPlaylist(doc.location, count: songs.count)
        var copy = doc
        copy.songs = songs
        return copy
    }

    func createPlaylist(_ server: Server, in folder: Location, name: String, tracks: [Track]) async throws -> Location {
        let clean = Self.playlistName(name)
        if let problem = FileNames.problem(clean) { throw SMBError(message: problem) }
        let target = try folder.child(clean + ".m3u8")
        if (try? await smb.exists(server, target)) == true { throw SMBError(message: "A file with that name is already there") }
        let entries = await self.entries(for: target, tracks: tracks)
        try await smb.write(server, target, data: Data(M3U.write(entries).utf8))
        rememberPlaylist(target, count: entries.count)
        notify(entries.count < tracks.count ? "Saved \(clean). \(tracks.count - entries.count) songs from other shares were left out" : "Saved \(clean)")
        return target
    }

    func addToPlaylist(_ ref: PlaylistRef, tracks: [Track]) {
        guard let server = server(ref.serverId) else { notify("That server was removed"); return }
        Task {
            do {
                let existing = (try? await smb.data(server, ref.location, limit: 8 * 1024 * 1024)).map { M3U.parse(M3U.decode($0)) } ?? []
                let added = await entries(for: ref.location, tracks: tracks)
                try await smb.write(server, ref.location, data: Data(M3U.write(existing + added).utf8))
                rememberPlaylist(ref.location, count: existing.count + added.count)
                if added.isEmpty { notify("Those songs are on another share") }
                else if added.count < tracks.count { notify("Added \(added.count) to \(ref.name). Songs from other shares were left out") }
                else { notify("Added to \(ref.name)") }
            } catch {
                notify(SMBError.describe(error).message)
            }
        }
    }

    func renamePlaylist(_ doc: PlaylistDoc, to name: String) async throws -> Location {
        let clean = Self.playlistName(name)
        if let problem = FileNames.problem(clean) { throw SMBError(message: problem) }
        let ext = (doc.location.name as NSString).pathExtension
        let moved = try await smb.rename(doc.server, doc.location, to: clean + "." + (ext.isEmpty ? "m3u8" : ext))
        forgetPlaylist(doc.location)
        return moved
    }

    func forgetPlaylist(_ location: Location) {
        _ = try? db.write { db in
            try PlaylistRef.filter(Column("serverId") == location.serverId && Column("share") == location.share && Column("path") == location.path).deleteAll(db)
        }
    }

    func accepts(_ track: Track, in location: Location) -> Bool {
        track.local == nil && track.location.serverId == location.serverId && track.location.share.caseInsensitiveCompare(location.share) == .orderedSame
    }

    func songs(_ picks: [Pick]) async throws -> [Track] {
        var out: [Track] = []
        var listings: [Location: [RemoteFile]] = [:]
        for p in picks {
            switch p.file.kind {
            case .folder:
                let all = try await smb.walk(p.server, p.location).map { $0.1 }
                let groups = Dictionary(grouping: all) { ($0.path as NSString).deletingLastPathComponent }
                for dir in groups.keys.sorted(by: { $0.localizedStandardCompare($1) == .orderedAscending }) {
                    let files = groups[dir] ?? []
                    let folder = p.location.with(path: dir)
                    let cover = MediaNames.cover(files)
                    out += files.filter { $0.kind == .audio }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }.map {
                        Track(server: p.server, location: p.location.with(path: $0.path), file: $0, cover: cover, folderName: folder.name)
                    }
                }
            case .audio:
                let folder = p.location.parent ?? p.location.with(path: "")
                if listings[folder] == nil { listings[folder] = (try? await smb.list(p.server, folder)) ?? [] }
                out.append(Track(server: p.server, location: p.location, file: p.file, cover: MediaNames.cover(listings[folder] ?? []), folderName: folder.name))
            case .playlist:
                out += tracks(try await openPlaylist(p.server, p.location)).map(\.track)
            default:
                continue
            }
        }
        return out
    }

    func enqueue(_ picks: [Pick], next: Bool) {
        Task {
            do {
                let tracks = try await songs(picks)
                guard !tracks.isEmpty else { notify("No songs in that"); return }
                music.enqueue(tracks, next: next)
                let what = tracks.count == 1 ? tracks[0].label : "\(tracks.count) songs"
                notify(next ? "Playing next: \(what)" : "Added to queue: \(what)")
            } catch {
                notify(SMBError.describe(error).message)
            }
        }
    }

    private func entries(for playlist: Location, tracks: [Track]) async -> [M3UEntry] {
        var out: [M3UEntry] = []
        for t in tracks where accepts(t, in: playlist) {
            let title = await entryTitle(t)
            out.append(M3UEntry(path: M3U.relative(playlist: playlist.path, target: t.location.path), title: title))
        }
        return out
    }

    private func entryTitle(_ t: Track) async -> String {
        if music.current?.id == t.id, !music.title.isEmpty {
            return music.artist.isEmpty ? music.title : "\(music.artist) - \(music.title)"
        }
        return t.label
    }

    private func rememberPlaylist(_ location: Location, count: Int) {
        let ref = PlaylistRef(serverId: location.serverId, share: location.share, path: location.path, name: (location.name as NSString).deletingPathExtension, count: count)
        _ = try? db.write { try ref.save($0) }
    }

    static func playlistName(_ name: String) -> String {
        var n = name.trimmingCharacters(in: .whitespaces)
        for ext in [".m3u8", ".m3u"] where n.lowercased().hasSuffix(ext) { n = String(n.dropLast(ext.count)) }
        return n
    }
}

extension AppModel {
    func isFavoriteSong(_ track: Track?) -> Bool {
        guard let track, track.local == nil else { return false }
        return favoriteSongs.contains { $0.location == track.location }
    }

    func toggleFavoriteSong(_ track: Track?) {
        guard let track, track.local == nil else { notify("Only songs on a server can be favorites"); return }
        let current = music.current?.id == track.id
        let song = FavoriteSong(
            serverId: track.location.serverId, share: track.location.share, path: track.location.path,
            title: current && !music.title.isEmpty ? music.title : track.label,
            artist: current ? music.artist : "",
            album: track.folderName, cover: track.cover?.path, size: track.file.size
        )
        let on = isFavoriteSong(track)
        _ = try? db.write { db in
            if on { try FavoriteSong.deleteOne(db, key: ["serverId": song.serverId, "share": song.share, "path": song.path]) } else { try song.save(db) }
        }
    }

    func favorite(_ picks: [Pick]) {
        Task {
            let tracks = (try? await songs(picks.filter { $0.file.kind == .audio })) ?? []
            _ = try? await db.write { db in
                for t in tracks {
                    try FavoriteSong(serverId: t.location.serverId, share: t.location.share, path: t.location.path, title: t.label, album: t.folderName, cover: t.cover?.path, size: t.file.size).save(db)
                }
            }
            if !tracks.isEmpty { notify(tracks.count == 1 ? "Added to Favorite Songs" : "Added \(tracks.count) Favorite Songs") }
        }
    }

    func favoriteTracks(_ list: [FavoriteSong]) -> [Track] {
        list.compactMap { f in
            guard let server = server(f.serverId) else { return nil }
            let name = (f.path as NSString).lastPathComponent
            let file = RemoteFile(name: name, path: f.path, isDirectory: false, size: f.size, modified: .distantPast, hidden: false)
            let cover = f.cover.map { RemoteFile(name: ($0 as NSString).lastPathComponent, path: $0, isDirectory: false, size: 0, modified: .distantPast, hidden: false) }
            return Track(server: server, location: f.location, file: file, cover: cover, folderName: f.album, title: f.title)
        }
    }

    func removeFavoriteSong(_ f: FavoriteSong) {
        _ = try? db.write { try FavoriteSong.deleteOne($0, key: ["serverId": f.serverId, "share": f.share, "path": f.path]) }
    }
}

extension AppModel {
    private func localItems(_ tracks: [Track]) -> [LocalItem] {
        tracks.filter { $0.local == nil }.map { t in
            let current = music.current?.id == t.id && !music.title.isEmpty
            return LocalItem(serverId: t.location.serverId, share: t.location.share, path: t.location.path, title: current ? music.title : t.label, artist: current ? music.artist : "", album: t.folderName, cover: t.cover?.path, size: t.file.size)
        }
    }

    func createLocalPlaylist(_ name: String, tracks: [Track]) {
        let clean = name.trimmingCharacters(in: .whitespaces).isEmpty ? "Playlist" : name.trimmingCharacters(in: .whitespaces)
        let songs = localItems(tracks)
        let p = LocalPlaylist(id: UUID().uuidString, name: clean, items: LocalPlaylist.encode(songs), count: songs.count)
        _ = try? db.write { try p.save($0) }
        notify(songs.count < tracks.count ? "Saved \(clean). Songs kept on this device were left out" : "Saved \(clean)")
    }

    func addToLocalPlaylist(_ p: LocalPlaylist, tracks: [Track]) {
        let added = localItems(tracks)
        guard !added.isEmpty else { notify("Only songs on a server can go in a playlist"); return }
        saveLocalPlaylist(p, songs: p.songs + added)
        notify(added.count == 1 ? "Added to \(p.name)" : "Added \(added.count) songs to \(p.name)")
    }

    func saveLocalPlaylist(_ p: LocalPlaylist, songs: [LocalItem], name: String? = nil) {
        var copy = p
        copy.items = LocalPlaylist.encode(songs)
        copy.count = songs.count
        copy.updatedAt = .now
        if let name, !name.trimmingCharacters(in: .whitespaces).isEmpty { copy.name = name.trimmingCharacters(in: .whitespaces) }
        _ = try? db.write { try copy.save($0) }
    }

    func deleteLocalPlaylist(_ p: LocalPlaylist) {
        _ = try? db.write { try LocalPlaylist.deleteOne($0, key: p.id) }
    }

    func localTracks(_ songs: [LocalItem]) -> [Track] {
        songs.compactMap { s in
            guard let server = server(s.serverId) else { return nil }
            let file = RemoteFile(name: (s.path as NSString).lastPathComponent, path: s.path, isDirectory: false, size: s.size, modified: .distantPast, hidden: false)
            let cover = s.cover.map { RemoteFile(name: ($0 as NSString).lastPathComponent, path: $0, isDirectory: false, size: 0, modified: .distantPast, hidden: false) }
            return Track(server: server, location: s.location, file: file, cover: cover, folderName: s.album, title: s.title)
        }
    }
}

extension AppModel {
    func openFolder(of track: Track?) {
        guard let track, track.local == nil else { return }
        showMusic = false
        pendingFolder = track.location.parent ?? track.location.with(path: "")
    }
}

extension AppModel {
    func openBook(_ server: Server, _ location: Location, _ file: RemoteFile, siblings: [RemoteFile]) {
        let saved = books.first { $0.location == location }
        let cover = MediaNames.cover(siblings)
        let track = Track(server: server, location: location, file: file, cover: cover, folderName: location.parent?.name ?? "", title: saved?.title)
        let start = saved.map { $0.finished ? 0 : $0.position } ?? 0
        music.playBook(track, at: start, speed: Float(saved?.speed ?? 1))
        if regularWidth { selection = nil } else { showMusic = true }
    }

    func resumeBook(_ book: BookProgress) {
        guard let server = server(book.serverId) else { notify("That server was removed"); return }
        let file = RemoteFile(name: (book.path as NSString).lastPathComponent, path: book.path, isDirectory: false, size: book.size, modified: .distantPast, hidden: false)
        let cover = book.cover.map { RemoteFile(name: ($0 as NSString).lastPathComponent, path: $0, isDirectory: false, size: 0, modified: .distantPast, hidden: false) }
        let track = Track(server: server, location: book.location, file: file, cover: cover, folderName: book.location.parent?.name ?? "", title: book.title)
        music.playBook(track, at: book.finished ? 0 : book.position, speed: Float(book.speed))
        if regularWidth { selection = nil } else { showMusic = true }
    }

    func removeBook(_ book: BookProgress) {
        _ = try? db.write { try BookProgress.deleteOne($0, key: ["serverId": book.serverId, "share": book.share, "path": book.path]) }
    }

    func rememberBook() {
        guard let t = music.current, t.isBook, t.local == nil, music.duration > 0 else { return }
        let key = "\(t.id)#\(Int(music.elapsed / 10))#\(music.playing)#\(music.speed)"
        guard key != savedBookKey else { return }
        savedBookKey = key
        let book = BookProgress(
            serverId: t.location.serverId, share: t.location.share, path: t.location.path,
            title: music.title.isEmpty ? t.label : music.title, author: music.artist, cover: t.cover?.path, size: t.file.size,
            position: music.elapsed, duration: music.duration, speed: Double(music.speed)
        )
        _ = try? db.write { try book.save($0) }
    }
}
