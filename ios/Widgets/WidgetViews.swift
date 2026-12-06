import AppIntents
import SwiftUI
import WidgetKit

struct NowPlayingEntry: TimelineEntry {
    let date: Date
    let snap: NowPlayingSnapshot
    let art: UIImage?
}

struct NowPlayingProvider: TimelineProvider {
    var lyrics = false

    func placeholder(in context: Context) -> NowPlayingEntry { NowPlayingEntry(date: .now, snap: .sample, art: nil) }

    func getSnapshot(in context: Context, completion: @escaping (NowPlayingEntry) -> Void) {
        let snap = WidgetStore.read()
        completion(context.isPreview || !snap.hasMedia ? NowPlayingEntry(date: .now, snap: .sample, art: nil) : NowPlayingEntry(date: .now, snap: snap, art: WidgetStore.art()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<NowPlayingEntry>) -> Void) {
        let snap = WidgetStore.read()
        let art = WidgetStore.art()
        var entries = [NowPlayingEntry(date: .now, snap: snap, art: art)]
        if lyrics, snap.playing, !snap.lyrics.isEmpty {
            let now = Date.now
            let times = snap.lyrics.map { snap.startedAt.addingTimeInterval($0.time) }.filter { $0 > now }.prefix(60)
            entries += times.map { NowPlayingEntry(date: $0, snap: snap, art: art) }
        }
        let policy: TimelineReloadPolicy = snap.playing && snap.duration > 0 ? .after(snap.endsAt.addingTimeInterval(2)) : .never
        completion(Timeline(entries: entries, policy: policy))
    }
}

struct Look {
    let snap: NowPlayingSnapshot
    var accent: Color { Accent(rawValue: snap.accent)?.color ?? Accent.default.color }
}

struct ArtView: View {
    var art: UIImage?
    var accent: Color
    var body: some View {
        if let art {
            Image(uiImage: art).resizable().widgetAccentedRenderingMode(.desaturated).scaledToFill()
        } else {
            ZStack {
                LinearGradient(colors: [accent, accent.opacity(0.45)], startPoint: .topLeading, endPoint: .bottomTrailing)
                Image(systemName: "music.note").font(.system(size: 28, weight: .semibold)).foregroundStyle(.white.opacity(0.85))
            }
        }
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
                GeometryReader { g in
                    ZStack(alignment: .leading) {
                        Capsule().fill(Color.secondary.opacity(0.25))
                        Capsule().fill(tint).frame(width: g.size.width * CGFloat(snap.duration > 0 ? min(1, snap.position / snap.duration) : 0))
                    }
                }
                .frame(height: 4)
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
    var fg: Color = .white
    var body: some View {
        Button(intent: TogglePlaybackIntent()) {
            Image(systemName: snap.playing ? "pause.fill" : "play.fill")
                .font(.system(size: size * 0.42, weight: .semibold))
                .foregroundStyle(fg)
                .frame(width: size, height: size)
                .background(fill, in: .circle)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(snap.playing ? "Pause" : "Play")
    }
}

struct IconButton<I: AppIntent>: View {
    var intent: I
    var symbol: String
    var size: CGFloat = 18
    var body: some View {
        Button(intent: intent) { Image(systemName: symbol).font(.system(size: size, weight: .semibold)).frame(width: size * 1.8, height: size * 1.8) }
            .buttonStyle(.plain)
    }
}

struct OutputChip: View {
    var snap: NowPlayingSnapshot
    var accent: Color
    var body: some View {
        Link(destination: URL(string: "mountpoint://playon")!) {
            HStack(spacing: 4) {
                Image(systemName: snap.outputKind == "phone" ? "airplay.audio" : (snap.outputKind == "tv" ? "tv" : "hifispeaker")).font(.system(size: 10, weight: .bold))
                Text(snap.output).font(.system(size: 11, weight: .semibold)).lineLimit(1)
            }
            .padding(.horizontal, 8).frame(height: 22)
            .foregroundStyle(accent)
            .background(accent.opacity(0.16), in: .capsule)
        }
    }
}

struct EmptyWidget: View {
    var accent: Color
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Image(systemName: "music.note").font(.title2.weight(.semibold)).foregroundStyle(accent)
            Spacer(minLength: 0)
            Text("Nothing playing").font(.headline)
            Text("Open a song in Mountpoint").font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }
}

struct Vinyl: View {
    var art: UIImage?
    var accent: Color
    var body: some View {
        GeometryReader { g in
            let s = min(g.size.width, g.size.height)
            ZStack {
                Circle().fill(Color(white: 0.07))
                ForEach(0..<14, id: \.self) { i in
                    Circle().stroke(Color(white: i.isMultiple(of: 2) ? 0.13 : 0.09), lineWidth: 1).padding(s * (0.02 + CGFloat(i) * 0.022))
                }
                AngularGradient(colors: [.clear, .white.opacity(0.14), .clear, .clear, .white.opacity(0.1), .clear], center: .center).clipShape(.circle)
                ArtView(art: art, accent: accent).frame(width: s * 0.34, height: s * 0.34).clipShape(.circle)
                Circle().fill(Color(white: 0.04)).frame(width: s * 0.04, height: s * 0.04)
            }
            .frame(width: s, height: s)
            .shadow(color: .black.opacity(0.4), radius: 6, y: 3)
        }
        .aspectRatio(1, contentMode: .fit)
    }
}

struct Tonearm: View {
    var playing: Bool
    var length: CGFloat
    var body: some View {
        ZStack(alignment: .top) {
            Capsule().fill(LinearGradient(colors: [Color(white: 0.9), Color(white: 0.63)], startPoint: .top, endPoint: .bottom))
                .frame(width: 4, height: length)
            RoundedRectangle(cornerRadius: 3).fill(Color(white: 0.83)).frame(width: 10, height: 14).offset(y: length - 6)
            Circle().fill(Color(white: 0.83)).frame(width: 14, height: 14).overlay(Circle().stroke(Color(white: 0.63), lineWidth: 3)).offset(y: -7)
        }
        .rotationEffect(.degrees(playing ? 26 : 6), anchor: .top)
    }
}

struct CoverView: View {
    var entry: NowPlayingEntry
    @Environment(\.widgetFamily) private var family
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        if family == .systemSmall {
            ZStack {
                VStack { HStack { Spacer(); Link(destination: URL(string: "mountpoint://playon")!) { Image(systemName: "airplay.audio").font(.system(size: 12, weight: .bold)).frame(width: 28, height: 28).background(.black.opacity(0.35), in: .circle) } } ; Spacer() }
                VStack { Spacer(); HStack(alignment: .bottom) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(s.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                        Text(s.artist).font(.caption).opacity(0.75).lineLimit(1)
                    }
                    Spacer(minLength: 4)
                    PlayButton(snap: s, size: 36, fill: .black.opacity(0.35))
                } }
            }
            .foregroundStyle(.white)
        } else {
            HStack(spacing: 14) {
                ArtView(art: entry.art, accent: look.accent).frame(width: 128, height: 128).clipShape(.rect(cornerRadius: 14))
                VStack(alignment: .leading, spacing: 2) {
                    OutputChip(snap: s, accent: look.accent)
                    Text(s.title).font(.headline).lineLimit(1).padding(.top, 6)
                    Text(s.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                    Spacer(minLength: 4)
                    Progress(snap: s, tint: look.accent)
                    HStack {
                        IconButton(intent: PreviousTrackIntent(), symbol: "backward.fill")
                        Spacer()
                        PlayButton(snap: s, size: 38, fill: look.accent)
                        Spacer()
                        IconButton(intent: NextTrackIntent(), symbol: "forward.fill")
                    }
                    .padding(.top, 4)
                }
            }
        }
    }
}

struct TurntableView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        ZStack(alignment: .topLeading) {
            Vinyl(art: entry.art, accent: look.accent).frame(width: 104, height: 104).offset(x: -2, y: -4)
            Tonearm(playing: s.playing, length: 68).offset(x: 100, y: 12)
            VStack {
                HStack { Spacer(); Link(destination: URL(string: "mountpoint://playon")!) { Image(systemName: "airplay.audio").font(.system(size: 13, weight: .semibold)).foregroundStyle(.secondary) } }
                Spacer()
                HStack(alignment: .bottom) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(s.title).font(.system(size: 13.5, weight: .semibold)).lineLimit(1)
                        Text(s.artist).font(.system(size: 11.5)).foregroundStyle(.secondary).lineLimit(1)
                    }
                    Spacer(minLength: 2)
                    PlayButton(snap: s, size: 32, fill: look.accent)
                }
            }
        }
    }
}

