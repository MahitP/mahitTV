# Continue on any TV: Handoff between the TVs of one home

Written 2026-12-17. The owner approved it the same day. Nothing here is built yet.

The research behind it: `reports/Apple Handoff for TVs.md` in the owner's TV folder (outside this repo), from 2026-12-17.

## 1. What it's for

The owner, in their words: "the ability to pause and play on different TVs seamlessly. Like continue where you were from
the last TV pretty quickly and they can communicate with each other pretty well. Make it so that compatibility is perfect
and the best you've ever seen. Better than Apple's. Hopefully more than 2 TVs, any number. This is for people who have a
TV in their living room and one in their guest room and want to seamlessly do stuff between them without it being
annoying." And: "make it seamless like how Apple does move to Macbook/move to iPhone/move to TV with AirPods".

Someone watches a show in the living room, walks to the guest room and opens Home there: the first thing they see is
"Continue *Stranger Things* · from Living Room". One OK and it plays there, from where they were, and the living room
pauses.

Apple has never built this between TVs (one Apple TV can't hand a show to another; Up Next only waits in a row, and its
cloud sync has been unreliable since fall 2024). Google, Samsung and LG haven't either. So "better than Apple's" means
taking Apple's rules from Handoff and AirPods and doing the TV-to-TV part Apple left out.

**Goals**
- Any number of TVs in one home, found by themselves, paired once.
- Fast: the offer is already there when Home opens; OK starts the show in the time the app takes to open.
- Quiet: never a pop-up, never plays by itself, never on the TV turning on alone.
- Always a way back on the TV that lost the show.
- Per person: each profile sees only its own show.
- Works with no internet; nothing leaves the home network.

**Not goals**
- Working away from home (a cabin, a hotel). No cloud.
- Moving a show between different people's profiles.
- Automatic moving (no "Automatic" setting in this version).

**It has failed if**
- Something pops up over what someone is watching, or plays without an OK.
- Someone sees another person's show, or a child sees a grown-up's.
- The old TV stops, turns off or loses the place (it only pauses).
- The offer promises a time ("at 41:10") and the app starts somewhere else.
- Anyone on the Wi-Fi can read what's playing or control a TV through it.
- The home screen gets slower.

## 2. Approaches

| | What it means | Against |
|---|---|---|
| **TVs talk directly over the home Wi-Fi (picked)** | Each TV keeps where each profile left off and tells the paired TVs at once when someone pauses, stops or turns the TV off | None that matter: needs pairing once |
| A cloud service | Every TV sends its state to a server | A new outside company holding viewing history; breaks the network rule in CLAUDE.md |
| One TV in charge | The living room TV keeps everyone's state | Breaks whenever that TV is off or asleep |

TVs often drop off the network in standby, so a TV can't wait to be asked later: it tells the others when it pauses or
goes off, and they keep it. Claude's call, stated to the owner on 2026-12-17; the owner went on without changing it.

## 3. What the owner decided

- **A quiet first spot, not a pop-up** (2026-12-16): the offer is the first spot of the Top Shelf. "Make it seamless like
  how Apple does" it (2026-12-17).
- **A TV that is still playing is offered too** (2026-12-17): if the living room is still playing when Home opens in the
  guest room, the guest room still offers it; OK pauses the living room.
- **At once, focused** (2026-12-17): Home opens with the offer as the Top Shelf's big picture and the focus on it, with no
  5 s wait; ↓ goes to the Dock as usual and the clock scene comes back.
