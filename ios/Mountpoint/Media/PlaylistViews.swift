import SwiftUI

struct PlaylistView: View {
    @Environment(AppModel.self) private var model
    @State var location: Location
    @State private var result: Result<PlaylistDoc, SMBError>?
    @State private var rows: [PlaylistSong] = []
    @State private var editing = false
    @State private var saving = false
    @State private var renaming = false
    @State private var newName = ""
    @State private var problem: String?

    var body: some View {
        Group {
            switch result {
            case nil: ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case let .failure(e):
                ContentUnavailableView {
                    Label("Can't Open This Playlist", systemImage: "music.note.list")
                } description: {
                    Text(e.message)
                } actions: {
                    Button("Try Again") { Task { await load() } }
                }
            case let .success(doc):
                list(doc)
            }
        }
        .navigationTitle(editing ? "Edit Playlist" : ((try? result?.get())?.name ?? (location.name as NSString).deletingPathExtension))
        .navigationSubtitle(subtitle)
        .environment(\.editMode, .constant(editing ? .active : .inactive))
        .toolbar {
            if case let .success(doc)? = result {
                if editing {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { editing = false } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Save") { save(doc) }.disabled(saving)
                    }
                } else {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Edit") { rows = doc.songs; editing = true }
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu("More", systemImage: "ellipsis") {
                            Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") { model.enqueuePlaylist(doc, next: true) }
                            Button("Add to Queue", systemImage: "text.line.last.and.arrowtriangle.forward") { model.enqueuePlaylist(doc, next: false) }
                            Button("Rename", systemImage: "pencil") { newName = doc.name; renaming = true }
                        }
                    }
                }
            }
        }
        .alert("Rename Playlist", isPresented: $renaming) {
            TextField("Name", text: $newName)
            Button("Rename") { rename() }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Something Went Wrong", isPresented: Binding(get: { problem != nil }, set: { if !$0 { problem = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(problem ?? "")
        }
        .task(id: location) { await load() }
        .refreshable { if !editing { await load() } }
    }

    private var subtitle: String {
        guard case let .success(doc)? = result else { return "" }
        let songs = editing ? rows : doc.songs
        let missing = songs.filter { !$0.found }.count
        return "\(songs.count) \(songs.count == 1 ? "song" : "songs")" + (missing > 0 ? " · \(missing) not found" : "")
    }

    @ViewBuilder
    private func list(_ doc: PlaylistDoc) -> some View {
        let songs = editing ? rows : doc.songs
        if songs.isEmpty && !editing {
            ContentUnavailableView("Empty Playlist", systemImage: "music.note.list", description: Text("Add songs from a folder with Add to Playlist."))
        } else {
            List {
                if !editing {
                    Section {
                        HStack(spacing: 12) {
                            Button { model.playPlaylist(doc) } label: { Label("Play", systemImage: "play.fill").frame(maxWidth: .infinity) }
                                .buttonStyle(.glassProminent)
                            Button { model.playPlaylist(doc, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle").frame(maxWidth: .infinity) }
                                .buttonStyle(.glass)
                        }
                        .controlSize(.large)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets())
                    }
                }
                Section {
                    ForEach(songs) { song in
                        Button {
                            if let i = doc.songs.firstIndex(where: { $0.id == song.id }) { model.playPlaylist(doc, from: i) }
                        } label: {
                            HStack(spacing: 12) {
                                KindTile(kind: .audio, name: song.title)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(song.title).foregroundStyle(.primary).lineLimit(1)
                                    Text(song.found ? (song.location?.parent?.name ?? "") : "Not Found")
                                        .font(.caption)
                                        .foregroundStyle(song.found ? AnyShapeStyle(.secondary) : AnyShapeStyle(.red))
                                        .lineLimit(1)
                                }
                            }
                            .opacity(song.found ? 1 : 0.5)
                        }
                        .disabled(!song.found && !editing)
                    }
                    .onMove { rows.move(fromOffsets: $0, toOffset: $1) }
                    .onDelete { rows.remove(atOffsets: $0) }
                    .deleteDisabled(!editing)
                    .moveDisabled(!editing)
                }
            }
        }
    }

    private func load() async {
        guard let server = model.server(location.serverId) else { result = .failure(SMBError(message: "This server was removed")); return }
        do { result = .success(try await model.openPlaylist(server, location)) } catch { result = .failure(SMBError.describe(error)) }
    }

    private func save(_ doc: PlaylistDoc) {
        saving = true
        Task {
            do {
                result = .success(try await model.savePlaylist(doc, songs: rows))
                editing = false
                model.notify("Saved \(doc.name)")
            } catch {
                problem = SMBError.describe(error).message
            }
            saving = false
        }
    }

    private func rename() {
        guard case let .success(doc)? = result else { return }
        let name = newName
        Task {
            do { location = try await model.renamePlaylist(doc, to: name) } catch { problem = SMBError.describe(error).message }
        }
    }
}

