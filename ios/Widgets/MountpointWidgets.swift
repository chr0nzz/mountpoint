import SwiftUI
import WidgetKit

struct NowPlayingWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "dev.xyzlab.mountpoint.nowplaying", provider: NowPlayingProvider()) { entry in
            NowPlayingView(entry: entry)
                .widgetURL(URL(string: "mountpoint://music"))
                .containerBackground(.background, for: .widget)
        }
        .configurationDisplayName("Now Playing")
        .description("Controls for what's playing, and where.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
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
        NowPlayingWidget()
        LockScreenWidget()
    }
}
