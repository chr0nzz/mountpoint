import SwiftUI

struct RootView: View {
    var body: some View {
        TabView {
            Tab("Browse", systemImage: "folder") { BrowseView() }
            Tab("Recents", systemImage: "clock") { RecentsView() }
            Tab("Transfers", systemImage: "arrow.up.arrow.down") { TransfersView() }
            Tab("Settings", systemImage: "gearshape") { SettingsView() }
            Tab(role: .search) { SearchView() }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .modifier(ExportHost())
    }
}