struct NewPlaylistPrompt: ViewModifier {
    @Environment(AppModel.self) private var model
    @Binding var tracks: [Track]?
    @State private var name = "Playlist"

    func body(content: Content) -> some View {
        content.alert("New Playlist", isPresented: Binding(get: { tracks != nil }, set: { if !$0 { tracks = nil } })) {
            TextField("Name", text: $name)
            Button("Save") {
                if let t = tracks { model.createLocalPlaylist(name, tracks: t) }
                tracks = nil
                name = "Playlist"
            }
            Button("Cancel", role: .cancel) { tracks = nil }
        } message: {
            Text("\(tracks?.count ?? 0) \((tracks?.count ?? 0) == 1 ? "song" : "songs")")
        }
    }
}

extension View {
    func newPlaylistPrompt(_ tracks: Binding<[Track]?>) -> some View { modifier(NewPlaylistPrompt(tracks: tracks)) }
}

struct AddToPlaylistView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var tracks: [Track]
    @State private var creating: [Track]?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button { creating = tracks } label: { Label("New Playlist…", systemImage: "plus") }
                }
                if !model.localPlaylists.isEmpty {
                    Section("Playlists") {
                        ForEach(model.localPlaylists) { p in
                            Button {
                                model.addToLocalPlaylist(p, tracks: tracks)
                                dismiss()
                            } label: {
                                Label {
                                    VStack(alignment: .leading) {
                                        Text(p.name).foregroundStyle(.primary)
                                        Text("\(p.count) \(p.count == 1 ? "song" : "songs")").font(.caption).foregroundStyle(.secondary)
                                    }
                                } icon: {
                                    Image(systemName: "music.note.list")
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle(tracks.count == 1 ? "Add \(tracks[0].label)" : "Add \(tracks.count) Songs")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
            .newPlaylistPrompt($creating)
            .onChange(of: model.localPlaylists.count) { if creating == nil { dismiss() } }
        }
    }
}

struct LocalPlaylistView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var id: String
    @State private var editing = false
    @State private var rows: [IdentifiedItem] = []
    @State private var renaming = false
    @State private var newName = ""
    @State private var deleting = false
    @State private var exporting: [Track]?

    struct IdentifiedItem: Identifiable, Hashable {
        let id = UUID()
        var item: LocalItem
    }

    var body: some View {
        let playlist = model.localPlaylists.first { $0.id == id }
        let songs = playlist?.songs ?? []
        Group {
            if playlist == nil {
                ContentUnavailableView("Playlist Deleted", systemImage: "music.note.list")
            } else if songs.isEmpty && !editing {
                ContentUnavailableView("Empty Playlist", systemImage: "music.note.list", description: Text("Touch and hold songs and choose Add to Playlist."))
            } else {
                List {
                    if !editing {
                        Section {
                            HStack(spacing: 12) {
                                Button { play(songs, from: 0, shuffled: false) } label: { Label("Play", systemImage: "play.fill").frame(maxWidth: .infinity) }
                                    .buttonStyle(.glassProminent)
                                Button { play(songs, from: 0, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle").frame(maxWidth: .infinity) }
                                    .buttonStyle(.glass)
                            }
                            .controlSize(.large)
                            .listRowBackground(Color.clear)
                            .listRowInsets(EdgeInsets())
                        }
                    }
                    Section {
                        ForEach(editing ? rows : songs.map { IdentifiedItem(item: $0) }) { row in
                            Button {
                                if let i = songs.firstIndex(of: row.item) { play(songs, from: i, shuffled: false) }
                            } label: {
                                HStack(spacing: 12) {
                                    KindTile(kind: .audio, name: row.item.title)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(row.item.title).foregroundStyle(.primary).lineLimit(1)
                                        Text([row.item.artist, row.item.album].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                    }
                                }
                            }
                        }
                        .onMove { rows.move(fromOffsets: $0, toOffset: $1) }
                        .onDelete { rows.remove(atOffsets: $0) }
                        .deleteDisabled(!editing)
                        .moveDisabled(!editing)
                    }
                }
            }
        }
        .navigationTitle(editing ? "Edit Playlist" : (playlist?.name ?? ""))
        .navigationSubtitle("\((editing ? rows.count : songs.count)) \((editing ? rows.count : songs.count) == 1 ? "song" : "songs")")
        .environment(\.editMode, .constant(editing ? .active : .inactive))
        .toolbar {
            if let playlist {
                if editing {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { editing = false } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Save") { model.saveLocalPlaylist(playlist, songs: rows.map(\.item)); editing = false }
                    }
                } else {
                    ToolbarItem(placement: .topBarTrailing) { Button("Edit") { rows = songs.map { IdentifiedItem(item: $0) }; editing = true } }
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu("More", systemImage: "ellipsis") {
                            Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") { model.music.enqueue(model.localTracks(songs), next: true); model.notify("Playing next: \(playlist.name)") }
                            Button("Add to Queue", systemImage: "text.line.last.and.arrowtriangle.forward") { model.music.enqueue(model.localTracks(songs), next: false); model.notify("Added to queue: \(playlist.name)") }
                            Button("Rename", systemImage: "pencil") { newName = playlist.name; renaming = true }
                            Button("Export to Server…", systemImage: "externaldrive") { exporting = model.localTracks(songs) }
                            Button("Delete Playlist", systemImage: "trash", role: .destructive) { deleting = true }
                        }
                    }
                }
            }
        }
        .alert("Rename Playlist", isPresented: $renaming) {
            TextField("Name", text: $newName)
            Button("Rename") { if let playlist { model.saveLocalPlaylist(playlist, songs: songs, name: newName) } }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Delete \(playlist?.name ?? "")?", isPresented: $deleting) {
            Button("Delete", role: .destructive) { if let playlist { model.deleteLocalPlaylist(playlist); dismiss() } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("The songs stay on your server.")
        }
        .sheet(item: Binding(get: { exporting.map { TrackBatch(tracks: $0) } }, set: { if $0 == nil { exporting = nil } })) { batch in
            NewPlaylistView(tracks: batch.tracks)
        }
    }

    private func play(_ songs: [LocalItem], from start: Int, shuffled: Bool) {
        let tracks = model.localTracks(songs)
        guard !tracks.isEmpty else { return }
        model.music.play(tracks: tracks, start: min(start, tracks.count - 1), shuffled: shuffled)
        if model.regularWidth { model.selection = nil } else { model.showMusic = true }
    }
}

struct NewPlaylistView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var tracks: [Track]

    var body: some View {
        NavigationStack {
            if let first = tracks.first(where: { $0.local == nil }), let server = model.server(first.location.serverId) {
                PlaylistFolderPicker(server: server, location: Location(serverId: first.location.serverId, share: first.location.share), tracks: tracks) { dismiss() }
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
            } else {
                ContentUnavailableView("Nothing to Save", systemImage: "music.note.list", description: Text("Only songs on a server can go in a playlist."))
            }
        }
    }
}

struct PlaylistFolderPicker: View {
    @Environment(AppModel.self) private var model
    var server: Server
    var location: Location
    var tracks: [Track]
    var done: () -> Void
    @State private var rows: Result<[RemoteFile], SMBError>?
    @State private var naming = false
    @State private var name = "Playlist"
    @State private var problem: String?

    var body: some View {
        Group {
            switch rows {
            case nil: ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case let .failure(e): ContentUnavailableView("Can't Open This", systemImage: "externaldrive.badge.exclamationmark", description: Text(e.message))
            case let .success(list):
                let folders = list.filter { $0.isDirectory && !$0.hidden }.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
                if folders.isEmpty {
                    ContentUnavailableView("No Folders", systemImage: "folder", description: Text("Save here, or go back."))
                } else {
                    List(folders) { f in
                        NavigationLink {
                            PlaylistFolderPicker(server: server, location: location.with(path: f.path), tracks: tracks, done: done)
                        } label: {
                            Label(f.name, systemImage: "folder").foregroundStyle(.primary)
                        }
                    }
                }
            }
        }
        .navigationTitle(location.name)
        .navigationSubtitle("Export Playlist")
        .toolbar {
            ToolbarItem(placement: .bottomBar) {
                Button("Save Here") { name = "Playlist"; naming = true }
                    .buttonStyle(.glassProminent)
                    .accessibilityIdentifier("playlist-save-here")
            }
        }
        .alert("Name the Playlist", isPresented: $naming) {
            TextField("Name", text: $name)
            Button("Save") { create() }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("\(tracks.count) \(tracks.count == 1 ? "song" : "songs") in \(location.name)")
        }
        .alert("Couldn't Save", isPresented: Binding(get: { problem != nil }, set: { if !$0 { problem = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(problem ?? "")
        }
        .task(id: location) { rows = await model.list(server, location) }
    }

    private func create() {
        let n = name
        Task {
            do {
                _ = try await model.createPlaylist(server, in: location, name: n, tracks: tracks)
                done()
            } catch {
                problem = SMBError.describe(error).message
            }
        }
    }
}

struct QueueList: View {
    @Environment(AppModel.self) private var model
    var onSave: () -> Void

    var body: some View {
        let m = model.music
        let tracks = m.playOrder
        List {
            Section {
                ForEach(Array(tracks.enumerated()), id: \.offset) { i, t in
                    Button { m.jump(i) } label: {
                        HStack {
                            Text("\(i + 1)").foregroundStyle(.secondary).frame(width: 28, alignment: .leading)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(t.label).fontWeight(i == m.position ? .semibold : .regular).lineLimit(1)
                                if !t.folderName.isEmpty { Text(t.folderName).font(.caption).foregroundStyle(.white.opacity(0.55)).lineLimit(1) }
                            }
                            Spacer()
                            if i == m.position { Image(systemName: "speaker.wave.2.fill").foregroundStyle(.tint) }
                        }
                        .foregroundStyle(.white)
                    }
                    .listRowBackground(Color.clear)
                    .deleteDisabled(i == m.position)
                }
                .onMove { from, to in
                    guard let f = from.first else { return }
                    m.move(from: f, to: to > f ? to - 1 : to)
                }
                .onDelete { offsets in
                    for i in offsets.sorted(by: >) { m.remove(at: i) }
                }
            } header: {
                HStack {
                    Text("\(tracks.count) \(tracks.count == 1 ? "Song" : "Songs")")
                    Spacer()
                    Button("Save as Playlist", action: onSave)
                    Button("Clear") { m.clearUpNext() }.disabled(m.position >= tracks.count - 1)
                }
                .font(.footnote.weight(.semibold))
                .textCase(nil)
            }
        }
        .scrollContentBackground(.hidden)
    }
}

struct FavoriteButton: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let on = model.isFavoriteSong(model.music.current)
        if let current = model.music.current, current.local == nil {
            Button(on ? "Remove from Favorite Songs" : "Add to Favorite Songs", systemImage: on ? "heart.fill" : "heart") { model.toggleFavoriteSong(current) }
                .labelStyle(.iconOnly)
                .foregroundStyle(on ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                .contentTransition(.symbolEffect(.replace))
                .accessibilityIdentifier("favorite-song")
        }
    }
}

struct FavoriteSongsView: View {
    @Environment(AppModel.self) private var model
    @State private var saving: [Track]?

    var body: some View {
        let songs = model.favoriteSongs.filter { s in model.servers.contains { $0.id == s.serverId } }
        Group {
            if songs.isEmpty {
                ContentUnavailableView("No Favorite Songs", systemImage: "heart", description: Text("Tap the heart in the player, or touch and hold a song and choose Add to Favorite Songs."))
            } else {
                List {
                    Section {
                        HStack(spacing: 12) {
                            Button { play(songs, from: 0, shuffled: false) } label: { Label("Play", systemImage: "play.fill").frame(maxWidth: .infinity) }
                                .buttonStyle(.glassProminent)
                            Button { play(songs, from: 0, shuffled: true) } label: { Label("Shuffle", systemImage: "shuffle").frame(maxWidth: .infinity) }
                                .buttonStyle(.glass)
                        }
                        .controlSize(.large)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets())
                    }
                    Section {
                        ForEach(Array(songs.enumerated()), id: \.element.id) { i, s in
                            Button { play(songs, from: i, shuffled: false) } label: {
                                HStack(spacing: 12) {
                                    KindTile(kind: .audio, name: s.title)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(s.title).foregroundStyle(.primary).lineLimit(1)
                                        Text([s.artist, s.album].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                    }
                                }
                            }
                        }
                        .onDelete { offsets in offsets.map { songs[$0] }.forEach(model.removeFavoriteSong) }
                    }
                }
            }
        }
        .navigationTitle("Favorite Songs")
        .navigationSubtitle("\(songs.count) \(songs.count == 1 ? "song" : "songs")")
        .toolbar {
            if !songs.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Save as Playlist", systemImage: "music.note.list") { saving = model.favoriteTracks(songs) }
                }
            }
        }
        .newPlaylistPrompt($saving)
    }

    private func play(_ songs: [FavoriteSong], from start: Int, shuffled: Bool) {
        let tracks = model.favoriteTracks(songs)
        guard !tracks.isEmpty else { return }
        model.music.play(tracks: tracks, start: start, shuffled: shuffled)
        if model.regularWidth { model.selection = nil } else { model.showMusic = true }
    }
}