- **Every kind of TV in this version** (2026-12-17, "Make it work for all so that its perfect and a finished apple
  product"): Google TV, Android TV, Fire TV, LG and Samsung, each as far as it lets an app go (section 7).

## 4. How it behaves

### The offer
- **Where:** Home opens with the offer as the Top Shelf's big picture and the focus on it, on the TV tab, skipping the
  5 s rest (`DWELL_MS`) that picks wait for. ↓ goes to the Dock, and the clock scene comes back as today. It shows also
  when Top Shelf is set to Picks or Off in Settings: it isn't a pick (Claude's call). On a kids profile it's the first
  poster of the big Dock, focused (Claude's call). The web app does the same in `web/home.js`.
- **What it is:** the first spot of the Top Shelf reads "Continue *Title* · from Living Room", with the title's picture
  and a progress bar. No sound, no extra motion. OK plays it. The picture is TMDB's backdrop found by the title, as Up
  Next does (the other TV's `content://` pictures can't be read from here).
- **When it shows:** when this TV's home screen shows for the same person (section 5), and the other TV's show for that
  person is playing, paused, stopped or the TV went off within the last 4 hours, and it's under 95 % watched. Never on
  power-on alone (the home screen showing for a profile is the signal), never auto-played.
- **Several TVs:** one offer at a time, the most recent wins.
- **Gone everywhere when:** another TV takes it, it's finished (95 %), 4 hours pass, or the person says "Not now" (the hold menu, and Welly). A show
  dismissed with Not now comes back only when it's played again.
- **Time on the label only when sure:** "· 41:10 left" only for apps the TCL check (section 8) proved jump to the second;
  every other app gets the title alone and the app's own resume does the rest.
- **Welly:** "continue here", "carry on from the living room" does the same as OK on the spot. "Move this to the
  bedroom" (the existing push) stays and uses the same pairing.

### OK on the offer
1. This TV asks the other TV for its place right now (a playing TV pauses first and answers with the position at that
   moment). If the other TV doesn't answer within 1.5 s, the last place it sent is used.
2. It opens the app at the title (the app's own Watch Next link, only into that app: `MoveTv.resume`), with nothing of
   Welly's in between; a slow app gets "Opening on this TV…" as a toast.
3. Once the app plays, it jumps to the place (as `play_here` does now), if more than 10 s away.
4. If anything fails: one plain line ("Netflix isn't on this TV"), never a raw error; nothing changes on the other TV
   beyond the pause.

### The TV that lost the show
- It only pauses. It never stops the app or turns off.
- Over whatever is on screen, a small glass banner for 8 s: "Moved to Guest Room · Move back", Move back focused (the
  key service's window, as reminders show). OK moves it back the same way. Any other key leaves the banner and works as
  usual: someone still watching there presses Play and loses nothing.
- Once the guest room pauses, the living room gets the offer back ("Continue *Title* · from Guest Room"), so going back
  is the same one OK.

### Settings (Settings › System › Other TVs; manager only)
- **This TV's name** (the one About This TV already has; "Living Room" is what the other TVs show).
- **Add a TV** / the list of paired TVs, each with **Forget**.
- **Continue from Other TVs** (on): this TV offers.
- **Share What Plays Here** (on): other TVs may offer and pause what plays here.
- Both switches are Settings Catalog rows (Claude and Welly can read and change them); pairing and Forget are never rows
  (keys, as Connect Claude's are).
- Without what it needs (the key service, Now Playing), the rows are Unavailable with the reason, as other rows are.

## 5. Per person
- A profile on one TV is the same person on another when they have the same name (case ignored). Claude's call: simple
  and right for one household; a link in Other TVs can come later if names differ.
- Guest never shares and never gets offers.
- A kids profile gets offers only from the same kids profile, and only for its allowed apps (`Kids.fits`, App Lock);
  the receiving TV's App Lock and passcodes still apply before anything opens.
- Shows hidden from Continue Watching aren't offered.

## 6. How it's built

### Where it runs
In `:keys`, beside Phone Remote: it's the process that keeps running while Netflix or YouTube is in front, and it
already has the key service's window for the banner. `:home` only reads the offers (a small file, as `reminders.txt` is
shared) and draws the spot.

### What a TV knows about what plays
- Live: the media sessions (`NowPlaying`'s listener, which must be allowed; the switch asks to turn Now Playing on, as
  Settings does), watched by callbacks, not polling. A title comes from the session; where the app gives none (Netflix
  and Prime gave position but no title on a TCL), from that app's newest Watch Next entry.
- The place is sent on pause, stop, the screen turning off, an app change, and every 30 s while playing.
- A TV that was off when the place was sent missed it. So a TV also **asks** every paired TV when it wakes and when Home
  opens, and any TV that answers gives every place it holds, its own and the ones others sent it (so with three TVs an
  awake one fills in for a sleeping one). Claude's call. With two TVs, where the living room is off by the time the guest
  room wakes, the offer then depends on the living room still answering in standby: the TCL check (section 8) finds out.
  Never wake a TV (Wake-on-LAN) to ask it.
- A record: app, title, Watch Next link, position, length, playing or not, when, the profile's name, the TV's id and
  name. A few hundred bytes.

### Finding and pairing TVs
- Found on the Wi-Fi by a UDP ask on a port of its own (7083; `Discovery`'s 7081 stays Claude's, in `:home`), the way
  `Discovery` answers `welly?`. The answer says only "a Welly is here", its id and name: never what's playing. A web app
  can't send UDP, so LG and Samsung find a TV once by asking each address of their own network (`GET /handoff/hello`),
  then get the list from it.
- **Add a TV**: on the new TV, Add a TV lists the Wellys found; pick one, and that TV shows a code for 2 minutes
  (3 tries), written as six arrows; type it on the new TV with the arrows, as passcodes are typed (`PasscodePad`: many
  remotes have no number keys). Claude's call on the method: SPAKE2 on RFC 3526's 2048-bit
  group with `BigInteger` and SHA-256 (no libraries), so someone on the Wi-Fi can't guess the code offline; the result
  carries the home's key to the new TV.
- **One key per home**, not per pair: the first TV makes it (256 random bits); every TV that joins gets it, and then
  knows all the others. So each new TV is paired once, whatever the number of TVs.
- **Forget** makes a new home key and sends it to the TVs left. Known limit: a forgotten TV still on the Wi-Fi could
  read that one message; a TV that leaves the home also forgets the key itself (Forget on it, or uninstalling).
- The home key is used only for this; it's not Phone Remote's secret or Claude's token, and it's never in a URL, a log
  or the chat.

### Messages
- Plain sockets on the home network, only to private IPv4 numbers (as `MoveTv` does now), a port of its own.
- Every message is sealed with AES-256-GCM under the home key (`javax.crypto`), a fresh nonce, the sender's id and the
  time; a message more than 2 minutes off, or seen before, is dropped.
- Kinds: `left_off` (a record), `take` (pause and answer with the place), `moved` (show the banner), `gone` (withdraw).
- `move_to_tv` and `play_here` move onto this; the Secret `move_to` and `send_key.py move_to` are retired. DuoRemote and
  Phone Remote keep calling `move_to_tv` by the TV's name.

### Exactness, best first
1. The app's own Watch Next link plus a jump to the second: exact.
2. The link alone: the right title, and the app's own account resume (Netflix, YouTube, Prime, Disney+ keep the place
   on the account when both TVs use it).
3. The app opened, the title shown in the banner: for apps with no link.
Which apps reach which step is a table in the code, filled from the TCL check; an app not in it gets step 2 or 3.

## 7. Fire TV, LG and Samsung (all in this version, the owner's choice)
**Fire TV** (Welly's Fire OS takeover) is a full peer: the same code, with whatever step of the exactness ladder its
apps reach (likely 2 or 3), found by the check.

**LG and Samsung** run Welly as a web app, which sets hard limits no code can get past; each goes as far as it allows:
- **Receiving: the same offer, the same one OK.** The web app asks the paired TVs when its Home opens (it can't be told:
  a web app can't listen on a port). OK opens the app at the title where its launch takes one (LG's `contentTarget`,
  Samsung's app control data: checked per app on a TV), else opens the app and the app's own account resume does the
  rest (step 2 or 3). Never "at 41:10" there.
- **Sending, LG:** through the TV's own remote API it already uses (`ssap://`), Welly can read which app is in front and
  pause it (`media.controls`), but not the title or the place. So another TV offers "Continue in Netflix · from
  Bedroom", the app resumes on the account, and OK there pauses the LG.
- **Sending, Samsung:** only which app Welly opened and when; nothing can pause it from outside. The offer is the
  app's name, from when it was opened, and the "Moved to" banner can't show there.
- **A home needs one Google TV, Android TV or Fire TV with Welly** for LG and Samsung to meet the others: web apps can
  only call out, so two web apps alone can't reach each other. A home of only LG and Samsung TVs gets nothing; the
  Other TVs page says so. (Unless the check finds LG's packaged service, `webos/service`, may listen; then LG can stand
  in.)
- **Crypto in old browsers:** webOS 3–4 and Tizen 2.4–3 have no Web Crypto for a page like ours, so `web/` gets its own
  small ES5 AES-GCM, SHA-256 and the SPAKE2 big-number math (Web Crypto used where it exists). Pairing may take some
  seconds on the oldest TVs; it happens once.
- The owner has no LG or Samsung TV to try it on: they're checked in the browser preview and with the tests, and say so
  until someone runs them on a real set.

## 8. Before building: the check on the TCL (the TV free, one evening)
- Which apps write Watch Next entries Welly can read: Netflix, YouTube, SmartTube, Prime Video, Disney+, Max, Plex,
  Jellyfin, whatever the owner uses.
- Whether each entry's link opens the right title, cold and with the app already open.
- Whether a jump to the second works in each (`seekTo` through the session) and whether pause does.
- Whether a title comes with each app's session.
- Whether a TCL in standby still answers on the home network (`:keys` alive, Wi-Fi up), and after how long it stops.
- The same, quicker, on the Fire TV Stick: whether Watch Next is readable there and how long its apps take to open.
- LG and Samsung (when a set is at hand): which apps take a title at launch, LG's pause and front app through `ssap://`,
  and whether LG's packaged service can listen.
- How it all feels takes a second TV with Welly (the bedroom TV or the Fire TV Stick); until then, everything but the
  look can be tested on one TV talking to itself.

## 9. Tests
Pure code, run by `tools/check.sh`: SPAKE2 agrees on the right code and fails on a wrong one; seal and open, with
tampering, an old time and a replay refused; which offer shows (most recent, 4 hours, 95 %, the same name, Guest,
kids, hidden, Not now); the exactness table. The web's ES5 versions (a `tools/web-*-test.js` like the others) must seal,
open and pair with the Java ones byte for byte, on shared test vectors. No real TV in the checks.

## 10. Left to the builder
- Port numbers, file names, the record's exact fields, how the TV list is kept.
- The banner's and the spot's exact look, within the Apple look the rest of Welly has.
- How the key service is told about Settings changes (as Phone Remote does).
