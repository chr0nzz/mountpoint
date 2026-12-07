import PhotosUI
import SwiftUI

struct FolderView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var size
    var location: Location
    @Binding var path: [Route]

    @AppStorage(Prefs.sort, store: AppGroup.defaults) private var sort = SortOrder.name.rawValue
    @AppStorage(Prefs.descending, store: AppGroup.defaults) private var descending = false
    @AppStorage(Prefs.showHidden, store: AppGroup.defaults) private var showHidden = false
    @AppStorage(Prefs.view, store: AppGroup.defaults) private var view = ViewMode.list.rawValue

    @State private var result: Result<[RemoteFile], SMBError>?
    @State private var filter = KindFilter.all
    @State private var query = ""
    @State private var info: RemoteFile?
    @State private var selecting = false
    @State private var picked = Set<String>()
    @State private var copying: [Pick]?
    @State private var naming: Naming?
    @State private var newName = ""
    @State private var nameError: String?
    @State private var deleting: [Pick]?
    @State private var problem: String?
    @State private var photoItems: [PhotosPickerItem] = []
    @State private var importing = false
    @State private var preparing = false
    @State private var addTo: [Track]?

    enum Naming: Equatable {
        case newFolder
        case rename(Pick)
    }

    var body: some View {
        manage(main)
    }

    private var main: some View {
        let server = model.server(location.serverId)
        return content(server)
            .navigationTitle(selecting ? (picked.isEmpty ? "Select Items" : "\(picked.count) Selected") : location.name)
            .navigationSubtitle(([server?.name ?? ""] + location.crumbs.dropLast()).filter { !$0.isEmpty }.joined(separator: " › "))
            .searchable(text: $query, prompt: "Search \(location.name)")
            .onSubmit(of: .search) { if let server { model.startSearch(server, root: location, query: query) } }
            .onChange(of: query) { if query.isEmpty { model.clearSearch() } }
            .toolbar {
                InspectorToggle()
                if !selecting, server != nil {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu("Add", systemImage: "plus") {
                            Button("New Folder", systemImage: "folder.badge.plus") { newName = ""; nameError = nil; naming = .newFolder }
                            PhotosPicker(selection: $photoItems, matching: .any(of: [.images, .videos]), preferredItemEncoding: .current) {
                                Label("Upload Photos and Videos", systemImage: "photo.on.rectangle")
                            }
                            Button("Upload Files", systemImage: "doc.badge.plus") { importing = true }
                        }
                        .accessibilityIdentifier("folder-add")
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(selecting ? "Done" : "Select") {
                        selecting.toggle()
                        if !selecting { picked = [] }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Menu("Options", systemImage: "ellipsis") {
                        Picker("View", selection: $view) {
                            Label("List", systemImage: "list.bullet").tag(ViewMode.list.rawValue)
                            Label("Grid", systemImage: "square.grid.2x2").tag(ViewMode.grid.rawValue)
                        }
                        .pickerStyle(.inline)
                        Picker("Show", selection: $filter) {
                            ForEach(KindFilter.allCases) { Text($0.label).tag($0) }
                        }
                        Menu("Sort By") {
                            Picker("Sort By", selection: $sort) {
                                ForEach(SortOrder.allCases) { Text($0.label).tag($0.rawValue) }
                            }
                            Toggle("Descending", isOn: $descending)
                        }
                        Toggle("Show Hidden Files", systemImage: "eye", isOn: $showHidden)
                        Button(model.isFavorite(location) ? "Remove from Favorites" : "Add to Favorites", systemImage: model.isFavorite(location) ? "star.slash" : "star") {
                            model.toggleFavorite(location)
                        }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                if selecting {
                    let chosen = picks(picked)
                    GlassEffectContainer {
                        HStack(spacing: 4) {
                            TransferActions(picks: chosen) { copying = chosen; finishSelecting() }
                                .labelStyle(.iconOnly)
                                .font(.title3)
                                .frame(width: 52, height: 48)
                            if playable(chosen) {
                                Menu("Music", systemImage: "music.note.list") { musicActions(chosen) }
                                    .labelStyle(.iconOnly)
                                    .font(.title3)
                                    .frame(width: 52, height: 48)
                                    .accessibilityIdentifier("action-music")
                            }
                            Button("Delete", systemImage: "trash", role: .destructive) { deleting = chosen }
                                .labelStyle(.iconOnly)
                                .font(.title3)
                                .frame(width: 52, height: 48)
                                .accessibilityIdentifier("action-delete")
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .glassEffect(.regular.interactive(), in: .capsule)
                    }
                    .disabled(chosen.isEmpty)
                    .padding(.bottom, 8)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.default, value: selecting)
            .refreshable { await load() }
            .task(id: location) {
                model.touch(location, isDirectory: true)
                await load()
            }
            .sheet(item: $info) { file in FileInfoView(server: server, location: location, file: file).presentationDetents([.medium]) }
            .sheet(item: Binding(get: { copying.map { CopyRequest(picks: $0) } }, set: { if $0 == nil { copying = nil } })) { request in
                CopyDestinationView(picks: request.picks)
            }
            .onChange(of: model.transfers.jobs.count) { if selecting && !picked.isEmpty { finishSelecting() } }
            .sheet(item: Binding(get: { addTo.map { TrackBatch(tracks: $0) } }, set: { if $0 == nil { addTo = nil } })) { batch in
                AddToPlaylistView(tracks: batch.tracks)
            }
    }

    @ViewBuilder
    private func content(_ server: Server?) -> some View {
        if !model.search.query.isEmpty, !query.isEmpty {
            List {
                Section {
                    ForEach(model.search.results, id: \.1.path) { loc, f in
                        Button { open(loc, f) } label: { FileRow(file: f, subtitle: loc.parent.map { $0.crumbs.joined(separator: " › ") } ?? "") }
                    }
                } header: {
                    HStack {
                        Text("\(model.search.results.count) found in \(model.search.folders) folders")
                        Spacer()
                        if model.search.running {
                            Button("Stop") { model.stopSearch() }.font(.footnote)
                        }
                    }
                }
            }
        } else {
            switch result {
            case nil:
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case let .failure(error):
                ContentUnavailableView {
                    Label("Can't Open This Folder", systemImage: "folder.badge.questionmark")
                } description: {
                    Text(error.message)
                } actions: {
                    Button("Try Again") { Task { await load() } }.buttonStyle(.glass)
                }
            case let .success(all):
                let files = Listing.arrange(all, sort: SortOrder(rawValue: sort) ?? .name, descending: descending, showHidden: showHidden, filter: filter)
                if files.isEmpty {
                    ContentUnavailableView("Nothing Here", systemImage: "folder", description: Text(filter == .all ? "This folder is empty." : "No \(filter.label.lowercased()) in this folder."))
                } else if view == ViewMode.grid.rawValue, let server {
                    ScrollView {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 2)], spacing: 2) {
                            ForEach(files) { f in
                                Button { open(location.with(path: f.path), f) } label: {
                                    Color.clear.aspectRatio(1, contentMode: .fit)
                                        .overlay {
                                            if f.kind == .image {
                                                Thumbnail(server: server, location: location.with(path: f.path), file: f)
                                            } else {
                                                VStack(alignment: .leading) {
                                                    KindTile(kind: f.kind, name: f.name)
                                                    Spacer()
                                                    Text(f.name).font(.caption.weight(.medium)).lineLimit(2).foregroundStyle(.primary)
                                                }
                                                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                                                .padding(10)
                                                .background(.background.secondary)
                                            }
                                        }
                                        .clipped()
                                }
                                .buttonStyle(.plain)
                                .onDrag { model.dragItem(server, location.with(path: f.path), f) }
                                .overlay(alignment: .bottomTrailing) {
                                    if selecting {
                                        Image(systemName: picked.contains(f.path) ? "checkmark.circle.fill" : "circle")
                                            .font(.title3)
                                            .foregroundStyle(picked.contains(f.path) ? AnyShapeStyle(.tint) : AnyShapeStyle(.white))
                                            .background(Circle().fill(picked.contains(f.path) ? .white : .black.opacity(0.25)))
                                            .padding(6)
                                    }
                                }
                                .contextMenu { actions(f) }
                            }
                        }
                    }
                } else {
                    List(files) { f in
                        Button { open(location.with(path: f.path), f) } label: {
                            HStack {
                                if selecting {
                                    Image(systemName: picked.contains(f.path) ? "checkmark.circle.fill" : "circle")
                                        .font(.title3)
                                        .foregroundStyle(picked.contains(f.path) ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary))
                                }
                                FileRow(file: f, subtitle: describe(f))
                            }
                        }
                        .listRowBackground(model.selection?.location == location.with(path: f.path) ? Color.accentColor.opacity(0.18) : nil)
                        .onDrag { model.server(location.serverId).map { model.dragItem($0, location.with(path: f.path), f) } ?? NSItemProvider() }
                        .contextMenu { actions(f) }
                    }
                }
            }
        }
    }

    private func manage(_ view: some View) -> some View {
        view
            .onChange(of: model.transfers.changed?.stamp) { if model.transfers.changed?.location == location { Task { await load() } } }
            .onChange(of: photoItems) { uploadPhotos() }
            .fileImporter(isPresented: $importing, allowedContentTypes: [.item], allowsMultipleSelection: true) { result in
                guard let server, case let .success(urls) = result else { return }
                model.transfers.upload(server, to: location, files: urls)
            }
            .alert(naming == .newFolder ? "New Folder" : "Rename", isPresented: Binding(get: { naming != nil }, set: { if !$0 { naming = nil } })) {
                TextField("Name", text: $newName).autocorrectionDisabled().textInputAutocapitalization(.never)
                Button("Cancel", role: .cancel) { naming = nil }
                Button(naming == .newFolder ? "Create" : "Rename") { submitName() }
            } message: {
                if let nameError { Text(nameError) }
            }
            .confirmationDialog(deleteTitle, isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
                Button("Delete", role: .destructive) { confirmDelete() }
            } message: {
                Text((deleting ?? []).contains { $0.file.isDirectory } ? "Folders are deleted with everything inside. This can't be undone." : "This can't be undone.")
            }
            .alert("Something Went Wrong", isPresented: Binding(get: { problem != nil }, set: { if !$0 { problem = nil } })) {
                Button("OK") { problem = nil }
            } message: { Text(problem ?? "") }
            .overlay(alignment: .top) {
                if preparing { Label("Preparing photos", systemImage: "photo.stack").font(.footnote.weight(.semibold)).padding(.horizontal, 14).padding(.vertical, 8).glassEffect(.regular, in: .capsule).padding(.top, 4) }
            }
    }

    private var server: Server? { model.server(location.serverId) }

    private func picks(_ paths: Set<String>) -> [Pick] {
        guard let server = model.server(location.serverId), case let .success(all)? = result else { return [] }
        return all.filter { paths.contains($0.path) }.map { Pick(server: server, location: location.with(path: $0.path), file: $0) }
    }

    private func finishSelecting() {
        selecting = false
        picked = []
    }

    @ViewBuilder
    private func actions(_ f: RemoteFile) -> some View {
        let one = picks([f.path])
        if playable(one) {
            musicActions(one)
            Divider()
        }
        TransferActions(picks: one) { copying = one }
        Divider()
        if let pick = one.first {
            Button("Rename", systemImage: "pencil") {
                newName = f.name
                nameError = nil
                naming = .rename(pick)
            }
        }
        Button("Info", systemImage: "info.circle") { info = f }
        Button("Delete", systemImage: "trash", role: .destructive) { deleting = one }
    }

    private func playable(_ list: [Pick]) -> Bool {
        list.contains { [.folder, .audio, .playlist].contains($0.file.kind) }
    }

    @ViewBuilder
    private func musicActions(_ list: [Pick]) -> some View {
        Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") { model.enqueue(list, next: true); finishSelecting() }
        Button("Add to Queue", systemImage: "text.line.last.and.arrowtriangle.forward") { model.enqueue(list, next: false); finishSelecting() }
        if list.contains(where: { $0.file.kind == .audio }) {
            Button("Add to Favorite Songs", systemImage: "heart") { model.favorite(list); finishSelecting() }
        }
        Button("Add to Playlist…", systemImage: "music.note.list") {
            finishSelecting()
            Task {
                do {
                    let tracks = try await model.songs(list)
                    if tracks.isEmpty { model.notify("No songs in that") } else { addTo = tracks }
                } catch {
                    problem = SMBError.describe(error).message
                }
            }
        }
    }

    private var deleteTitle: String {
        guard let list = deleting else { return "" }
        return list.count == 1 ? "Delete \(list[0].file.name)?" : "Delete \(list.count) items?"
    }

    private func submitName() {
        guard let server, let mode = naming else { return }
        if let problem = FileNames.problem(newName) {
            nameError = problem
            Task { @MainActor in naming = mode }
            return
        }
        let name = newName
        naming = nil
        Task {
            do {
                switch mode {
                case .newFolder: _ = try await model.smb.createFolder(server, in: location, name: name)
                case let .rename(pick): _ = try await model.smb.rename(server, pick.location, to: name)
                }
                await load()
            } catch {
                problem = SMBError.describe(error).message
            }
        }
    }

    private func confirmDelete() {
        guard let list = deleting else { return }
        deleting = nil
        finishSelecting()
        Task {
            do {
                for p in list { try await model.smb.delete(p.server, p.location) }
            } catch {
                problem = SMBError.describe(error).message
            }
            await load()
        }
    }

    private func uploadPhotos() {
        guard let server, !photoItems.isEmpty else { return }
        let items = photoItems
        photoItems = []
        preparing = true
        let dir = model.transfers.uploadRoot.appendingPathComponent(UUID().uuidString, isDirectory: true)
        Task {
            var urls: [URL] = []
            for item in items {
                if let picked = try? await item.loadTransferable(type: PickedFile.self) {
                    try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                    let dest = dir.appendingPathComponent(UUID().uuidString, isDirectory: true).appendingPathComponent(picked.url.lastPathComponent)
                    try? FileManager.default.createDirectory(at: dest.deletingLastPathComponent(), withIntermediateDirectories: true)
                    if (try? FileManager.default.moveItem(at: picked.url, to: dest)) != nil { urls.append(dest) }
                }
            }
            preparing = false
            if urls.isEmpty { problem = "Those photos couldn't be read" } else { model.transfers.upload(server, to: location, files: urls) }
        }
    }

    private func describe(_ f: RemoteFile) -> String {
        f.isDirectory ? f.modified.short : "\(Listing.size(f.size)) · \(f.modified.short)"
    }

    private func open(_ loc: Location, _ f: RemoteFile) {
        if selecting {
            if picked.contains(f.path) { picked.remove(f.path) } else { picked.insert(f.path) }
            return
        }
        if f.isDirectory {
            path.append(.folder(loc))
        } else if f.kind == .playlist {
            model.touch(loc, isDirectory: false)
            path.append(.playlist(loc))
        } else if let server = model.server(loc.serverId) {
            let siblings = loc.parent == location ? ((try? result?.get()) ?? []) : [f]
            if size == .regular {
                model.selection = FileSelection(server: server, location: loc, file: f, siblings: siblings)
                model.showInspector = true
            } else {
                model.open(server, loc, f, siblings: siblings)
            }
        }
    }

    private func load() async {
        guard let server = model.server(location.serverId) else { result = .failure(SMBError(message: "This server was removed")); return }
        result = await model.list(server, location)
    }
}


