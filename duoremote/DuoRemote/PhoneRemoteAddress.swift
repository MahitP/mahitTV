import Foundation

/// The trust boundary: text from a scanned QR code or the clipboard. Only mahitTV's Phone Remote address is taken,
/// `http://<private IPv4>:<port>/<32 lowercase hex>`, so the secret is never sent anywhere else.
enum PhoneRemoteAddress {
    static func url(_ text: String) -> URL? {
        guard let url = URL(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme == "http", url.user == nil, url.query == nil, url.fragment == nil,
              let host = url.host, isPrivateIPv4(host), let port = url.port, port > 0 else { return nil }
        let parts = url.path.split(separator: "/")
        guard parts.count == 1, parts[0].count == 32,
              parts[0].allSatisfy({ ("0"..."9").contains($0) || ("a"..."f").contains($0) }) else { return nil }
        return URL(string: "http://\(host):\(port)/\(parts[0])")
    }

    /// 10/8, 172.16/12, 192.168/16: the only phones mahitTV answers, and the only hosts we hand the secret to.
    static func isPrivateIPv4(_ host: String) -> Bool {
        let parts = host.split(separator: ".", omittingEmptySubsequences: false)
        let o = parts.compactMap { UInt8($0) }
        guard parts.count == 4, o.count == 4, parts.allSatisfy({ !$0.hasPrefix("0") || $0 == "0" }) else { return false }
        return o[0] == 10 || (o[0] == 172 && (16...31).contains(o[1])) || (o[0] == 192 && o[1] == 168)
    }
}
