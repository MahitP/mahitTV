import SwiftUI

/// Reads the iPhone Duo's hinge into a `Fold` (docs/02b-iphone-duo-apis.md):
/// - `onHingeChange` gives the status (closed / partly open / fully open), which follows the lit screen, and the
///   angle; nil on iPhones without a hinge.
/// - The crease is the `.division` reserved region, active only while partly open.
/// Layout follows the status and the crease, never the angle (Apple's rule, and Netflix's); the angle only drives
/// the glow (`Fold.glow`).
struct FoldReader: ViewModifier {
    @Binding var fold: Fold
    @State private var status: Fold.Mode = .plain
    @State private var degrees: Double?

    func body(content: Content) -> some View {
        content
            .overlay {
                GeometryReader { geo in
                    let crease = geo.reservedRegions(kind: .division).first(where: \.isActive)?.frame
                    Color.clear
                        .onChange(of: crease, initial: true) { _, _ in update(crease) }
                        .onChange(of: status) { _, _ in update(crease) }
                        .onChange(of: degrees) { _, _ in update(crease) }
                }
                .allowsHitTesting(false)
            }
            .onHingeChange { _, new in
                guard let hinge = new.hinge else {
                    status = .plain
                    degrees = nil
                    return
                }
                degrees = hinge.angle.degrees
                switch hinge.status {
                case .closed: status = .closed
                case .partiallyOpen: status = .folded
                case .fullyOpen: status = .open
                default: status = .open     // Status is a struct: unknown future values get the roomiest layout
                }
            }
    }

    private func update(_ crease: CGRect?) {
        var next = Fold(mode: status, degrees: degrees, crease: crease)
        // Partly open with no division to split at (tent, or a pose we don't know): the compact remote, which fits
        // any screen (Netflix-study rule 7).
        if status == .folded && crease == nil { next.mode = .closed }
        if next != fold { fold = next }
    }
}

extension View {
    func foldReader(_ fold: Binding<Fold>) -> some View { modifier(FoldReader(fold: fold)) }
}
