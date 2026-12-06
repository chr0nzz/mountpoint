import QuickLook
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        @Bindable var model = model
        TabView {
            Tab("Browse", systemImage: "folder") { BrowseView() }
            Tab("Recents", systemImage: "clock") { RecentsView() }
            Tab("Transfers", systemImage: "arrow.up.arrow.down") { TransfersView() }
            Tab("Settings", systemImage: "gearshape") { SettingsView() }
            Tab(role: .search) { SearchView() }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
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
