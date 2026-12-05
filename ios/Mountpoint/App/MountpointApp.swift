import SwiftUI

@main
struct MountpointApp: App {
    @AppStorage("themeMode", store: AppGroup.defaults) private var themeMode = ThemeMode.system.rawValue
    @AppStorage("accent", store: AppGroup.defaults) private var accent = Accent.default.rawValue

    var body: some Scene {
        WindowGroup {
            RootView()
                .tint(Accent(stored: accent).color)
                .preferredColorScheme(ThemeMode(stored: themeMode).colorScheme)
        }
    }
}
