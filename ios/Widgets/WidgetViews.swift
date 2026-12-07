import AppIntents
import SwiftUI
import WidgetKit

struct NowPlayingEntry: TimelineEntry {
    let date: Date
    let snap: NowPlayingSnapshot
    let art: UIImage?
}

struct NowPlayingProvider: TimelineProvider {
    func placeholder(in context: Context) -> NowPlayingEntry { NowPlayingEntry(date: .now, snap: .sample, art: nil) }

    func getSnapshot(in context: Context, completion: @escaping (NowPlayingEntry) -> Void) {
        let snap = WidgetStore.read()
        completion(context.isPreview || !snap.hasMedia ? NowPlayingEntry(date: .now, snap: .sample, art: nil) : NowPlayingEntry(date: .now, snap: snap, art: WidgetStore.art()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<NowPlayingEntry>) -> Void) {
        let snap = WidgetStore.read()
        let entry = NowPlayingEntry(date: .now, snap: snap, art: WidgetStore.art())
        let policy: TimelineReloadPolicy = snap.playing && snap.duration > 0 ? .after(snap.endsAt.addingTimeInterval(2)) : .never
        completion(Timeline(entries: [entry], policy: policy))
    }
}

struct Look {
    let snap: NowPlayingSnapshot
    var accent: Color { Accent(rawValue: snap.accent)?.color ?? Accent.default.color }

    var outputSymbol: String {
        switch snap.outputKind {
        case "tv": "tv"
        case "speaker": "hifispeaker"
        default: "airplay.audio"
        }
    }

