# Welly's brain: picks that know you and the season

Written 2026-12-15. The owner approved it the same day. Nothing here is built yet.

Builds on `2026-12-15-welly-ai-design.md` (memory, taste, ranking, privacy rules), which is already merged.

## 1. What it's for

Welly should remember everything each person has watched and use it to suggest the right thing before they ask. In December,
someone who likes horror sees a Christmas horror film they haven't watched. When those run out, it moves to their second
choice, then their third.

The owner wants the household's data to stay the household's. No other company should hold it.

**Goals**
- The home screen's picks follow each person's taste and the season, in a clear order of preference.
- A title someone has seen is never suggested as new, however long ago they watched it.
- History survives the TV breaking.
- No new company gets anyone's history.

**Not goals**
- A cloud server. Oracle stays a later option.
- Accounts, or use outside this house.
- An AI that chooses titles. The AI keeps talking and explaining; plain code ranks.
- Syncing history between TVs. It can come later from the same backup file.

**It has failed if**
- December shows only Christmas, or a pick repeats something they've seen.
- One person can see another's history, or the Mac can read what the TV keeps.
- The home screen gets slower, or is empty while the Mac is off.

## 2. Approaches

| | What it means | For | Against |
|---|---|---|---|
| TV only | Everything stays on the TV | Simplest, works always | No backup, no "people who liked this" table |
| **TV + Mac (picked)** | The TV keeps history and makes the picks. The Mac builds the general table and holds locked backups | Private, free, strong enough | The Mac must be on sometimes |
| Oracle server | A small cloud machine holds it all | Works away from home | Another company's computers, weaker, idle ones can be taken back |

The owner picked TV + Mac on 2026-12-15.

**One change from the report.** The report had the Mac working out each person's picks every night. That would mean the Mac
reading everyone's history, which breaks Welly's rule that nobody sees another person's. So the Mac builds only a general
table about films, with nobody's data in it, and the TV makes the personal picks.

```
 Mac                                        TV
 ┌───────────────────────────┐   table      ┌──────────────────────────────┐
 │ public film ratings       │ ───────────► │ each person's history + taste│
 │ → "liked this, liked that"│              │ + season + table             │
 │                           │   locked     │ → their picks                │
 │ backups it can't open     │ ◄─────────── │                              │
 └───────────────────────────┘   backup     └──────────────────────────────┘
```

## 3. Step 1: seasonal picks (TV only)

### The order of preference

For the current profile, each rung is tried in turn. A title is skipped if they've seen it, hid it, said "not for me", or it
has a genre they said no to.

1. Season + favourite genre
2. Season + second genre
3. Season + third genre
4. Season, any genre they haven't said no to
5. Favourite genre, no season
6. Second, then third genre, no season
7. What the home screen shows today

Favourites come in the order Welly already uses: what they said, then what it picked up from chat, then what they watch.
Outside a season, rungs 1 to 4 are skipped. With no known taste, it goes from 4 straight to 7.

### What they see

The TV tab's Top Shelf shows one full-screen title at a time, changing every 8 seconds. With the default setting, resting on a
video app in the Dock shows that app's titles. The new titles join that list:

```
 Resting on Prime Video, in December, for a horror fan

 1  What they last opened in Prime            as today
 2  Christmas horror they haven't seen        rungs 1–4, on Prime
 3  Horror they haven't seen                  rungs 5–6, on Prime
 4+ Prime's other titles                      as today, without what they've seen
```

- The order of preference runs for each app. On Netflix, which has one Christmas horror film, it soon moves to the second genre.
- With the Top Shelf set to Recommendations & News, the seasonal title comes first from any app, then one by taste, then as today.
- One seasonal title per list, so December isn't only Christmas. It moves to the next title each hour: on even hours from
  the first choice that has any, on odd hours from all of them in turn, and another one at the same time tomorrow.
- The reason shows in the existing tag before the details (`Pick.tag`): "Christmas horror you haven't seen".
- A place with nothing to show goes to the next title. The list is never emptier than today.
- My List and Trakt titles keep their places.

### Seasons

| Season | Dates | Starts |
|---|---|---|
| Halloween | 1–31 October | On |
| Christmas | 1–26 December | On |
| New Year | 27 December–2 January | On |
| Valentine's Day | 7–14 February | On |

Settings › Welly › Seasonal Picks turns each one on or off, per profile. It's separate from Holiday Look, which is decoration.
Holidays that move each year (Diwali, Eid, Hanukkah, Lunar New Year) need a table of dates. They're added when someone asks.

### Finding titles

- TMDB's discover, by the season's keyword, genre and the TV's installed services. Christmas is keyword 207317; the others
  are looked up while building and written into the code.
- At least 30 votes and a score of 5.5. Welly's usual 200 votes would hide most Christmas horror.
- Free services count when their app is installed (Tubi), as the Dock apps' lists already do.
- Asked in the background for the app they rest on and kept like that app's other titles (`Recs.forApp`). It stops once a rung has
  8 usable titles.

### Who gets it

- **Family and manager:** all of it.
- **Kids:** seasonal titles only, inside their age limit (`Kids.fits`), never from taste. Nothing is learned.
- **Guest:** season with any genre, nothing personal.

### Where it goes