struct SleeveView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        HStack(spacing: 12) {
            ZStack(alignment: .leading) {
                Vinyl(art: entry.art, accent: look.accent).frame(width: 118, height: 118).offset(x: s.playing ? 54 : 22)
                ArtView(art: entry.art, accent: look.accent).frame(width: 122, height: 122).clipShape(.rect(cornerRadius: 6)).shadow(color: .black.opacity(0.45), radius: 7, x: 4)
            }
            .frame(width: 176, alignment: .leading)
            VStack(alignment: .leading, spacing: 2) {
                OutputChip(snap: s, accent: look.accent)
                Text(s.title).font(.system(size: 14, weight: .semibold)).lineLimit(1).padding(.top, 6)
                Text(s.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                Spacer(minLength: 4)
                HStack {
                    IconButton(intent: PreviousTrackIntent(), symbol: "backward.fill", size: 15)
                    Spacer()
                    PlayButton(snap: s, size: 34, fill: look.accent)
                    Spacer()
                    IconButton(intent: NextTrackIntent(), symbol: "forward.fill", size: 15)
                }
            }
        }
    }
}

struct CassetteView: View {
    var entry: NowPlayingEntry
    @Environment(\.colorScheme) private var scheme
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        VStack(spacing: 8) {
            ZStack(alignment: .top) {
                RoundedRectangle(cornerRadius: 10).fill(Color(red: 0.97, green: 0.95, blue: 0.92))
                VStack(spacing: 0) {
                    Rectangle().fill(look.accent).frame(height: 10)
                    HStack(spacing: 8) {
                        Text("A").font(.system(size: 10, weight: .bold, design: .monospaced)).foregroundStyle(Color(red: 0.97, green: 0.95, blue: 0.92)).frame(width: 18, height: 18).background(Color(white: 0.16), in: .circle)
                        Text([s.title, s.artist].filter { !$0.isEmpty }.joined(separator: " / ").uppercased()).font(.system(size: 11, weight: .semibold, design: .monospaced)).lineLimit(1)
                        Spacer(minLength: 4)
                        Text(s.format).font(.system(size: 11, weight: .semibold, design: .monospaced)).opacity(0.6)
                    }
                    .foregroundStyle(Color(white: 0.16))
                    .padding(.horizontal, 10).padding(.top, 5)
                    Spacer(minLength: 0)
                    HStack {
                        Reel(band: s.playing ? 7 : 3)
                        Capsule().fill(Color(red: 0.23, green: 0.14, blue: 0.09)).frame(height: 5).padding(.top, 14)
                        Reel(band: s.playing ? 3 : 7)
                    }
                    .padding(.horizontal, 12).frame(width: 176, height: 42).background(Color(white: 0.09), in: .capsule)
                    .padding(.bottom, 9)
                }
                .clipShape(.rect(cornerRadius: 10))
            }
            GeometryReader { g in
                let key = (g.size.width - 18) / 4.6
                HStack(spacing: 6) {
                    Key(content: Image(systemName: "backward.fill"), intent: PreviousTrackIntent(), on: false, accent: look.accent, scheme: scheme).frame(width: key)
                    Key(content: Image(systemName: s.playing ? "pause.fill" : "play.fill"), intent: TogglePlaybackIntent(), on: true, accent: look.accent, scheme: scheme).frame(width: key)
                    Key(content: Image(systemName: "forward.fill"), intent: NextTrackIntent(), on: false, accent: look.accent, scheme: scheme).frame(width: key)
                    Link(destination: URL(string: "mountpoint://playon")!) {
                        HStack(spacing: 5) { Image(systemName: "airplay.audio"); Text(s.output).lineLimit(1) }
                            .font(.system(size: 11, weight: .semibold))
                            .frame(width: key * 1.6, height: 34)
                            .background(scheme == .dark ? Color(white: 0.2) : .white, in: .rect(cornerRadius: 8))
                    }
                }
            }
            .frame(height: 34)
        }
    }

    struct Reel: View {
        var band: CGFloat
        var body: some View {
            Circle()
                .fill(AngularGradient(colors: [Color(white: 0.96), Color(white: 0.63), Color(white: 0.96), Color(white: 0.63), Color(white: 0.96), Color(white: 0.63), Color(white: 0.96)], center: .center))
                .overlay(Circle().fill(Color(white: 0.09)).padding(7))
                .frame(width: 22, height: 22)
                .padding(band)
                .background(Color(red: 0.23, green: 0.14, blue: 0.09), in: .circle)
                .padding(-band)
        }
    }

    struct Key<I: AppIntent>: View {
        var content: Image
        var intent: I
        var on: Bool
        var accent: Color
        var scheme: ColorScheme
        var body: some View {
            Button(intent: intent) {
                content.font(.system(size: 14, weight: .semibold))
                    .frame(maxWidth: .infinity, minHeight: 34)
                    .foregroundStyle(on ? .white : (scheme == .dark ? Color(white: 0.9) : Color(white: 0.2)))
                    .background(on ? accent : (scheme == .dark ? Color(white: 0.2) : .white), in: .rect(cornerRadius: 8))
            }
            .buttonStyle(.plain)
        }
    }
}

