import Foundation
import Observation
import Security
import UIKit

/// The TV, through mahitTV's Phone Remote (docs/02a-tv-protocols.md §1): `POST <base>/<key>`, `POST <base>/text`,
/// and, once mahitTV serves it, `GET <base>/screen` for mirror mode. `base` is the QR code's
/// `http://<LAN IP>:<port>/<secret>`; the secret is a credential, so it lives in the Keychain and is never logged.
@MainActor @Observable
final class TV {
    enum Link: Equatable { case unpaired, ready, unreachable, forgotten }
    enum Mirror: Equatable { case off, waiting, live, needsUpdate, unreachable }

    /// mahitTV's key words (PhoneRemote.key).
    enum Key: String { case up, down, left, right, ok, hold, enter, back, home, play, volup, voldown, mute, wakeup }

    private(set) var link: Link = .unpaired
    private(set) var mirror: Mirror = .off
    private(set) var frame: UIImage?
    var name = "Living Room TV"
    /// The Watch sheet (WatchSheet.swift), opened from the TV menu.
    var watchShown = false

    private var toolPort: Int?
    /// The TV's hardware address for Turn On, learnt from wake_info while it's on. Not a secret: it never leaves the LAN.
    private(set) var wakeAddress = UserDefaults.standard.string(forKey: "wake-mac")

