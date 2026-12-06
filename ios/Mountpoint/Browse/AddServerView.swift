import SwiftUI

enum ServerForm {
    static func validate(name: String, host: String, port: String) -> String? {
        let h = host.trimmingCharacters(in: .whitespaces)
        if h.isEmpty { return "Enter an address" }
        if h.contains(" ") || h.contains("/") || h.contains("\\") { return "Enter just the address, without slashes or a share" }
        guard let p = Int(port), (1...65535).contains(p) else { return "Port must be between 1 and 65535" }
        if name.count > 60 { return "Name is too long" }
        return nil
    }

    static func cleanHost(_ input: String) -> String {
        var h = input.trimmingCharacters(in: .whitespaces)
        if h.lowercased().hasPrefix("smb://") { h = String(h.dropFirst(6)) }
        while h.hasSuffix("/") { h.removeLast() }
        return h
    }
}

struct ServerDraft: Hashable {
    var name = ""
    var host = ""
    var port = 445
    var found = false
}

struct AddServerView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var existing: Server?
    @State private var path: [ServerDraft] = []

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if let existing {
                    ServerFormView(existing: existing, draft: ServerDraft()) { dismiss() }
                } else {
                    ServerStartView { path.append($0) }
                }
            }
            .navigationDestination(for: ServerDraft.self) { draft in
                ServerFormView(existing: nil, draft: draft) { dismiss() }
            }
        }
    }
}

private struct ServerStartView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var pick: (ServerDraft) -> Void

    var body: some View {
        List {
            Section {
                if model.discovery.found.isEmpty {
                    HStack(spacing: 12) {
                        ProgressView()
                        Text("Looking for servers on this Wi-Fi").foregroundStyle(.secondary)
                    }
                } else {
                    ForEach(model.discovery.found) { n in
                        Button { pick(ServerDraft(name: n.name, host: n.host, port: n.port, found: true)) } label: {
                            HStack(spacing: 12) {
                                Image(systemName: ServerIcon.nas.symbol).font(.title3).foregroundStyle(.tint).frame(width: 40, height: 40).background(.tint.opacity(0.15), in: .rect(cornerRadius: 12))
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(n.name).foregroundStyle(Color.primary)
                                    Text("\(n.host) · Found nearby").font(.caption).foregroundStyle(Color.secondary)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                            }
                        }
                    }
                }
            } header: {
                Text("On This Network")
            } footer: {
                Text("Servers show up here when they're on the same Wi-Fi as this iPhone.")
            }
            Section("Somewhere Else") {
                Button { pick(ServerDraft()) } label: {
                    HStack(spacing: 12) {
                        Image(systemName: "plus").font(.title3).foregroundStyle(.tint).frame(width: 40, height: 40).background(.tint.opacity(0.15), in: .rect(cornerRadius: 12))
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Enter an Address").foregroundStyle(Color.primary)
                            Text("IP address, local name or Tailscale name").font(.caption).foregroundStyle(Color.secondary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary)
                    }
                }
                .accessibilityIdentifier("enter-address")
            }
        }
        .navigationTitle("Add Server")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
        .onAppear { model.discovery.start() }
        .onDisappear { model.discovery.stop() }
    }
}

private struct ServerFormView: View {
    @Environment(AppModel.self) private var model
    var existing: Server?
    var draft: ServerDraft
    var close: () -> Void

    @State private var name = ""
    @State private var host = ""
    @State private var guest = false
    @State private var user = ""
    @State private var password = ""
    @State private var share = ""
    @State private var alt = ""
    @State private var port = "445"
    @State private var domain = ""
    @State private var encrypt = false
    @State private var icon = ServerIcon.default
    @State private var result: (ok: Bool, text: String)?
    @State private var busy = false
    @State private var loaded = false
    @State private var advanced = false
    @State private var confirmRemove = false

    private var keepsPassword: Bool { existing.map { model.hasPassword($0.id) } ?? false }

    private var subtitle: String {
        if let existing {
            switch model.status[existing.id] {
            case let .online(address, space)?: return "Connected via \(address)" + (space.map { " · \(Listing.size($0.free)) free" } ?? "")
            case let .offline(reason)?: return reason
            default: return existing.host
            }
        }
        return draft.found ? "Found on this network" : "New server"
    }

