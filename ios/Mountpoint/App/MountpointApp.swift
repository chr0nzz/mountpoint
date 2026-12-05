import SwiftUI

@main
struct MountpointApp: App {
    @AppStorage(Prefs.themeMode, store: AppGroup.defaults) private var themeMode = ThemeMode.system.rawValue
    @AppStorage(Prefs.accent, store: AppGroup.defaults) private var accent = Accent.default.rawValue
    @State private var model = AppModel.live()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(Accent(stored: accent).color)
                .preferredColorScheme(ThemeMode(stored: themeMode).colorScheme)
        }
    }
}