struct WheelView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        VStack(spacing: 6) {
            HStack(spacing: 7) {
                ArtView(art: entry.art, accent: look.accent).frame(width: 30, height: 30).clipShape(.rect(cornerRadius: 5))
                VStack(alignment: .leading, spacing: 1) {
                    Text(s.title).font(.system(size: 11.5, weight: .semibold)).lineLimit(1)
                    Text(s.artist).font(.system(size: 10)).foregroundStyle(.secondary).lineLimit(1)
                    Progress(snap: s, tint: look.accent).scaleEffect(y: 0.6)
                }
            }
            .padding(.horizontal, 7).frame(height: 46)
            .background(.background, in: .rect(cornerRadius: 7))
            ZStack {
                Circle().fill(Color(white: 0.5).opacity(0.25))
                VStack {
                    Link(destination: URL(string: "mountpoint://playon")!) { Image(systemName: "airplay.audio").foregroundStyle(look.accent) }
                    Spacer()
                    Button(intent: TogglePlaybackIntent()) { Image(systemName: s.playing ? "pause.fill" : "play.fill") }.buttonStyle(.plain)
                }
                .padding(.vertical, 5)
                HStack {
                    Button(intent: PreviousTrackIntent()) { Image(systemName: "backward.fill") }.buttonStyle(.plain)
                    Spacer()
                    Button(intent: NextTrackIntent()) { Image(systemName: "forward.fill") }.buttonStyle(.plain)
                }
                .padding(.horizontal, 7)
                Button(intent: TogglePlaybackIntent()) { Circle().fill(.background).frame(width: 30, height: 30).shadow(color: .black.opacity(0.2), radius: 1, y: 1) }.buttonStyle(.plain)
            }
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(.secondary)
            .frame(width: 82, height: 82)
        }
    }
}

