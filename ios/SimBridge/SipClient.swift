import Foundation
import Network
import CryptoKit
import Security

/// The pairing scanned from the SIM phone's QR code: simbridge://pair?v=2&id=…&fp=…&pw=…&port=…
struct Pairing: Codable, Equatable {
    var id: String
    var fingerprint: String
    var password: String
    var port: Int

    static func parse(_ link: String) -> Pairing? {
        guard let c = URLComponents(string: link.trimmingCharacters(in: .whitespacesAndNewlines)),
              c.scheme == "simbridge", c.host == "pair" else { return nil }
        func q(_ k: String) -> String? { c.queryItems?.first { $0.name == k }?.value }
        guard let id = q("id"), let fp = q("fp"), fp.count == 43, let pw = q("pw"), pw.count >= 8,
              let port = q("port").flatMap(Int.init), (1...65535).contains(port) else { return nil }
        return Pairing(id: id, fingerprint: fp, password: pw, port: port)
    }
}

/// A SIP message as text: start line, headers, body.
struct SipMessage {
    var startLine: String
    var headers: [(String, String)]
    var body: Data

    func header(_ name: String) -> String? {
        headers.first { $0.0.caseInsensitiveCompare(name) == .orderedSame }?.1
    }
    var isResponse: Bool { startLine.hasPrefix("SIP/2.0") }
    var status: Int { isResponse ? Int(startLine.split(separator: " ")[1]) ?? 0 : 0 }
    var method: String { isResponse ? (header("CSeq")?.split(separator: " ").last.map(String.init) ?? "") : String(startLine.split(separator: " ")[0]) }

    func encode() -> Data {
        var s = startLine + "\r\n"
        for (k, v) in headers where k.lowercased() != "content-length" { s += "\(k): \(v)\r\n" }
        s += "Content-Length: \(body.count)\r\n\r\n"
        var d = Data(s.utf8); d.append(body); return d
    }
}

/// Minimal SIP-over-TLS client for the SimBridge gateway: REGISTER (digest), out-of-dialog
/// MESSAGE both ways (texts and the JSON control channel). The gateway's key is pinned.
final class SipClient {
    enum State: Equatable { case idle, connecting, registered, failed(String) }

    var onState: (State) -> Void = { _ in }
    /// (from number, display name, text)
    var onText: (String, String?, String) -> Void = { _, _, _ in }
    var onControl: ([String: Any]) -> Void = { _ in }

    private let pairing: Pairing
    private let host: String
    let user: String
    private var conn: NWConnection?
    private var buffer = Data()
    private let queue = DispatchQueue(label: "sip")
    private var cseq = 1
    private let callIdBase = UUID().uuidString
    private var keepAlive: Timer?
    private var pending: [String: (SipMessage) -> Void] = [:]   // by Call-ID
    private var nonce: (realm: String, nonce: String, opaque: String?, qop: String?)?

    init(pairing: Pairing, host: String, user: String) {
        self.pairing = pairing; self.host = host; self.user = user
    }

