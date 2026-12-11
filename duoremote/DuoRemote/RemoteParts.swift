import SwiftUI

// The pieces every layout is made of, after the Control Center Apple TV Remote: a touch surface, round glass
// buttons, a volume rocker. Layouts (DuoLayouts.swift) only arrange them.

/// The touch surface: swipe to move (one step per `step` of travel, so a long drag moves several), tap for OK,
/// hold for the long press.
struct Clickpad: View {
    let tv: TV
    var compact = false
    /// 0…1 from the hinge angle (Fold.glow): an edge light while half-open, the angle's only effect.
    var glow: Double = 0

    @State private var touch: CGPoint?
    @State private var origin: CGPoint = .zero
    @State private var moved = false
    @State private var held = false
    @State private var holdTask: Task<Void, Never>?
    @State private var taps = 0

    var body: some View {
        GeometryReader { geo in
            let step = max(36, min(geo.size.width, geo.size.height) * 0.2)
            RoundedRectangle(cornerRadius: compact ? 28 : 40, style: .continuous)
                .fill(Color(white: 0.11))
                .overlay {
                    if let touch {
                        Circle()
                            .fill(RadialGradient(colors: [.white.opacity(0.18), .clear], center: .center,
                                                 startRadius: 0, endRadius: 70))
                            .frame(width: 140, height: 140)
                            .position(touch)
                            .transition(.opacity)
                    }
                }
                .overlay(alignment: .bottom) {
                    if !compact && touch == nil && tv.isPaired {
                        Text("Swipe to move · Tap to select")
                            .font(.footnote)
                            .foregroundStyle(.white.opacity(0.28))
                            .padding(.bottom, 18)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: compact ? 28 : 40, style: .continuous))
                .overlay {
                    RoundedRectangle(cornerRadius: compact ? 28 : 40, style: .continuous)
                        .strokeBorder(.white.opacity(0.06 + glow * 0.22), lineWidth: 1)
                        .shadow(color: .white.opacity(glow * 0.25), radius: 12)
                }
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 0)
                        .onChanged { g in changed(g, step: step) }
                        .onEnded { _ in ended() }
                )
                .animation(.smooth(duration: 0.2), value: touch == nil)
        }
        .sensoryFeedback(.selection, trigger: taps)
        .accessibilityElement()
        .accessibilityLabel("Touch surface")
        .accessibilityHint("Swipe to move on the TV. Double-tap to select.")
        .accessibilityAction { send(.ok) }
        .accessibilityAdjustableAction { direction in
            send(direction == .increment ? .up : .down)
        }
    }

    private func changed(_ g: DragGesture.Value, step: CGFloat) {
        if touch == nil {
            origin = g.startLocation
            moved = false
            held = false
            holdTask = Task {
                try? await Task.sleep(for: .milliseconds(550))
                guard !Task.isCancelled, !moved else { return }
                held = true
                send(.hold)
            }
        }
        touch = g.location
        let dx = g.location.x - origin.x, dy = g.location.y - origin.y
        guard !held, max(abs(dx), abs(dy)) >= step else { return }
        moved = true
        holdTask?.cancel()
        send(abs(dx) > abs(dy) ? (dx > 0 ? .right : .left) : (dy > 0 ? .down : .up))
        origin = g.location
    }

    private func ended() {
        holdTask?.cancel()
        if !moved && !held { send(.ok) }
        touch = nil
    }

    private func send(_ key: TV.Key) {
        tv.press(key)
        taps += 1
    }
}

/// One round glass button.
struct RemoteButton: View {
    let tv: TV
    let key: TV.Key
    let symbol: String
    let label: LocalizedStringKey
    var size: CGFloat = 64

    @State private var taps = 0

    var body: some View {
        Button {
            tv.press(key)
            taps += 1
        } label: {
            Image(systemName: symbol)
                .font(.system(size: size * 0.34, weight: .medium))
                .frame(width: size, height: size)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        .tint(.white)
        .sensoryFeedback(.impact(weight: .light), trigger: taps)
        .accessibilityLabel(label)
    }
}

/// The volume rocker: one capsule, + on top (or on the right when lying down), − below.
struct VolumeRocker: View {
    let tv: TV
    var width: CGFloat = 64
    var horizontal = false

    @State private var taps = 0

    var body: some View {
        Group {
            if horizontal {
                HStack(spacing: 0) { half(.voldown, "minus", "Volume Down"); half(.volup, "plus", "Volume Up") }
            } else {
                VStack(spacing: 0) { half(.volup, "plus", "Volume Up"); half(.voldown, "minus", "Volume Down") }
            }
        }
        .glassEffect(.regular.interactive(), in: .capsule)
        .sensoryFeedback(.impact(weight: .light), trigger: taps)
    }