    private var base: URL?
    private var mirrorTask: Task<Void, Never>?
    private let session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 3
        c.waitsForConnectivity = false
        return URLSession(configuration: c)
    }()

    init() {
        if let saved = Keychain.read(), let url = URL(string: saved) {
            base = url
            link = .ready
        }
    }

    var isPaired: Bool { base != nil }

    /// What the QR code holds. Only `http://<private IPv4>:<port>/<32 hex>` is taken: anything else isn't mahitTV's.
    @discardableResult
    func pair(with text: String) -> Bool {
        guard let url = PhoneRemoteAddress.url(text) else { return false }
        base = url
        Keychain.save(url.absoluteString)
        link = .ready
        return true
    }

    func forget() {
        stopMirror()
        base = nil
        Keychain.delete()
        wakeAddress = nil
        UserDefaults.standard.removeObject(forKey: "wake-mac")
        link = .unpaired
    }

    func press(_ key: Key) {
        post(key.rawValue, body: nil)
    }

    /// Turn On: a Wake-on-LAN packet for a TV that's off, and Phone Remote's wakeup key for one in a networked standby.
    func turnOn() {
        if let wakeAddress, let host = base?.host() { WakeOnLan.send(wakeAddress, to: host) }
        press(.wakeup)
    }

    /// The TV's name as mahitTV has it (Settings › System › About This TV), when one is set; an older mahitTV keeps ours.
    func learnName() async {
        guard let data = try? await tool("tv_status"),
              let named = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["name"] as? String,
              !named.isEmpty else { return }
        name = named
    }

    /// Asks the TV for its hardware address (quietly: an older mahitTV or one that's off just leaves the last one).
    func learnWakeAddress() async {
        guard let data = try? await tool("wake_info"),
              let mac = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["mac"] as? String,
              WakeOnLan.packet(mac) != nil else { return }
        wakeAddress = mac
        UserDefaults.standard.set(mac, forKey: "wake-mac")
    }

    func type(_ text: String) {
        guard !text.isEmpty else { return }
        post("text", body: Data(text.utf8))
    }

    private func post(_ path: String, body: Data?) {
        guard let base else { return }
        var request = URLRequest(url: base.appendingPathComponent(path))
        request.httpMethod = "POST"
        request.httpBody = body ?? Data()
        Task {
            do {
                let (_, response) = try await session.data(for: request)
                let status = (response as? HTTPURLResponse)?.statusCode ?? 0
                link = status == 404 ? .forgotten : .ready   // 404: the TV made a new secret (Forget Phones)
            } catch {
                link = .unreachable
            }
        }
    }

    // MARK: - Welly's tools (mahitTV's ToolServer: port 7080 or the next free one, the same secret)

    struct ToolError: LocalizedError {
        let message: String
        var errorDescription: String? { message }
    }

    /// One tool call; its result as JSON. The TV's own words when it says it failed.
    func tool(_ name: String, _ args: [String: Any] = [:]) async throws -> Data {
        guard let base, let host = base.host() else { throw ToolError(message: "No TV paired.") }
        let secret = base.lastPathComponent
        let body = try JSONSerialization.data(withJSONObject: args)
        let ports = toolPort.map { [$0] } ?? Array(7080..<7090)
        for port in ports {
            guard let url = URL(string: "http://\(host):\(port)/\(secret)/tool/\(name)") else { continue }
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = body
            guard let (data, response) = try? await session.data(for: request),
                  (response as? HTTPURLResponse)?.statusCode == 200,
                  let answer = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { continue }
            toolPort = port
            let result = answer["result"] ?? [:]
            if answer["failed"] as? Bool == true {
                throw ToolError(message: (result as? [String: Any])?["error"] as? String ?? "The TV couldn't do that.")
            }
            return try JSONSerialization.data(withJSONObject: result)
        }
        toolPort = nil
        throw ToolError(message: "The TV's tools didn't answer. Is Phone Remote on, and mahitTV up to date?")
    }

    /// The Watch sheet's lists (mahitTV's watch_tab).
    func watchList() async throws -> WatchList {
        try JSONDecoder().decode(WatchList.self, from: await tool("watch_tab"))
    }

    /// Picks up a show where it was left (its app's resume link and point).
    func resume(_ show: WatchList.Show) async throws {
        _ = try await tool("play_here", ["app": show.pkg, "title": show.title, "link": show.link, "position_ms": show.position_ms])
    }

    func open(_ app: WatchList.App) async throws {
        _ = try await tool("play_here", ["app": app.pkg])
    }

    /// Pauses what's playing here and carries on on that TV.
    func move(to other: String) async throws {
        _ = try await tool("move_to_tv", ["tv": other])
    }

    // MARK: - Mirror (half-open posture)

    /// Polls `GET <base>/screen` (a JPEG) while the mirror shows. A 404 means this mahitTV doesn't serve it yet.
    func startMirror() {
        guard mirrorTask == nil, let base else { return }
        mirror = .waiting
        let url = base.appendingPathComponent("screen")
        mirrorTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                do {
                    let (data, response) = try await self.session.data(from: url)
                    let status = (response as? HTTPURLResponse)?.statusCode ?? 0
                    if status == 200, let image = UIImage(data: data) {
                        self.frame = image
                        self.mirror = .live
                        if self.link == .unreachable { self.link = .ready }
                    } else {
                        self.mirror = .needsUpdate
                        try? await Task.sleep(for: .seconds(10))   // don't hammer a TV that can't answer
                    }
                } catch is CancellationError {
                    return
                } catch {
                    self.mirror = .unreachable
                    if self.link == .ready { self.link = .unreachable }   // keep the pill's dot honest without a key press
                    try? await Task.sleep(for: .seconds(2))
                }
                try? await Task.sleep(for: .milliseconds(300))
            }
        }
    }

    func stopMirror() {
        mirrorTask?.cancel()
        mirrorTask = nil
        mirror = .off
    }
}

/// One generic-password item for the Phone Remote address (it holds the secret).
enum Keychain {
    private static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "dev.mahit.DuoRemote",
        kSecAttrAccount as String: "phone-remote",
    ]

    static func save(_ value: String) {
        delete()
        var add = query
        add[kSecValueData as String] = Data(value.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    static func read() -> String? {
        var q = query
        q[kSecReturnData as String] = true
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func delete() {
        SecItemDelete(query as CFDictionary)
    }
}

/// What watch_tab answers: Keep Watching, the Dock's apps, and the other TVs Move can go to.
struct WatchList: Decodable {
    struct Show: Decodable, Identifiable {
        let title: String
        let app: String
        let pkg: String
        let link: String
        let position_ms: Int64
        let percent: Int?
        var id: String { pkg + "|" + title }
    }

    struct App: Decodable, Identifiable {
        let name: String
        let pkg: String
        var id: String { pkg }
    }

    let keep_watching: [Show]
    let apps: [App]
    let tvs: [String]
}
