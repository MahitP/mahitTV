import SwiftUI
import VisionKit

/// Pairing = scanning the QR code mahitTV shows in Settings › System › Phone Remote (or pasting its address).
struct PairSheet: View {
    let tv: TV
    @Environment(\.dismiss) private var dismiss
    @State private var typed = ""
    @State private var wrong = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 20) {
                if DataScannerViewController.isSupported && DataScannerViewController.isAvailable {
                    QRScanner { found in
                        if tv.pair(with: found) { dismiss() } else { wrong = true }
                    }
                    .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
                    .frame(maxHeight: 340)
                } else {
                    ContentUnavailableView("No Camera Here", systemImage: "qrcode.viewfinder",
                                           description: Text("Paste the address under the TV's QR code instead."))
                        .frame(maxHeight: 220)
                }

                Text("On the TV, open Settings › System › Phone Remote and point the camera at its code.")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)

                HStack(spacing: 10) {
                    TextField("http://192.168.…:7070/…", text: $typed)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .padding(12)
                        .glassEffect(.regular, in: .rect(cornerRadius: 16))
                    PasteButton(payloadType: String.self) { strings in
                        if let s = strings.first { typed = s }
                    }
                    .labelStyle(.iconOnly)
                    .buttonBorderShape(.circle)
                }

                if wrong {
                    Text("That isn't a mahitTV Phone Remote code.")
                        .font(.footnote)
                        .foregroundStyle(.orange)
                }
                Spacer(minLength: 0)
            }
            .padding(20)
            .navigationTitle("Pair with Your TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Pair") {
                        if tv.pair(with: typed) { dismiss() } else { wrong = true }
                    }
                    .disabled(typed.isEmpty)
                }
            }
        }
    }
}

/// VisionKit's live scanner, QR codes only; reports the first payload it recognizes.
private struct QRScanner: UIViewControllerRepresentable {
    let found: (String) -> Void

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])],
                                                qualityLevel: .fast, isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        try? scanner.startScanning()
        return scanner
    }

    func updateUIViewController(_ controller: DataScannerViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(found: found) }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        let found: (String) -> Void
        init(found: @escaping (String) -> Void) { self.found = found }

        func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem],
                         allItems: [RecognizedItem]) {
            for case .barcode(let code) in items {
                if let payload = code.payloadStringValue {
                    scanner.stopScanning()
                    found(payload)
                    return
                }
            }
        }
    }
}