    private func half(_ key: TV.Key, _ symbol: String, _ label: LocalizedStringKey) -> some View {
        Button {
            tv.press(key)
            taps += 1
        } label: {
            Image(systemName: symbol)
                .font(.system(size: width * 0.32, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: width, height: width * 1.05)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

/// The buttons under the touch surface, as in Apple's remote: back and TV, play/pause and mute, keyboard; volume
/// beside them.
struct ButtonCluster: View {
    let tv: TV
    var size: CGFloat = 64
    @Binding var typing: Bool

    var body: some View {
        GlassEffectContainer(spacing: size * 0.35) {
            HStack(alignment: .top, spacing: size * 0.4) {
                Grid(horizontalSpacing: size * 0.35, verticalSpacing: size * 0.3) {
                    GridRow {
                        RemoteButton(tv: tv, key: .back, symbol: "chevron.left", label: "Back", size: size)
                        RemoteButton(tv: tv, key: .home, symbol: "tv", label: "Home", size: size)
                    }
                    GridRow {
                        RemoteButton(tv: tv, key: .play, symbol: "playpause.fill", label: "Play/Pause", size: size)
                        RemoteButton(tv: tv, key: .mute, symbol: "speaker.slash.fill", label: "Mute", size: size)
                    }
                }
                VStack(spacing: size * 0.3) {
                    VolumeRocker(tv: tv, width: size)
                    KeyboardButton(typing: $typing, size: size)
                }
            }
        }
    }
}

struct KeyboardButton: View {
    @Binding var typing: Bool
    var size: CGFloat = 64

    var body: some View {
        Button { typing = true } label: {
            Image(systemName: "keyboard")
                .font(.system(size: size * 0.3, weight: .medium))
                .frame(width: size, height: size * 0.72)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.capsule)
        .tint(.white)
        .accessibilityLabel("Type on the TV")
    }
}

/// Typing into the TV's focused field (mahitTV's `text` route: printable ASCII, up to 200 characters).
struct TypeSheet: View {
    let tv: TV
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                TextField("Type on the TV", text: $text)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.send)
                    .focused($focused)
                    .padding(14)
                    .glassEffect(.regular, in: .rect(cornerRadius: 18))
                    .onSubmit(send)
                Text("Letters, numbers and symbols go to the box that's selected on the TV.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                Spacer()
            }
            .padding(20)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Send", action: send).disabled(text.isEmpty)
                }
            }
            .navigationTitle("Keyboard")
            .navigationBarTitleDisplayMode(.inline)
        }
        .presentationDetents([.height(240)])
        .onAppear { focused = true }
    }

    private func send() {
        tv.type(text)
        tv.press(.enter)
        text = ""
    }
}

/// The TV menu at the top, like Apple's remote: the TV's name, its state, pair or forget.
struct TVMenu: View {
    let tv: TV
    @Binding var pairing: Bool

    var body: some View {
        Menu {
            if tv.isPaired {
                Button("Turn On", systemImage: "power") { tv.turnOn() }
                    .disabled(tv.wakeAddress == nil)
                Button("Watch…", systemImage: "play.rectangle.on.rectangle") { tv.watchShown = true }
                Button("Pair Again…", systemImage: "qrcode.viewfinder") { pairing = true }
                Button("Forget This TV", systemImage: "trash", role: .destructive) { tv.forget() }
            } else {
                Button("Pair with mahitTV…", systemImage: "qrcode.viewfinder") { pairing = true }
            }
        } label: {
            HStack(spacing: 6) {
                Circle().fill(dot).frame(width: 7, height: 7)
                Text(tv.isPaired ? tv.name : "No TV")
                    .font(.headline)
                    .lineLimit(1)
                    .fixedSize()
                Image(systemName: "chevron.down")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(.secondary)
            }
            .foregroundStyle(.white)
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
        }
        .glassEffect(.regular.interactive(), in: .capsule)
        .accessibilityLabel(tv.isPaired ? "\(tv.name), \(status)" : "No TV paired")
    }

    private var dot: Color {
        switch tv.link {
        case .ready: .green
        case .unpaired: .gray
        case .unreachable: .orange
        case .forgotten: .red
        }
    }

    private var status: String {
        switch tv.link {
        case .ready: "connected"
        case .unpaired: "not paired"
        case .unreachable: "can't reach the TV"
        case .forgotten: "the TV forgot this phone"
        }
    }
}

/// A line under the menu when something needs the user, in plain words.
struct LinkNotice: View {
    let tv: TV
    @Binding var pairing: Bool

    var body: some View {
        switch tv.link {
        case .unpaired:
            notice("On the TV: Settings › System › Phone Remote. Then scan its code.", action: "Pair")
        case .unreachable:
            if tv.wakeAddress != nil {
                notice("Can't reach the TV. Is it off?", action: "Turn On") { tv.turnOn() }
            } else {
                notice("Can't reach the TV. Is this phone on the same Wi-Fi?", action: nil)
            }
        case .forgotten:
            notice("The TV made a new code (Forget Phones). Scan it again.", action: "Scan")
        case .ready:
            EmptyView()
        }
    }

    private func notice(_ text: LocalizedStringKey, action: LocalizedStringKey?, run: (() -> Void)? = nil) -> some View {
        HStack(spacing: 12) {
            Text(text).font(.subheadline).foregroundStyle(.white.opacity(0.8))
            if let action {
                Button(action) { if let run { run() } else { pairing = true } }
                    .buttonStyle(.glassProminent)
                    .tint(.blue)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .glassEffect(.regular, in: .rect(cornerRadius: 20))
        .transition(.move(edge: .top).combined(with: .opacity))
    }
}
