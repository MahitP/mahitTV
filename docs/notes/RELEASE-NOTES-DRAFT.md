# Next public release: draft (TODO §12)

Not published. The version stays 2.0.2 until the owner says the personal build is finished and says yes to a release.
Written 2026-12-15 from the 25 commits after v2.0.2; add whatever lands before the release.

## Release notes (plain words)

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

## Before building it (found 2026-12-15, the owner decides)

`--generic` already leaves out profiles, Memoji and keys. Two of the owner's own things still ship in it:
- `app/assets/house.json`: the Home tab's house is the owner's floor plan ("Parents' Room", "My Room"…). A stranger
  gets that house. Options: keep it as the sample house, or ship a plain one and keep this one in `config.properties`
  builds only.
- `app/assets/welly-preview.json`: only used by preview builds (`Config.PREVIEW`), but packed into every APK, with
  "South Brunswick weather" in it. The public demo at tv.mahit.dev/demo shows it too. Options: leave it, or rename the
  town to a neutral one.
