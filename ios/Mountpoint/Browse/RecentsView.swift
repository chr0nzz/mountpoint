import SwiftUI

struct RecentsView: View {
    @Environment(AppModel.self) private var model
    @State private var path: [Route] = []

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if model.recents.isEmpty {
                    ContentUnavailableView("Nothing Yet", systemImage: "clock", description: Text("Folders and files you open show up here."))
                } else {
                    List(model.recents) { r in
                        Button {
                            path.append(.folder(r.isDirectory ? r.location : (r.location.parent ?? r.location)))
                        } label: {
                            FileRow(
                                file: RemoteFile(name: r.name, path: r.path, isDirectory: r.isDirectory, size: 0, modified: r.openedAt, hidden: false),
                                subtitle: ([model.server(r.serverId)?.name ?? ""] + r.location.crumbs.dropLast()).filter { !$0.isEmpty }.joined(separator: " › ")
                            )
                        }
                    }
                }
            }
            .navigationTitle("Recents")
            .toolbar {
                if !model.recents.isEmpty {
                    ToolbarItem(placement: .topBarTrailing) { Button("Clear") { model.clearRecents() } }
                }
            }
            .navigationDestination(for: Route.self) { route in
                switch route {
                case let .shares(id): SharesView(serverId: id, path: $path)
                case let .folder(loc): FolderView(location: loc, path: $path)
                }
            }
        }
    }
}

struct TransfersView: View {
    var body: some View {
        NavigationStack {
            ContentUnavailableView("No Transfers", systemImage: "arrow.up.arrow.down", description: Text("Saving, copying and offline downloads show up here."))
                .navigationTitle("Transfers")
        }
    }
}

struct SearchView: View {
    @Environment(AppModel.self) private var model
    @State private var query = ""
    @State private var path: [Route] = []

    var body: some View {
        NavigationStack(path: $path) {
            List {
                let q = query.trimmingCharacters(in: .whitespaces)
                let servers = model.servers.filter { q.isEmpty || $0.name.localizedCaseInsensitiveContains(q) || $0.host.localizedCaseInsensitiveContains(q) }
                let favorites = model.favorites.filter { q.isEmpty || $0.name.localizedCaseInsensitiveContains(q) }
                let recents = model.recents.filter { !q.isEmpty && $0.name.localizedCaseInsensitiveContains(q) }
                if !servers.isEmpty {
                    Section("Servers") {
                        ForEach(servers) { s in
                            Button { path.append(s.share.isEmpty ? .shares(s.id) : .folder(Location(serverId: s.id, share: s.share))) } label: {
                                ServerRow(server: s, status: model.status[s.id])
                            }
                        }
                    }
                }
                if !favorites.isEmpty {
                    Section("Favorites") {
                        ForEach(favorites) { f in
                            Button { path.append(.folder(f.location)) } label: {
                                FileRow(file: RemoteFile(name: f.name, path: f.path, isDirectory: true, size: 0, modified: .now, hidden: false), subtitle: model.server(f.serverId)?.name ?? "")
                            }
                        }
                    }
                }
                if !recents.isEmpty {
                    Section("Recents") {
                        ForEach(recents) { r in
                            Button { path.append(.folder(r.isDirectory ? r.location : (r.location.parent ?? r.location))) } label: {
                                FileRow(file: RemoteFile(name: r.name, path: r.path, isDirectory: r.isDirectory, size: 0, modified: r.openedAt, hidden: false), subtitle: model.server(r.serverId)?.name ?? "")
                            }
                        }
                    }
                }
            }
            .overlay {
                if model.servers.isEmpty { ContentUnavailableView("No Servers", systemImage: "magnifyingglass", description: Text("Add a server in Browse first.")) }
            }
            .navigationTitle("Search")
            .searchable(text: $query, prompt: "Servers, favorites and recents")
            .navigationDestination(for: Route.self) { route in
                switch route {
                case let .shares(id): SharesView(serverId: id, path: $path)
                case let .folder(loc): FolderView(location: loc, path: $path)
                }
            }
        }
    }
}
