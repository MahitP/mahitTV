# Seasonal Picks Implementation Plan (Welly's brain, step 1)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The TV tab suggests titles by season and each person's taste, in a fixed order of preference, and a kids profile only sees titles inside its age limit.

**Architecture:** `Seasons` (pure) decides the season, the order of preference, whose turn it is and how lists join. `ForYou` fetches candidates from TMDB in the background and keeps them per profile, in memory only. `Recs`, `HomeView` and Welly's search use both.

**Tech Stack:** Java 8, Android SDK only, plain JVM tests in `tools/*Test.java`, run by `tools/check.sh`.

**Spec:** `docs/superpowers/specs/2026-12-15-welly-brain-design.md`, section 3 (approved by the owner 2026-12-15).

## Global Constraints

- minSdk 26, no libraries, no Gradle. `./build.sh` must end with `Built Welly.apk`.
- No network or file work on the UI thread. No allocations in `onDraw`.
- TMDB gets genre, season, services and region only: no names or history.
- Seasonal queries: films, at least 30 votes, score at least 5.5, `flatrate|free|ads`.
- Seasons: Halloween 1–31 October, Christmas 1–26 December, New Year 27 December–2 January, Valentine's Day 7–14 February. All start on.
- Kids: seasonal titles only, inside `Kids.fits`, never from taste. Guest: season with any genre, nothing personal.
- Text goes through `Ui.tr`/`Ui.trf` and into all 29 catalogues. Translate inline with one local script, no API or subagents.
- The repo is public: no names or household data in code, tests or docs. No Claude attribution in commits or the PR.
- Google TV only; `web/` is unchanged.

## Review Focus

1. Someone switches profile while resting on an app: the last person's titles must disappear at once (Task 5).
2. The TV starts with its clock at 1970, which would read as New Year: no season until the year is real (Task 2).
3. TMDB is down or the Wi-Fi is off: the list is exactly what it is today, never empty because of this (Tasks 4, 5).
4. The same film is seasonal, on My List and popular: it appears once (Task 5).
5. A favourite genre they later said no to: it never leads (Task 3).

## Decisions made while planning

- **Whose turn:** candidates are kept by rung, up to 8 in total. On even hours the first rung that has any takes the turn; on odd hours the whole list does. So Christmas horror leads at least half the time, even on an app with only one.
- **Films only** for the new titles. TMDB has 939 usable Christmas films and 21 shows.
- **Memory only:** personal lists aren't saved to disk. They are fetched again after a restart.
- **Kids' ratings** come from `Pick.cert`: the TV's region first, then the US. One that isn't a US-style rating `Kids.fits` knows stays hidden.

---

### Task 1: Kids see only what fits

**Files:**
- Modify: `app/src/dev/mahit/tv/Recs.java` (`now(String)` ~l.392, `showcase()` ~l.741, `forApp` ~l.821), `app/src/dev/mahit/tv/HomeView.java` (~l.2094)
- Test: `tools/KidsTest.java`

**Interfaces:**
- Produces: `static boolean Kids.sees(Recs.Pick p, boolean kids, boolean little)` (pure) and `boolean Recs.sees(Recs.Pick p)` (the current profile).

- [ ] **Step 1: Write the failing test** in `KidsTest.main`

```java
Recs.Pick r = new Recs.Pick(), pg = new Recs.Pick(), none = new Recs.Pick(), tube = new Recs.Pick();
r.kind = pg.kind = none.kind = "movie"; tube.kind = "youtube";
r.cert = "R"; pg.cert = "PG"; none.cert = null; tube.cert = null;
check(Kids.sees(r, false, false) && Kids.sees(none, false, false), "everyone else sees all");
check(!Kids.sees(r, true, false) && Kids.sees(pg, true, false), "a child: PG, not R");
check(!Kids.sees(pg, true, true), "Youngest Kids: not PG");
check(!Kids.sees(none, true, false) && !Kids.sees(tube, true, false), "no rating stays out");
```

