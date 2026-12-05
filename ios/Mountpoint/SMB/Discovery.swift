import Foundation
import Network
import Observation

struct Nearby: Hashable, Identifiable, Sendable {
    var name: String
    var host: String
    var port: Int
    var id: String { name }
}

@MainActor
@Observable
final class Discovery {
    private(set) var found: [Nearby] = []
    @ObservationIgnored private var browser: NWBrowser?
    @ObservationIgnored private var resolving: [String: NWConnection] = [:]

    func start() {
        guard browser == nil else { return }
        found = []
        let b = NWBrowser(for: .bonjour(type: "_smb._tcp", domain: nil), using: .tcp)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            Task { @MainActor in self?.update(results) }
        }
        b.start(queue: .main)
        browser = b
    }

    func stop() {
        browser?.cancel()
        browser = nil
        resolving.values.forEach { $0.cancel() }
        resolving = [:]
    }

    private func update(_ results: Set<NWBrowser.Result>) {
        let names = Set(results.compactMap { r -> String? in
            if case let .service(name, _, _, _) = r.endpoint { return name }
            return nil
        })
        found.removeAll { !names.contains($0.name) }
        for r in results {
            guard case let .service(name, _, _, _) = r.endpoint, !found.contains(where: { $0.name == name }), resolving[name] == nil else { continue }
            let c = NWConnection(to: r.endpoint, using: .tcp)
            resolving[name] = c
            c.stateUpdateHandler = { [weak self] state in
                guard case .ready = state else {
                    if case .failed = state { Task { @MainActor in self?.finish(name, host: nil, port: 445) } }
                    return
                }
                var host: String?
                var port = 445
                if case let .hostPort(h, p) = c.currentPath?.remoteEndpoint {
                    switch h {
                    case let .ipv4(a): host = "\(a)"
                    case let .ipv6(a): host = "\(a)".components(separatedBy: "%").first
                    case let .name(n, _): host = n
                    @unknown default: host = nil
                    }
                    port = Int(p.rawValue)
                }
                Task { @MainActor in self?.finish(name, host: host, port: port) }
            }
            c.start(queue: .main)
        }
    }

    private func finish(_ name: String, host: String?, port: Int) {
        resolving.removeValue(forKey: name)?.cancel()
        guard let host, !found.contains(where: { $0.name == name }) else { return }
        found.append(Nearby(name: name, host: host, port: port))
        found.sort { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }
}