    func start() {
        onState(.connecting)
        let tls = NWProtocolTLS.Options()
        let pin = pairing.fingerprint
        sec_protocol_options_set_verify_block(tls.securityProtocolOptions, { _, trust, done in
            let t = sec_trust_copy_ref(trust).takeRetainedValue()
            guard let cert = (SecTrustCopyCertificateChain(t) as? [SecCertificate])?.first,
                  let key = SecCertificateCopyKey(cert),
                  let raw = SecKeyCopyExternalRepresentation(key, nil) as Data? else { done(false); return }
            // The gateway pins SHA-256 of the SubjectPublicKeyInfo; rebuild it for a P-256 key.
            var spki = Data([0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x02, 0x01,
                             0x06, 0x08, 0x2a, 0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00])
            spki.append(raw)
            let fp = Data(SHA256.hash(data: spki)).base64EncodedString()
                .replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_")
                .replacingOccurrences(of: "=", with: "")
            done(fp == pin)
        }, queue)
        let params = NWParameters(tls: tls)
        let c = NWConnection(host: NWEndpoint.Host(host), port: NWEndpoint.Port(integerLiteral: UInt16(pairing.port)), using: params)
        conn = c
        c.stateUpdateHandler = { [weak self] st in
            guard let self else { return }
            switch st {
            case .ready: self.receive(); self.register()
            case .failed(let e): self.onState(.failed(e.localizedDescription))
            case .waiting(let e): self.onState(.failed(e.localizedDescription))
            default: break
            }
        }
        c.start(queue: queue)
        DispatchQueue.main.async {
            self.keepAlive?.invalidate()
            self.keepAlive = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
                self?.conn?.send(content: Data("\r\n\r\n".utf8), completion: .contentProcessed { _ in })
            }
        }
    }

    func stop() {
        keepAlive?.invalidate(); keepAlive = nil
        conn?.cancel(); conn = nil
        onState(.idle)
    }

    // MARK: sending

    private var localContact: String { "<sip:\(user)@ios.invalid;transport=tls>" }

    private func request(_ method: String, to uri: String, ruri: String? = nil, callId: String, extra: [(String, String)] = [], body: Data = Data()) -> SipMessage {
        let target = ruri ?? uri
        cseq += 1
        var h: [(String, String)] = [
            ("Via", "SIP/2.0/TLS ios.invalid;branch=z9hG4bK\(UUID().uuidString.prefix(12));rport"),
            ("Max-Forwards", "70"),
            ("From", "<sip:\(user)@\(host)>;tag=\(callIdBase.prefix(8))"),
            ("To", "<\(uri)>"),
            ("Call-ID", callId),
            ("CSeq", "\(cseq) \(method)"),
            ("Contact", localContact),
            ("User-Agent", "SimBridge-iOS/0.1"),
        ]
        h += extra
        if let n = nonce { h.append(("Authorization", authorization(method: method, uri: target, n))) }
        return SipMessage(startLine: "\(method) \(target) SIP/2.0", headers: h, body: body)
    }

    private func authorization(method: String, uri: String, _ n: (realm: String, nonce: String, opaque: String?, qop: String?)) -> String {
        func md5(_ s: String) -> String { Insecure.MD5.hash(data: Data(s.utf8)).map { String(format: "%02x", $0) }.joined() }
        let ha1 = md5("\(user):\(n.realm):\(pairing.password)")
        let ha2 = md5("\(method):\(uri)")
        var v = "Digest username=\"\(user)\", realm=\"\(n.realm)\", nonce=\"\(n.nonce)\", uri=\"\(uri)\", algorithm=MD5"
        if n.qop != nil {
            let cnonce = UUID().uuidString.prefix(8)
            let nc = "00000001"
            v += ", qop=auth, nc=\(nc), cnonce=\"\(cnonce)\", response=\"\(md5("\(ha1):\(n.nonce):\(nc):\(cnonce):auth:\(ha2)"))\""
        } else {
            v += ", response=\"\(md5("\(ha1):\(n.nonce):\(ha2)"))\""
        }
        if let o = n.opaque { v += ", opaque=\"\(o)\"" }
        return v
    }

    /// Sends [build()] and, on a 401/407 challenge, once more with credentials.
    private func send(_ build: @escaping () -> SipMessage, done: @escaping (Int) -> Void = { _ in }) {
        queue.async {
            var msg = build()
            let callId = msg.header("Call-ID") ?? ""
            var retried = false
            self.pending[callId] = { [weak self] r in
                guard let self else { return }
                if (r.status == 401 || r.status == 407) && !retried,
                   let ch = r.header(r.status == 401 ? "WWW-Authenticate" : "Proxy-Authenticate") {
                    retried = true
                    self.nonce = Self.parseChallenge(ch)
                    msg = build()
                    self.write(msg)
                    return
                }
                if r.status >= 200 { self.pending[callId] = nil; done(r.status) }
            }
            self.write(msg)
        }
    }

    private func write(_ m: SipMessage) { conn?.send(content: m.encode(), completion: .contentProcessed { _ in }) }

    private static func parseChallenge(_ h: String) -> (realm: String, nonce: String, opaque: String?, qop: String?) {
        func v(_ k: String) -> String? {
            guard let r = h.range(of: "\(k)=\"") else { return nil }
            let rest = h[r.upperBound...]; return rest.firstIndex(of: "\"").map { String(rest[..<$0]) }
        }
        return (v("realm") ?? "", v("nonce") ?? "", v("opaque"), v("qop"))
    }

    private let regCallId = UUID().uuidString

    func register() {
        send({ self.request("REGISTER", to: "sip:\(self.user)@\(self.host)", ruri: "sip:\(self.host)", callId: self.regCallId,
                            extra: [("Expires", "600")]) }) { [weak self] code in
            guard let self else { return }
            self.onState(code / 100 == 2 ? .registered : .failed("registration failed (\(code))"))
            if code / 100 == 2 {
                self.sendControl(["op": "status"])
                self.queue.asyncAfter(deadline: .now() + 300) { [weak self] in self?.register() }
            }
        }
    }

    func sendControl(_ json: [String: Any]) {
        guard let body = try? JSONSerialization.data(withJSONObject: json) else { return }
        send({ self.request("MESSAGE", to: "sip:control@\(self.host)", callId: UUID().uuidString,
                            extra: [("Content-Type", "application/vnd.simbridge+json")], body: body) })
    }

    /// A text through the SIM to [number]; [done] gets the SIP code (2xx = the SIM phone took it).
    func sendText(to number: String, _ text: String, done: @escaping (Int) -> Void) {
        let n = number.filter { $0.isNumber || $0 == "+" }
        send({ self.request("MESSAGE", to: "sip:\(n)@\(self.host)", callId: UUID().uuidString,
                            extra: [("Content-Type", "text/plain;charset=UTF-8")], body: Data(text.utf8)) }, done: done)
    }

    // MARK: receiving

    private func receive() {
        conn?.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, done, err in
            guard let self else { return }
            if let data { self.buffer.append(data); self.parse() }
            if done || err != nil { self.onState(.failed(err?.localizedDescription ?? "connection closed")); return }
            self.receive()
        }
    }

    private func parse() {
        while true {
            // Keep-alive CRLFs between messages.
            while buffer.starts(with: Data("\r\n".utf8)) { buffer.removeFirst(2) }
            guard let end = buffer.range(of: Data("\r\n\r\n".utf8)) else { return }
            let head = String(decoding: buffer[..<end.lowerBound], as: UTF8.self)
            var lines = head.components(separatedBy: "\r\n")
            let start = lines.removeFirst()
            let headers: [(String, String)] = lines.compactMap { l in
                guard let i = l.firstIndex(of: ":") else { return nil }
                return (String(l[..<i]).trimmingCharacters(in: .whitespaces), String(l[l.index(after: i)...]).trimmingCharacters(in: .whitespaces))
            }
            let len = Int(headers.first { $0.0.lowercased() == "content-length" || $0.0 == "l" }?.1 ?? "0") ?? 0
            let bodyStart = end.upperBound
            guard buffer.count >= bodyStart - buffer.startIndex + len else { return }
            let body = buffer.subdata(in: bodyStart..<(bodyStart + len))
            buffer.removeSubrange(buffer.startIndex..<(bodyStart + len))
            handle(SipMessage(startLine: start, headers: headers, body: body))
        }
    }

    private func handle(_ m: SipMessage) {
        if m.isResponse {
            if let id = m.header("Call-ID"), let cb = pending[id] { cb(m) }
            return
        }
        // Answer every request; only MESSAGE carries anything for us (calls ring in Linphone).
        var h = m.headers.filter { ["via", "from", "to", "call-id", "cseq"].contains($0.0.lowercased()) }
        if let i = h.firstIndex(where: { $0.0.lowercased() == "to" }), !h[i].1.contains("tag=") { h[i].1 += ";tag=ios" }
        let code = m.method == "MESSAGE" || m.method == "OPTIONS" ? "200 OK" : "480 Temporarily Unavailable"
        write(SipMessage(startLine: "SIP/2.0 \(code)", headers: h, body: Data()))
        guard m.method == "MESSAGE" else { return }
        let type = m.header("Content-Type") ?? ""
        if type.contains("vnd.simbridge+json") {
            if let o = try? JSONSerialization.jsonObject(with: m.body) as? [String: Any] {
                DispatchQueue.main.async { self.onControl(o) }
            }
        } else {
            let from = m.header("From") ?? ""
            let number = from.range(of: "sip:").map { String(from[$0.upperBound...].prefix { $0 != "@" && $0 != ">" }) } ?? ""
            let display = from.hasPrefix("\"") ? String(from.dropFirst().prefix { $0 != "\"" }) : nil
            let text = String(decoding: m.body, as: UTF8.self)
            DispatchQueue.main.async { self.onText(number, display, text) }
        }
    }
}
