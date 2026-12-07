import SwiftUI

struct SettingsView: View {
    @AppStorage(Prefs.themeMode, store: AppGroup.defaults) private var themeMode = ThemeMode.system.rawValue
    @AppStorage(Prefs.accent, store: AppGroup.defaults) private var accent = Accent.default.rawValue
    @AppStorage(Prefs.fileColors, store: AppGroup.defaults) private var fileColors = true
    @AppStorage(Prefs.showHidden, store: AppGroup.defaults) private var showHidden = false
    @AppStorage(LrcLib.enabledKey, store: AppGroup.defaults) private var lyricsOnline = true
    @AppStorage(Prefs.matchIcon, store: AppGroup.defaults) private var matchIcon = true

    var body: some View {
        NavigationStack {
            Form {
                Section("Appearance") {
                    HStack {
                        ForEach(ThemeMode.allCases) { mode in
                            Button { themeMode = mode.rawValue } label: {
                                VStack(spacing: 8) {
                                    ModePreview(mode: mode, selected: themeMode == mode.rawValue)
                                    Text(mode.label).font(.footnote).foregroundStyle(.primary)
                                    Image(systemName: themeMode == mode.rawValue ? "checkmark.circle.fill" : "circle")
                                        .foregroundStyle(themeMode == mode.rawValue ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary))
                                }
                                .frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.plain)
                            .accessibilityAddTraits(themeMode == mode.rawValue ? .isSelected : [])
                        }
                    }
                    .padding(.vertical, 8)
                }
                Section("Accent Colour") {
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 8), spacing: 12) {
                        ForEach(Accent.allCases) { a in
                            Button { accent = a.rawValue } label: {
                                Circle()
                                    .fill(a.color)
                                    .frame(width: 30, height: 30)
                                    .overlay { if accent == a.rawValue { Image(systemName: "checkmark").font(.caption.bold()).foregroundStyle(.background) } }
                                    .padding(3)
                                    .overlay { if accent == a.rawValue { Circle().stroke(a.color, lineWidth: 2) } }
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(a.label)
                            .accessibilityAddTraits(accent == a.rawValue ? .isSelected : [])
                        }
                    }
                    .padding(.vertical, 6)
                    Toggle("Colour-Coded File Types", isOn: $fileColors)
                    Toggle("Match App Icon", isOn: $matchIcon)
                }
                Section("Files") {
                    Toggle("Show Hidden Files", isOn: $showHidden)
                }
                Section {
                    Toggle("Find Lyrics Online", isOn: $lyricsOnline)
                } header: {
                    Text("Music")
                } footer: {
                    Text("For songs without an .lrc file. Sends the title, artist, album and length to LRCLIB.")
                }
                Section {
                    LabeledContent("Version", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")
                } footer: {
                    Text("Passwords are kept in the Keychain on this device only. They are never synced or backed up.")
                }
            }
            .navigationTitle("Settings")
            .onChange(of: accent) { AppIconSwitcher.apply(accent: Accent(stored: accent), match: matchIcon) }
            .onChange(of: matchIcon) { AppIconSwitcher.apply(accent: Accent(stored: accent), match: matchIcon) }
        }
    }
}

private struct ModePreview: View {
    var mode: ThemeMode
    var selected: Bool

    var body: some View {
        RoundedRectangle(cornerRadius: 12)
            .fill(fill)
            .frame(width: 58, height: 96)
            .overlay(alignment: .top) {
                VStack(alignment: .leading, spacing: 5) {
                    Capsule().fill(.tint).frame(width: 30, height: 8)
                    ForEach(0..<3, id: \.self) { _ in Capsule().fill(.gray.opacity(0.4)).frame(height: 8) }
                }
                .padding(10)
                .padding(.top, 6)
            }
            .overlay { RoundedRectangle(cornerRadius: 12).stroke(selected ? AnyShapeStyle(.tint) : AnyShapeStyle(.quaternary), lineWidth: selected ? 2.5 : 1) }
    }

    private var fill: AnyShapeStyle {
        switch mode {
        case .light: AnyShapeStyle(Color.white)
        case .dark: AnyShapeStyle(Color(white: 0.1))
        case .system: AnyShapeStyle(LinearGradient(stops: [.init(color: .white, location: 0.5), .init(color: Color(white: 0.1), location: 0.5)], startPoint: .topLeading, endPoint: .bottomTrailing))
        }
    }
}
