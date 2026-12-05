import SwiftUI

enum Accent: String, CaseIterable, Identifiable, Sendable {
    case mint, blue, indigo, violet, coral, amber, lime, graphite

    static let `default` = Accent.mint

    var id: String { rawValue }

    var label: String { rawValue.capitalized }

    var darkHex: UInt32 {
        switch self {
        case .mint: 0x5EEAD4
        case .blue: 0x4DA3FF
        case .indigo: 0x8B9BFF
        case .violet: 0xC3A3FF
        case .coral: 0xFF8F80
        case .amber: 0xFFC53D
        case .lime: 0xB8E65A
        case .graphite: 0xE4E6EA
        }
    }

    var lightHex: UInt32 {
        switch self {
        case .mint: 0x0D9488
        case .blue: 0x0A6CFF
        case .indigo: 0x4F46E5
        case .violet: 0x7C3AED
        case .coral: 0xE5484D
        case .amber: 0xB45309
        case .lime: 0x4D7C0F
        case .graphite: 0x1F2328
        }
    }

    var color: Color {
        Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(hex: darkHex) : UIColor(hex: lightHex) })
    }

    init(stored: String?) {
        self = stored.flatMap(Accent.init(rawValue:)) ?? .default
    }
}

enum ThemeMode: String, CaseIterable, Identifiable, Sendable {
    case system, light, dark

    var id: String { rawValue }

    var label: String {
        switch self {
        case .system: "Automatic"
        case .light: "Light"
        case .dark: "Dark"
        }
    }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }

    init(stored: String?) {
        self = stored.flatMap(ThemeMode.init(rawValue:)) ?? .system
    }
}

enum FileKind: String, Sendable, CaseIterable {
    case folder, image, video, audio, document, archive, other

    var symbol: String {
        switch self {
        case .folder: "folder.fill"
        case .image: "photo"
        case .video: "film"
        case .audio: "music.note"
        case .document: "doc.text"
        case .archive: "doc.zipper"
        case .other: "doc"
        }
    }

    var hex: (dark: UInt32, light: UInt32)? {
        switch self {
        case .image: (0xF472B6, 0xDB2777)
        case .video: (0xA78BFA, 0x7C3AED)
        case .audio: (0xFBBF24, 0xD97706)
        case .document: (0x60A5FA, 0x2563EB)
        case .archive: (0x94A3B8, 0x64748B)
        case .folder, .other: nil
        }
    }

    func tint(accent: Accent, colored: Bool) -> Color {
        if self == .folder { return accent.color }
        guard colored, let hex else { return .secondary }
        return Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(hex: hex.dark) : UIColor(hex: hex.light) })
    }
}

extension UIColor {
    convenience init(hex: UInt32) {
        self.init(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}

enum AppGroup {
    static let id = "group.dev.xyzlab.mountpoint"
    static var defaults: UserDefaults { UserDefaults(suiteName: id) ?? .standard }
}
