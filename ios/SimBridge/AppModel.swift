import Foundation
import SwiftUI

struct TextMessage: Identifiable, Codable {
    var id = UUID()
    var number: String
    var name: String?
    var text: String
    var outgoing: Bool
    var date = Date()
    var failed = false
}

/// Finds the SIM phone on the local network ("_simbridge._udp", TXT id = the paired gateway).
final class Finder: NSObject, NetServiceBrowserDelegate, NetServiceDelegate {
    private let browser = NetServiceBrowser()
    private var services: [NetService] = []
    private var wanted = ""
    var onFound: (String) -> Void = { _ in }

    func start(id: String) {
        wanted = id
        browser.delegate = self
        browser.searchForServices(ofType: "_simbridge._udp.", inDomain: "local.")
    }
    func stop() { browser.stop(); services.removeAll() }

    func netServiceBrowser(_ b: NetServiceBrowser, didFind s: NetService, moreComing: Bool) {
        services.append(s); s.delegate = self; s.resolve(withTimeout: 5)
    }
    func netServiceDidResolveAddress(_ s: NetService) {
        if let txt = s.txtRecordData() {
            let d = NetService.dictionary(fromTXTRecord: txt)
            if let id = d["id"].flatMap({ String(data: $0, encoding: .utf8) }), id != wanted { return }
        }
        for a in s.addresses ?? [] {
            let ip = a.withUnsafeBytes { p -> String? in
                guard let sa = p.baseAddress?.assumingMemoryBound(to: sockaddr.self), sa.pointee.sa_family == UInt8(AF_INET) else { return nil }
                var sin = p.load(as: sockaddr_in.self)
                var buf = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
                inet_ntop(AF_INET, &sin.sin_addr, &buf, socklen_t(INET_ADDRSTRLEN))
                return String(cString: buf)
            }
            if let ip { onFound(ip); return }
        }
    }
}

@MainActor
final class AppModel: ObservableObject {
    @Published var pairing: Pairing? { didSet { save() } }
    @Published var host: String = UserDefaults.standard.string(forKey: "host") ?? "" { didSet { UserDefaults.standard.set(host, forKey: "host") } }
    @Published var state: SipClient.State = .idle
    @Published var status: [String: Any] = [:]
    @Published var messages: [TextMessage] = []

    private var client: SipClient?
    private let finder = Finder()
    let user: String

    init() {
        if let u = UserDefaults.standard.string(forKey: "user") { user = u }
        else { user = "iphone-" + UUID().uuidString.prefix(6).lowercased(); UserDefaults.standard.set(user, forKey: "user") }
        if let d = UserDefaults.standard.data(forKey: "pairing") { pairing = try? JSONDecoder().decode(Pairing.self, from: d) }
        if let d = UserDefaults.standard.data(forKey: "messages") { messages = (try? JSONDecoder().decode([TextMessage].self, from: d)) ?? [] }
    }

    private func save() {
        UserDefaults.standard.set(try? JSONEncoder().encode(pairing), forKey: "pairing")
    }
    private func saveMessages() {
        UserDefaults.standard.set(try? JSONEncoder().encode(Array(messages.suffix(2000))), forKey: "messages")
    }

    func pair(link: String) -> Bool {
        guard let p = Pairing.parse(link) else { return false }
        pairing = p
        connect()
        return true
    }

    func connect() {
        guard let p = pairing else { return }
        client?.stop()
        finder.onFound = { [weak self] ip in Task { @MainActor in
            guard let self, self.host != ip || self.state != .registered else { return }
            self.host = ip; self.open(p, ip)
        } }
        finder.start(id: p.id)
        if !host.isEmpty { open(p, host) }
    }

    private func open(_ p: Pairing, _ h: String) {
        client?.stop()
        let c = SipClient(pairing: p, host: h, user: user)
        c.onState = { [weak self] s in Task { @MainActor in self?.state = s } }
        c.onControl = { [weak self] o in Task { @MainActor in
            if (o["op"] as? String) == "status" { self?.status = o }
        } }
        c.onText = { [weak self] number, name, text in Task { @MainActor in
            self?.messages.append(TextMessage(number: number, name: name, text: text, outgoing: false))
            self?.saveMessages()
        } }
        client = c
        c.start()
    }

    func control(_ action: String, on: Bool) { client?.sendControl(["op": "control", "action": action, "on": on]) }
    func refresh() { client?.sendControl(["op": "status"]) }

    func send(_ text: String, to number: String) {
        var m = TextMessage(number: number, name: nil, text: text, outgoing: true)
        messages.append(m)
        let id = m.id
        client?.sendText(to: number, text) { [weak self] code in Task { @MainActor in
            guard let self, let i = self.messages.firstIndex(where: { $0.id == id }) else { return }
            m.failed = code / 100 != 2
            self.messages[i].failed = m.failed
            self.saveMessages()
        } }
        saveMessages()
    }

    var conversations: [(number: String, last: TextMessage)] {
        Dictionary(grouping: messages, by: \.number).compactMap { k, v in v.last.map { (k, $0) } }
            .sorted { $0.last.date > $1.last.date }
    }
}
