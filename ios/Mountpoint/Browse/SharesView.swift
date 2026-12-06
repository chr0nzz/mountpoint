import SwiftUI

struct SharesView: View {
    @Environment(AppModel.self) private var model
    var serverId: String
    @Binding var path: [Route]
    @State private var result: Result<[ShareEntry], SMBError>?
    @State private var editing: Server?

    var body: some View {
        let server = model.server(serverId)
        Group {
            switch result {
            case nil:
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case let .failure(error):
                ContentUnavailableView {
                    Label("Can't Reach \(server?.name ?? "Server")", systemImage: "externaldrive.badge.exclamationmark")
                } description: {
                    Text(error.message)
                } actions: {
                    Button("Try Again") { Task { await load() } }.buttonStyle(.glass)
                }
            case let .success(shares) where shares.isEmpty:
                ContentUnavailableView("No Shares", systemImage: "folder", description: Text("This account can't see any shares. Enter a share name in the server settings."))
            case let .success(shares):
                List(shares) { s in
                    Button { path.append(.folder(Location(serverId: serverId, share: s.name))) } label: {
                        HStack(spacing: 12) {
                            KindTile(kind: .folder, name: s.name)
                            VStack(alignment: .leading) {
                                Text(s.name).foregroundStyle(.primary)
                                if !s.remark.isEmpty { Text(s.remark).font(.caption).foregroundStyle(.secondary) }
                            }
                            Spacer()
                            Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                        }
                    }
                }
            }
        }
        .navigationTitle(server?.name ?? "Server")
        .toolbar {
            if let server {
                ToolbarItem(placement: .topBarTrailing) { Button("Edit", systemImage: "pencil") { editing = server } }
            }
        }
        .sheet(item: $editing) { AddServerView(existing: $0) }
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        guard let server = model.server(serverId) else { result = .failure(SMBError(message: "This server was removed")); return }
        result = await model.shares(server)
    }
}