struct BigTypeView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        let bars: [CGFloat] = s.playing ? [9, 16, 24, 14, 28, 20, 11, 22, 15, 8] : [5, 7, 9, 6, 10, 8, 5, 9, 7, 4]
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top) {
                HStack(alignment: .bottom, spacing: 3) { ForEach(bars.indices, id: \.self) { i in Capsule().fill(look.accent).frame(width: 5, height: bars[i]) } }.frame(height: 28, alignment: .bottom)
                Spacer()
                Link(destination: URL(string: "mountpoint://playon")!) { Image(systemName: "airplay.audio").font(.system(size: 15)).foregroundStyle(.secondary) }
            }
            Spacer(minLength: 4)
            Text(s.title).font(.system(size: 22, weight: .heavy)).lineLimit(2).minimumScaleFactor(0.7)
            HStack {
                Text(s.artist).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                Spacer()
                PlayButton(snap: s, size: 30, fill: look.accent)
            }
            .padding(.top, 6)
        }
    }
}

struct LyricsView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        let i = s.lyricIndex(at: entry.date)
        let current = i.map { s.lyrics[$0].text } ?? s.lyrics.first?.text ?? ""
        let before = i.flatMap { $0 > 0 ? s.lyrics[$0 - 1].text : nil } ?? ""
        let after = s.lyrics.indices.contains((i ?? -1) + 1) ? s.lyrics[(i ?? -1) + 1].text : ""
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 8) {
                ArtView(art: entry.art, accent: look.accent).frame(width: 26, height: 26).clipShape(.rect(cornerRadius: 6))
                VStack(alignment: .leading, spacing: 0) {
                    Text(s.title).font(.system(size: 12, weight: .semibold)).lineLimit(1)
                    Text(s.artist).font(.system(size: 11.5)).opacity(0.7).lineLimit(1)
                }
                Spacer()
                Link(destination: URL(string: "mountpoint://playon")!) { Image(systemName: "airplay.audio").font(.system(size: 13)).frame(width: 28, height: 28).background(.white.opacity(0.18), in: .circle) }
            }
            Spacer(minLength: 6)
            if s.lyrics.isEmpty {
                Text("No lyrics for this song").font(.system(size: 18, weight: .bold))
                Text("Put an .lrc file with the same name next to it").font(.system(size: 12)).opacity(0.6)
            } else {
                if !before.isEmpty { Text(before).font(.system(size: 13)).opacity(0.5).lineLimit(1) }
                Text(current.isEmpty ? "♪" : current).font(.system(size: 19, weight: .bold)).lineLimit(2).minimumScaleFactor(0.8)
                if !after.isEmpty { Text(after).font(.system(size: 13)).opacity(0.5).lineLimit(1) }
            }
        }
        .foregroundStyle(.white)
    }

    static var background: some View {
        ZStack {
            Color(red: 0.23, green: 0.03, blue: 0.39)
            RadialGradient(colors: [Color(red: 0.98, green: 0.45, blue: 0.09), .clear], center: .topLeading, startRadius: 0, endRadius: 260)
            RadialGradient(colors: [Color(red: 0.75, green: 0.07, blue: 0.24), .clear], center: .bottomTrailing, startRadius: 0, endRadius: 260)
        }
    }
}

