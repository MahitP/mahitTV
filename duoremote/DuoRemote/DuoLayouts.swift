import SwiftUI

/// What the fold tells the layout (filled by `FoldReader`, Hinge.swift).
struct Fold: Equatable {
    enum Mode: Equatable {
        case plain       // an iPhone without a hinge: just the remote
        case closed      // the Duo's small outer screen
        case open        // the inner screen, flat
        case folded      // the inner screen, partly open, bending across `crease`
    }

    var mode: Mode = .plain
    /// Hinge angle in degrees: 0 shut, 180 flat. nil without a hinge.
    var degrees: Double?
    /// The crease (the `.division` reserved region) while partly open, in the root view's coordinates.
    var crease: CGRect?

    /// The crease runs across the screen: the phone stands like a laptop (top/bottom). Along it: a book (left/right).
    var laptop: Bool { (crease?.width ?? 0) >= (crease?.height ?? 0) }

    /// The angle's one job, an effect: a glow on the touch pad, strongest at 90°, gone by 180° (Netflix-study rule 11).
    var glow: Double {
        guard let degrees, mode == .folded else { return 0 }
        return max(0, min(1, (180 - degrees) / 90))
    }
}

/// Picks the layout for the fold (docs/03-netflix-on-iphone-duo.md, "Adaptations DuoRemote will copy").
/// The TV, the pairing and the sheets live here, above every layout, so folding never reconnects or clears input.
struct DuoRoot: View {
    let tv: TV
    @State private var fold = Fold()
    @State private var typing = false
    @State private var pairing = false

    var body: some View {
        GeometryReader { geo in
            ZStack {
                Color.black.ignoresSafeArea()
                content(in: geo.size)
                    .transition(.opacity.combined(with: .scale(0.98)))
                    .id(layoutID(geo.size))
            }
            .animation(.smooth(duration: 0.35), value: layoutID(geo.size))
        }
        .foldReader($fold)
        .sheet(isPresented: $typing) { TypeSheet(tv: tv) }
        .sheet(isPresented: $pairing) { PairSheet(tv: tv) }
        .sheet(isPresented: Binding(get: { tv.watchShown }, set: { tv.watchShown = $0 })) { WatchSheet(tv: tv) }
        .preferredColorScheme(.dark)
        .onChange(of: showsMirror, initial: true) { _, on in on ? tv.startMirror() : tv.stopMirror() }
        .onChange(of: tv.link) { _, link in if link == .ready && showsMirror { tv.startMirror() } }
        .task(id: tv.isPaired) { if tv.isPaired { await tv.learnWakeAddress(); await tv.learnName() } }
    }

    /// The picture only where there's room for it: the inner screen, flat or folded.
    private var showsMirror: Bool { fold.mode == .open || fold.mode == .folded }

    private func layoutID(_ size: CGSize) -> String {
        let wide = size.width > size.height * 1.15
        switch fold.mode {
        case .plain: return wide ? "plain-wide" : "plain"
        case .closed: return "closed"
        case .open: return wide ? "open-wide" : "open-tall"
        case .folded: return fold.laptop ? "laptop" : "book"
        }
    }

    @ViewBuilder
    private func content(in size: CGSize) -> some View {
        let wide = size.width > size.height * 1.15
        switch fold.mode {
        case .plain:
            if wide { WideRemote(tv: tv, typing: $typing, pairing: $pairing) }
            else { TallRemote(tv: tv, typing: $typing, pairing: $pairing) }
        case .closed:
            CoverRemote(tv: tv, typing: $typing, pairing: $pairing)
        case .open:
            if wide { OpenWide(tv: tv, typing: $typing, pairing: $pairing) }
            else { OpenTall(tv: tv, typing: $typing, pairing: $pairing) }
        case .folded:
            if fold.laptop {
                LaptopMirror(tv: tv, crease: fold.crease, glow: fold.glow, typing: $typing, pairing: $pairing)
            } else {
                BookRemote(tv: tv, crease: fold.crease, glow: fold.glow, typing: $typing, pairing: $pairing)
            }
        }
    }
}

// MARK: - Open flat, portrait: the picture on top, the full remote below (Netflix-study rule 4)