- [ ] **Step 2: Run it.** `tools/check.sh`. Expected: javac fails, `cannot find symbol: method sees`.
- [ ] **Step 3: Implement** `Kids.sees` (`!kids || fits(p.kind, p.cert, little)`) and `Recs.sees`. Filter with `Recs.sees` in `now` (My List titles too), both loops of `showcase`, the list `forApp` returns (never the saved list itself), and `watched` before it joins `mediaPicks` in `HomeView`.
- [ ] **Step 4: Run** `tools/check.sh`. Expected: passes, ends with `Built Welly.apk` in its build part.
- [ ] **Step 5: Commit** `Kids profiles: the Top Shelf and the screensaver keep to their age limit`

### Task 2: Seasons and the order of preference

**Files:**
- Create: `app/src/dev/mahit/tv/Seasons.java`, `tools/SeasonsTest.java`
- Modify: `tools/check.sh` (compile and run `SeasonsTest` beside `TasteTest`)

**Interfaces:**
- Produces:
  - `static final String[] ALL = {"halloween", "christmas", "newyear", "valentine"}`
  - `static String on(int year, int month, int day, Set<String> off)`: month 1–12, `""` when there's none
  - `static int keyword(String season)`
  - `static final class Rung { final String season; final int genre; }` (`""` and 0 for none)
  - `static List<Rung> ladder(String season, List<Integer> taste, boolean personal)`
  - `static <T> T turn(List<List<T>> rungs, long hour)`: null when all are empty

- [ ] **Step 1: Write the failing test**

```java
Set<String> all = Collections.emptySet(), off = Collections.singleton("christmas");
check(Seasons.on(2026, 10, 1, all).equals("halloween") && Seasons.on(2026, 10, 31, all).equals("halloween"), "October");
check(Seasons.on(2026, 11, 30, all).equals(""), "not yet");
check(Seasons.on(2026, 12, 1, all).equals("christmas") && Seasons.on(2026, 12, 26, all).equals("christmas"), "Christmas");
check(Seasons.on(2026, 12, 27, all).equals("newyear") && Seasons.on(2027, 1, 2, all).equals("newyear"), "New Year");
check(Seasons.on(2027, 1, 3, all).equals(""), "gone on 3 January");
check(Seasons.on(2027, 2, 7, all).equals("valentine") && Seasons.on(2027, 2, 15, all).equals(""), "Valentine's");
check(Seasons.on(2026, 12, 10, off).equals(""), "switched off");
check(Seasons.on(1970, 1, 1, all).equals(""), "the clock isn't set yet");
check(Seasons.keyword("halloween") == 3335 && Seasons.keyword("christmas") == 207317
        && Seasons.keyword("newyear") == 613 && Seasons.keyword("valentine") == 160404, "TMDB's keywords");
// words(): each rung as "season/genre", joined by spaces
check(words(Seasons.ladder("christmas", Arrays.asList(27, 35, 53, 18), true))
        .equals("christmas/27 christmas/35 christmas/53 christmas/0 /27 /35 /53"), "the order, three genres at most");
check(words(Seasons.ladder("", Arrays.asList(27, 35), true)).equals("/27 /35"), "no season");
check(words(Seasons.ladder("christmas", new ArrayList<Integer>(), true)).equals("christmas/0"), "no taste yet");
check(words(Seasons.ladder("christmas", Arrays.asList(27), false)).equals("christmas/0"), "Guest and kids: nothing personal");
List<List<String>> r = Arrays.asList(Arrays.asList("h1"), Arrays.asList("c1", "c2"));
check(Seasons.turn(r, 0).equals("h1") && Seasons.turn(r, 2).equals("h1"), "even hours: the first choice");
check(Seasons.turn(r, 1).equals("c1") && Seasons.turn(r, 3).equals("h1") && Seasons.turn(r, 5).equals("c2"), "odd hours: all in turn");
check(Seasons.turn(Arrays.asList(new ArrayList<String>(), Arrays.asList("c1")), 0).equals("c1"), "all horror seen: the second genre");
check(Seasons.turn(new ArrayList<List<String>>(), 0) == null, "nothing to show");
```

- [ ] **Step 2: Run** `tools/check.sh`. Expected: `cannot find symbol: variable Seasons`.
- [ ] **Step 3: Implement.** Years before 2026 have no season. In `turn`, even hours take item `(hour / 2) % size` of the first non-empty rung; odd hours take item `hour % size` of all rungs joined in order.
- [ ] **Step 4: Run** `tools/check.sh`. Expected: passes.
- [ ] **Step 5: Commit** `Seasons: which one it is, and the order of preference`

