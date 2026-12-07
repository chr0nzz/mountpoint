import SwiftUI
import UniformTypeIdentifiers

struct FileSelection: Identifiable, Equatable {
    var server: Server
    var location: Location
    var file: RemoteFile
    var siblings: [RemoteFile]

    var id: String { location.serverId + "/" + location.share + "/" + location.path }

    static func == (a: FileSelection, b: FileSelection) -> Bool { a.id == b.id }
}

struct Inspecting: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var size

    func body(content: Content) -> some View {
        @Bindable var model = model
        content
            .inspector(isPresented: Binding(get: { size == .regular && model.showInspector }, set: { model.showInspector = $0 })) {
                InspectorContent()
                    .inspectorColumnWidth(min: 300, ideal: 360, max: 460)
            }
    }
}

struct InspectorToggle: ToolbarContent {
    @Environment(AppModel.self) private var model
    @Environment(\.horizontalSizeClass) private var size

    var body: some ToolbarContent {
        if size == .regular {
            ToolbarItem(placement: .topBarTrailing) {
                Button(model.showInspector ? "Hide Details" : "Show Details", systemImage: "sidebar.trailing") { model.showInspector.toggle() }
            }
        }
    }
}

struct InspectorContent: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let s = model.selection {
            FileInspector(selection: s)
        } else if model.music.active {
            NowPlayingPanel()
        } else {
            ContentUnavailableView("No Selection", systemImage: "sidebar.trailing", description: Text("Pick a file to see it here."))
        }
    }
}

struct FileInspector: View {
    @Environment(AppModel.self) private var model
    var selection: FileSelection
    @State private var copying: [Pick]?

    var body: some View {
        let f = selection.file
        let picks = [Pick(server: selection.server, location: selection.location, file: f)]
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack(alignment: .top) {
                    Text(f.name).font(.title3.weight(.semibold)).lineLimit(3)
                    Spacer()
                    Button("Close", systemImage: "xmark") { model.selection = nil }
                        .labelStyle(.iconOnly)
                        .buttonStyle(.glass)
                }
                preview(f)
                    .frame(maxWidth: .infinity)
                    .aspectRatio(4 / 3, contentMode: .fit)
                    .clipShape(.rect(cornerRadius: 20))
                GlassEffectContainer {
                    HStack(spacing: 10) {
                        Button {
                            model.open(selection.server, selection.location, f, siblings: selection.siblings)
                        } label: {
                            Label([.audio, .video].contains(f.kind) ? "Play" : "Open", systemImage: [.audio, .video].contains(f.kind) ? "play.fill" : "arrow.up.forward.app")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.glassProminent)
                        Menu {
                            if f.kind == .audio {
                                Button("Play Next", systemImage: "text.line.first.and.arrowtriangle.forward") { model.enqueue(picks, next: true) }
                                Button("Add to Queue", systemImage: "text.line.last.and.arrowtriangle.forward") { model.enqueue(picks, next: false) }
                                Divider()
                            }
                            TransferActions(picks: picks) { copying = picks }
                        } label: {
                            Label("More", systemImage: "ellipsis").labelStyle(.iconOnly).frame(width: 44)
                        }
                        .buttonStyle(.glass)
                    }
                    .controlSize(.large)
                }
                VStack(alignment: .leading, spacing: 0) {
                    row("Size", f.isDirectory ? "Folder" : Listing.size(f.size))
                    Divider()
                    row("Modified", f.modified.formatted(date: .abbreviated, time: .shortened))
                    Divider()
                    row("Where", ([selection.server.name] + selection.location.crumbs.dropLast()).joined(separator: " › "))
                }
                .padding(.horizontal, 14)
                .background(.background.secondary, in: .rect(cornerRadius: 16))
            }
            .padding()
        }
        .sheet(item: Binding(get: { copying.map { CopyRequest(picks: $0) } }, set: { if $0 == nil { copying = nil } })) { request in
            CopyDestinationView(picks: request.picks)
        }
    }

    @ViewBuilder
    private func preview(_ f: RemoteFile) -> some View {
        if f.kind == .image || f.kind == .video {
            Thumbnail(server: selection.server, location: selection.location, file: f)
        } else if f.kind == .audio, let cover = MediaNames.cover(selection.siblings) {
            Thumbnail(server: selection.server, location: selection.location.with(path: cover.path), file: cover)
        } else {
            Rectangle().fill(.quaternary).overlay { KindTile(kind: f.kind, size: 72, name: f.name) }
        }
    }

    private func row(_ label: String, _ value: String) -> some View {
        HStack(alignment: .top) {
            Text(label).foregroundStyle(.secondary)
            Spacer()
            Text(value).multilineTextAlignment(.trailing)
        }
        .font(.subheadline)
        .padding(.vertical, 11)
    }
}