struct OpenTall: View {
    let tv: TV
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            VStack(spacing: 20) {
                TVMenu(tv: tv, pairing: $pairing)
                LinkNotice(tv: tv, pairing: $pairing)
                MirrorView(tv: tv)
                    .frame(maxHeight: geo.size.height * 0.3)
                Clickpad(tv: tv)
                    .frame(maxWidth: 520)
                ButtonCluster(tv: tv, size: min(70, geo.size.width * 0.12), typing: $typing)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity)
        }
    }
}

// MARK: - Open flat, landscape: the picture large on the leading side, the controls in a trailing column
// (Netflix's side controls, rule 3)

struct OpenWide: View {
    let tv: TV
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            HStack(spacing: 20) {
                VStack(spacing: 12) {
                    TVMenu(tv: tv, pairing: $pairing)
                    LinkNotice(tv: tv, pairing: $pairing)
                    MirrorView(tv: tv)
                }
                .frame(maxWidth: .infinity)
                VStack(spacing: 18) {
                    Clickpad(tv: tv, compact: true)
                        .frame(height: geo.size.height * 0.46)
                    ButtonCluster(tv: tv, size: min(56, geo.size.height * 0.11), typing: $typing)
                }
                .frame(width: geo.size.width * 0.36)
            }
            .padding(20)
        }
    }
}

// MARK: - Flat, portrait: the full remote (Apple's Remote, scaled to the screen)

struct TallRemote: View {
    let tv: TV
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            let button = min(72, max(56, geo.size.width * 0.15))
            VStack(spacing: 22) {
                TVMenu(tv: tv, pairing: $pairing)
                LinkNotice(tv: tv, pairing: $pairing)
                Clickpad(tv: tv)
                    .frame(maxWidth: 560)
                    .frame(height: min(geo.size.height * 0.46, geo.size.width * 1.05))
                ButtonCluster(tv: tv, size: button, typing: $typing)
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 24)
            .padding(.top, 8)
            .frame(maxWidth: .infinity)
        }
    }
}

// MARK: - Flat, landscape (the inner screen on its side): picture left, remote right, like a TV and its remote

struct WideRemote: View {
    let tv: TV
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            HStack(spacing: 24) {
                VStack(spacing: 14) {
                    TVMenu(tv: tv, pairing: $pairing)
                    LinkNotice(tv: tv, pairing: $pairing)
                    Clickpad(tv: tv)
                }
                .frame(width: geo.size.width * 0.56)
                ButtonCluster(tv: tv, size: min(68, geo.size.height * 0.15), typing: $typing)
                    .frame(maxWidth: .infinity)
            }
            .padding(20)
        }
    }
}

// MARK: - Closed: the outer screen. One hand, the thumb's reach: pad on top, the four buttons and volume below

struct CoverRemote: View {
    let tv: TV
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            let button = min(58, geo.size.width * 0.15)
            VStack(spacing: 14) {
                TVMenu(tv: tv, pairing: $pairing)
                LinkNotice(tv: tv, pairing: $pairing)
                Clickpad(tv: tv, compact: true)
                GlassEffectContainer(spacing: 12) {
                    HStack(spacing: 12) {
                        RemoteButton(tv: tv, key: .back, symbol: "chevron.left", label: "Back", size: button)
                        RemoteButton(tv: tv, key: .home, symbol: "tv", label: "Home", size: button)
                        RemoteButton(tv: tv, key: .play, symbol: "playpause.fill", label: "Play/Pause", size: button)
                        Spacer(minLength: 0)
                        VolumeRocker(tv: tv, width: button * 0.9, horizontal: true)
                    }
                }
            }
            .padding(16)
        }
    }
}

// MARK: - Half-open, laptop: the TV's picture on the standing half, a small remote on the lying half (DuoBook)

struct LaptopMirror: View {
    let tv: TV
    let crease: CGRect?
    let glow: Double
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            let top = crease?.minY ?? geo.size.height / 2
            let bottom = crease?.maxY ?? geo.size.height / 2
            VStack(spacing: 0) {
                MirrorView(tv: tv)
                    .padding(EdgeInsets(top: 12, leading: 16, bottom: 10, trailing: 16))
                    .frame(height: top)
                Color.clear.frame(height: bottom - top)     // nothing on the crease
                MiniRemote(tv: tv, glow: glow, typing: $typing, pairing: $pairing)
                    .padding(EdgeInsets(top: 16, leading: 16, bottom: 12, trailing: 16))
                    .frame(maxHeight: .infinity)
                    .background(alignment: .top) { Reflection(tv: tv) }
            }
        }
        .ignoresSafeArea(edges: .bottom)
    }
}