struct PlayOnView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Label("Play On", systemImage: "externaldrive.connected.to.line.below").font(.system(size: 11, weight: .semibold)).textCase(.uppercase).foregroundStyle(look.accent)
                Spacer()
                Link(destination: URL(string: "mountpoint://playon")!) {
                    Label("AirPlay", systemImage: "airplay.audio").font(.system(size: 11.5, weight: .semibold)).padding(.horizontal, 9).frame(height: 24).background(.fill.tertiary, in: .capsule)
                }
            }
            ForEach(s.outputs.prefix(3)) { o in
                Button(intent: SelectOutputIntent(o.id)) {
                    HStack(spacing: 10) {
                        Image(systemName: o.symbol).font(.system(size: 14, weight: .semibold)).frame(width: 18)
                        HStack(spacing: 0) {
                            Text(o.name).font(.system(size: 13.5, weight: .semibold)).foregroundStyle(o.active ? look.accent : .primary)
                            if !o.detail.isEmpty { Text(" · " + o.detail).font(.system(size: 12)).foregroundStyle(.secondary) }
                        }
                        .lineLimit(1)
                        Spacer(minLength: 4)
                        if o.active { Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)) }
                    }
                    .foregroundStyle(o.active ? look.accent : .secondary)
                    .padding(.horizontal, 10).frame(height: 32)
                    .background(o.active ? look.accent.opacity(0.14) : .clear, in: .rect(cornerRadius: 12))
                }
                .buttonStyle(.plain)
            }
            if s.outputs.count < 3 {
                Link(destination: URL(string: "mountpoint://playon")!) {
                    Label("Find speakers and TVs", systemImage: "magnifyingglass").font(.system(size: 13, weight: .medium)).foregroundStyle(look.accent).padding(.horizontal, 10).frame(height: 30)
                }
            }
            Spacer(minLength: 0)
        }
    }
}

