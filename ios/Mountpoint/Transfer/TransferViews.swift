import QuickLook
import SwiftUI
import UIKit

struct DocumentExporter: UIViewControllerRepresentable {
    var urls: [URL]
    var done: () -> Void

    func makeUIViewController(context: Context) -> UIDocumentPickerViewController {
        let picker = UIDocumentPickerViewController(forExporting: urls, asCopy: true)
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ controller: UIDocumentPickerViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(done: done) }

    final class Coordinator: NSObject, UIDocumentPickerDelegate {
        let done: () -> Void
        init(done: @escaping () -> Void) { self.done = done }
        func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) { done() }
        func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) { done() }
    }
}

struct ActivitySheet: UIViewControllerRepresentable {
    var items: [Any]
    var done: () -> Void

    func makeUIViewController(context: Context) -> UIActivityViewController {
        let controller = UIActivityViewController(activityItems: items, applicationActivities: nil)
        controller.completionWithItemsHandler = { _, _, _, _ in done() }
        return controller
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

struct ExportHost: ViewModifier {
    @Environment(AppModel.self) private var model

    func body(content: Content) -> some View {
        @Bindable var transfers = model.transfers
        content.sheet(item: $transfers.export, onDismiss: { model.transfers.clearTemp() }) { request in
            switch request.kind {
            case .files:
                DocumentExporter(urls: request.urls) { model.transfers.export = nil }.ignoresSafeArea()
            case .share:
                ActivitySheet(items: request.urls) { model.transfers.export = nil }
                    .presentationDetents([.medium, .large])
                    .ignoresSafeArea()
            }
        }
    }
}

struct TransferActions: View {
    @Environment(AppModel.self) private var model
    var picks: [Pick]
    var copy: () -> Void

    var body: some View {
        Button("Share", systemImage: "square.and.arrow.up") { model.transfers.enqueue(.share, picks) }
            .accessibilityIdentifier("action-share")
        Menu("Save", systemImage: "square.and.arrow.down") {
            if picks.contains(where: { $0.file.isDirectory || TransferPlan.photoResource($0.file.name) != nil }) {
                Button("Save to Photos", systemImage: "photo") { model.transfers.enqueue(.photos, picks) }
            }
            Button("Save to Files", systemImage: "folder") { model.transfers.enqueue(.files, picks) }
        }
        .accessibilityIdentifier("action-save")
        Button("Copy to Server…", systemImage: "externaldrive") { copy() }
            .accessibilityIdentifier("action-copy")
        Button("Keep Offline", systemImage: "checkmark.circle") { model.transfers.enqueue(.offline, picks) }
            .accessibilityIdentifier("action-offline")
    }
}

struct CopyDestinationView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var picks: [Pick]
    var uploads: [URL] = []
    @State private var path: [Location] = []

    var body: some View {
        NavigationStack(path: $path) {
            List(model.servers) { s in
                Button { path.append(Location(serverId: s.id, share: "")) } label: {
                    Label { VStack(alignment: .leading) { Text(s.name).foregroundStyle(.primary); Text(s.host).font(.caption).foregroundStyle(.secondary) } } icon: { Image(systemName: ServerIcon(stored: s.icon).symbol) }
                }
            }
            .navigationTitle(uploads.isEmpty ? "Copy \(TransferPlan.title(picks))" : (uploads.count == 1 ? "Upload \(uploads[0].lastPathComponent)" : "Upload \(uploads.count) Files"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
            .navigationDestination(for: Location.self) { loc in
                DestinationFolder(location: loc, picks: picks, uploads: uploads) { dismiss() }
            }
        }
    }
}

private struct DestinationFolder: View {
    @Environment(AppModel.self) private var model
    var location: Location
    var picks: [Pick]
    var uploads: [URL] = []
    var done: () -> Void
    @State private var rows: Result<[Location], SMBError>?

    var body: some View {
        let server = model.server(location.serverId)
        Group {
            switch rows {
            case nil: ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case let .failure(e): ContentUnavailableView("Can't Open This", systemImage: "externaldrive.badge.exclamationmark", description: Text(e.message))
            case let .success(list) where list.isEmpty:
                ContentUnavailableView("No Folders", systemImage: "folder", description: Text(location.share.isEmpty ? "No shares on this server." : (uploads.isEmpty ? "Copy here, or go back." : "Upload here, or go back.")))
            case let .success(list):
                List(list, id: \.self) { l in
                    NavigationLink(value: l) { Label(l.name, systemImage: "folder").foregroundStyle(.primary) }
                }
            }
        }
        .navigationTitle(location.share.isEmpty ? (server?.name ?? "") : location.name)
        .toolbar {
            if let server, !location.share.isEmpty {
                ToolbarItem(placement: .bottomBar) {
                    Button(uploads.isEmpty ? "Copy Here" : "Upload Here") {
                        if uploads.isEmpty { _ = model.transfers.enqueue(.copy(server, location), picks) } else { model.transfers.upload(server, to: location, files: uploads) }
                        done()
                    }
                    .buttonStyle(.glassProminent)
                }
            }
        }
        .task(id: location) {
            guard let server else { return }
            if location.share.isEmpty {
                rows = await model.shares(server).map { $0.map { Location(serverId: server.id, share: $0.name) } }
            } else {
                rows = await model.list(server, location).map { files in
                    files.filter { $0.isDirectory && !$0.hidden }
                        .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
                        .map { location.with(path: $0.path) }
                }
            }
        }
    }
}

struct TransfersView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let t = model.transfers
        NavigationStack {
            Group {
                if t.jobs.isEmpty && t.history.isEmpty {
                    ContentUnavailableView("No Transfers", systemImage: "arrow.up.arrow.down", description: Text("Saving, copying and offline downloads show up here."))
                } else {
                    List {
                        if !t.jobs.isEmpty {
                            Section("In Progress") {
                                ForEach(t.jobs) { j in
                                    HStack(spacing: 12) {
                                        KindTile(kind: Set(j.picks.map(\.file.kind)).count == 1 ? j.picks[0].file.kind : .folder)
                                        VStack(alignment: .leading, spacing: 4) {
                                            Text(j.title).lineLimit(1)
                                            Text(j.state == .queued ? "Waiting" : [j.target.doing, j.fileCount > 1 ? "\(j.files) of \(j.fileCount) files" : "", j.total > 0 ? "\(Listing.size(j.bytes)) of \(Listing.size(j.total))" : ""].filter { !$0.isEmpty }.joined(separator: " · "))
                                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                            UsageBar(fraction: j.fraction)
                                        }
                                        Button("Cancel", systemImage: "xmark.circle.fill") { t.cancel(j.id) }
                                            .labelStyle(.iconOnly).foregroundStyle(.secondary).buttonStyle(.plain)
                                    }
                                }
                            }
                        }
                        if !t.history.isEmpty {
                            Section("Done") {
                                ForEach(t.history) { r in
                                    HStack(spacing: 12) {
                                        Image(systemName: r.ok ? "checkmark.circle.fill" : "exclamationmark.circle.fill")
                                            .foregroundStyle(r.ok ? .green : .red).font(.title3)
                                        VStack(alignment: .leading) {
                                            Text(r.title).lineLimit(1)
                                            Text([r.detail, r.bytes > 0 ? Listing.size(r.bytes) : ""].filter { !$0.isEmpty }.joined(separator: " · "))
                                                .font(.caption).foregroundStyle(.secondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Transfers")
            .toolbar {
                if !t.history.isEmpty { ToolbarItem(placement: .topBarTrailing) { Button("Clear") { t.clearHistory() } } }
            }
        }
    }
}

struct OfflineFilesView: View {
    @Environment(AppModel.self) private var model
    var folder: OfflineFolder? = nil
    @State private var shareItems: [URL]?
    @State private var selecting = false
    @State private var picked = Set<String>()
    @State private var confirm: [OfflineFile]?

    private func count(_ files: [OfflineFile]) -> String {
        "\(files.count) \(files.count == 1 ? "file" : "files") · \(Listing.size(files.reduce(0) { $0 + $1.size }))"
    }

    var body: some View {
        let all = model.transfers.offline
        let nodes = folder.map { OfflineTree.children(all, in: $0) } ?? OfflineTree.top(all)
        let chosen = nodes.filter { picked.contains($0.id) }.flatMap(\.files)
        Group {
            if nodes.isEmpty {
                ContentUnavailableView("No Offline Files", systemImage: "checkmark.circle", description: Text("Choose Keep Offline on a file or folder to have it here without a connection."))
            } else {
                List(nodes) { node in
                    row(node)
                        .contextMenu {
                            Button("Share", systemImage: "square.and.arrow.up") { shareItems = urls(node.files) }
                            Button("Remove from iPhone", systemImage: "trash", role: .destructive) { confirm = node.files }
                        }
                        .swipeActions { Button("Remove", systemImage: "trash", role: .destructive) { confirm = node.files } }
                }
            }
        }
        .navigationTitle(selecting ? (picked.isEmpty ? "Select Items" : "\(picked.count) Selected") : (folder?.name ?? "Offline Files"))
        .navigationSubtitle(count(selecting ? chosen : nodes.flatMap(\.files)))
        .toolbar {
            if selecting {
                ToolbarItem(placement: .topBarLeading) {
                    Button(picked.count == nodes.count ? "None" : "All") {
                        picked = picked.count == nodes.count ? [] : Set(nodes.map(\.id))
                    }
                }
            }
            if !nodes.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(selecting ? "Done" : "Select") {
                        selecting.toggle()
                        picked = []
                    }
                }
            }
        }
        .safeAreaInset(edge: .bottom) {
            if selecting {
                GlassEffectContainer {
                    HStack(spacing: 4) {
                        Button("Share", systemImage: "square.and.arrow.up") { shareItems = urls(chosen) }
                            .accessibilityIdentifier("offline-share")
                        Button("Remove from iPhone", systemImage: "trash") { confirm = chosen }
                            .accessibilityIdentifier("offline-remove")
                    }
                    .labelStyle(.iconOnly).font(.title3).frame(height: 48).padding(.horizontal, 20)
                    .glassEffect(.regular.interactive(), in: .capsule)
                }
                .disabled(chosen.isEmpty)
                .padding(.bottom, 8)
            }
        }
        .animation(.default, value: selecting)
        .confirmationDialog("Remove from iPhone?", isPresented: Binding(get: { confirm != nil }, set: { if !$0 { confirm = nil } }), titleVisibility: .visible) {
            Button("Remove", role: .destructive) {
                model.transfers.removeOffline(confirm ?? [])
                confirm = nil
                selecting = false
                picked = []
            }
        } message: {
            Text("\(count(confirm ?? [])). The files stay on the server.")
        }
        .sheet(item: Binding(get: { shareItems.map { ShareBundle(urls: $0) } }, set: { if $0 == nil { shareItems = nil } })) { bundle in
            ActivitySheet(items: bundle.urls) { shareItems = nil }.presentationDetents([.medium])
        }
    }

    @ViewBuilder
    private func row(_ node: OfflineNode) -> some View {
        let on = picked.contains(node.id)
        let label = HStack {
            if selecting {
                Image(systemName: on ? "checkmark.circle.fill" : "circle")
                    .font(.title3)
                    .foregroundStyle(on ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary))
            }
            FileRow(file: remote(node), subtitle: subtitle(node))
        }
        if selecting {
            Button { if on { picked.remove(node.id) } else { picked.insert(node.id) } } label: { label }
        } else {
            switch node {
            case let .folder(f, _):
                NavigationLink { OfflineFilesView(folder: f) } label: { label }
            case let .file(f):
                Button { model.openOffline(f) } label: { label }
            }
        }
    }

    private func remote(_ node: OfflineNode) -> RemoteFile {
        switch node {
        case let .folder(f, files): RemoteFile(name: f.name, path: f.path, isDirectory: true, size: node.size, modified: files.map(\.modified).max() ?? .now, hidden: false)
        case let .file(f): RemoteFile(name: f.name, path: f.path, isDirectory: false, size: f.size, modified: f.modified, hidden: false)
        }
    }

    private func subtitle(_ node: OfflineNode) -> String {
        let detail = node.isFolder ? count(node.files) : Listing.size(node.size)
        guard folder == nil else { return detail }
        let first = node.files[0]
        let crumbs: [String] = switch node {
        case let .folder(f, _): [f.share] + f.path.split(separator: "/").dropLast().map(String.init)
        case let .file(f): Array(f.location.crumbs.dropLast())
        }
        return ([model.server(first.serverId)?.name ?? ""] + crumbs).filter { !$0.isEmpty }.joined(separator: " › ") + " · " + detail
    }

    private func urls(_ files: [OfflineFile]) -> [URL] {
        files.map { URL(fileURLWithPath: $0.localPath) }.filter { FileManager.default.fileExists(atPath: $0.path) }
    }
}

struct ShareBundle: Identifiable {
    var urls: [URL]
    var id: String { urls.map(\.path).joined(separator: "|") }
}

extension URL: @retroactive Identifiable {
    public var id: String { absoluteString }
}