### Task 3: One order of favourite genres

**Files:**
- Modify: `app/src/dev/mahit/tv/Taste.java`, `app/src/dev/mahit/tv/WellyTools.java` (`searchTitles`, ~l.525–535)
- Test: `tools/TasteTest.java`

**Interfaces:**
- Produces: `List<Integer> ranked(List<WellyMemory.Told> told)` on `Taste`: what they said, then what Welly picked up, then `genres`; no repeats, nothing in `never`.

- [ ] **Step 1: Write the failing test** (`told(kind, text, like, guess)` builds a `WellyMemory.Told`; reuse the test's own helper if it has one)

```java
Taste t = new Taste();
t.genres.addAll(Arrays.asList(80, 35));
List<WellyMemory.Told> said = Arrays.asList(told("genre", "comedy", 1, true), told("genre", "horror", 1, false));
check(t.ranked(said).equals(Arrays.asList(27, 35, 80)), "said, picked up, watched: " + t.ranked(said));
t.never.add(80);
check(t.ranked(said).equals(Arrays.asList(27, 35)), "a genre they said no to never leads");
```

- [ ] **Step 2: Run** `tools/check.sh`. Expected: `cannot find symbol: method ranked`.
- [ ] **Step 3: Move** the loop out of `searchTitles` into `ranked`, add the `never` check, and call it from `searchTitles`.
- [ ] **Step 4: Run** `tools/check.sh`. Expected: passes, `WellyPicksTest` included.
- [ ] **Step 5: Commit** `Taste: one order of favourite genres for search and the home screen`

### Task 4: ForYou fetches the candidates

**Files:**
- Create: `app/src/dev/mahit/tv/ForYou.java`, `tools/ForYouTest.java`
- Modify: `app/src/dev/mahit/tv/Recs.java`, `app/src/dev/mahit/tv/WellyTools.java`, `tools/check.sh`

**Interfaces:**
- Consumes: Tasks 1–3, `WellyLearn.never(WellyMemory...)`, `WellyMemory.watched(long, String)`.
- Produces:
  - `final ForYou forYou` on `WellyTools`, beside `learn`
  - `List<Recs.Pick> ForYou.of(String pkg)`: what's ready, seasonal first, then by taste (0–2 titles). `pkg` null means any installed app. Never blocks; starts a fetch when needed.
  - `List<Recs.Pick> ForYou.now(String pkg)`: the same, but waits for the fetch. Off the UI thread only.
  - `static String ForYou.query(Seasons.Rung r, String providers, String region, Set<Integer> never, String limit)` (pure; `limit` is `""`, `"PG"` or `"G"`)
  - In `Recs`, package-private: `String providers(Set<String> keys)` (TMDB ids joined by `|`, taken out of `serviceTitles`), `void complete(Pick p, String pkg)` (`fetchDetails`, then `serviceTitles`' rebinding to `pkg` when it isn't null), `boolean seen(Pick p)`, and `notifyListeners()`

- [ ] **Step 1: Write the failing test**

```java
String q = ForYou.query(new Seasons.Rung("christmas", 27), "8|9", "US", Collections.singleton(10749), "");
for (String part : new String[] {"/discover/movie?", "with_keywords=207317", "with_genres=27", "without_genres=10749", "vote_count.gte=30",
        "vote_average.gte=5.5", "watch_region=US", "with_watch_providers=8%7C9", "with_watch_monetization_types=flatrate%7Cfree%7Cads",
        "include_adult=false", "sort_by=popularity.desc"}) check(q.contains(part), part + " in " + q);
check(!q.contains("certification"), "no age limit for a grown-up");
q = ForYou.query(new Seasons.Rung("christmas", 0), "8", "US", Collections.<Integer>emptySet(), "PG");
check(!q.contains("with_genres") && !q.contains("without_genres"), "any genre");
check(q.contains("certification_country=US&certification.lte=PG"), "a child's limit");
check(!ForYou.query(new Seasons.Rung("", 27), "8", "US", Collections.<Integer>emptySet(), "").contains("with_keywords"), "no season");
```

- [ ] **Step 2: Run** `tools/check.sh`. Expected: `cannot find symbol: variable ForYou`.
- [ ] **Step 3: Implement `query`, then the fetch**, on `ForYou`'s own single thread:
  - Without a TMDB key, in `Config.PREVIEW`, or for a service switched off in Picks, `of` and `now` return an empty list and ask nothing.
  - Key: profile id + package. Held in a map that is emptied when the profile changes. A result for a profile that is no longer current is dropped.
  - Walk `Seasons.ladder`. Seasonal rungs stop at 8 usable titles in total; taste rungs do the same separately.
  - Usable: not `Recs.seen`, not `Never.has`, not hidden in `WatchLog.all`, has a backdrop.
  - Fetch details only for the title whose turn it is. If `Recs.sees` refuses it, or it has no app or backdrop, remove it and take the next.
  - Lists are kept for `APP_LIST_EVERY` (12 hours), and a failure is tried again after `APP_LIST_RETRY`. The turn is worked out again each hour and when the season or its switches change.
  - Then `Recs.notifyListeners()`.
- [ ] **Step 4: Extend `Recs`.** `seen` is the imported history (`watched()`, with `franchise`) or `WellyMemory.watched`. Use it in `now` in place of the import-only check for titles with `mine == 0`, and in `forApp`. In `fetchDetails`, look for the app in `flatrate`, then `free`, then `ads`.
- [ ] **Step 5: Set the tag** before `complete`, so the details start with it:
  - Rungs 1–3: `{season} {genre} You Haven’t Seen`. Rung 4: `{season} Pick You Haven’t Seen`. Guest and kids: `{season} Pick`.
    Rungs 5–6: `Because You Like {genre}`. Title case, as `On My List`.
  - The genre word is `WellyLearn.genreName(Taste.name(genre))`, made package-private. The season names are `Halloween`,
    `Christmas`, `New Year`, `Valentine’s Day`; reuse the catalogues' entries where they exist.
- [ ] **Step 6: Run** `tools/check.sh`. Expected: passes.
- [ ] **Step 7: Commit** `ForYou: titles by season and taste, for each profile`

### Task 5: They join the Top Shelf

**Files:**
- Modify: `app/src/dev/mahit/tv/Seasons.java`, `app/src/dev/mahit/tv/HomeView.java` (`updatePicks` ~l.2009, `syncBackgroundFocus` ~l.2036–2114), `app/src/dev/mahit/tv/WellyView.java` (package access to `tools`)
- Test: `tools/SeasonsTest.java`

**Interfaces:**
- Consumes: `ForYou.of(String)`.
- Produces: `static List<Recs.Pick> Seasons.join(Recs.Pick opened, List<Recs.Pick> forYou, List<Recs.Pick> hour, List<Recs.Pick> app, int max)`: in that order, no repeats by `Recs.key`.

- [ ] **Step 1: Write the failing test** (`pick(id)` makes a film; `ids` lists them)

```java
List<Recs.Pick> none = new ArrayList<>();
check(ids(Seasons.join(pick(1), Arrays.asList(pick(2), pick(3)), Arrays.asList(pick(4), pick(2)), Arrays.asList(pick(5), pick(1), pick(6)), 5))
        .equals("1 2 3 4 5"), "opened, seasonal, taste, this hour's, the app's; each once; at most 5");
check(ids(Seasons.join(null, none, none, Arrays.asList(pick(5), pick(6)), 8)).equals("5 6"), "nothing personal: as today");
```

- [ ] **Step 2: Run** `tools/check.sh`. Expected: `cannot find symbol: method join`.
- [ ] **Step 3: Implement `join`** and use it for an app's list (max `Recs.APP_PAGES`) and for Recommendations & News (`join(null, forYou.of(null), picks, none, SHELF_PAGES)`). In `updatePicks`, call `forYou.of` where `recs.forApp` is already called ahead, and `forYou.of(null)` only when the Top Shelf shows picks.
- [ ] **Step 4: Guard the profile.** `syncBackgroundFocus` returns early when the package hasn't changed. Remember the profile id beside `backgroundPackage` and don't return early when it differs, so the last person's titles go at once.
- [ ] **Step 5: Run** `tools/check.sh`. Expected: passes.
- [ ] **Step 6: Commit** `The Top Shelf: a seasonal title first, then one they'd like`

### Task 6: Settings › Welly › Seasonal Picks

**Files:**
- Modify: `app/src/dev/mahit/tv/SettingsActivity.java`, `app/src/dev/mahit/tv/ForYou.java`, `tools/settings-keys.txt`
- Test: `tools/test_settings_catalog.py` (exists)

**Interfaces:**
- Produces: `static boolean ForYou.seasonOn(Context c, String season)`, `static void ForYou.setSeason(Context c, String season, boolean on)`, kept in `ProfileManager.prefs(c)` as `season:<id>`, default true.

- [ ] **Step 1: Add the four keys** to `tools/settings-keys.txt`: `welly.season_halloween`, `welly.season_christmas`, `welly.season_new_year`, `welly.season_valentine`. Run `python3 tools/test_settings_catalog.py`. Expected: fails, the keys have no row.
- [ ] **Step 2: Add the page** `P_SEASONS = 26` (`P_LAST = 26`, parent `S_WELLY`, title `Seasonal Picks`, icon `snowflake`) with four switch rows, `R_SEASON = 500` to 503, in `Seasons.ALL` order. Numbers below 500 are taken and everything from `R_PAGE` up is read as a page, so `R_PAGE` moves from 500 to 600; it's only used by name. Its row goes after `R_SUGGEST`, for family, manager and kids; Guest has none. Its value is the number on, as `{n} of 4`. Give each row its `Catalog` entry. `WellyRules` needs nothing: every `welly.` key is already changed at the TV only.
- [ ] **Step 3: Run** `tools/check.sh`. Expected: passes.
- [ ] **Step 4: Commit** `Settings › Welly › Seasonal Picks`

### Task 7: "What should I watch?" uses the same order

**Files:**
- Modify: `app/src/dev/mahit/tv/WellyPicks.java`, `app/src/dev/mahit/tv/WellyTools.java` (`searchTitles`)
- Test: `tools/WellyPicksTest.java`

**Interfaces:**
- Consumes: `ForYou.now(null)`.
- Produces: `static List<Pick> WellyPicks.lead(List<Pick> front, List<Pick> ranked)`, and the `why` code `season:<id>`.

- [ ] **Step 1: Write the failing test**

```java
List<WellyPicks.Pick> front = Arrays.asList(p(9, 7, 0, 27)), rest = Arrays.asList(p(1, 7, 0, 18), p(9, 7, 1, 27));
check(ids(WellyPicks.lead(front, rest)).equals(Arrays.asList(9L, 1L)), "the seasonal one first, once");
check(WellyPicks.english(Arrays.asList("season:christmas", "taste:27")).equals("it's for Christmas; you watch a lot of horror"), "why");
```

- [ ] **Step 2: Run** `tools/check.sh`. Expected: `cannot find symbol: method lead`.
- [ ] **Step 3: Implement**, and call it only for an open question: no words, genre, theme, years, length, rating, `similarTo` or `when`, and not asking for shows. `english` says `it's for Halloween`, `it's for Christmas`, `it's for New Year` or `it's for Valentine's Day`.
- [ ] **Step 4: Run** `tools/check.sh`. Expected: passes.
- [ ] **Step 5: Commit** `Welly: an open "what should I watch?" starts with the season`

### Task 8: Words, notes and the TV

**Files:**
- Modify: `app/assets/i18n/*.json`, `CLAUDE.md` (The code, after Welly AI step 6), `docs/notes/TODO.md` (Finish first)

- [ ] **Step 1: Translate** the new strings in every catalogue with one local script, keeping `{season}`, `{genre}` and `{n}`. A language may reorder the words. Run `python3 tools/translate.py --check`. Expected: no missing keys.
- [ ] **Step 2: Write the notes.** `CLAUDE.md`: what `Seasons` and `ForYou` do, and that a new title list for the home screen goes through `Recs.sees`. `TODO.md`: the checks in step 4, unticked.
- [ ] **Step 3: Run** `tools/check.sh`, review the whole branch, then open the PR and merge it once the checks pass.
- [ ] **Step 4: On the TV,** when it's reachable:
  - Rest on Prime Video for 5 seconds: the list has a Christmas title with its reason, then one by taste.
  - Switch to another profile while resting there: the title goes at once.
  - Turn Christmas off in Seasonal Picks: it's gone the next time you rest on the app.
  - In a kids profile: nothing above PG on the TV tab or the screensaver.
  - Moving along the Dock stays as smooth as before.
