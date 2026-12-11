// Self-check for PhoneRemoteAddress (no Xcode needed):
//   swiftc DuoRemote/PhoneRemoteAddress.swift DuoRemote/WakeOnLan.swift Tests/main.swift -o /tmp/addr && /tmp/addr
let secret = "0123456789abcdef0123456789abcdef"
let good = [
    "http://192.168.1.20:7070/\(secret)": "http://192.168.1.20:7070/\(secret)",
    " http://10.0.0.5:7071/\(secret)/ \n": "http://10.0.0.5:7071/\(secret)",
    "http://172.16.4.4:7070/\(secret)": "http://172.16.4.4:7070/\(secret)",
]
let bad = [
    "https://192.168.1.20:7070/\(secret)",          // not what mahitTV serves
    "http://8.8.8.8:7070/\(secret)",                 // public address
    "http://172.32.0.1:7070/\(secret)",              // outside 172.16/12
    "http://evil.example:7070/\(secret)",            // a name, not the TV's IP
    "http://192.168.1.20/\(secret)",                 // no port
    "http://192.168.1.20:7070/\(secret.uppercased())",
    "http://192.168.1.20:7070/abc",
    "http://192.168.1.20:7070/\(secret)/up",
    "http://user@192.168.1.20:7070/\(secret)",
    "http://192.168.1.20:7070/\(secret)?x=1",
    "http://192.168.01.20:7070/\(secret)",
    "http://192.168.1:7070/\(secret)",
    "",
]
var failures = 0
for (input, want) in good where PhoneRemoteAddress.url(input)?.absoluteString != want {
    print("FAIL good:", input, "->", PhoneRemoteAddress.url(input) as Any); failures += 1
}
for input in bad where PhoneRemoteAddress.url(input) != nil {
    print("FAIL bad accepted:", input); failures += 1
}
let magic = WakeOnLan.packet("a1:b2:c3:d4:e5:f6")
if magic?.count != 102 || magic?.prefix(6).allSatisfy({ $0 == 0xFF }) != true || Array(magic![96...]) != [0xa1, 0xb2, 0xc3, 0xd4, 0xe5, 0xf6] {
    print("FAIL WakeOnLan.packet"); failures += 1
}
for bad in ["", "a1:b2:c3:d4:e5", "a1:b2:c3:d4:e5:g6", "a1b2:c3:d4:e5:f6:00", "a1:b2:c3:d4:e5:f6:07"] where WakeOnLan.packet(bad) != nil {
    print("FAIL WakeOnLan accepted:", bad); failures += 1
}
print(failures == 0 ? "PhoneRemoteAddress: all \(good.count + bad.count) cases pass" : "\(failures) failures")
if failures > 0 { fatalError() }
