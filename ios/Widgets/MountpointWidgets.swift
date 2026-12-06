import AppIntents
import SwiftUI
import WidgetKit

struct WidgetFrame<Content: View>: View {
    var entry: NowPlayingEntry
    var background: AnyView
    var padding: Bool
    @ViewBuilder var content: () -> Content

    var body: some View {
        let look = Look(snap: entry.snap)
        Group {
            if entry.snap.hasMedia {
                content()
            } else {
                EmptyWidget(accent: look.accent)
            }
        }
        .padding(padding || !entry.snap.hasMedia ? 16 : 0)
        .tint(look.accent)
        .widgetURL(URL(string: "mountpoint://music"))
        .containerBackground(for: .widget) { entry.snap.hasMedia ? background : AnyView(Color.clear.background(.background)) }
    }
}

@MainActor
private func make<V: View>(_ kind: String, _ name: String, _ description: String, _ families: [WidgetFamily], lyrics: Bool = false, margins: Bool = true, background: @escaping @MainActor @Sendable (NowPlayingEntry) -> AnyView = { _ in AnyView(Color.clear.background(.background)) }, @ViewBuilder content: @escaping @MainActor @Sendable (NowPlayingEntry) -> V) -> some WidgetConfiguration {
    StaticConfiguration(kind: "dev.xyzlab.mountpoint.\(kind)", provider: NowPlayingProvider(lyrics: lyrics)) { entry in
        WidgetFrame(entry: entry, background: background(entry), padding: margins) { content(entry) }
    }
    .configurationDisplayName(name)
    .description(description)
    .supportedFamilies(families)
    .contentMarginsDisabled()
}

struct CoverSmallWidget: Widget {
    var body: some WidgetConfiguration {
        make("cover.small", "Cover", "Art fills the widget, with play and Play On buttons.", [.systemSmall],
             background: { e in AnyView(ZStack { ArtView(art: e.art, accent: Look(snap: e.snap).accent); LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: UnitPoint(x: 0.5, y: 0.38), endPoint: .bottom) }) }) { CoverView(entry: $0) }
    }
}

struct CoverMediumWidget: Widget {
    var body: some WidgetConfiguration { make("cover.medium", "Cover", "Art, where it plays, progress and controls.", [.systemMedium]) { CoverView(entry: $0) } }
}

struct TurntableWidget: Widget {
    var body: some WidgetConfiguration { make("turntable", "Turntable", "A record with the needle down while playing.", [.systemSmall]) { TurntableView(entry: $0) } }
}

struct SleeveWidget: Widget {
    var body: some WidgetConfiguration { make("sleeve", "Sleeve", "The record slides out of the cover while playing.", [.systemMedium]) { SleeveView(entry: $0) } }
}

struct CassetteWidget: Widget {
    var body: some WidgetConfiguration {
        make("cassette", "Cassette", "Tape label and keys for the controls.", [.systemMedium],
             background: { _ in AnyView(Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.15, alpha: 1) : UIColor(red: 0.91, green: 0.89, blue: 0.85, alpha: 1) })) }) { CassetteView(entry: $0) }
    }
}

struct WheelWidget: Widget {
    var body: some WidgetConfiguration {
        make("wheel", "Click Wheel", "The top of the wheel picks where it plays.", [.systemSmall],
             background: { _ in AnyView(LinearGradient(colors: [Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.18, alpha: 1) : UIColor(white: 0.96, alpha: 1) }), Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(white: 0.1, alpha: 1) : UIColor(white: 0.86, alpha: 1) })], startPoint: .topLeading, endPoint: .bottomTrailing)) }) { WheelView(entry: $0) }
    }
}

struct BigTypeWidget: Widget {
    var body: some WidgetConfiguration { make("bigtype", "Big Type", "Level bars and the title set large.", [.systemSmall]) { BigTypeView(entry: $0) } }
}

struct LyricsWidget: Widget {
    var body: some WidgetConfiguration {
        make("lyrics", "Lyrics", "Reads .lrc files next to the song.", [.systemMedium], lyrics: true, background: { _ in AnyView(LyricsView.background) }) { LyricsView(entry: $0) }
    }
}

struct PlayOnWidget: Widget {
    var body: some WidgetConfiguration { make("playon", "Play On", "Switch speakers from the Home Screen.", [.systemMedium]) { PlayOnView(entry: $0) } }
}

struct LargeWidget: Widget {
    var body: some WidgetConfiguration { make("large", "Large", "Art, controls, speakers and up next.", [.systemLarge], margins: false) { LargeView(entry: $0) } }
}

struct LockScreenWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "dev.xyzlab.mountpoint.lock", provider: NowPlayingProvider()) { entry in
            LockContent(entry: entry).containerBackground(for: .widget) { Color.clear }.widgetURL(URL(string: "mountpoint://music"))
        }
        .configurationDisplayName("Now Playing")
        .description("Progress and play on the Lock Screen.")
        .supportedFamilies([.accessoryCircular, .accessoryRectangular])
    }

    struct LockContent: View {
        var entry: NowPlayingEntry
        @Environment(\.widgetFamily) private var family
        var body: some View {
            if !entry.snap.hasMedia {
                Image(systemName: "music.note").font(.title3)
            } else if family == .accessoryCircular {
                LockCircularView(entry: entry)
            } else {
                LockRectangularView(entry: entry)
            }
        }
    }
}

@main
struct MountpointWidgets: WidgetBundle {
    var body: some Widget {
        CoverSmallWidget()
        CoverMediumWidget()
        TurntableWidget()
        SleeveWidget()
        CassetteWidget()
        WheelWidget()
        BigTypeWidget()
        LyricsWidget()
        PlayOnWidget()
        LargeWidget()
        LockScreenWidget()
    }
}