/// The lying half's remote: pad on the left under the thumb, buttons on the right, nothing tall.
struct MiniRemote: View {
    let tv: TV
    var glow: Double = 0
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            let button = min(56, geo.size.height * 0.3)
            HStack(spacing: 16) {
                Clickpad(tv: tv, compact: true, glow: glow)
                    .frame(width: geo.size.width * 0.42)
                GlassEffectContainer(spacing: 12) {
                    VStack(spacing: 12) {
                        TVMenu(tv: tv, pairing: $pairing)
                        HStack(spacing: 12) {
                            RemoteButton(tv: tv, key: .back, symbol: "chevron.left", label: "Back", size: button)
                            RemoteButton(tv: tv, key: .home, symbol: "tv", label: "Home", size: button)
                            RemoteButton(tv: tv, key: .play, symbol: "playpause.fill", label: "Play/Pause", size: button)
                            RemoteButton(tv: tv, key: .mute, symbol: "speaker.slash.fill", label: "Mute", size: button)
                        }
                        HStack(spacing: 12) {
                            VolumeRocker(tv: tv, width: button, horizontal: true)
                            KeyboardButton(typing: $typing, size: button)
                        }
                    }
                }
                .frame(maxWidth: .infinity)
            }
        }
    }
}

// MARK: - Half-open, book: held like a book, the picture on the left page, the remote on the right

struct BookRemote: View {
    let tv: TV
    let crease: CGRect?
    let glow: Double
    @Binding var typing: Bool
    @Binding var pairing: Bool

    var body: some View {
        GeometryReader { geo in
            let left = crease?.minX ?? geo.size.width / 2
            let right = crease?.maxX ?? geo.size.width / 2
            HStack(spacing: 0) {
                VStack(spacing: 14) {
                    TVMenu(tv: tv, pairing: $pairing)
                    MirrorView(tv: tv)
                    LinkNotice(tv: tv, pairing: $pairing)
                }
                .padding(16)
                .frame(width: left)
                Color.clear.frame(width: right - left)
                VStack(spacing: 18) {
                    Clickpad(tv: tv, compact: true, glow: glow)
                    ButtonCluster(tv: tv, size: min(56, (geo.size.width - right) * 0.17), typing: $typing)
                }
                .padding(16)
                .frame(maxWidth: .infinity)
            }
        }
    }
}

/// Netflix's half-open look: a faint, blurred reflection of the picture on the lying half, under the controls.
struct Reflection: View {
    let tv: TV

    var body: some View {
        if tv.mirror == .live, let frame = tv.frame {
            Image(uiImage: frame)
                .resizable()
                .aspectRatio(contentMode: .fill)
                .scaleEffect(y: -1)
                .blur(radius: 30)
                .opacity(0.16)
                .mask(LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom))
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }
}

// MARK: - The TV's picture

struct MirrorView: View {
    let tv: TV

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 22, style: .continuous).fill(Color(white: 0.06))
            switch tv.mirror {
            case .live:
                if let frame = tv.frame {
                    Image(uiImage: frame)
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                        .transition(.opacity)
                }
            case .needsUpdate:
                note("tv.badge.wifi", "The TV's picture needs a newer mahitTV",
                     "This mahitTV doesn't share its screen yet. The remote below works.")
            case .unreachable:
                note("wifi.exclamationmark", "Can't reach the TV", "Is this phone on the same Wi-Fi?")
            case .waiting:
                ProgressView().tint(.white)
            case .off:
                note("tv", "No TV paired", "Pair with mahitTV to see its screen here.")
            }
        }
        .clipShape(.rect(cornerRadius: 22, style: .continuous))
        .aspectRatio(16 / 9, contentMode: .fit)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .animation(.smooth(duration: 0.25), value: tv.mirror)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("TV screen")
    }

    private func note(_ symbol: String, _ title: LocalizedStringKey, _ detail: LocalizedStringKey) -> some View {
        VStack(spacing: 8) {
            Image(systemName: symbol).font(.title2).foregroundStyle(.white.opacity(0.5))
            Text(title).font(.headline).foregroundStyle(.white.opacity(0.85))
            Text(detail).font(.footnote).foregroundStyle(.white.opacity(0.5)).multilineTextAlignment(.center)
        }
        .padding(20)
    }
}
