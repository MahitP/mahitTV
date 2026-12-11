import Darwin

/// Wake-on-LAN: six 0xFF bytes, then the TV's hardware address sixteen times, over UDP port 9.
enum WakeOnLan {
    /// Nil unless `mac` is six lowercase hex pairs split by colons (what mahitTV's wake_info sends).
    static func packet(_ mac: String) -> [UInt8]? {
        let parts = mac.split(separator: ":", omittingEmptySubsequences: false)
        guard parts.count == 6, parts.allSatisfy({ $0.count == 2 }) else { return nil }
        let bytes = parts.compactMap { UInt8($0, radix: 16) }
        guard bytes.count == 6 else { return nil }
        return [UInt8](repeating: 0xFF, count: 6) + Array([[UInt8]](repeating: bytes, count: 16).joined())
    }

    /// Sends it to the TV's last address and to its network's broadcast. Errors are ignored: nothing answers anyway.
    /// shortcut: assumes a /24 home network for the broadcast, and iOS sends broadcasts only with Apple's multicast
    /// entitlement, so without it only the TV's own address gets it (works while the router still knows the TV).
    static func send(_ mac: String, to host: String) {
        guard let packet = packet(mac) else { return }
        let fd = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP)
        guard fd >= 0 else { return }
        defer { close(fd) }
        var on: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_BROADCAST, &on, socklen_t(MemoryLayout<Int32>.size))
        let octets = host.split(separator: ".")
        let broadcast = octets.count == 4 ? octets.dropLast().joined(separator: ".") + ".255" : nil
        for target in [host, broadcast, "255.255.255.255"].compactMap({ $0 }) {
            var addr = sockaddr_in()
            addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
            addr.sin_family = sa_family_t(AF_INET)
            addr.sin_port = UInt16(9).bigEndian
            guard inet_pton(AF_INET, target, &addr.sin_addr) == 1 else { continue }
            _ = packet.withUnsafeBytes { buf in
                withUnsafePointer(to: &addr) {
                    $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                        sendto(fd, buf.baseAddress, buf.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
                    }
                }
            }
        }
    }
}
