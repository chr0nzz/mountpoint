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

struct AddServerView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var existing: Server?

    @State private var name = ""
    @State private var host = ""
    @State private var user = ""
    @State private var password = ""
    @State private var share = ""
    @State private var alt = ""
    @State private var port = "445"
    @State private var domain = ""
    @State private var encrypt = false
    @State private var icon = ServerIcon.default
    @State private var message: String?
    @State private var busy = false
    @State private var loaded = false

    private var keepsPassword: Bool { existing.map { model.hasPassword($0.id) } ?? false }

    var body: some View {
        NavigationStack {
            Form {
                if !model.discovery.found.isEmpty {
                    Section("Found Nearby") {
                        ForEach(model.discovery.found) { n in
                            Button {
                                host = n.host
                                port = String(n.port)
                                if name.isEmpty { name = n.name }
                            } label: {
                                HStack {
                                    Image(systemName: "externaldrive").foregroundStyle(.secondary)
                                    VStack(alignment: .leading) {
                                        Text(n.name).foregroundStyle(.primary)
                                        Text(n.host).font(.caption).foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Text(host == n.host ? "Selected" : "Use").foregroundStyle(.tint)
                                }
                            }
                        }
                    }
                }
                Section("Icon") {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 62), spacing: 8)], spacing: 8) {
                        ForEach(ServerIcon.allCases) { option in
                            Button { icon = option } label: {
                                VStack(spacing: 4) {
                                    Image(systemName: option.symbol).font(.title3).frame(height: 26)
                                    Text(option.label).font(.caption2)
                                }
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .foregroundStyle(icon == option ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                                .background(icon == option ? AnyShapeStyle(.tint.opacity(0.15)) : AnyShapeStyle(.clear), in: .rect(cornerRadius: 12))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(option.label)
                            .accessibilityAddTraits(icon == option ? .isSelected : [])
                        }
                    }
                    .padding(.vertical, 4)
                }
                Section {
                    TextField("Name", text: $name)
                    TextField("Address", text: $host)
                        .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Username", text: $user)
                        .textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField(keepsPassword ? "Unchanged" : "Password", text: $password)
                        .textContentType(.password)
                        .disabled(user.trimmingCharacters(in: .whitespaces).isEmpty)
                    TextField("Share (optional)", text: $share)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                } header: {
                    Text("Server")
                } footer: {
                    Text("Any address this iPhone can reach: a local name, an IP or a Tailscale name. Leave Username empty for guest access.")
                }
                Section {
                    TextField("Alternate Address", text: $alt)
                        .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Port", text: $port).keyboardType(.numberPad)
                    TextField("Domain", text: $domain)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    Toggle("Require Encryption", isOn: $encrypt)
                } header: {
                    Text("Advanced")
                } footer: {
                    Text("The alternate address is tried when the main one can't be reached.")
                }
                Section {
                    Button {
                        Task { await test() }
                    } label: {
                        HStack {
                            Text("Test Connection")
                            Spacer()
                            if busy { ProgressView() }
                        }
                    }
                    .disabled(busy)
                } footer: {
                    if let message { Text(message) }
                }
            }
            .navigationTitle(existing == nil ? "Add Server" : "Edit Server")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel", systemImage: "xmark") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save", systemImage: "checkmark") { save() }.buttonStyle(.glassProminent)
                }
            }
            .onAppear(perform: load)
            .onAppear { model.discovery.start() }
            .onDisappear { model.discovery.stop() }
        }
    }

    private func load() {
        guard !loaded else { return }
        loaded = true
        guard let e = existing else { return }
        name = e.name
        host = e.host
        user = e.username
        share = e.share
        alt = e.altHost
        port = String(e.port)
        domain = e.domain
        encrypt = e.encrypt
        icon = ServerIcon(stored: e.icon)
    }

    private func build() -> Server {
        let clean = ServerForm.cleanHost(host)
        return Server(
            id: existing?.id ?? "",
            name: name.trimmingCharacters(in: .whitespaces).isEmpty ? clean : name.trimmingCharacters(in: .whitespaces),
            host: clean,
            altHost: ServerForm.cleanHost(alt),
            port: Int(port) ?? 445,
            username: user.trimmingCharacters(in: .whitespaces),
            domain: domain.trimmingCharacters(in: .whitespaces),
            share: share.trimmingCharacters(in: CharacterSet(charactersIn: " /\\")),
            encrypt: encrypt,
            icon: icon.rawValue,
            createdAt: existing?.createdAt ?? .now
        )
    }

    private var secret: String? { password.isEmpty ? (keepsPassword ? nil : "") : password }

    private func test() async {
        if let error = ServerForm.validate(name: name, host: host, port: port) { message = error; return }
        busy = true
        message = "Connecting"
        switch await model.test(build(), password: secret) {
        case let .success(address): message = "Connected through \(address)"
        case let .failure(error): message = error.message
        }
        busy = false
    }

    private func save() {
        if let error = ServerForm.validate(name: name, host: host, port: port) { message = error; return }
        do {
            try model.save(build(), password: secret)
            dismiss()
        } catch {
            message = "Could not save the password to the Keychain"
        }
    }
}
