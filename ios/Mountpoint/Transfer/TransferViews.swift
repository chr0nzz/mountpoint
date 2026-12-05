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
    @State private var path: [Location] = []

    var body: some View {
        NavigationStack(path: $path) {
            List(model.servers) { s in
                Button { path.append(Location(serverId: s.id, share: "")) } label: {
                    Label { VStack(alignment: .leading) { Text(s.name).foregroundStyle(.primary); Text(s.host).font(.caption).foregroundStyle(.secondary) } } icon: { Image(systemName: ServerIcon(stored: s.icon).symbol) }
                }
            }
            .navigationTitle("Copy \(TransferPlan.title(picks))")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
            .navigationDestination(for: Location.self) { loc in
                DestinationFolder(location: loc, picks: picks) { dismiss() }
            }
        }
    }
}

private struct DestinationFolder: View {
    @Environment(AppModel.self) private var model
    var location: Location
    var picks: [Pick]
    var done: () -> Void
    @State private var rows: Result<[Location], SMBError>?

    var body: some View {
        let server = model.server(location.serverId)
        Group {
            switch rows {
            case nil: ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case let .failure(e): ContentUnavailableView("Can't Open This", systemImage: "externaldrive.badge.exclamationmark", description: Text(e.message))
            case let .success(list) where list.isEmpty:
                ContentUnavailableView("No Folders", systemImage: "folder", description: Text(location.share.isEmpty ? "No shares on this server." : "Copy here, or go back."))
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
                    Button("Copy Here") {
                        model.transfers.enqueue(.copy(server, location), picks)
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
    @State private var preview: URL?
    @State private var shareItem: URL?

    var body: some View {
        let files = model.transfers.offline
        Group {
            if files.isEmpty {
                ContentUnavailableView("No Offline Files", systemImage: "checkmark.circle", description: Text("Choose Keep Offline on a file or folder to have it here without a connection."))
            } else {
                List {
                    ForEach(files) { f in
                        Button { preview = URL(fileURLWithPath: f.localPath) } label: {
                            FileRow(
                                file: RemoteFile(name: f.name, path: f.path, isDirectory: false, size: f.size, modified: f.modified, hidden: false),
                                subtitle: ([model.server(f.serverId)?.name ?? ""] + f.location.crumbs.dropLast()).filter { !$0.isEmpty }.joined(separator: " › ") + " · " + Listing.size(f.size)
                            )
                        }
                        .contextMenu {
                            Button("Share", systemImage: "square.and.arrow.up") { shareItem = URL(fileURLWithPath: f.localPath) }
                            Button("Remove from iPhone", systemImage: "trash", role: .destructive) { model.transfers.removeOffline(f) }
                        }
                        .swipeActions { Button("Remove", systemImage: "trash", role: .destructive) { model.transfers.removeOffline(f) } }
                    }
                }
            }
        }
        .navigationTitle("Offline Files")
        .navigationSubtitle("\(files.count) \(files.count == 1 ? "file" : "files") · \(Listing.size(files.reduce(0) { $0 + $1.size }))")
        .quickLookPreview($preview)
        .sheet(item: $shareItem) { url in ActivitySheet(items: [url]) { shareItem = nil }.presentationDetents([.medium]) }
    }
}

extension URL: @retroactive Identifiable {
    public var id: String { absoluteString }
}
