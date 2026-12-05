import SwiftUI

struct FolderView: View {
    @Environment(AppModel.self) private var model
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

    var body: some View {
        let server = model.server(location.serverId)
        content(server)
            .navigationTitle(location.name)
            .navigationSubtitle(([server?.name ?? ""] + location.crumbs.dropLast()).filter { !$0.isEmpty }.joined(separator: " › "))
            .searchable(text: $query, prompt: "Search \(location.name)")
            .onSubmit(of: .search) { if let server { model.startSearch(server, root: location, query: query) } }
            .onChange(of: query) { if query.isEmpty { model.clearSearch() } }
            .toolbar {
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
            .refreshable { await load() }
            .task(id: location) {
                model.touch(location, isDirectory: true)
                await load()
            }
            .sheet(item: $info) { file in FileInfoView(server: server, location: location, file: file).presentationDetents([.medium]) }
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
                                                    KindTile(kind: f.kind)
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
                                .contextMenu { Button("Info", systemImage: "info.circle") { info = f } }
                            }
                        }
                    }
                } else {
                    List(files) { f in
                        Button { open(location.with(path: f.path), f) } label: { FileRow(file: f, subtitle: describe(f)) }
                            .contextMenu { Button("Info", systemImage: "info.circle") { info = f } }
                    }
                }
            }
        }
    }

    private func describe(_ f: RemoteFile) -> String {
        f.isDirectory ? f.modified.short : "\(Listing.size(f.size)) · \(f.modified.short)"
    }

    private func open(_ loc: Location, _ f: RemoteFile) {
        if f.isDirectory {
            path.append(.folder(loc))
        } else {
            model.touch(loc, isDirectory: false)
            info = f
        }
    }

    private func load() async {
        guard let server = model.server(location.serverId) else { result = .failure(SMBError(message: "This server was removed")); return }
        result = await model.list(server, location)
    }
}

extension Location {
    func with(path: String) -> Location {
        var copy = self
        copy.path = path
        return copy
    }
}

struct FileRow: View {
    var file: RemoteFile
    var subtitle: String

    var body: some View {
        HStack(spacing: 12) {
            KindTile(kind: file.kind)
            VStack(alignment: .leading, spacing: 2) {
                Text(file.name).foregroundStyle(.primary).lineLimit(1)
                if !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(1) }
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
                    KindTile(kind: file.kind, size: 44)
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