struct NowPlayingPanel: View {
    @Environment(AppModel.self) private var model
    @State private var scrub: Double?
    @State private var playOnOpen = false

    var body: some View {
        let m = model.music
        VStack(spacing: 16) {
            Spacer(minLength: 0)
            Artwork(image: m.artwork)
                .aspectRatio(1, contentMode: .fit)
                .frame(maxWidth: 380)
                .clipShape(.rect(cornerRadius: 18))
                .shadow(radius: 20, y: 10)
                .onTapGesture { model.showMusic = true }
            VStack(spacing: 2) {
                HStack {
                    Text(m.title).font(.title3.bold()).lineLimit(1)
                    FavoriteButton()
                }
                Text([m.artist, m.album].filter { !$0.isEmpty }.joined(separator: " · ")).foregroundStyle(.secondary).lineLimit(1)
                if let name = model.playOn.activeName {
                    Text("Playing on \(name)").font(.caption).foregroundStyle(.tint)
                }
            }
            VStack(spacing: 4) {
                Slider(value: Binding(get: { scrub ?? m.elapsed }, set: { scrub = $0 }), in: 0...max(1, m.duration)) { editing in
                    if !editing, let v = scrub { m.seek(v); scrub = nil }
                }
                HStack {
                    Text(clock(scrub ?? m.elapsed))
                    Spacer()
                    Text("-" + clock(max(0, m.duration - (scrub ?? m.elapsed))))
                }
                .font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            }
            HStack(spacing: 34) {
                if m.isBook {
                    Button("Back 15 Seconds", systemImage: "gobackward.15") { m.skipBack() }.font(.title)
                } else {
                    Button("Previous", systemImage: "backward.fill") { m.previous() }.font(.title)
                }
                Button(m.playing ? "Pause" : "Play", systemImage: m.playing ? "pause.fill" : "play.fill") { m.toggle() }.font(.system(size: 40))
                if m.isBook {
                    Button("Forward 30 Seconds", systemImage: "goforward.30") { m.skipForward() }.font(.title)
                } else {
                    Button("Next", systemImage: "forward.fill") { m.next() }.font(.title)
                }
            }
            .labelStyle(.iconOnly)
            .foregroundStyle(.primary)
            HStack {
                Button("Play On", systemImage: model.playOn.isRemote ? "airplay.audio.circle.fill" : "airplay.audio") { playOnOpen = true }
                Spacer(minLength: 8)
                Button("Full Player", systemImage: "arrow.up.left.and.arrow.down.right") { model.showMusic = true }
            }
            .font(.subheadline)
            .lineLimit(1)
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity)
        .padding(24)
        .sheet(isPresented: $playOnOpen) { PlayOnSheet(subtitle: [m.title, m.artist].filter { !$0.isEmpty }.joined(separator: " · ")) }
    }
}

private final class DragCallback: @unchecked Sendable {
    let done: (URL?, Bool, Error?) -> Void
    let progress: Foundation.Progress
    init(_ done: @escaping (URL?, Bool, Error?) -> Void, _ progress: Foundation.Progress) {
        self.done = done
        self.progress = progress
    }
}

extension AppModel {
    func dragItem(_ server: Server, _ location: Location, _ file: RemoteFile) -> NSItemProvider {
        let provider = NSItemProvider()
        provider.suggestedName = file.name
        guard !file.isDirectory else { return provider }
        let type = UTType(filenameExtension: (file.name as NSString).pathExtension) ?? .data
        let smb = self.smb
        provider.registerFileRepresentation(forTypeIdentifier: type.identifier, fileOptions: [], visibility: .all) { done in
            let callback = DragCallback(done, Foundation.Progress(totalUnitCount: max(file.size, 1)))
            Task {
                do {
                    let dir = FileManager.default.temporaryDirectory.appendingPathComponent("drag-" + UUID().uuidString, isDirectory: true)
                    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                    let url = dir.appendingPathComponent(file.name)
                    try await smb.download(server, location, to: url) { bytes in callback.progress.completedUnitCount = bytes }
                    callback.done(url, false, nil)
                } catch {
                    callback.done(nil, false, error)
                }
            }
            return callback.progress
        }
        return provider
    }
}
