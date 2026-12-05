import SwiftUI

struct RootView: View {
    var body: some View {
        TabView {
            Tab("Browse", systemImage: "folder") {
                NavigationStack { Text("Browse").navigationTitle("Browse") }
            }
            Tab("Recents", systemImage: "clock") {
                NavigationStack { Text("Recents").navigationTitle("Recents") }
            }
            Tab("Transfers", systemImage: "arrow.up.arrow.down") {
                NavigationStack { Text("Transfers").navigationTitle("Transfers") }
            }
            Tab("Settings", systemImage: "gearshape") {
                NavigationStack { Text("Settings").navigationTitle("Settings") }
            }
            Tab(role: .search) {
                NavigationStack { Text("Search").navigationTitle("Search") }
            }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
    }
}
