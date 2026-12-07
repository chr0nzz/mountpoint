import SwiftUI

struct BrowseView: View {
    @Environment(AppModel.self) private var model
    @State private var path: [Route] = []
    @State private var adding = false
    @State private var editing: Server?
    @State private var removing: Server?

    var body: some View {
        NavigationStack(path: $path) {
            List {
                if model.servers.isEmpty {
                    Section {
                        ContentUnavailableView {
                            Label("No Servers", systemImage: "externaldrive.connected.to.line.below")
                        } description: {
                            Text("Add your NAS, PC or Mac to start browsing.")
                        } actions: {
                            Button("Add Server") { adding = true }.buttonStyle(.glassProminent)
                        }
                    }
                } else {
                    Section("Servers") {
                        ForEach(model.servers) { s in
                            Button { open(s) } label: { ServerRow(server: s, status: model.status[s.id]) }
                                .contextMenu {
                                    Button("Edit", systemImage: "pencil") { editing = s }
                                    Button("Remove", systemImage: "trash", role: .destructive) { removing = s }
                                }
                                .swipeActions {
                                    Button("Remove", systemImage: "trash", role: .destructive) { removing = s }
                                    Button("Edit", systemImage: "pencil") { editing = s }
                                }
                        }
                    }
                }
                if !model.favorites.isEmpty {
                    Section("Favorites") {
                        LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                            ForEach(model.favorites) { f in
                                Button { path.append(.folder(f.location)) } label: {
                                    VStack(alignment: .leading, spacing: 10) {
                                        KindTile(kind: .folder, name: f.name)
                                        VStack(alignment: .leading, spacing: 1) {
                                            Text(f.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                                            Text(model.server(f.serverId)?.name ?? "").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                        }
                                    }
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .padding(14)
                                    .background(.background.secondary, in: .rect(cornerRadius: 22))
                                }
                                .buttonStyle(.plain)
                                .contextMenu {
                                    Button("Remove from Favorites", systemImage: "star.slash") { model.toggleFavorite(f.location) }
                                }
                            }
                        }
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                    }
                }
                let reading = model.books.filter { b in !b.finished && model.servers.contains { $0.id == b.serverId } }.prefix(5)
                if !reading.isEmpty {
                    Section("Continue Listening") {
                        ForEach(Array(reading)) { b in
                            Button { model.resumeBook(b) } label: {
                                VStack(alignment: .leading, spacing: 6) {
                                    Label {
                                        VStack(alignment: .leading) {
                                            Text(b.title).foregroundStyle(.primary).lineLimit(1)
                                            let left = Int(max(0, b.duration - b.position) / 60)
                                            Text(([b.author.isEmpty ? nil : b.author, "\(Int(b.fraction * 100))%", left >= 60 ? "\(left / 60) h \(left % 60) min left" : (left > 0 ? "\(left) min left" : "Under a minute left")] as [String?]).compactMap { $0 }.joined(separator: " · "))
                                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                        }
                                    } icon: {
                                        Image(systemName: "book.closed")
                                    }
                                    ProgressView(value: b.fraction).tint(.accentColor)
                                }
                            }
                            .swipeActions { Button("Remove", systemImage: "xmark", role: .destructive) { model.removeBook(b) } }
                            .contextMenu { Button("Remove from Continue Listening", systemImage: "xmark") { model.removeBook(b) } }
                        }
                    }
                }
                let lists = model.playlists.filter { p in model.servers.contains { $0.id == p.serverId } }.prefix(8)
                if !lists.isEmpty || !model.favoriteSongs.isEmpty || !model.localPlaylists.isEmpty {
                    Section("Playlists") {
                        if !model.favoriteSongs.isEmpty {
                            NavigationLink {
                                FavoriteSongsView()
                            } label: {
                                Label {
                                    VStack(alignment: .leading) {
                                        Text("Favorite Songs")
                                        Text("\(model.favoriteSongs.count) \(model.favoriteSongs.count == 1 ? "song" : "songs")").font(.caption).foregroundStyle(.secondary)
                                    }
                                } icon: {
                                    Image(systemName: "heart.fill")
                                }
                            }
                        }
                        ForEach(model.localPlaylists) { p in
                            NavigationLink {
                                LocalPlaylistView(id: p.id)
                            } label: {
                                Label {
                                    VStack(alignment: .leading) {
                                        Text(p.name)
                                        Text("\(p.count) \(p.count == 1 ? "song" : "songs")").font(.caption).foregroundStyle(.secondary)
                                    }
                                } icon: {
                                    Image(systemName: "music.note.list")
                                }
                            }
                        }
                        ForEach(Array(lists)) { p in
                            Button { path.append(.playlist(p.location)) } label: {
                                Label {
                                    VStack(alignment: .leading) {
                                        Text(p.name).foregroundStyle(.primary)
                                        Text("\(p.count) \(p.count == 1 ? "song" : "songs") · " + ([model.server(p.serverId)?.name ?? ""] + p.location.crumbs.dropLast()).joined(separator: " › "))
                                            .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                    }
                                } icon: {
                                    Image(systemName: "music.note.list")
                                }
                            }
                            .swipeActions { Button("Remove", systemImage: "xmark", role: .destructive) { model.forgetPlaylist(p.location) } }
                            .contextMenu { Button("Remove from This List", systemImage: "xmark") { model.forgetPlaylist(p.location) } }
                        }
                    }
                }
                Section(Device.here) {
                    NavigationLink {
                        OfflineFilesView()
                    } label: {
                        Label {
                            VStack(alignment: .leading) {
                                Text("Offline Files")
                                let files = model.transfers.offline
                                Text(files.isEmpty ? "Files kept on this device" : "\(files.count) \(files.count == 1 ? "file" : "files") · \(Listing.size(files.reduce(0) { $0 + $1.size }))")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        } icon: {
                            Image(systemName: "checkmark.circle")
                        }
                    }
                }
            }
            .navigationTitle("Browse")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Add Server", systemImage: "plus") { adding = true }
                }
            }
            .refreshable { await model.refreshStatus() }
            .task(id: model.servers.map(\.id)) { await model.refreshStatus() }
            .navigationDestination(for: Route.self) { route in
                switch route {
                case let .shares(id): SharesView(serverId: id, path: $path)
                case let .folder(loc): FolderView(location: loc, path: $path)
                case let .playlist(loc): PlaylistView(location: loc)
                }
            }
            .sheet(isPresented: $adding) { AddServerView(existing: nil) }
            .sheet(item: $editing) { AddServerView(existing: $0) }
            .alert("Remove \(removing?.name ?? "")?", isPresented: Binding(get: { removing != nil }, set: { if !$0 { removing = nil } })) {
                Button("Remove", role: .destructive) { if let s = removing { model.delete(s.id) }; removing = nil }
                Button("Cancel", role: .cancel) { removing = nil }
            } message: {
                Text("Its password, favorites and recents are removed from this iPhone. Nothing changes on the server.")
            }
        }
        .modifier(Inspecting())
        .task(id: model.pendingFolder) {
            guard let target = model.pendingFolder else { return }
            model.pendingFolder = nil
            path = [.folder(target)]
        }
    }

    private func open(_ s: Server) {
        path.append(s.share.isEmpty ? .shares(s.id) : .folder(Location(serverId: s.id, share: s.share)))
    }
}

struct ServerRow: View {
    var server: Server
    var status: Status?

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: ServerIcon(stored: server.icon).symbol)
                .font(.system(size: 15))
                .foregroundStyle(.primary)
                .frame(width: 34, height: 34)
                .background(.quaternary, in: .rect(cornerRadius: 10))
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    StatusDot(online: online)
                    Text(server.name).font(.body.weight(.semibold)).foregroundStyle(Color.primary).lineLimit(1)
                }
                Text(subtitle).font(.footnote).foregroundStyle(Color.secondary).lineLimit(1)
                if case let .online(_, space?) = status {
                    UsageBar(fraction: space.fraction).padding(.top, 4)
                }
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
        }
        .contentShape(.rect)
    }

    private var online: Bool? {
        switch status {
        case .online: true
        case .offline: false
        default: nil
        }
    }

    private var subtitle: String {
        switch status {
        case let .offline(reason): reason
        case let .online(address, space):
            address + (space.map { " · \(Listing.size($0.used)) of \(Listing.size($0.total))" } ?? "")
        default: server.host
        }
    }
}