struct LargeView: View {
    var entry: NowPlayingEntry
    var body: some View {
        let s = entry.snap
        let look = Look(snap: s)
        VStack(spacing: 0) {
            ZStack(alignment: .bottomLeading) {
                ArtView(art: entry.art, accent: look.accent).frame(height: 150).frame(maxWidth: .infinity).clipped()
                LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .center, endPoint: .bottom)
                VStack(alignment: .leading, spacing: 1) {
                    Text(s.title).font(.system(size: 18, weight: .bold)).lineLimit(1)
                    Text([s.artist, s.album].filter { !$0.isEmpty }.joined(separator: " · ")).font(.caption).opacity(0.75).lineLimit(1)
                }
                .foregroundStyle(.white).padding(12)
                VStack { HStack {
                    Link(destination: URL(string: "mountpoint://playon")!) {
                        Label(s.output, systemImage: "airplay.audio").font(.system(size: 11, weight: .semibold)).foregroundStyle(.white).padding(.horizontal, 8).frame(height: 24).background(.black.opacity(0.35), in: .capsule)
                    }
                    Spacer()
                }; Spacer() }.padding(10)
            }
            .frame(height: 150)
            VStack(spacing: 10) {
                Progress(snap: s, tint: look.accent)
                HStack {
                    IconButton(intent: ShuffleIntent(), symbol: "shuffle", size: 15).opacity(0.6)
                    Spacer()
                    IconButton(intent: PreviousTrackIntent(), symbol: "backward.fill", size: 20)
                    Spacer()
                    PlayButton(snap: s, size: 42, fill: look.accent)
                    Spacer()
                    IconButton(intent: NextTrackIntent(), symbol: "forward.fill", size: 20)
                    Spacer()
                    IconButton(intent: RepeatIntent(), symbol: "repeat", size: 15).opacity(0.6)
                }
                HStack(spacing: 6) {
                    ForEach(s.outputs.prefix(3)) { o in
                        Button(intent: SelectOutputIntent(o.id)) {
                            Label(o.kind == "phone" ? "iPhone" : o.name, systemImage: o.symbol).font(.system(size: 11.5, weight: .semibold)).lineLimit(1)
                                .frame(maxWidth: .infinity, minHeight: 30)
                                .foregroundStyle(o.active ? .white : .secondary)
                                .background(o.active ? look.accent : Color.secondary.opacity(0.15), in: .capsule)
                        }
                        .buttonStyle(.plain)
                    }
                }
                if let next = s.upNext.first {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Up Next").font(.system(size: 11, weight: .semibold)).textCase(.uppercase).foregroundStyle(.secondary)
                        HStack(spacing: 10) {
                            Image(systemName: "music.note").font(.system(size: 12)).frame(width: 26, height: 26).background(Color.secondary.opacity(0.15), in: .rect(cornerRadius: 7))
                            Text(next).font(.subheadline.weight(.medium)).lineLimit(1)
                            Spacer()
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                Spacer(minLength: 0)
            }
            .padding(14)
        }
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