    @MainActor var outputName: String { snap.outputKind == "phone" ? Device.thisOne : snap.output }
}

struct ArtView: View {
    var art: UIImage?
    var accent: Color
    var body: some View {
        if let art {
            Image(uiImage: art).resizable().widgetAccentedRenderingMode(.desaturated).scaledToFill()
        } else {
            ZStack {
                LinearGradient(colors: [accent.opacity(0.9), accent.opacity(0.45)], startPoint: .topLeading, endPoint: .bottomTrailing)
                Image(systemName: "music.note").font(.system(size: 24, weight: .semibold)).foregroundStyle(.white.opacity(0.9))
            }
        }
    }
}

struct Cover: View {
    var entry: NowPlayingEntry
    var size: CGFloat
    var radius: CGFloat
    var body: some View {
        ArtView(art: entry.art, accent: Look(snap: entry.snap).accent)
            .frame(width: size, height: size)
            .clipShape(.rect(cornerRadius: radius, style: .continuous))
    }
}

struct Progress: View {
    var snap: NowPlayingSnapshot
    var tint: Color
    var body: some View {
        Group {
            if snap.playing, snap.duration > 0 {
                ProgressView(timerInterval: snap.startedAt...snap.endsAt, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }
            } else {
                ProgressView(value: min(snap.position, max(snap.duration, 1)), total: max(snap.duration, 1))
            }
        }
        .progressViewStyle(.linear)
        .tint(tint)
        .labelsHidden()
    }
}

struct PlayButton: View {
    var snap: NowPlayingSnapshot
    var size: CGFloat
    var fill: Color
    var body: some View {
        Button(intent: TogglePlaybackIntent()) {
            Image(systemName: snap.playing ? "pause.fill" : "play.fill")
                .font(.system(size: size * 0.4, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: size, height: size)
                .background(fill, in: .circle)
                .widgetAccentable()
        }
        .buttonStyle(.plain)
        .accessibilityLabel(snap.playing ? "Pause" : "Play")
    }
}

struct IconButton<I: AppIntent>: View {
    var intent: I
    var symbol: String
    var label: String
    var size: CGFloat = 17
    var body: some View {
        Button(intent: intent) {
            Image(systemName: symbol).font(.system(size: size, weight: .semibold)).frame(width: size * 2, height: size * 2)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

struct HeartButton: View {
    var snap: NowPlayingSnapshot
    var size: CGFloat = 16
    var body: some View {
        if snap.canFavorite {
            Button(intent: ToggleFavoriteIntent()) {
                Image(systemName: snap.favorite ? "heart.fill" : "heart")
                    .font(.system(size: size, weight: .semibold))
                    .foregroundStyle(snap.favorite ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                    .frame(width: size * 2.1, height: size * 2.1)
                    .widgetAccentable(snap.favorite)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(snap.favorite ? "Remove from Favorite Songs" : "Add to Favorite Songs")
        }
    }
}

struct Where: View {
    var snap: NowPlayingSnapshot
    var body: some View {
        if snap.outputKind != "phone" {
            Label(snap.output, systemImage: Look(snap: snap).outputSymbol)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(.tint)
                .lineLimit(1)
                .widgetAccentable()
        }
    }
}

struct EmptyWidget: View {
    var accent: Color
    @Environment(\.widgetFamily) private var family
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ArtView(art: nil, accent: accent).frame(width: 44, height: 44).clipShape(.rect(cornerRadius: 10, style: .continuous))
            Spacer(minLength: 0)
            Text("Nothing Playing").font(.headline)
            Text(family == .systemSmall ? "Open Mountpoint" : "Open Mountpoint to play music").font(.subheadline).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }
}

struct NowPlayingView: View {
    var entry: NowPlayingEntry
    @Environment(\.widgetFamily) private var family

    var body: some View {
        let look = Look(snap: entry.snap)
        Group {
            if !entry.snap.hasMedia {
                EmptyWidget(accent: look.accent)
            } else {
                switch family {
                case .systemSmall: SmallView(entry: entry)
                case .systemLarge: LargeView(entry: entry)
                default: MediumView(entry: entry)
                }
            }
        }
        .tint(look.accent)
    }
}

struct SmallView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .top) {
                Cover(entry: entry, size: 58, radius: 12)
                Spacer(minLength: 0)
                PlayButton(snap: s, size: 42, fill: Look(snap: s).accent)
            }
            Spacer(minLength: 0)
            Where(snap: s)
            Text(s.title).font(.headline).lineLimit(1)
            Text(s.artist.isEmpty ? s.album : s.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }
}

struct MediumView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        HStack(spacing: 14) {
            GeometryReader { g in
                Cover(entry: entry, size: min(g.size.width, g.size.height), radius: 14)
            }
            .aspectRatio(1, contentMode: .fit)
            VStack(alignment: .leading, spacing: 2) {
                Text(s.title).font(.headline).lineLimit(1)
                Text(s.artist.isEmpty ? s.album : s.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                Where(snap: s)
                Spacer(minLength: 0)
                Progress(snap: s, tint: look.accent).padding(.bottom, 4)
                HStack(spacing: 6) {
                    IconButton(intent: PreviousTrackIntent(), symbol: s.book ? "gobackward.15" : "backward.fill", label: s.book ? "Back 15 Seconds" : "Previous")
                    PlayButton(snap: s, size: 38, fill: look.accent)
                    IconButton(intent: NextTrackIntent(), symbol: s.book ? "goforward.30" : "forward.fill", label: s.book ? "Forward 30 Seconds" : "Next")
                    Spacer(minLength: 0)
                    HeartButton(snap: s)
                    Link(destination: URL(string: "mountpoint://playon")!) {
                        Image(systemName: look.outputSymbol).font(.system(size: 16, weight: .semibold)).frame(width: 34, height: 34)
                    }
                    .accessibilityLabel("Play On")
                }
                .foregroundStyle(.primary)
            }
        }
    }
}

struct LargeView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Cover(entry: entry, size: 64, radius: 14)
                VStack(alignment: .leading, spacing: 1) {
                    Text(s.title).font(.headline).lineLimit(1)
                    Text(s.artist.isEmpty ? s.album : s.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    Where(snap: s)
                }
            }
            Progress(snap: s, tint: look.accent).padding(.top, 12)
            HStack {
                if s.playing, s.duration > 0 {
                    Text(s.startedAt, style: .timer)
                } else {
                    Text(Duration.seconds(s.position).formatted(.time(pattern: .minuteSecond)))
                }
                Spacer()
                Text(Duration.seconds(s.duration).formatted(.time(pattern: .minuteSecond)))
            }
            .font(.caption2.monospacedDigit())
            .foregroundStyle(.secondary)
            .padding(.top, 3)
            HStack(spacing: 18) {
                HeartButton(snap: s, size: 17)
                Spacer(minLength: 0)
                IconButton(intent: PreviousTrackIntent(), symbol: s.book ? "gobackward.15" : "backward.fill", label: s.book ? "Back 15 Seconds" : "Previous", size: 18)
                PlayButton(snap: s, size: 44, fill: look.accent)
                IconButton(intent: NextTrackIntent(), symbol: s.book ? "goforward.30" : "forward.fill", label: s.book ? "Forward 30 Seconds" : "Next", size: 18)
                Spacer(minLength: 0)
                Link(destination: URL(string: "mountpoint://playon")!) {
                    Image(systemName: s.outputKind == "phone" ? "airplay.audio" : look.outputSymbol).font(.system(size: 17, weight: .semibold)).frame(width: 36, height: 36)
                }
                .accessibilityLabel("Play On")
            }
            .foregroundStyle(.primary)
            .padding(.top, 2)
            if !s.upNext.isEmpty {
                Link(destination: URL(string: "mountpoint://queue")!) {
                    HStack {
                        Text("Up Next").font(.caption.weight(.semibold))
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption2.weight(.semibold))
                    }
                    .foregroundStyle(.tint)
                    .widgetAccentable()
                }
                .padding(.top, 6)
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(s.upNext.prefix(6)) { item in
                        Button(intent: PlayQueueItemIntent(item.id)) {
                            Text(item.title).font(.subheadline).lineLimit(1).frame(maxWidth: .infinity, minHeight: 26, alignment: .leading).contentShape(.rect)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

struct LockCircularView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        ZStack {
            if s.playing, s.duration > 0 {
                ProgressView(timerInterval: s.startedAt...s.endsAt, countsDown: false) { EmptyView() } currentValueLabel: { EmptyView() }.progressViewStyle(.circular)
            } else {
                ProgressView(value: min(s.position, max(s.duration, 1)), total: max(s.duration, 1)).progressViewStyle(.circular)
            }
            Button(intent: TogglePlaybackIntent()) { Image(systemName: s.playing ? "pause.fill" : "play.fill").font(.system(size: 16, weight: .bold)) }.buttonStyle(.plain)
        }
        .widgetAccentable()
    }
}

struct LockRectangularView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        VStack(alignment: .leading, spacing: 1) {
            HStack(spacing: 4) {
                Image(systemName: s.playing ? "waveform" : "pause.fill").font(.caption2.weight(.bold)).widgetAccentable()
                Text(s.title).font(.headline).lineLimit(1)
            }
            Text(s.outputKind == "phone" ? s.artist : "\(s.artist) · \(s.output)").font(.caption).lineLimit(1)
            Progress(snap: s, tint: .primary).widgetAccentable()
        }
    }
}
