# Next public release: draft (TODO §12)

Not published. The version stays 2.0.2 until the owner says the personal build is finished and says yes to a release.
Written 2026-12-15 from the 25 commits after v2.0.2; add whatever lands before the release.

## Release notes (plain words)

**A Home tab for your home**
- Your rooms, with every light and plug in them. Add Accessory finds Philips Hue, LIFX, WiZ, Shelly, WLED, TP-Link Kasa and
  Home Assistant on your Wi-Fi, asks which room, and the light blinks so you know which it is. Hold OK for brightness,
  a new name, another room. On LG and Samsung: Hue, Shelly and WLED, by address.
- Everyone gets a profile: add, rename and remove people in Settings › Profiles. Setup asks who watches.
- Keys come from your phone: scan a code to send a Gemini key, your calendar's link or your commute. No computer.
- Channel buttons change channels again. Settings can turn them into brightness buttons.
- Going from 2.0.2: the sample 3D house is gone; add your lights once.

**Welly gets smarter**
- Ask for several things at once ("dim the lights, find a comedy and play it"), and "undo that" puts it all back.
- Each profile has its own Welly: what it may do, where it thinks (online, your Mac, or only on the TV), and what it
  remembers about you ("I hate horror", "call me Max"). Settings › Welly › What Welly Remembers shows it all, and OK
  forgets a line. It also picks up on how you talk ("ugh, not another superhero movie"), under What Welly Noticed. Kids and Guest never use the online brain.
- Better picks: they follow your taste, mix things up, and say why each one was chosen. "Not for me" swaps one out.
- More answers: a film series in order, a show's next episode, trailers, your team's scores, what you watched in
  October, and short facts from Wikipedia.
- Routines: "when I say movie night, turn the lights off and open Netflix", then just say "movie night".
- Welly sometimes says one useful thing first (rain coming, a film you left half-way). Settings › Welly › Suggestions
  turns it off.
- LG and Samsung: the same memory, profiles and "On This TV" brain.

**Search**
- A small Search capsule under All Apps' last row stretches into a frosted search bar: apps, settings, films and shows,
  or a question for Welly.

**Claude on the TV**
- A change Claude makes shows "Claude changed … Press OK to undo." on the TV.
- Fixes: Claude no longer starts the TV's microphone when it opens Welly; "paused" says until when; a page's name
  finds its first setting.

**Fixes**
- Arabic and Hebrew: the focused tile's shadow no longer shows dark blocks; the Ask Welly search line reads correctly.

## Before building it

`python3 tools/test_public_build.py <each package>` finds nothing personal (it needs your `config.properties`, or
`WELLY_CONFIG=<path>`). Then PUBLIC-REPORT.md's "What is left before a release".