    var body: some View {
        Form {
            Section {
                HStack(spacing: 14) {
                    Menu {
                        Picker("Icon", selection: $icon) {
                            ForEach(ServerIcon.allCases) { Label($0.label, systemImage: $0.symbol).tag($0) }
                        }
                    } label: {
                        Image(systemName: icon.symbol).font(.title2).foregroundStyle(.tint).frame(width: 56, height: 56).background(.tint.opacity(0.15), in: .rect(cornerRadius: 16))
                    }
                    .accessibilityLabel("Icon")
                    VStack(alignment: .leading, spacing: 2) {
                        Text(name.isEmpty ? (ServerForm.cleanHost(host).isEmpty ? "New Server" : ServerForm.cleanHost(host)) : name).font(.headline).lineLimit(1)
                        Text(subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                    }
                }
            }
            Section("Server") {
                TextField("Name", text: $name)
                TextField("Address", text: $host)
                    .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .onChange(of: host) { result = nil }
            }
            Section {
                Picker("Sign In", selection: $guest) {
                    Text("Account").tag(false)
                    Text("Guest").tag(true)
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
                if !guest {
                    TextField("Username", text: $user).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField(keepsPassword ? "Unchanged" : "Password", text: $password)
                }
            } header: {
                Text("Sign In")
            } footer: {
                Text(guest ? "Opens shares that allow guest access, without a password." : "Your password is kept in the Keychain on this iPhone.")
            }
            Section {
                NavigationLink {
                    SharePickerView(server: build(), password: secret, current: share) { share = $0 }
                } label: {
                    LabeledContent("Default Share", value: share.isEmpty ? "All Shares" : share)
                }
                .disabled(problem() != nil)
                .accessibilityIdentifier("default-share")
            } header: {
                Text("Share")
            } footer: {
                Text(share.isEmpty ? "Shows every share this login can open." : "Opens this share straight away.")
            }
            Section {
                Button {
                    Task { await test() }
                } label: {
                    HStack {
                        Text(busy ? "Connecting" : "Test Connection")
                        Spacer()
                        if busy { ProgressView() }
                    }
                }
                .disabled(busy)
                if let result {
                    Label(result.text, systemImage: result.ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                        .foregroundStyle(result.ok ? AnyShapeStyle(.tint) : AnyShapeStyle(.red))
                        .font(.subheadline)
                }
            }
            Section {
                DisclosureGroup("Advanced", isExpanded: $advanced) {
                    TextField("Alternate Address", text: $alt).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Port", text: $port).keyboardType(.numberPad)
                    TextField("Domain", text: $domain).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Toggle("Require Encryption", isOn: $encrypt)
                }
            } footer: {
                if advanced { Text("The alternate address is used when the main one can't be reached, for example a Tailscale name.") }
            }
            if existing != nil {
                Section {
                    Button("Remove Server", role: .destructive) { confirmRemove = true }
                }
            }
        }
        .navigationTitle(existing == nil ? "Add Server" : "Edit Server")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if existing != nil {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { close() } }
            }
            ToolbarItem(placement: .confirmationAction) { Button("Save") { save() }.fontWeight(.semibold) }
        }
        .confirmationDialog("Remove \(existing?.name ?? "")?", isPresented: $confirmRemove, titleVisibility: .visible) {
            Button("Remove Server", role: .destructive) {
                if let existing { model.delete(existing.id) }
                close()
            }
        } message: {
            Text("Its favourites, recents and offline files on this iPhone are removed too. Nothing is deleted from the server.")
        }
        .onAppear(perform: load)
    }

    private func load() {
        guard !loaded else { return }
        loaded = true
        guard let e = existing else {
            name = draft.name
            host = draft.host
            port = String(draft.port)
            return
        }
        name = e.name
        host = e.host
        guest = e.guest
        user = e.username
        share = e.share
        alt = e.altHost
        port = String(e.port)
        domain = e.domain
        encrypt = e.encrypt
        icon = ServerIcon(stored: e.icon)
        advanced = !e.altHost.isEmpty || e.port != 445 || !e.domain.isEmpty || e.encrypt
    }

    private func build() -> Server {
        let clean = ServerForm.cleanHost(host)
        return Server(
            id: existing?.id ?? "",
            name: name.trimmingCharacters(in: .whitespaces).isEmpty ? clean : name.trimmingCharacters(in: .whitespaces),
            host: clean,
            altHost: ServerForm.cleanHost(alt),
            port: Int(port) ?? 445,
            username: guest ? "" : user.trimmingCharacters(in: .whitespaces),
            domain: domain.trimmingCharacters(in: .whitespaces),
            share: share.trimmingCharacters(in: CharacterSet(charactersIn: " /\\")),
            encrypt: encrypt,
            icon: icon.rawValue,
            createdAt: existing?.createdAt ?? .now
        )
    }

    private var secret: String? { guest ? "" : (password.isEmpty ? (keepsPassword ? nil : "") : password) }

    private func problem() -> String? {
        ServerForm.validate(name: name, host: host, port: port) ?? (!guest && user.trimmingCharacters(in: .whitespaces).isEmpty ? "Enter a username, or choose Guest" : nil)
    }

    private func test() async {
        if let p = problem() { result = (false, p); return }
        busy = true
        result = nil
        switch await model.test(build(), password: secret) {
        case let .success(address): result = (true, "Connected via \(address)")
        case let .failure(error): result = (false, error.message)
        }
        busy = false
    }

    private func save() {
        if let p = problem() { result = (false, p); return }
        do {
            try model.save(build(), password: secret)
            close()
        } catch {
            result = (false, "Could not save the password to the Keychain")
        }
    }
}

private struct SharePickerView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var server: Server
    var password: String?
    var current: String
    var pick: (String) -> Void
    @State private var shares: Result<[ShareEntry], SMBError>?

    var body: some View {
        List {
            switch shares {
            case nil:
                HStack { ProgressView(); Text("Loading shares").foregroundStyle(.secondary) }
            case let .failure(error):
                Text(error.message).foregroundStyle(.red)
            case let .success(list):
                row("All Shares", detail: "Show every share this login can open", on: current.isEmpty) { pick("") }
                ForEach(list, id: \.name) { s in
                    row(s.name, detail: s.remark.isEmpty ? nil : s.remark, on: s.name.caseInsensitiveCompare(current) == .orderedSame) { pick(s.name) }
                }
            }
        }
        .navigationTitle("Default Share")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            var s = server
            s.share = ""
            shares = await model.shares(s, password: password)
        }
    }

    private func row(_ title: String, detail: String?, on: Bool, action: @escaping () -> Void) -> some View {
        Button {
            action()
            dismiss()
        } label: {
            HStack {
                Label {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(title).foregroundStyle(Color.primary)
                        if let detail { Text(detail).font(.caption).foregroundStyle(Color.secondary) }
                    }
                } icon: { KindTile(kind: .folder, size: 30, name: title) }
                Spacer()
                if on { Image(systemName: "checkmark").foregroundStyle(.tint) }
            }
        }
    }
}