- A new pure class, `Seasons`, for the dates and the order, with `tools/SeasonsTest.java`.
- `Recs.forApp` and `serviceTitles` get titles per Dock app, `Recs.now` the Recommendations & News ones, and
  `HomeView.syncBackgroundFocus` joins them. These lists are shared by the whole TV today, so personal titles are kept by
  profile id and dropped the moment the profile changes.
- The new Settings rows get their `Catalog` entries and keys in `tools/settings-keys.txt`.
- "Seen" checks both `WellyMemory.watched` and the imported history. The home screen only checks the import today.
- Asking Welly "what should I watch?" uses the same order.
- **A gap to fix here:** the Top Shelf's titles have an age rating but nothing filters them for a kids profile. Found by reading
  the code, not tried on the TV. A kids profile must see only what `Kids.fits` allows, for today's titles too.

**Done when:** with a set date in December and a horror fan's test history, the order above comes out exactly. Marking all the
Christmas horror as seen moves it to the second genre. On 3 January it's gone. Two profiles never share a personal title, and a kids
profile never sees one above its limit.

## 4. Step 2: the whole history

### A permanent "seen" list

- One file per profile: TMDB number, film or show, title, first and last date, how far they got.
- No limit and no expiry. 10,000 titles is roughly 1 MB.
- It answers one question: have they seen this? Taste keeps using the one-year diary, because older viewing barely counts there.
- The current diary and imports are copied in once.

### Bringing in Netflix

- `tools/import_history.py` sends every title with its dates, not the top 60.
- The Mac matches titles to TMDB numbers first. Anything uncertain is kept by name and listed, never guessed.
- Importing again adds what's new, with no duplicates.
- YouTube stays as channels only.

### Correcting it

- Hold OK on the Top Shelf's title: **Seen It** and **Not for Me**. Both can be undone, and both work by asking Welly.
- "That wasn't me", "forget everything" and Reset Welly Data also clear this list.
- Learning off means nothing new is added, as now.

**Done when:** a complete Netflix file imports, importing it twice changes nothing, and nothing in it is suggested as new.

## 5. The test before step 3

`tools/brain_test.py` runs on the Mac with a person's own Netflix file, with their OK. It hides the newest fifth, and each
method suggests 20 titles from the rest. Count how many hidden films it finds.

1. Most popular
2. Welly's ranking after step 1
3. The "liked this, liked that" table

**Step 3's table gets built only if 3 finds at least a quarter more than 2.** If the file has fewer than 50 films, the result is
too small to trust, and the owner decides. The backups in section 6 are worth having either way.

## 6. Step 3: the Mac's part

### The table

- Made from MovieLens 32M: public film ratings, with TMDB numbers. It contains nobody in this house.
- **Read its licence first.** Its owners typically don't allow public redistribution. If it doesn't allow this use, stop and
  use TMDB's similar titles, which Welly already calls. Never put the data or the table in the public repo or a release.
- Method: EASE on about the 10,000 most-rated films, keeping the 30 closest for each. Expected size is 2–3 MB.
- It sorts titles within a rung. It never changes the order of the rungs or brings back something excluded.
- It covers films up to October 2023. Newer films and shows use TMDB's similar titles.
- Rebuilt by hand, a few times a year at most. It has no reason to run nightly.

### Locked backups

- The TV locks each profile's memory and seen list with that profile's own key (AES-GCM).
- The person sees a recovery code once and writes it down. Without it, nobody can open the backup, the owner included.
- The Mac collects backups once a day when both are on, and keeps the newest three.
- "Forget everything" also deletes that person's backups the next time the Mac connects.
- Guest has none. Kids' backups hold only what kids profiles keep today.
- Restoring on a new TV asks for the recovery code.

### How they travel

Over the TV's existing adb connection, as photos and history imports do now. The table goes in through `PhotoInbox` under its
own name and size limit. Backups come out through the same provider, readable only by adb's shell, and only locked files.

**Done when:** a backup restores on a wiped app with the code, fails with a wrong code, and contains no readable title. With the
Mac off for a week, picks still work.

## 7. Privacy

| What | Where it goes |
|---|---|
| History and taste | This TV only |
| Backups | The Mac, locked |
| A Netflix file someone imports | The Mac while it's imported. The tool then offers to move it to the Trash |
| The film table | Mac to TV; nobody's data in it |
| Searches for picks | TMDB: genre, season and services, as today. No names or history |
| Title matching for imports | TMDB: one title at a time, without who or when |

**Not solved here: chatting with Welly.** On the Online brain, questions and a short taste summary still go to Google. Welly's
existing "Your Mac" brain avoids that, but it needs a local model and about 5 GB free. Models ending in `cloud` in Ollama aren't
local. The owner decides this separately.

**TMDB's terms** limit using its content with AI. Nothing here trains or prompts an AI with it. TMDB information is refreshed
within 6 months, the longest its terms allow it to be kept.

The app's privacy page and the notes in `History` and `WellyMemory` change with step 3, because they say data never leaves the TV.

## 8. Order of work

1. Step 1, seasonal picks: one PR.
2. Step 2, whole history: one PR.
3. The test in section 5.
4. Step 3: backups as one PR, then the table as another if the test passes.

Each one passes `tools/check.sh` and is useful alone. New words on screen are translated like the rest. LG and Samsung keep what
they have. Each step adds its TV checks to "Finish first" in `docs/notes/TODO.md`.

## 9. Left to the builder

File formats, class names other than those above, exact wording, how the hourly turn is counted, and the import matching score.
