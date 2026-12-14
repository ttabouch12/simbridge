import SwiftUI

@main
struct SimBridgeApp: App {
    @StateObject private var model = AppModel()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                // The SIM phone's pairing QR holds a simbridge://pair link: the Camera app opens it here.
                .onOpenURL { url in _ = model.pair(link: url.absoluteString) }
                .onAppear { model.connect() }
        }
    }
}

struct RootView: View {
    @EnvironmentObject var model: AppModel
    var body: some View {
        if model.pairing == nil { PairView() } else {
            TabView {
                SimPhoneView().tabItem { Label("SIM phone", systemImage: "simcard") }
                ConversationsView().tabItem { Label("Messages", systemImage: "message") }
                CallsHelpView().tabItem { Label("Calls", systemImage: "phone") }
            }
        }
    }
}

struct PairView: View {
    @EnvironmentObject var model: AppModel
    @State private var link = ""
    @State private var bad = false
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("On the SIM phone open SimBridge Gateway and tap Pair a phone. Scan the code with the iPhone Camera app, or paste the link below.")
                }
                Section("Pairing link") {
                    TextField("simbridge://pair?…", text: $link).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Pair") { bad = !model.pair(link: link) }
                    if bad { Text("That is not a SimBridge pairing link.").foregroundStyle(.red) }
                }
            }
            .navigationTitle("SimBridge")
        }
    }
}

struct SimPhoneView: View {
    @EnvironmentObject var model: AppModel
    private func bool(_ k: String) -> Bool { model.status[k] as? Bool ?? false }
    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack {
                        Circle().fill(model.state == .registered ? .green : .orange).frame(width: 10, height: 10)
                        Text(stateText)
                    }
                    if let b = model.status["battery"] as? Int { LabeledContent("Battery", value: "\(b) %") }
                    if let m = model.status["model"] as? String { LabeledContent("Phone", value: m) }
                }
                Section("Controls") {
                    Toggle("Mobile data", isOn: binding("dataOn", "mobile-data"))
                    Toggle("Hotspot", isOn: binding("hotspot", "hotspot"))
                    Toggle("Battery saver", isOn: binding("powerSaver", "power-saver"))
                    Button("Ring it (find it)") { model.control("find", on: true) }
                }
                Section("Connection") {
                    TextField("SIM phone address (found automatically)", text: $model.host)
                        .keyboardType(.numbersAndPunctuation)
                    Button("Reconnect") { model.connect() }
                }
            }
            .navigationTitle("SIM phone")
            .refreshable { model.refresh() }
        }
    }
    private var stateText: String {
        switch model.state {
        case .registered: return "Connected"
        case .connecting: return "Connecting…"
        case .idle: return "Not connected"
        case .failed(let e): return "Not connected: \(e)"
        }
    }
    private func binding(_ key: String, _ action: String) -> Binding<Bool> {
        Binding(get: { bool(key) }, set: { v in model.control(action, on: v); model.status[key] = v })
    }
}

struct ConversationsView: View {
    @EnvironmentObject var model: AppModel
    @State private var newNumber = ""
    var body: some View {
        NavigationStack {
            List {
                Section {
                    HStack {
                        TextField("New message to…", text: $newNumber).keyboardType(.phonePad)
                        NavigationLink("Write") { ChatView(number: newNumber) }.disabled(newNumber.isEmpty)
                    }
                }
                ForEach(model.conversations, id: \.number) { c in
                    NavigationLink { ChatView(number: c.number) } label: {
                        VStack(alignment: .leading) {
                            Text(c.last.name ?? c.number).font(.headline)
                            Text(c.last.text).lineLimit(1).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle("Messages")
        }
    }
}

struct ChatView: View {
    @EnvironmentObject var model: AppModel
    let number: String
    @State private var draft = ""
    var body: some View {
        VStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 8) {
                    ForEach(model.messages.filter { $0.number == number }) { m in
                        HStack {
                            if m.outgoing { Spacer() }
                            Text(m.text).padding(10)
                                .background(m.outgoing ? Color.accentColor.opacity(0.2) : Color.gray.opacity(0.15))
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                            if m.failed { Image(systemName: "exclamationmark.circle").foregroundStyle(.red) }
                            if !m.outgoing { Spacer() }
                        }
                    }
                }.padding()
            }
            HStack {
                TextField("Text through the SIM", text: $draft, axis: .vertical).textFieldStyle(.roundedBorder)
                Button("Send") { model.send(draft, to: number); draft = "" }.disabled(draft.isEmpty)
            }.padding()
        }
        .navigationTitle(number)
    }
}

struct CallsHelpView: View {
    var body: some View {
        NavigationStack {
            List {
                Text("Calls ring on this iPhone through the free Linphone app, even when it is closed.")
                Text("1. Make two free accounts at subscribe.linphone.org (one for the SIM phone, one for this iPhone).")
                Text("2. Install Linphone here, sign in with the iPhone account, allow notifications.")
                Text("3. On the SIM phone: SimBridge Gateway → iPhone, enter both accounts.")
                Link("Get Linphone", destination: URL(string: "https://apps.apple.com/app/linphone/id360065638")!)
            }
            .navigationTitle("Calls")
        }
    }
}
