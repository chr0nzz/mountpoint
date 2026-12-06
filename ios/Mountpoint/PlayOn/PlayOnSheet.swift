import AVKit
import SwiftUI

@MainActor
final class RouteTrigger {
    let view = AVRoutePickerView()

    func fire() {
        view.subviews.compactMap { $0 as? UIButton }.first?.sendActions(for: .touchUpInside)
    }
}

struct RouteHost: UIViewRepresentable {
    var trigger: RouteTrigger
    func makeUIView(context: Context) -> AVRoutePickerView { trigger.view }
    func updateUIView(_ uiView: AVRoutePickerView, context: Context) {}
}

struct PlayOnSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var subtitle: String
    var onPick: ((Output) -> Void)? = nil
    @State private var trigger = RouteTrigger()
    @State private var dragging: Double?

    var body: some View {
        let playOn = model.playOn
        NavigationStack {
            List {
                Section {
                    Button { trigger.fire() } label: {
                        Label("AirPlay and Bluetooth", systemImage: "airplay.audio")
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .background(RouteHost(trigger: trigger).frame(width: 1, height: 1).opacity(0.02))
                    .accessibilityIdentifier("playon-airplay")
                }
                Section {
                    ForEach(playOn.outputs) { o in
                        let on = o.id == playOn.active
                        Button {
                            if let onPick { onPick(o) } else { playOn.select(o.id) }
                        } label: {
                            HStack(spacing: 14) {
                                Image(systemName: o.symbol).font(.title3).frame(width: 30).foregroundStyle(Color.primary)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(o.name).foregroundStyle(Color.primary)
                                    Text(o.detail).font(.caption).foregroundStyle(Color.secondary)
                                    if on, o.kind != .phone, let v = playOn.volume {
                                        Slider(value: Binding(get: { dragging ?? Double(v) }, set: { dragging = $0 }), in: 0...100) { editing in
                                            if !editing, let d = dragging {
                                                playOn.setLevel(Int(d))
                                                model.music.setRemoteVolume(Int(d))
                                                dragging = nil
                                            }
                                        }
                                    }
                                }
                                Spacer()
                                if playOn.connecting == o.id {
                                    ProgressView()
                                } else if on {
                                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.tint)
                                }
                            }
                        }
                        .accessibilityIdentifier("output:" + o.name)
                    }
                } header: {
                    HStack {
                        Text("Speakers and TVs")
                        if playOn.searching { ProgressView().controlSize(.mini) }
                    }
                } footer: {
                    if playOn.outputs.count <= 1, !playOn.searching {
                        Text("No speakers or TVs found. They need to be on the same Wi-Fi as this iPhone.")
                    }
                }
            }
            .navigationTitle("Play On")
            .navigationSubtitle(subtitle)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
        .onAppear { playOn.watch() }
        .onDisappear { playOn.unwatch() }
    }
}
