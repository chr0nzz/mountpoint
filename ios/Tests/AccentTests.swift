import Testing
@testable import Mountpoint

struct AccentTests {
    @Test func unknownValuesFallBack() {
        #expect(Accent(stored: nil) == .mint)
        #expect(Accent(stored: "teal") == .mint)
        #expect(ThemeMode(stored: "sepia") == .system)
    }

    @Test func storedValuesRoundTrip() {
        for accent in Accent.allCases { #expect(Accent(stored: accent.rawValue) == accent) }
        for mode in ThemeMode.allCases { #expect(ThemeMode(stored: mode.rawValue) == mode) }
    }

    @Test func modesMapToSchemes() {
        #expect(ThemeMode.system.colorScheme == nil)
        #expect(ThemeMode.light.colorScheme == .light)
        #expect(ThemeMode.dark.colorScheme == .dark)
    }

    @Test func foldersUseAccentAndPlainKindsHaveNoColor() {
        #expect(FileKind.folder.hex == nil)
        #expect(FileKind.other.hex == nil)
        #expect(FileKind.image.hex != nil)
    }

    @Test func iconNamesMatchAssetSets() {
        #expect(Accent.mint.iconName == nil)
        #expect(Accent.graphite.iconName == "AppIcon-Graphite")
        #expect(Set(Accent.allCases.compactMap(\.iconName)).count == 7)
    }
}
