import QuickLook
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var size
    @State private var tab = "browse"

    var body: some View {
        @Bindable var model = model
        TabView(selection: $tab) {
            Tab("Browse", systemImage: "folder", value: "browse") { BrowseView() }
            Tab("Recents", systemImage: "clock", value: "recents") { RecentsView() }
            Tab("Transfers", systemImage: "arrow.up.arrow.down", value: "transfers") { TransfersView() }
            Tab("Settings", systemImage: "gearshape", value: "settings") { SettingsView() }
            Tab(value: "search", role: .search) { SearchView() }
            if size == .regular {
                TabSection("Servers") {
                    ForEach(model.servers) { s in
                        Tab(s.name, systemImage: ServerIcon(stored: s.icon).symbol, value: "server:" + s.id) {
                            PlaceStack(root: s.share.isEmpty ? .shares(s.id) : .folder(Location(serverId: s.id, share: s.share)))
                        }
                    }
                }
                .defaultVisibility(.hidden, for: .tabBar)
                TabSection("Favorites") {
                    ForEach(model.favorites) { f in
                        Tab(f.name, systemImage: "folder", value: "favorite:" + f.location.serverId + "/" + f.location.share + "/" + f.location.path) {
                            PlaceStack(root: .folder(f.location))
                        }
                    }
                }
                .defaultVisibility(.hidden, for: .tabBar)
                TabSection(Device.here) {
                    Tab("Offline Files", systemImage: "checkmark.circle", value: "offline") {
                        NavigationStack { OfflineFilesView() }.modifier(Inspecting())
                    }
                }
                .defaultVisibility(.hidden, for: .tabBar)
            }
        }
        .tabViewStyle(.sidebarAdaptable)
        .tabBarMinimizeBehavior(.onScrollDown)
        .onAppear { model.regularWidth = size == .regular }
        .onChange(of: size) { model.regularWidth = size == .regular }
        .onChange(of: model.pendingFolder) { if model.pendingFolder != nil { tab = "browse" } }
        .modifier(PlayerAccessory(active: model.music.active) { model.showMusic = true })
        .modifier(ExportHost())
        .fullScreenCover(item: $model.opened) { request in
            Group {
                if request.file.kind == .video {
                    VideoPlayerView(request: request)
                } else {
                    PhotoViewer(request: request).modifier(ExportHost())
                }
            }
            .environment(model)
        }
        .sheet(isPresented: $model.showMusic) { MusicView().environment(model) }
        .sheet(isPresented: Binding(get: { !model.incoming.isEmpty }, set: { if !$0 { model.incoming = [] } })) {
            CopyDestinationView(picks: [], uploads: model.incoming).environment(model)
        }
        .sheet(isPresented: Binding(get: { model.showPlayOn && !model.music.active }, set: { if !$0 { model.showPlayOn = false } })) {
            PlayOnSheet(subtitle: "Nothing playing").environment(model)
        }
        .quickLookPreview($model.quickLook)
        .onOpenURL { url in
            if url.isFileURL {
                model.incoming.append(url)
                return
            }
            guard url.scheme == "mountpoint" else { return }
            switch url.host() {
            case "music": if model.music.active { model.showMusic = true }
            case "queue":
                if model.music.active {
                    model.showQueue = true
                    model.showMusic = true
                }
            case "playon":
                if model.music.active { model.showMusic = true }
                model.showPlayOn = true
            default: break
            }
        }
        .overlay(alignment: .top) {
            if let name = model.preparing {
                Label("Opening \(name)", systemImage: "arrow.down.circle")
                    .font(.footnote.weight(.semibold))
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .glassEffect(.regular, in: .capsule)
                    .padding(.top, 4)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .overlay(alignment: .top) {
            if let notice = model.notice {
                Text(notice)
                    .font(.footnote.weight(.semibold))
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .glassEffect(.regular, in: .capsule)
                    .padding(.top, 4)
                    .padding(.horizontal, 24)
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .accessibilityIdentifier("notice")
            }
        }
        .animation(.default, value: model.preparing)
        .animation(.default, value: model.notice)
    }
}

struct PlayerAccessory: ViewModifier {
    var active: Bool
    var open: () -> Void

    func body(content: Content) -> some View {
        if #available(iOS 26.1, *) {
            content.tabViewBottomAccessory(isEnabled: active) { MiniPlayer(open: open) }
        } else if active {
            content.tabViewBottomAccessory { MiniPlayer(open: open) }
        } else {
            content
        }
    }
}

struct PlaceStack: View {
    var root: Route
    @State private var path: [Route] = []

    var body: some View {
        NavigationStack(path: $path) {
            view(root)
                .navigationDestination(for: Route.self) { view($0) }
        }
        .modifier(Inspecting())
    }

    @ViewBuilder
    private func view(_ route: Route) -> some View {
        switch route {
        case let .shares(id): SharesView(serverId: id, path: $path)
        case let .folder(loc): FolderView(location: loc, path: $path)
        case let .playlist(loc): PlaylistView(location: loc)
        }
    }
}
