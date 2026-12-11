# Phase 3: How Netflix adapts to iPhone Duo (and what DuoRemote copies)

Researched 2026-12-09 from public web sources. Nothing here was tried on a real iPhone Duo or in Device Hub.

Confidence:
- **observed**: a reviewer used the app and described it (hands-on/review).
- **documented**: Netflix or Apple says so (Netflix's post, Apple Newsroom/HIG/Tech Talks as relayed), or an Apple
  photo shows it.
- **inferred**: reasoned from Apple guidance or other apps; nobody has confirmed Netflix does it.
- **unknown**: no source found.

Short version: Netflix's Duo work has four public pieces. (1) Clips on the outer screen that carry on when you open
the phone. (2) A full-bleed inner-screen layout with controls in a side column in landscape. (3) A propped-up
"tabletop" pose with video on the upright top half and controls on the flat bottom half, plus a faint reflection of
the video under the controls. (4) A glow on the controls that reacts to the hinge angle. **No source gives hinge-angle
thresholds**, and Apple says the angle is for effects, not layout.

---

## 1. Closed: outer screen (5.4")

- People **scroll Clips** (Netflix's vertical short-video feed) on the outer display. **documented**
  ([Apple Newsroom, Oct 2026](https://www.apple.com/newsroom/2026/10/developers-bring-incredible-new-app-experiences-to-iphone-duo/);
  [What's on Netflix](https://www.whats-on-netflix.com/news/netflix-has-redesigned-its-mobile-app-for-iphone-duo-whats-different/)).
- Press frames the outer screen as quick discovery, one-handed. **inferred** by
  [iTechGuides](https://www.itechguides.com/netflix-rolls-out-iphone-duo-update-what-changes-on-apples-foldable-phone/), not Netflix.
- No photo of Netflix's outer-screen layout has been published
  ([DuoApps Netflix case study](https://www.duoapps.com/case-studies/netflix/)).
- Apple's system rule: on the outer display, toolbars/tab bars become a **vertical column on the side**, in portrait
  and landscape ([DuoApps: where the bars go](https://www.duoapps.com/patterns/where-the-bars-go/)). Whether Netflix's
  outer screen follows it: **inferred** (it uses system bars on the inner screen, see below).
- Full episodes on the outer screen: no source restricts or describes it. **unknown**.

## 2. Fully open: inner screen (7.6", about 1.4:1)

- **Landscape:** Netflix fills the screen edge to edge, artwork runs **under** the controls, and the toolbar plus a
  capsule tab bar (Home, Clips, Search, profile) sit in a **vertical column on the right edge**. No sidebar, no list
  beside the content. **documented** (Apple newsroom photo, read by
  [DuoApps](https://www.duoapps.com/case-studies/netflix/) and
  [DuoApps: full screen or list](https://www.duoapps.com/case-studies/full-screen-or-list/)).
- In the **video player**, the controls "moved to the side". **documented** (Netflix, relayed by
  [FlatpanelsHD](https://www.flatpanelshd.com/news.php?subaction=showfull&id=1789026200)). Apple's reason for side
  controls in landscape is a continuous experience across both displays ([DuoApps](https://www.duoapps.com/case-studies/netflix/)).
- **Portrait (inner):** the only pose where Apple puts bars back horizontal (top/bottom, tab bar at the bottom).
  Netflix in this pose is not shown: **inferred** that it follows the system.
- **Home:** a redesigned, "more dynamic" home screen and an all-new Billboard (the hero carousel) with visual
  effects. **documented** ([Netflix](http://about.netflix.com/en/news/mobile-experience-that-moves-with-you);
  [What's on Netflix](https://www.whats-on-netflix.com/news/netflix-has-redesigned-its-mobile-app-for-iphone-duo-whats-different/)).
- **Split View:** Netflix can sit beside another app at half width (system feature, no opt-in). **documented** as a
  system capability; Netflix at half width is untested ([WorksOnDuo](https://worksonduo.com/apps/netflix)).
- **Letterboxing:** both screens are about 1.4:1, so 16:9 video gets bars top and bottom
  ([FlatpanelsHD](https://www.flatpanelshd.com/news.php?subaction=showfull&id=1789026200)); an engineering guide puts
  the bars at about 20% of the inner height ([Oxagile](https://www.oxagile.com/article/iphone-duo-video-app-adaptation/)).
  Netflix's expand option removes the bars by cropping the sides. **observed** (Tom's Guide, seen only in a search
  excerpt; the page body could not be fetched).

## 3. Half-open: tabletop / "laptop" (horizontal fold, bottom half flat on the table)

- **Video on the upright top half, playback controls along the flat bottom half.** **observed**: Tom's Guide
  hands-on and its app round-up ("video is up top and controls down below", per search excerpts of
  [hands-on](https://www.tomsguide.com/phones/iphones/iphone-duo-hands-on-apple-nailed-it-and-just-put-everyone-else-on-notice)
  and [top 15 apps](https://www.tomsguide.com/phones/iphones/ive-been-testing-dozens-of-iphone-duo-apps-heres-my-top-15-picks-so-far));
  also reported by [What's on Netflix](https://www.whats-on-netflix.com/news/netflix-has-redesigned-its-mobile-app-for-iphone-duo-whats-different/)
  and FlatpanelsHD ("upper half", Netflix statement).
- **Reflection:** the colors of the top picture **reflect onto the bottom half, under the controls**. **observed**
  (Tom's Guide review excerpt; a Dave2D screenshot cited by [Video.js](https://videojs.org/blog/iphone-duo-web-development)).
- **Glow:** controls have a "subtle, reflective glow" that responds to the **hinge angle**
  ([Netflix](http://about.netflix.com/en/news/mobile-experience-that-moves-with-you)) and, per FlatpanelsHD, ambient
  light too. **documented** (behaviour per angle not described anywhere).
- Netflix's own post says controls stay "within reach" in full screen, book, tent and tabletop, but **does not say
  where they sit** in each. **documented** (claim), placement per pose **unknown** except tabletop.
- This matches Apple's table-pose rule: **top area for viewing, bottom area for touch**
  ([DuoApps: the fold, rule 6](https://www.duoapps.com/patterns/the-fold/); [Fits Duo](https://fitsduo.com/guides/hinge-and-poses)),
  and other launch apps: Prime Video (video top, X-Ray bottom) and MLB (game on the upright half, stats on the flat
  half) ([Apple Newsroom](https://www.apple.com/newsroom/2026/10/developers-bring-incredible-new-app-experiences-to-iphone-duo/)).
- Same layout Netflix already ships in Android flex mode (video top, controls bottom) per
  [Samsung](https://www.samsung.com/ae/support/mobile-devices/how-many-apps-support-flex-mode-on-the-galaxy-z-fold-6/)
  and What's on Netflix. **documented** (Samsung) / not verified on Pixel.
- How Netflix builds it: **unknown**. One engineering guide shows the same result with an overlay `ArrangementView`,
  **controls as primary, video as secondary**: flat = layered, partly folded = primary moves to the bottom/trailing
  part and secondary to the top/leading part ([Oxagile](https://www.oxagile.com/article/iphone-duo-video-app-adaptation/)). **inferred** for Netflix.

## 4. Half-open: book pose (vertical fold) and tent pose

- Netflix claims controls stay reachable in **book** and **tent** poses. **documented** (claim only).
- Exact layout: **unknown**. Apple's book-pose hint is that alerts go to the **trailing** side
  ([DuoApps: the fold, rule 5](https://www.duoapps.com/patterns/the-fold/)); DuoDisplay puts its screen on one side
  and the trackpad on the other ([App Store](https://apps.apple.com/us/app/duodisplay/id6836601792)). For Netflix: **inferred**.
- Tent pose: Flighty uses it for a glanceable flight-progress view on a tray table
  ([tapptic](https://www.tapptic.com/duo-apps-foldable-design/)). Netflix tent layout: **unknown**.

## 5. Hinge angles and thresholds

- Apple exposes three hinge states (**closed, partiallyOpen, fullyOpen**) plus a continuous angle, via SwiftUI
  `onHingeChange(isEnabled:_:)` / `DeviceHinge` and UIKit `UIHingeInteraction` / `UIHinge`
  ([iPhone-Duo-by-Examples](https://github.com/artemnovichkov/iPhone-Duo-by-Examples); [Fits Duo](https://fitsduo.com/guides/hinge-and-poses)).
- Apple's guidance: the **hinge angle is for effects and interactions, not layout**; layout comes from **reserved
  regions** and **arrangement views**; update rate and precision are system policy; there is **no API for an exact
  90°** ([DuoApps: the fold, rule 9](https://www.duoapps.com/patterns/the-fold/); [Fits Duo](https://fitsduo.com/guides/hinge-and-poses)).
- Netflix's one documented angle-driven behaviour is exactly an effect: the **glow**. That fits Apple's rule.
  **documented** (that it reacts) / **inferred** (that layout itself is state-driven, not angle-driven).
- **No source gives Netflix (or Apple) angle thresholds.** The only numbers found are for Android: flex mode at
  roughly 75–115° ([WhatPhone guide](https://whatphone.github.io/foldable-phone-guide), unverified).
- Angle units: one guide says UIKit's `angle` is radians, another flags that as unverified; check the SDK headers.

## 6. Transitions and continuity

- **Clips carry on from outer to inner** when you open the phone, "without a restart". **documented**
  ([Apple Newsroom](https://www.apple.com/newsroom/2026/10/developers-bring-incredible-new-app-experiences-to-iphone-duo/);
  [tapptic](https://www.tapptic.com/duo-apps-foldable-design/)). FlatpanelsHD notes a smooth on-screen transition in
  Netflix's video. Frame-accuracy is not confirmed.
- **Frame-accurate vertical ↔ horizontal Clips switching is "coming soon"**, not shipped
  ([Netflix](http://about.netflix.com/en/news/mobile-experience-that-moves-with-you);
  [iTechGuides](https://www.itechguides.com/netflix-rolls-out-iphone-duo-update-what-changes-on-apples-foldable-phone/)).
- Netflix's engineering lead says the experience adapts as the device opens, closes or turns (Apple Newsroom). **documented**.
- Folding **mid-episode** (not Clips): no source. **unknown**. Apple's rule is that playback in progress, selection
  and scroll position survive opening/closing ("resize, don't rebuild")
  ([DuoApps: open, close, lose nothing](https://www.duoapps.com/patterns/open-close-lose-nothing/)).

## 7. Crease, reserved regions, bars

- Reserved regions on Duo: the **outer camera** (always), the **inner camera** (only while active), and the **fold /
  division** (only while partly folded) ([DuoApps: custom bars](https://www.duoapps.com/patterns/custom-bars/)).
  SwiftUI reads them with `reservedRegions(kind:)` (`.division`, `.occlusion`, option `.includeInactive`)
  ([iPhone-Duo-by-Examples](https://github.com/artemnovichkov/iPhone-Duo-by-Examples)).
- Netflix's inner layout follows Apple's background/foreground rule: **full-bleed artwork may run behind bars;
  interactive controls stay in the safe area**. **documented** (Apple Tech Talk via [DuoApps](https://www.duoapps.com/case-studies/netflix/)).
- Netflix moving controls **off the crease** to the bottom half in tabletop: **observed** outcome, mechanism
  (division region vs custom code) **unknown**.
- The crease stays visible across horizontal video ([Unbox Daily](https://unboxdailyhq.com/netflix-brings-adaptive-folding-interface-to-iphone-duo/), citing testers). **observed** (secondhand).
- Apple: system sheets, alerts, menus and toolbar buttons move out of the fold on their own; **views the app places
  itself do not**. Keep tap targets out of the fold; move related controls **as one unit**, not far
  ([DuoApps: the fold](https://www.duoapps.com/patterns/the-fold/)).
- Video players may opt out of the vertical toolbar with `toolbarVerticalBehavior(.disabled)`
  ([iPhone-Duo-by-Examples](https://github.com/artemnovichkov/iPhone-Duo-by-Examples)). Netflix's player: **unknown**.

## 8. Picture-in-picture and downloads

- No source describes Duo-specific PiP or downloads behaviour. **unknown**. (Netflix PiP on iPhone is unavailable on
  the ad tier per [Netflix Help](https://help.netflix.com/en/node/588724338955364); not Duo-specific.)

## 9. DuoApps.com and the "DuoBook" pattern

**[DuoApps](https://www.duoapps.com/)** is an open knowledge base on designing apps for iPhone Duo, run by the
GoodBarber design team ([About](https://www.duoapps.com/about/)). Each rule is tagged **Apple** (Apple said it),
**Recommendation** (their advice) or **Hypothesis**. The home page lists no apps; it draws one generic app at scale
across six iPhone generations.

- [Patterns](https://www.duoapps.com/patterns/): where bars go, symbols not labels, what compresses first, don't
  stretch, designing around the fold, open/close/lose nothing, inner display, custom bars.
- [Case studies](https://www.duoapps.com/case-studies/): Mail, Notes, Calculator, **Netflix**, Slack, plus "side
  controls" and "full screen or list".
- What it says about Netflix: inner landscape, full-bleed, side column on the right, no sidebar; Apple shows *what*
  Netflix does, not *why*. Half-open, hinge, PiP, downloads: **not covered**.
- Posture patterns: **overlay** (video under controls) for a background/foreground pair; **split** when one view
  details the other. Closed/flat = layered; partly folded = side by side (`ArrangementView`). Table pose: top for
  viewing, bottom for touch. Its own recommendation: move a player **as one unit** out of the fold; table-pose layout
  is optional but must keep the same controls.
- Hinge thresholds: **none**. DuoBook / mirror mode: **not mentioned**.

**DuoBook: Pocket Mac** is a separate app ([App Store](https://apps.apple.com/us/app/duobook-pocket-mac/id6826643457);
[iThinkDiff](https://www.ithinkdiff.com/duobook-iphone-duo-mac-remote-app/)). It is the closest model to a remote:

- **Half-folded:** live Mac screen on the top half, keyboard + trackpad on the bottom half.
- **Open flat:** a large trackpad; a row of all the Mac's displays above the screen view.
- **Closed:** the outer screen is a customisable "lid"; "Use Mac Here" keeps working on the outer screen.
- **v1.3:** moved app, dictation, zoom and menu buttons beside the trackpad, "never on the fold"; Mac keys sit right
  under the fold.
- No published angle thresholds; it "follows the hinge".

Similar: **DuoDisplay** (display top, trackpad bottom; book pose = side by side; mirroring is via macOS settings, not
an app mode) ([App Store](https://apps.apple.com/us/app/duodisplay/id6836601792)). Edovia Screens reportedly has a
similar half-folded layout (search excerpt only).

---

## Evidence table

| Netflix adaptation | Evidence / source | Confidence |
|---|---|---|
| Clips feed browsed on the outer screen | [Apple Newsroom](https://www.apple.com/newsroom/2026/10/developers-bring-incredible-new-app-experiences-to-iphone-duo/) | documented |
| Clips continue on inner screen when opened | Apple Newsroom; [tapptic](https://www.tapptic.com/duo-apps-foldable-design/) | documented |
| Frame-accurate vertical↔horizontal Clips switch | [Netflix](http://about.netflix.com/en/news/mobile-experience-that-moves-with-you) ("coming soon") | documented, not shipped |
| Inner landscape: full-bleed, bars in right-edge column, no sidebar | Apple photo via [DuoApps](https://www.duoapps.com/case-studies/netflix/) | documented |
| Player controls moved to the side (inner) | Netflix via [FlatpanelsHD](https://www.flatpanelshd.com/news.php?subaction=showfull&id=1789026200) | documented |
| Inner portrait: horizontal bars | Apple system rule ([DuoApps](https://www.duoapps.com/patterns/where-the-bars-go/)) | inferred |
| Outer screen: vertical side bars | Apple system rule | inferred |
| Redesigned home + Billboard | [Netflix](http://about.netflix.com/en/news/mobile-experience-that-moves-with-you) | documented |
| Tabletop: video top half, controls bottom half | Tom's Guide hands-on/round-up; [What's on Netflix](https://www.whats-on-netflix.com/news/netflix-has-redesigned-its-mobile-app-for-iphone-duo-whats-different/) | observed |
| Video reflected faintly on bottom half under controls | Tom's Guide review; [Video.js](https://videojs.org/blog/iphone-duo-web-development) (Dave2D) | observed |
| Glow on controls reacts to hinge angle | [Netflix](http://about.netflix.com/en/news/mobile-experience-that-moves-with-you) | documented |
| Controls reachable in book and tent poses | Netflix | documented (claim), layout unknown |
| Layout driven by hinge *state*, angle only for effects | Apple guidance ([DuoApps](https://www.duoapps.com/patterns/the-fold/)) | inferred for Netflix |
| Built with overlay `ArrangementView` (controls primary) | [Oxagile](https://www.oxagile.com/article/iphone-duo-video-app-adaptation/) technique | inferred |
| Artwork behind bars, controls in safe area | Apple Tech Talk via DuoApps | documented |
| Letterbox on 1.4:1; expand crops sides | FlatpanelsHD; Tom's Guide excerpt | documented / observed |
| Playback survives fold mid-episode | Apple rule only | inferred |
| Split View beside another app | [WorksOnDuo](https://worksonduo.com/apps/netflix) (system feature) | documented (system) |
| Hinge-angle thresholds | none found | unknown |
| PiP / downloads changes on Duo | none found | unknown |

---

## Adaptations DuoRemote will copy

DuoRemote's "content" is the TV view (now-playing / what's on screen / TV status); its "controls" are the D-pad, OK,
Back, Home, play/pause, volume. That maps 1:1 to Netflix's video + controls.

1. **Layout follows hinge state and the division region, never the raw angle.** Switch layouts on
   `hinge.status` (`.closed` / `.partiallyOpen` / `.fullyOpen`) plus `reservedRegions(kind: .division)`. No angle
   thresholds for layout (Apple's rule; Netflix's only angle-driven thing is an effect).
2. **Closed (outer):** compact one-handed remote: D-pad + OK centred, Back/Home/play below; app nav as the system
   vertical side bar. Small now-playing strip at the top.
3. **Fully open, landscape:** TV view full-bleed on the leading side, **controls in a vertical column on the trailing
   edge** (Netflix's side controls). Background art may run behind bars; buttons stay in the safe area.
4. **Fully open, portrait:** TV view top, controls bottom, horizontal bars (system default). Grids get an even column
   count so nothing straddles the (flat) crease.
5. **Half-open with a horizontal division (tabletop/laptop):** **TV view on the upright top half, every touch control
   on the flat bottom half**, no tap targets in the top half or in the division. Optional: faint reflection of the
   top view under the controls (Netflix look).
6. **Half-open with a vertical division (book):** TV view on the leading half, controls on the **trailing** half
   (Apple puts alerts trailing; inferred).
7. **Tent and unknown poses:** fall back to the closed/outer layout on whichever screen the system gives us (inferred;
   Netflix tent layout unknown).
8. **Move the control cluster as one unit**, a small gutter (≈16 pt) either side of the division; never a button on the
   crease, not even when flat (inferred safety margin).
9. **Same controls in every pose**; extras go to an overflow menu, nothing is pose-only.
10. **Resize, don't rebuild:** the TV connection, pairing secret and any typed text live in a scene-level object, so
    opening, closing or folding never reconnects or clears input (Apple rule; Netflix Clips continuity).
11. **Angle only for effects:** optional glow on the D-pad, strongest near 90° and fading to none at 180° (our own
    mapping, not from any source). Don't depend on update rate. If `onHingeChange` gives `nil`, skip the effect.
12. **Build:** SwiftUI `ArrangementView` overlay style with **controls as primary, TV view as secondary** (flat =
    layered, folded = split), gated on `#available(iOS 27.1, *)` with a size-class fallback. Verify every pose in
    Xcode 27.1 Device Hub before trusting any of the above.
