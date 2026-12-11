# 02b: iPhone Duo APIs (iOS 27.1 SDK, Xcode 27.1+)

Researched 2026-12-09 without Xcode on this Mac. The Swift signatures come from Apple's documentation JSON at `developer.apple.com/tutorials/data/documentation/...json`. That is the data behind the doc pages, and its `declarations` tokens match the SDK interface. Usage was checked against Artem Novichkov's runnable sample, which builds against the 27.1 SDK.

**Tags:**
- **[doc]**: Apple documentation, verbatim.
- **[code]**: seen in compiling sample code (iPhone-Duo-by-Examples, Swift 6, deployment target 27.1).
- **[obs]**: someone measured it on the simulator; not a guarantee.
- **[inf]**: my inference.

**Main sources:**
- Apple: [Preparing your app for iPhone Duo](https://developer.apple.com/documentation/technologyoverviews/preparing-your-app-for-iphone-duo), [HIG: Designing for iPhone Duo](https://developer.apple.com/design/human-interface-guidelines/designing-for-iphone-duo), and the per-symbol pages linked below.
- Code: [artemnovichkov/iPhone-Duo-by-Examples](https://github.com/artemnovichkov/iPhone-Duo-by-Examples), which I read in full (all 17 example files plus README and AGENTS.md).
- Tools: [artemnovichkov/hinge](https://github.com/artemnovichkov/hinge), which I read in full (README, SKILL.md and `bin/hinge`).
- Blogs: [slekens.dev six APIs](https://slekens.dev/en/blog/iphone-duo-xcode-27-1-six-foldable-apis/), [dodecaidr hinge/camera](https://dodecaidr.pro/en/articles/iphone-duo-hinge-camera-api/), [objectgraph fold-from-script](https://objectgraph.com/blog/fold-the-iphone-duo-simulator-from-a-script/).

> **Availability, in one line.** Every Duo-specific symbol below is `iOS 27.1` [doc]. The exceptions: `visibilityPriority`, `ToolbarItemVisibilityPriority`, `.topBarPinnedTrailing`, `ToolbarOverflowMenu`, `presentationPlacement` and `sceneAccessory(content:)` are `iOS 27.0`, and all Liquid Glass APIs are `iOS 26.0` [doc]. With `IPHONEOS_DEPLOYMENT_TARGET = 27.1`, as the sample uses [code], you need **no `if #available` checks**. Apple's JSON lists no `@available` attribute text, only the "introducedAt" platform list, so write `@available(iOS 27.1, *)` yourself only if you deploy lower.

---

## 1. Hinge

### SwiftUI: `onHingeChange` [doc]

```swift
// View modifier (iOS/iPadOS/Mac Catalyst/macOS/tvOS/visionOS/watchOS 27.1)
nonisolated func onHingeChange(
    isEnabled: Bool = true,
    _ action: @escaping (DeviceHingeContext, DeviceHingeContext) -> Void
) -> some View

struct DeviceHingeContext            // Equatable
    var hinge: DeviceHinge?          // nil = no hinge in this hierarchy (non-foldable device)

struct DeviceHinge                   // Equatable, Hashable, Sendable
    var angle: Angle                 // SwiftUI.Angle, NOT a raw radian Double
    var status: DeviceHinge.Status

struct DeviceHinge.Status            // a STRUCT with static members, not an enum; Equatable, Hashable
    static var closed: DeviceHinge.Status
    static var partiallyOpen: DeviceHinge.Status
    static var fullyOpen: DeviceHinge.Status
```

- The action runs **with the initial context** and again on every change. The arguments are `(old, new)` [doc].
- With `isEnabled: false`, if the last context had a hinge, the action runs **once more with no hinge** and then stops. Setting it back to `true` delivers the current context [doc].
- `angle` is 180° when flat and 0° when closed [code]. Use `hinge.angle.degrees` or `hinge.angle.radians`.
- **Update rate and precision are system policy.** If you only need the pose, use `status` [doc].
- **Don't use the hinge for layout.** Use `ArrangementView` or `ReservedRegion` for that [doc].
- Because `Status` is a struct, a `switch` over it **needs `default:`** [code].

```swift
@State private var hinge: DeviceHinge?

var body: some View {
    content
        .onHingeChange { _, newContext in          // or .onHingeChange(isEnabled: isOn) { ... }
            hinge = newContext.hinge
        }
}

extension DeviceHinge.Status {                     // compiles in the sample
    var title: String {
        switch self {
        case .closed: "Closed"
        case .partiallyOpen: "Partially Open"
        case .fullyOpen: "Fully Open"
        default: "Unknown"                          // required: Status is not an enum
        }
    }
}
// hinge?.angle.degrees  -> Double
// DeviceHinge is Hashable, so `.animation(.default, value: hinge)` works [code]
```

### UIKit: `UIHingeInteraction` [doc]

```swift
@MainActor class UIHingeInteraction : NSObject, UIInteraction   // iOS 27.1 (no macOS/watchOS)
    init(updateHandler: @escaping (UIHingeInteraction, UIHingeInteraction.Update) -> Void)
    var isEnabled: Bool

@MainActor class UIHingeInteraction.Update
    var hinge: UIHinge?               // nil when the interaction leaves a hierarchy that provides hinge updates

@MainActor class UIHinge : NSObject
    var angle: CGFloat                // RADIANS ("The current angle of the hinge, in radians.")
    var status: UIHinge.Status

enum UIHinge.Status : Int             // a real enum here
    case closed, partiallyOpen, fullyOpen, unknown
```

The handler runs with the initial state, on every hinge change, and when the interaction moves between hierarchies. It escapes, so capture `[weak self]` [doc]. Apple's own example:

```swift
let interaction = UIHingeInteraction { [weak self] _, update in
    guard let self else { return }
    guard let hinge = update.hinge else { handleHingeUnavailable(); return }
    updateAngleDisplay(with: hinge.angle)
    updateStatusDisplay(with: hinge.status)
}
view.addInteraction(interaction)
```

**Conflict on units:** SwiftUI uses `Angle` and UIKit uses a radian `CGFloat` [doc]. Blog posts that say "radians" are describing UIKit. slekens.dev says Apple recommends treating `.unknown` as `.fullyOpen`. I did not find that in Apple's docs, so treat it as unverified.

**Thresholds** [obs, [individuation.dev](https://individuation.dev/guides/iphone-duo-screen-sizes/), simulator]:
- Opening from 0°, `status` reports `.closed` up to about 140°.
- Closing from 180°, it reports `.partiallyOpen` down to about 80°.
- In testing, `status` followed the **lit display**, not the raw angle.
- Device Hub's "Partially Open" button sets about 128° (127.8° per individuation; 130° per the hinge README).

---

## 2. Which screen is lit, and what happens to the scene

- **No API says "inner" or "outer"**, and no API identifies an iPhone Duo. Size classes describe the space you have, not which screen you're on: two apps can share the inner display [obs: Apple forum answers, via [alexey1312/iPhone-Duo-Agent-Skill sources](https://github.com/alexey1312/iPhone-Duo-Agent-Skill/blob/main/references/sources.md)]. Apple's guidance is to "Make layout calculations based on your scene or containing view's bounds rather than screen dimensions", to use `horizontalSizeClass`/`verticalSizeClass`, and not to use `userInterfaceIdiom` or `UIInterfaceOrientation` for layout [doc]. The idiom stays `.phone` on both displays [obs].
- **Practical signals** [inf, each one [obs]-backed]:
  1. **Outer display:** `horizontalSizeClass == .compact`. A full-screen app on the inner display is regular/regular.
  2. **Outer display:** `reservedRegions(kind: .division, options: .includeInactive)` is **empty**, because "When folded, the outer display has no reserved regions at all" [obs, examples README]. On the inner display, an inactive division region still exists.
  3. **Closed:** `DeviceHinge.status == .closed`, which tracked the lit display in testing [obs].
  4. **Vertical bar:** `toolbarVerticalEdge` is `.trailing` (non-nil) on the outer display and on the inner display in landscape, and `nil` where no vertical bar is used [doc + obs].
- **UIKit:** read the screen from the scene with `view.window?.windowScene?.screen` instead of `UIScreen.main`, which is ambiguous and on its way to deprecation. Use `windowScene.effectiveGeometry` for scene-level space. `windowScene(_:didUpdateEffectiveGeometry:)` is guaranteed to fire when the scene moves between screens [obs: Tech Talk 111461, WWDC26 278, forum 848021, as summarized by the source above].
- **When the device folds or unfolds, the same process and scene move to the other display and resize.** To the app, it is a size-class and trait change. Text input, scroll position and playback survive, so you don't need state restoration [obs: forum 847644 Group Lab summary]. The sample shows it as "Folding changes the size of the app's window while it runs" and tracks it with `onGeometryChange` plus size classes [code]. Before rotating, the window is 466×678 pt on the outer display and 951×669 pt on the inner display. It fills the display in every case [obs].
- **The display switch lags the angle by 1–2.5 s**, and angles between 0° and 180° depend on the path the hinge took [obs, hinge README].
- **Multiple windows:** new windows can't be created on the outer display. `UIWindowSceneActivationAction` hides itself when it can't open one [obs: Tech Talk 111464]. On iPhone, `openWindow` opens full screen, not in Split View [obs, examples].
- **Orientation:** the outer display honors your supported orientations; the inner display does not for resizable apps [obs: Tech Talk 111461 and a forum post; the Group Lab summary disagrees].

---

## 3. Reserved regions (fold / camera) [doc]

```swift
// On GeometryProxy (iOS 27.1)
func reservedRegions(
    kind: ReservedRegion.Kind,
    options: ReservedRegion.QueryOptions = [],
    layoutDirectionBehavior: LayoutDirectionBehavior = .mirrors
) -> [ReservedRegion]

struct ReservedRegion                 // Identifiable, Hashable, Sendable
    var id: ReservedRegion.ID
    var kind: ReservedRegion.Kind
    var frame: CGRect                 // in THIS view's coords, origin = top-leading, MARGINS ALREADY INCLUDED
    var margins: EdgeInsets           // extra clearance around the reserved rect
    var isActive: Bool

struct ReservedRegion.Kind            // struct with static members
    static var occlusion: ReservedRegion.Kind   // camera, Dynamic Island, window controls
    static var division: ReservedRegion.Kind    // the fold

@frozen struct ReservedRegion.QueryOptions : OptionSet
    static var includeInactive: ReservedRegion.QueryOptions

// UIKit
@MainActor func reservedRegions(kind: UIView.ReservedRegion.Kind,
                                options: UIView.ReservedRegion.QueryOptions = []) -> [UIView.ReservedRegion]
// UIKit tracks regions read in updateConstraints() and re-runs it when they change.
```

Usage, adapted from Apple's `SplitContent` [doc] and the sample [code]:

```swift
GeometryReader { proxy in
    if let fold = proxy.reservedRegions(kind: .division).first?.frame {   // active only
        if fold.height > fold.width {            // vertical fold = book pose → side by side
            HStack(spacing: 0) {
                Left().frame(width: max(fold.minX, 0))
                Color.clear.frame(width: fold.width)
                Right().frame(width: max(proxy.size.width - fold.maxX, 0))
            }
        } else {                                  // horizontal fold = tabletop/laptop → stack
            VStack(spacing: 0) {
                Top().frame(height: max(fold.minY, 0))
                Color.clear.frame(height: fold.height)
                Bottom().frame(height: max(proxy.size.height - fold.maxY, 0))
            }
        }
    } else {
        SinglePane()
    }
}
// Even grid columns: proxy.reservedRegions(kind: .division, options: [.includeInactive])
// Physical (non-RTL-mirrored) coords: ..., layoutDirectionBehavior: .fixed
```

**When the division region is active:**
- **Conflict [doc]:** Apple's ReservedRegion page says it is "active only when the device is partially open or closed", and the same page says it is inactive when fully open.
- **[obs]:** active only when *partially* folded. Flat, it is inactive. On the closed outer display there are no regions at all.
- The fold frame is 40 pt wide: 20 pt margins on each side of a zero-width line, the same in both states.

**Reading regions:**
- Regions arrive **after the first layout pass**. Read them inside the `GeometryReader` body and don't cache them [obs].
- The inner camera occlusion is active only while the camera is in use. The outer camera occlusion is always active [doc].
- The status-bar part of the vertical bar is an active occlusion region [obs].

---

## 4. ArrangementView [doc]

```swift
nonisolated struct ArrangementView<Primary, Secondary> : View where Primary : View, Secondary : View
    nonisolated init(@ContentBuilder primary: () -> Primary, @ContentBuilder secondary: () -> Secondary)
    init(_ configuration: ArrangementViewStyleConfiguration)          // for custom styles

nonisolated func arrangementViewStyle(_ style: some ArrangementViewStyle) -> some View

@MainActor @preconcurrency protocol ArrangementViewStyle
    associatedtype Body : View
    func makeBody(configuration: Self.Configuration) -> Self.Body
    typealias Configuration = ArrangementViewStyleConfiguration
    static var automatic: AutomaticArrangementViewStyle   // resolves to split (the default)
    static var split: SplitArrangementViewStyle
    static var overlay: OverlayArrangementViewStyle

nonisolated func axes(_ axes: Axis.Set) -> SplitArrangementViewStyle     // on SplitArrangementViewStyle
nonisolated func axes(_ axes: Axis.Set) -> OverlayArrangementViewStyle   // on OverlayArrangementViewStyle
// "For axes that you don't include, the arrangement only displays the primary view."

struct ArrangementViewStyleConfiguration
    var primary: ArrangementViewStyleConfiguration.Primary      // type-erased View
    var secondary: ArrangementViewStyleConfiguration.Secondary

// Sizing (apply to the primary or secondary content)
nonisolated func splitArrangementLayoutRatio(_ ratio: CGFloat?) -> some View
nonisolated func splitArrangementLayoutRatio(minHorizontal: CGFloat? = nil, idealHorizontal: CGFloat? = nil,
    maxHorizontal: CGFloat? = nil, minVertical: CGFloat? = nil, idealVertical: CGFloat? = nil,
    maxVertical: CGFloat? = nil) -> some View
nonisolated func splitArrangementLayoutSize(minWidth: CGFloat? = nil, idealWidth: CGFloat? = nil,
    maxWidth: CGFloat? = nil, minHeight: CGFloat? = nil, idealHeight: CGFloat? = nil,
    maxHeight: CGFloat? = nil) -> some View
nonisolated func splitArrangementFixedLayoutSize(horizontal: Bool = true, vertical: Bool = true) -> some View
nonisolated func overlayArrangementEdge(_ edge: HorizontalEdge?) -> some View   // a VerticalEdge? overload also exists [doc+code]

// Environment
var splitArrangementAxis: Axis? { get set }         // nil outside a split arrangement
var overlayArrangementZIndex: Int { get set }       // > 0 means floating over the other view
```

`@ContentBuilder` is what Apple's declaration shows. The trailing-closure call below compiles [code]:

```swift
ArrangementView {
    RemotePad()
        .splitArrangementLayoutRatio(0.4)
} secondary: {
    NowPlaying()
}
.arrangementViewStyle(.split.axes([.horizontal, .vertical]))   // or .overlay / .overlay.axes(.horizontal)
```

**How `.split` places the views:**
- It keeps the two views in separate spaces: primary on top and secondary below in portrait, primary leading and secondary trailing in landscape [doc].
- On a closed Duo in landscape it shows **only the primary** [doc]. It also shows only the primary when both views don't fit along an allowed axis [doc + obs].
- In book pose (partially open, landscape) **the divider snaps to the fold**, even over your ratio [obs].
- Avoid `maxHorizontal`: it breaks that snapping [obs]. A fixed layout size also overrides the fold [obs].

**How `.overlay` places the views:**
- On a flat display, the primary is layered **over** the secondary [doc].
- When partially folded: in portrait the **secondary goes on top and the primary on the bottom**; in landscape the **secondary goes leading and the primary trailing** [doc]. `.overlayArrangementEdge(.leading)` on the primary flips that [doc].
- Read `overlayArrangementZIndex` from a *subview* of the content. The root content view always reads 0 [obs].

**Placement rules:**
- Don't put an ArrangementView inside a ScrollView, List, NavigationSplitView or grid.
- Don't put a NavigationSplitView or TabView inside one. Navigation goes around it [doc].
- A custom style is a regular view. It reads the fold itself with `GeometryReader` plus `reservedRegions` [code, `FoldArrangementStyle`].

**Simulator note:** `splitArrangementAxis` read `nil` in every configuration tested [obs]. Don't depend on it.

**UIKit:**
- `UIArrangementViewController` [doc]
- `updateArrangement<A>(_: A, animated: Bool)`, with `UISplitArrangement` and `UIOverlayArrangement`
- `setViewController(_:for:animated:)`, with `ViewPlacement`

---

## 5. Vertical toolbar and the other Duo APIs

### Vertical bar [doc]

```swift
nonisolated func toolbarVerticalBehavior(_ behavior: ToolbarVerticalBehavior) -> some View        // 27.1
struct ToolbarVerticalBehavior { static let automatic, disabled }

nonisolated func toolbarVerticalCompressionBehavior(_ behavior: ToolbarVerticalCompressionBehavior) -> some View  // 27.1
struct ToolbarVerticalCompressionBehavior { static let automatic, prefersTabBar, prefersToolbarItems }

// on ToolbarContent
nonisolated func axisBehavior(_ behavior: ToolbarItemAxisBehavior) -> some ToolbarContent           // 27.1
struct ToolbarItemAxisBehavior { static let automatic, horizontalOnly, verticalPreferred }
@MainActor @preconcurrency func visibilityPriority(_ priority: ToolbarItemVisibilityPriority) -> some ToolbarContent // 27.0
struct ToolbarItemVisibilityPriority {
    static let automatic, low, high
    init(lowerThan: ToolbarItemVisibilityPriority); init(higherThan: ToolbarItemVisibilityPriority)
}
static let topBarPinnedTrailing: ToolbarItemPlacement     // 27.0; pinned items never overflow (except during search)
nonisolated struct ToolbarOverflowMenu<Content: View> : ToolbarContent { init(content: () -> Content) }  // 27.0

var toolbarVerticalEdge: HorizontalEdge? { get }           // EnvironmentValues, 27.1, read-only
// UIKit: preferredVerticalBarBehavior (UIVerticalBarBehavior), trait verticalBarEdge (UIVerticalBarEdge)
```

```swift
NavigationStack {
    content
        .toolbar {
            ToolbarItem(placement: .topBarPinnedTrailing) { Button("Power", systemImage: "power") {} }
            ToolbarItem(placement: .primaryAction) { Button("Input", systemImage: "tv") {} }
                .visibilityPriority(.high)
                .axisBehavior(.verticalPreferred)
            ToolbarOverflowMenu { Button("Settings", systemImage: "gear") {} }
        }
        .toolbarVerticalCompressionBehavior(.prefersToolbarItems)
}
@Environment(\.toolbarVerticalEdge) private var barEdge   // .leading / .trailing / nil
```

**Where the vertical bar appears:**
- On the outer display (closed).
- On the inner display in landscape.
- **Not** on the inner display in portrait [doc, HIG].
- Bar configuration flows up to the window or the nearest presentation [doc + obs].
- An item with a title but **no icon**, or with a custom view, never goes vertical. Give every item a title **and** an SF Symbol [doc].
- The bar makes the safe area asymmetric: 84 pt trailing and 0 leading [obs].
- `.disabled` is for things like full-screen video or a calculator. Treat it as stable; don't toggle it with view state [doc].

### Other Duo-related APIs [doc]

```swift
nonisolated func contentMargins(for guide: ContentMarginGuide, edges: Edge.Set = .all,
                                alignment: Alignment? = nil) -> some View        // 27.1
struct ContentMarginGuide { static var container: ContentMarginGuide }
// GeometryProxy.contentMargins(for: .container) -> EdgeInsets            [code]

nonisolated func sceneAccessory<C>(@ContentBuilder content: () -> C) -> some View
    where C : SceneAccessoryContent                                             // 27.0
nonisolated struct CameraCaptureAccessory<Content: View>                       // 27.1, iOS/iPadOS only
    init(content: () -> Content)
    init(isEnabled: Binding<Bool>, content: () -> Content)
nonisolated func onAvailabilityChange(perform action: @escaping (Bool) -> Void)
    -> some SceneAccessoryContent                                               // 27.0
// ExternalNonInteractiveAccessory: same shape, for an external display

nonisolated func presentationPlacement(_ placement: PresentationPlacement) -> some View  // 27.0, sheets only
@MainActor @preconcurrency func backgroundExtensionEffect() -> some View                // 26.0, extend art under the vertical bar
```

**The "six foldable APIs":** slekens.dev [blog] lists them as:
1. Hinge
2. Reserved Regions
3. Arrangement Views
4. Vertical Toolbars & Tab Bars
5. Direction-Aware Cameras (`AVCaptureDeviceDirectionCoordinator`, `.builtInInnerUltraWideCamera`, `.builtInOuterUltraWideCamera`)
6. Camera Capture Accessory

Apple's own overview groups the same areas and adds container content margins. Item 5 has no SwiftUI layout surface, and the simulator has no camera.

---

## 6. Sizes, size classes and app resizability

| | Outer (closed) | Inner (open or partially open) |
|---|---|---|
| Points, before rotating [obs] | 466 × 678 (portrait) | 951 × 669 (landscape) |
| Points, after one Rotate Right [obs] | 678 × 466 | 669 × 951 |
| Pixels @3x, native portrait [obs] | 1398 × 2034 | 2007 × 2853 |
| Size class (W/H), before rotating [obs] | compact / regular | regular / regular |
| Size class (W/H), after one Rotate Right [obs] | compact / compact | regular / regular |
| Safe area [obs] | 84 trailing (vertical bar), 34 bottom | landscape: same as outer; portrait: 82 top, 34 bottom |

**Sources for the table:**
- Point sizes come from the simulator: [individuation.dev](https://individuation.dev/guides/iphone-duo-screen-sizes/) and objectgraph (669 pt upright).
- Apple publishes pixel counts and diagonals, **not points**.
- One third-party site lists 1878 × 2670 as the panel's native resolution. Treat the 3x simulator numbers as authoritative for layout.

**HIG guidance** [doc]:
- Use a compact-width layout for the outer display and a regular-width layout for the inner. Don't build a custom layout per pose.
- Don't branch on `userInterfaceIdiom`: it stays `.phone`.

**`UIRequiresFullScreen`** [doc, TN3192, revised 2026-10-09]:
- Starting with iOS 27 (built with the iOS 27 SDK), the key **no longer opts the app out of resizing**. The scene resizes *discretely*: `effectiveGeometry.coordinateSpace.bounds` changes when the resize ends, and the scene moves to a `UIScreen` of exactly that size.
- Setting `UIRequiresFullScreenIgnoredStartingWithVersion` to ≤ 27 makes the system ignore the key, which gives continuous resizing.
- The key is deprecated.

**Letterboxing** [obs: forum summaries + Tech Talk 111461]:
- A resizable app built with Xcode 27.1 fills both displays and gets the vertical bar.
- Builds from Xcode 26 and earlier don't extend under the status bar or camera [doc].
- Unadopted apps keep a phone-like size: centered when flat, shifted to one side when partially open.
- With `UIRequiresFullScreen` set, the app scales on the inner display, and black bars appear where the locked orientation doesn't match.
- The HIG's game guidance: prefer changing the aspect ratio over letterboxing, and fill the padding with artwork if you can't [doc].

**Recommendation** [inf]: don't set `UIRequiresFullScreen`. Use `UISupportedInterfaceOrientations` with all four orientations, like the sample [code], and size everything from the container.

---

## 7. Simulator

**Device Hub buttons** [doc]:
- Below the bezel, to the right of Rotate Right, there are three pose buttons: **Closed**, **Partially Open** (the middle one) and **Open**.
- **Hold Option** to drag a hinge slider to any angle.
- Device > Show StandBy.
- [obs] StandBy is unavailable in the 27.1 runtime.

**Create** [obs; blogs, plus the `hinge` CI snippet; the `hinge` script matches `deviceTypeIdentifier` against `/\.iPhone-Duo/`]:

```bash
xcrun simctl list devicetypes | grep -i duo
UDID=$(xcrun simctl create "iPhone Duo" \
  com.apple.CoreSimulator.SimDeviceType.iPhone-Duo \
  com.apple.CoreSimulator.SimRuntime.iOS-27-1)
xcrun simctl boot "$UDID"           # or: xcrun simctl bootstatus "$UDID" -b
xcodebuild ... -destination 'platform=iOS Simulator,name=iPhone Duo' build   # [code, AGENTS.md]
```

**Simulator details:**
- The device model is `iPhone19,4`.
- **Xcode 27.2** uses its own Duo runtime, `com.apple.CoreSimulator.SimRuntime.iOS-27-2-iPhone19-4` (build 24B91016s). The plain iOS 27.2 runtime refuses the Duo, and so does iOS 27.0 [obs, vibeview / FoldHunt].
- Get the runtime from Xcode Settings → Components, or with `xcodebuild -downloadPlatform iOS`.
- The simulator needs an Apple silicon Mac and macOS 26.6 or later. Per the project memory the **disk is nearly full**, and a simulator runtime is several GB.

**Screenshots:** `simctl io screenshot` **fails with "Invalid argument" without `--display`** [obs]. Display names conflict between sources:

| | Outer (cover) | Inner |
|---|---|---|
| hinge README, objectgraph | `--display=LCD` or `1` | `--display=LCD-1` or `3` |
| examples AGENTS.md, dodecaidr | `--display=primary` | `--display=primary-1` |

Run `xcrun simctl io <udid> enumerate` to check which names your install uses.

**CLIs** (none of these is from Apple; all rely on private interfaces verified on 27.1/27.2; [obs]). `simctl` and `devicectl` have no fold command.

- **hinge** (artemnovichkov) [code: read the full script]. Install with `brew install artemnovichkov/tap/hinge`.
  - Commands: `hinge open|close|half|<0-180>`, `hinge sweep 180 0 2`, `hinge get`, `hinge posture [--json]` (names the `active` display), `hinge screenshot out.png`, `hinge rotate left|right`, `hinge orient landscape-left`, `-d <udid|name>` or `$HINGE_DEVICE`.
  - `half` is 90°. Device Hub's preset is 130°.
  - How it works: it sends HID usage page `0xFF61`, usage `0x5B` with `source = "hinge-slider-control"`, and confirms the angle through CoreMotion `CMAngleManager`.
- **devicehubctl** ([ChrisThoma](https://github.com/ChrisThoma/devicehubctl)). Install by building from source with `swift build -c release`. It needs Device Hub running and Accessibility permission.
  - Commands: `devicehubctl <udid> pose closed|partial|open`, `hinge 60`, `hinge 180 8`, `rotate`, `state`, `tree`, `tap "Continue"`, `type`, `split <App>`.
- **duoctl** ([skarol](https://github.com/skarol/duoctl)). Install with `brew install skarol/tap/duoctl`.
  - Commands: `duoctl close`, `open --duration 1.5`, `rotate portrait`, `tap --label "…"`, `swipe`, `screenshot`, `state`. It can also tap the inner display.

---

## 8. Liquid Glass (iOS 26.0+; unchanged shapes in 27) [doc]

```swift
nonisolated func glassEffect(_ glass: Glass = .regular,
                             in shape: some Shape = DefaultGlassEffectShape()) -> some View   // default shape: Capsule

struct Glass                       // Equatable, Sendable
    static var regular: Glass
    static var clear: Glass
    static var identity: Glass     // no effect
    func tint(_ color: Color?) -> Glass
    func interactive(_ isEnabled: Bool = true) -> Glass

@MainActor @preconcurrency struct GlassEffectContainer<Content: View> : View
    @MainActor @preconcurrency init(spacing: CGFloat? = nil, @ContentBuilder content: () -> Content)

nonisolated func glassEffectID(_ id: (some Hashable & Sendable)?, in namespace: Namespace.ID) -> some View
@MainActor @preconcurrency func glassEffectUnion(id: (some Hashable & Sendable)?, namespace: Namespace.ID) -> some View
@MainActor @preconcurrency func glassEffectTransition(_ transition: GlassEffectTransition) -> some View
struct GlassEffectTransition { static var identity, matchedGeometry, materialize }

// Button styles (PrimitiveButtonStyle)
static var glass: GlassButtonStyle                 // .buttonStyle(.glass)
static func glass(_ glass: Glass) -> Self          // .buttonStyle(.glass(.clear.tint(.blue)))
static var glassProminent: GlassProminentButtonStyle   // .buttonStyle(.glassProminent)
nonisolated struct GlassButtonStyle { init(); init(_ glass: Glass) }
nonisolated struct GlassProminentButtonStyle { init() }
```

```swift
@Namespace private var ns
GlassEffectContainer(spacing: 12) {
    HStack(spacing: 12) {
        Button("Vol +", systemImage: "speaker.plus") {}
            .buttonStyle(.glass)
        Image(systemName: "power")
            .padding()
            .glassEffect(.regular.tint(.red).interactive(), in: .circle)
            .glassEffectID("power", in: ns)
    }
}
Text("Panel").padding().glassEffect(in: .rect(cornerRadius: 24))   // used throughout the sample [code]
Button("Open") {}.buttonStyle(.glassProminent)                      // [code]
```

**Platforms:** the glass APIs are listed for iOS, iPadOS, Mac Catalyst, macOS, tvOS and watchOS 26.0. **visionOS is not listed** [doc].

---

## Compile gotchas (from the sample's build settings) [code]

- The sample uses Swift 6 with `SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`. Under that setting, a custom `Shape` must be declared `nonisolated struct`, or its conformance fails to compile.
- `DeviceHinge.Status` and `ReservedRegion.Kind` are structs, so a `switch` needs `default:`. `ReservedRegion.Kind` works as a `Picker` tag.
- `DeviceHinge` and `ReservedRegion` are `Hashable`, so they work in `.animation(_, value:)` and in `ForEach(regions)`.
- The sample's Info.plist build settings: `INFOPLIST_KEY_UIApplicationSupportsMultipleScenes = YES` and all four orientations. `TARGETED_DEVICE_FAMILY = 1,2`.
