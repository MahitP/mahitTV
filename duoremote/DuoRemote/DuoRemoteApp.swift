import SwiftUI

@main
struct DuoRemoteApp: App {
    @State private var tv = TV()

    var body: some Scene {
        WindowGroup {
            DuoRoot(tv: tv)
                #if DEBUG
                // Simulator testing: `-pair http://<LAN IP>:7070/<secret>` (tools/mock_tv.py prints one); same checks
                // as a scanned code.
                .onAppear { if let s = UserDefaults.standard.string(forKey: "pair") { tv.pair(with: s) } }
                #endif
        }
    }
}