struct PickedFile: Transferable {
    let url: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .data) { received in
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("Picked", isDirectory: true).appendingPathComponent(UUID().uuidString, isDirectory: true)
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            let dest = dir.appendingPathComponent(received.file.lastPathComponent)
            try FileManager.default.copyItem(at: received.file, to: dest)
            return PickedFile(url: dest)
        }
    }
}

struct FileRow: View {
    var file: RemoteFile
    var subtitle: String

    var body: some View {
        HStack(spacing: 12) {
            KindTile(kind: file.kind, name: file.name)
            VStack(alignment: .leading, spacing: 2) {
                Text(file.name).foregroundStyle(Color.primary).lineLimit(1)
                if !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundStyle(Color.secondary).lineLimit(1) }
            }
            Spacer(minLength: 0)
            if file.isDirectory { Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary) }
        }
        .contentShape(.rect)
    }
}

struct FileInfoView: View {
    @Environment(AppModel.self) private var model
    var server: Server?
    var location: Location
    var file: RemoteFile

    var body: some View {
        NavigationStack {
            List {
                HStack(spacing: 12) {
                    KindTile(kind: file.kind, size: 44, name: file.name)
                    Text(file.name).font(.headline)
                }
                LabeledContent("Where", value: ([server?.name ?? ""] + location.crumbs).filter { !$0.isEmpty }.joined(separator: " › "))
                if !file.isDirectory { LabeledContent("Size", value: Listing.size(file.size)) }
                LabeledContent("Modified", value: file.modified.formatted(date: .abbreviated, time: .shortened))
                if file.isDirectory {
                    let loc = location.with(path: file.path)
                    Button(model.isFavorite(loc) ? "Remove from Favorites" : "Add to Favorites") { model.toggleFavorite(loc) }
                }
            }
            .navigationTitle("Info")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

struct TrackBatch: Identifiable {
    let id = UUID()
    var tracks: [Track]
}

struct CopyRequest: Identifiable {
    var picks: [Pick]
    var id: String { picks.map(\.location.path).joined(separator: "|") }
}
