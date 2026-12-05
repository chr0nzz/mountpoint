import SwiftUI
import WidgetKit

struct NowPlayingEntry: TimelineEntry {
    let date: Date
}

struct NowPlayingProvider: TimelineProvider {
    func placeholder(in context: Context) -> NowPlayingEntry { NowPlayingEntry(date: .now) }

    func getSnapshot(in context: Context, completion: @escaping (NowPlayingEntry) -> Void) {
        completion(NowPlayingEntry(date: .now))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<NowPlayingEntry>) -> Void) {
        completion(Timeline(entries: [NowPlayingEntry(date: .now)], policy: .never))
    }
}

struct CoverWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "dev.xyzlab.mountpoint.cover", provider: NowPlayingProvider()) { _ in
            Text("Nothing playing")
                .font(.footnote)
                .foregroundStyle(.secondary)
                .containerBackground(.fill.tertiary, for: .widget)
        }
        .configurationDisplayName("Cover")
        .description("What is playing, with the album art.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

@main
struct MountpointWidgets: WidgetBundle {
    var body: some Widget {
        CoverWidget()
    }
}
