# Welly AI: the full plan

Written 2026-12-15. Nothing here is built yet. It waits for the owner's OK.

Contents

1. The idea in one minute
2. Five rules Welly always follows
3. Everything Welly will know
4. What Welly can't know, and why
5. What stays on the TV and what goes online
6. Memory: what it keeps, how it learns, how you control it
7. A different Welly for each profile
8. Who may do what
9. What Welly can do, with examples
10. Several steps in one go
11. Better picks
12. Welly speaks first, a little
13. New screens in Settings
14. When something goes wrong
15. LG and Samsung
16. Order of building
17. How it gets tested
18. What you need to decide
19. Notes for the builder

---

## 1. The idea in one minute

Today Welly answers well, but it knows little. It sees the last few things you opened, up to 30 short notes, and the TV's
basic state. Everyone gets the same Welly with the same powers.

After this, Welly will know the person, the room, the house, the TV and what's on. It will use that to pick better, do
several things at once and explain itself. Each profile gets its own Welly, and nobody sees another person's.

A day with it could look like this:

- **After school:** "What's on tonight?" Welly knows your team plays at 7:30, your show has a new episode, and it's
  raining, so it says so in two sentences.
- **Dinner:** "Remind me in 20 minutes to check the oven, and put on rain sounds." Both happen.
- **Evening:** "Lights off and find a comedy under two hours." Three cards come up. Horror and films you've seen are left
  out. "The second one" plays it.
- **Later:** "Why did you pick that?" "You finished four comedies this month and it's under two hours."
- **Night:** "Turn everything off in 30 minutes." The sleep timer is set and the lights go off.

## 2. Five rules Welly always follows

1. **What you say beats what it guesses.** If you watched three horror films with a friend and then say "I don't like
   horror", horror is out.
2. **It never shares one person's Welly with another.** Not history, not likes, not chats. The manager can't see them either.
3. **It tells the truth.** If a step failed, it says which one. If it doesn't know, it says so.
4. **The code decides what's allowed, not the AI.** The AI can ask to change a setting; the TV checks the profile and says
   no if it isn't allowed. Clever wording can't get around that.
5. **It's yours to see and erase.** Everything it remembers is in a list on the TV, and each line can be deleted.

## 3. Everything Welly will know

"Now" says whether Welly already knows it: **yes**, **partly** (the TV has it but Welly can't use it, or only a bit of
it), or **no**. "Plan" is the building step in section 16.

### 3.1 You, from what you tell it

| What | Example | Now | Plan |
|---|---|---|---|
| The name to call you | "Call me Max" | partly: the profile's name | 2 |
| Genres you like and don't | "I love heist films", "no horror" | partly: a loose note | 2 |
| Actors and directors you like or avoid | "Anything with Denzel" | partly | 2 |
| Franchises you like or are tired of | "No more superheroes" | partly | 2 |
| Things you never want to see | "Nothing where the dog dies", "no gore" | no | 2 |
| How long you like films | "Under two hours on weekdays" | no | 2 |
| Old or new | "I like 90s films" | no | 2 |
| Languages you watch in, and subtitles | "Telugu films are great", "subtitles are fine" | no | 2 |
| Shows you follow, and ones you gave up on | "I quit that one" | partly | 2 |
| Titles you loved or hated | "That was amazing" | no | 2 |
| Teams and leagues | "I'm a Giants fan" | partly: one league for the Scores widget | 2 |
| Music you like | "I like jazz" | partly: a loose note | 2 |
| Your apps, best first | "I use Netflix most" | partly: your Dock | 2 |
| Your room | "My room is the upstairs one" | no: "my room" means the same room for everyone | 2 |
| Who you watch with | "Friday films are with the family" | no | 2 |
| Birthday (day and month only) | for a hello and a countdown | no | 2 |
| Usual bedtime | "I sleep at 11 on school nights" | no | 2 |
| How Welly should talk | "Shorter", "no jokes", "be funnier" | no | 2 |
| Anything else you ask it to keep | "Remember the HDMI 2 is the PlayStation" | yes, 30 notes | 2 |

### 3.2 You, from what you watch

Learned only while Learning is on (section 6).

| What | How it's worked out | Now | Plan |
|---|---|---|---|
| What you opened, when, and in which app | Opening it from Welly | yes, the last 30 | 2: the last 500, for a year |
| How far you got | The app reports its position, when it does | yes | 1 |
| What you finished | 90 % or more watched | no | 2 |
| What you dropped | Under 15 %, not opened again for two weeks | no | 2 |
| What you watched again | Opened again after finishing | no | 2 |
| Your top genres | Added up from the titles' details | no | 2 |
| Your usual length, years and languages | The same | no | 2 |
| Actors and directors who keep coming up | The same | no | 2 |
| When you watch | Weekday or weekend, part of the day | no | 2 |
| What you watch when | "Comedies on weeknights, films on Saturdays" | no | 2 |
| Where you are in each show | Android TV's Continue Watching list | partly: only for Catch Me Up | 1 |
| Your My List | Titles you saved | partly: only when asked | 1 |
| What you hid from Continue Watching | A weak sign you're done with it | no | 2 |
| Imported Netflix and YouTube history | The import tool, already there | yes | 2: counts toward taste |
| Trakt lists | Only if someone signs in to Trakt | no | 2 |

### 3.3 Right now

| What | Now | Plan |
|---|---|---|
| What's playing: title, artist, app | yes | 1 |
| How far in, and how long is left | partly | 1 |
| What time it will end ("done at 10:40") | no | 1 |
| Which screen or app is in front | partly | 1 |
| Volume, mute, brightness, Do Not Disturb | yes | 1 |
| Sleep timer, reminders waiting | yes | 1 |
| Background sound playing (rain, fire, waves) | no | 1 |
| AirPods or a Bluetooth speaker connected, and their battery when they report it | no | 1 |
| A game controller connected | no | 1 |
| Time, date, weekend or not, holiday today | partly: time and date | 1 |
| Light or dark outside | no | 1 |
| What was just said and done in this chat | yes | 1 |
| What Welly itself just changed, so it can undo it | no | 1 |

### 3.4 The house

| What | Now | Plan |
|---|---|---|
| Rooms and lights, and which are on | partly: it can switch them, but can't say which are on | 1 |
| Which lights are lamps or ceiling bulbs | yes | 1 |
| Smart home devices, the AC and its temperature | yes, only with Home Assistant (not set up here) | 1 |
| Last doorbell ring | no; needs Home Assistant too | 1 |
| Other TVs with Welly | yes, once set up | 1 |
| Who has a profile here, by name | partly | 1 |
| Who is watching now, by profile | yes | 1 |
| Bin night and recycling | no | 1 |
| Photos: how many, and the Photo Frame | no | 1 |

### 3.5 The TV

| What | Now | Plan |
|---|---|---|
| Model, Android version, free space and memory | yes | 1 |
| Network: Wi-Fi or cable, online or not | yes | 1 |
| Every app installed, and which are locked | partly: only to open one | 1 |
| Recent apps | no | 1 |
| Remote battery | no | 1 |
| Every Welly setting: about 130 of them, where each is, its value and choices | yes | 1 |
| What isn't available on this TV, and why | no | 1 |
| Performance mode, and whether the home screen crashed lately | no | 1, manager only |
| Welly's version, what's new, whether an update is ready | no | 1 |
| How to do things ("how do I make a folder?") | yes | 1 |
| Screen time today, per app | no | 1, manager only: it's for the whole TV |
| Notifications: reminders, updates, low batteries | no | 1 |

### 3.6 Films and shows

From TMDB, which Welly already uses.

| What | Now | Plan |
|---|---|---|
| Title, plot, year, score, genre, poster | yes | 1 |
| Length, so "under two hours" is exact | partly | 1 |
| Age rating (G, PG, TV-Y…) | no | 1 |
| Cast, characters, director, composer | yes | 1 |
| Which of your apps has it | yes | 1 |
| Rent or buy only, so it can say "not on your apps" | partly | 3 |
| Trailer | partly: Top Shelf only | 3 |
| Themes ("heist", "time travel", "dog") | no | 3 |
| The rest of a film series, in order | no | 3 |
| Similar titles | no | 3 |
| Next episode's date | no | 3 |
| Coming soon and in cinemas | partly | 3 |
| Season recaps without spoilers | yes | 1 |
| Whether you've already seen it | partly: the last 30 | 2 |

### 3.7 The world

| What | Source | Now | Plan |
|---|---|---|---|
| Weather now and the next hours | Open-Meteo | yes | 1 |
| The next 7 days, rain soon, UV, air quality | Open-Meteo | partly: widgets only | 1 |
| Sunrise, sunset, moon | Worked out on the TV, and Open-Meteo | partly: widgets only | 1 |
| Scores: 9 US and UK leagues | ESPN | yes | 1 |
| Your team's next game | ESPN | no | 3 |
| TV listings tonight (US) | TVmaze | yes | 1 |
| Headlines | BBC, NPR or The Guardian, whichever the widget uses | partly: widget only | 1, only while that widget is on |
| Your calendar | Your own calendar link, if you sent one | partly: widget only | 1, see below |
| Your drive to work | TomTom, if you sent a key | partly: widget only | 1, see below |
| Holidays and countdowns | Worked out on the TV | partly: widget only | 1 |
| Crypto and dollar prices | Binance | partly: widget only | 1 |
| Facts about people, places and things | Wikipedia | no | 3, **new source: needs your OK** |

**Calendar and drive:** those belong to one person but the widget shows them to all. Through Welly they answer only the
manager, until you give them to someone else. Answers are read from the TV's own data, and the AI gets only the line it
needs ("a 5 pm event"), never the calendar link or the addresses.

### 3.8 Welly itself

| What | Now | Plan |
|---|---|---|
| What it can and can't do on this TV, for this profile | no | 1 |
| Why it said no | no | 1 |
| Why it picked something | no | 3 |
| What it did in the last hour ("what did you change?") | no | 1 |
| Where its brain runs (online, your Mac, or on the TV) | no | 1 |

## 4. What Welly can't know, and why

Being clear about this stops it from pretending.

| It can't know | Why |
|---|---|
| Every title you play **inside** Netflix or another app | Many apps don't tell the TV. Welly sees what you open from Welly, plus what an app chooses to report |
| What's in the picture right now | Streaming apps black out their video to other apps. It works from the title instead |
| Who is sitting in the room | No camera, and it can't tell voices apart. It goes by the profile |
| Your Netflix account, ratings or bills | Apps keep those to themselves |
| Your messages, email, contacts or where your phone is | Nothing on the TV gives it that, and it won't be added |
| Another person's history, likes or chats | Blocked on purpose |
| Passcodes, keys and passwords | Blocked on purpose, even for the manager |
| What you said to Claude on the computer | A separate app |

If someone else uses your profile, Welly learns from that too. Section 6 has two fixes: "don't learn tonight" and "that
wasn't me".

## 5. What stays on the TV and what goes online

**This changed while I was researching, and it changes the plan.** Welly's brain is Google's Gemini. Google's current
terms (in force since 23 March 2026) say:

- On the free service, people at Google may read what's sent, and it can be used to improve Google's products. It says
  not to send personal information.
- On the paid service, they don't use it to improve products.
- The account's owner must be 18 or over, and it can't be used in an app that people under 18 are likely to use.
- It's meant for developers and professional use, "not for consumer use". A home project like this is a grey area I can't
  settle for you.

So the plan has three brains, and the manager chooses per profile:

| Brain | What it is | Good at | Where your words go |
|---|---|---|---|
| **Online** | Gemini, as now | Everything | To Google |
| **Your Mac** | A free AI on your Mac (Ollama); Welly already supports it, but it isn't set up | Most things, a bit slower and less clever; the Mac must be on | Nowhere |
| **On the TV** | No AI: Welly understands a set of plain requests | Open, play, find, volume, timers, weather, scores, lights | Titles to TMDB, as now |

**My suggestion:** Online for adults. On the TV (or your Mac) for Kids, for Guest, and for anyone under 18. Today every
profile uses Gemini, Guest too.

**On the TV** understands requests like these, in English first: "open Netflix", "find a funny film", "play Moana",
"pause", "louder", "lights off", "what's the weather", "remind me in 10 minutes", "what do you remember about me?" In
other languages the Welly tab shows buttons for the same things. It can't chat or answer general questions, and says so.

**What's sent with each question, for Online:**

| Sent | Not sent |
|---|---|
| Your question and the last few messages | Your name: Welly sends a blank and the TV fills it in |
| A short summary of your taste, in a few lines | The full list of what you watched |
| Only the facts that question needs | Other people's anything |
| What a tool answered ("3 comedies found") | Birthday, calendar link, addresses, network address, keys, codes |
| The TV's city, only for weather and listings | Anything at all from a profile with Online off |

Today Welly sends your name, the last 20 chat messages, your last 5 titles, your imported history's top titles, your Dock
apps, the city and every note with **every** question. This sends less, even though Welly will know far more: it looks things up on the TV first.

Spoken questions are turned into text by the TV's own speech service, which is Google's. That doesn't change.

## 6. Memory: what it keeps, how it learns, how you control it

### What it keeps, per profile

| Kept | How much | For how long |
|---|---|---|
| Things you told it | 200 | Until you delete them |
| Watch diary: title, date, app, how far | 500 | One year, then the oldest go |
| Taste totals: genres, years, length, languages, people, time of day | One small table | Older watching counts less; half as much after 3 months |
| Chat | 20 messages, as now | Until the profile is cleared |
| Your settings: tone, room, learning | One each | Until you change them |

It all fits in well under 200 KB per person, so it won't slow the TV.

When the 200 are full, Welly says so and offers to delete something. It never drops something you told it without saying.

### What it refuses to keep

Passwords, passcodes, card or bank numbers, ID numbers, home addresses, phone numbers and emails. The TV checks for these
itself before saving. Welly is also told not to keep notes about health, money, religion, politics or relationships, or
about other people in the house. If you say one of those, it answers and then lets it go.

### How it learns from watching

| What happened | What it counts for |
|---|---|
| You said you love it | A lot, for good |
| You said you hate it | A lot, against |
| You finished it | Good |
| You watched it again | Very good |
| You saved it to My List | A little good |
| You dropped it early | A little bad |
| You only opened it for a moment | Nothing |

- It claims a taste only after at least 5 titles point the same way.
- Guesses are marked as guesses: "You seem to like heist films. Right?" It asks at most once a day, only while you're
  already talking to it.
- A guess never overrules something you said.

### How dislikes work

"I don't like horror" removes horror from suggestions. The TV does the filtering, so it holds even if the AI forgets. If
you ask for a horror film yourself, you get it. "I'm in the mood for something scary tonight" works too, and changes
nothing for tomorrow.

"Nothing where the dog dies" is harder: Welly checks the film's listed themes, which aren't complete. It will say "nothing
listed, but I can't promise".

### Things you can say

- "What do you remember about me?"
- "That's wrong, I like musicals now."
- "Forget that I like football."
- "That wasn't me": drops the last thing watched from the diary and the totals.
- "Don't learn tonight": stops until the profile is locked or the TV sleeps.
- "Stop learning": the same as the switch in Settings.
- "Forget everything": opens the confirm box on the TV. Welly can't wipe it alone.

### Starting off

- The 30 notes Welly has now are kept. The "Opened this film" ones move to the diary, where they belong.
- The last 30 titles and imported history give it a first idea of your taste on day one.
- The first time you open Welly after the update, it says once what it now remembers and where the switch is.

## 7. A different Welly for each profile

| | Manager | Family | Kids | Guest |
|---|---|---|---|---|
| Brain (suggested) | Online | Online for adults; else Mac or TV | Mac or TV | TV |
| Voice | Witty friend, a little sarcastic, as now | Warm, uses their name, fits their taste | Gentle, short, simple words, no sarcasm | Welcoming, brief |
| Remembers | Yes | Yes, own | Only what they tell it; no learning unless you turn it on | Nothing |
| Picks | Own taste | Own taste | Own taste, inside the age limit | What's popular |
| Can change its voice | Yes | Yes | Yes, but always gentle | No |
| Sees | Everything in section 3 | All but the manager-only parts | Films, shows, weather, timers, own list | Films, shows, weather |

**Voices to choose from:** Automatic (the one above), Warm, Witty, Brief, Calm. You can also just say "be less sarcastic".

**The same question, four answers.** "What should I watch?"

- Manager: "Four comedies this month. I'm sensing a pattern. Try this one, it's 98 minutes."
- Family: "You liked the last two mysteries, so here are three more you haven't seen."
- Kids: "Here are three fun ones! Which one looks good?"
- Guest: "Here's what people like right now. Nothing you pick is saved."

**Kids, in detail**

- Only the apps you allowed. The rest don't come up, and Welly says "That one needs a grown-up."
- Films rated G or PG, and shows rated TV-Y, TV-Y7, TV-G or TV-PG. You can set it to G and TV-Y/TV-G only.
- A title with no rating is left out.
- If they ask for something above the limit, Welly doesn't show it. It offers something close.
- No settings, no YouTube search unless YouTube is allowed, no closing apps, no turning the TV off, no lights except
  their own room.
- Welly mentions the time left today if you set a daily limit.
- Once a child is inside Netflix, Netflix's own kids profile takes over. Welly can't control that part.

## 8. Who may do what

✅ yes, ❓ asks "Are you sure?" first, — no.

| | Manager | Family | Kids | Guest |
|---|---|---|---|---|
| Find and play films and shows | ✅ | ✅ | ✅ in the age limit | ✅ |
| Open apps | ✅ | ✅ locked ones ask for the passcode | ✅ allowed ones | ✅ locked ones ask for the passcode |
| Play, pause, skip, volume, brightness | ✅ | ✅ | ✅ | ✅ |
| Sleep timer, reminders | ✅ | ✅ | ✅ | ✅ until they leave |
| Weather, scores, listings, recaps | ✅ | ✅ | ✅ | ✅ |
| My List, Continue Watching | ✅ | ✅ | ✅ | — |
| Family Pick | ✅ | ✅ | ✅ | — |
| YouTube search | ✅ | ✅ | only if allowed | ✅ |
| Lights | ✅ | ✅ | own room | ✅ living room |
| AC and other smart home devices | ✅ | ✅ | — | — |
| Background sounds | ✅ | ✅ | ✅ | ✅ |
| Change own look: theme, wallpaper, clock colour, sounds, picture | ✅ | ✅ | — | — |
| Arrange own Dock | ✅ | ✅ | — | — |
| Undo what Welly changed | ✅ | ✅ own | — | — |
| Message on the screen | ✅ | ✅ | — | — |
| Recent apps | ✅ | ✅ | — | — |
| Notifications | ✅ | ✅ | — | — |
| Move to another TV | ✅ | ✅ | — | — |
| TV settings pages (Wi-Fi, Bluetooth, sound) | ✅ | ✅ | — | — |
| Do Not Disturb | ✅ | ✅ | — | ✅ |
| Close an app | ❓ | ❓ | — | — |
| Turn the TV off | ❓ | ❓ | — | ❓ |
| Show the lock screen | ✅ | ✅ | ✅ | ✅ |
| Whole-house settings: widgets, screensaver, language, city, units, TV name, performance, power-on | ✅ | — | — | — |
| Screen time, updates, health of the TV, calendar, drive | ✅ | — | — | — |
| Passcodes, keys, Allow Claude, going back to Original TV, resets, allowed apps, daily limit | — | — | — | — |

The last row is never possible through Welly, for anyone. Welly can open that page on the TV for the manager, who does it
with the remote.

**How it says no:** one friendly line and the next best thing. "That changes the TV for everyone, so it's up to the manager.
I can change your own wallpaper, though." It never lectures.

**Are you sure?** The app keeps the waiting action for one minute. "Yes" runs it, anything else drops it. The AI can't say
yes for you.

## 9. What Welly can do, with examples

New things are marked **new**.

**Watching**
- "Find a comedy under two hours on Netflix."
- "Something like the last film, but shorter." **new**
- "A film from the 90s with a good score." **new**
- "Have I seen this?" **new**
- "What did I watch in October?" **new**
- "When does the next episode come out?" **new**
- "Show me the rest of that series in order." **new**
- "Play the trailer." **new**
- "When will this end?" **new**
- "Catch me up." "Who's that actor?" "Something for everyone."
- "I loved that." "Not for me." **new**

**The TV**
- "Open HDMI 1." "Pause." "Skip a minute." "Louder."
- "Show all my apps", "open recent apps", "show the lyrics", "start the screensaver" **new**
- "Put Disney+ first in my Dock." **new**
- "Make my clock blue and use the dark theme." Several at once is **new**
- "Undo that." **new**
- "What did you just change?" **new**
- "Is the remote low on battery?" **new**
- "Why is this greyed out in Settings?" **new**
- "Is there an update?" **new**

**The house**
- "Turn off my lamp." "Movie lights."
- "Which lights are on?" **new**
- "Play rain until I fall asleep": rain sounds and a sleep timer **new**
- "Put 'Dinner's ready' on the screen." **new**

**Your day**
- "Do I need an umbrella tomorrow?" **new**
- "How did my team do?" **new**: it knows which
- "What's on my calendar?" **new**
- "How many days until Christmas?" **new**
- "Read me the headlines." **new**

**Routines, new**
- "When I say movie night, turn the lights off, turn on Do Not Disturb and open Netflix."
- "Movie night." All three happen.
- Up to 10 per person. A routine can only do what that person may do. "Are you sure?" steps still ask.
- "What routines do I have?" "Delete movie night."

## 10. Several steps in one go

Today Welly gets 4 turns to finish a request, and if the AI fails halfway, a backup AI starts over. That can do a step
twice. If a step already worked, it sometimes says "Done" when only part is.

How it will work, with "dim my room, find a comedy under two hours and play it":

1. **Plan.** It reads the whole request and starts the steps that don't depend on each other together.
2. **My room.** If it doesn't know your room, it asks once and carries on with the rest meanwhile.
3. **Lights.** Your plugs can only go on or off, not dim. So it turns them off and says so: "Your lights don't dim, so I
   turned them off."
4. **Find.** It searches with your dislikes and seen films left out.
5. **Play.** "Play it" with several good matches: it opens the best one and names it. If it isn't sure, it shows three
   and asks.
6. **Report.** "Lights off. Playing this one, 1 h 38. Say 'another' if not."

- Up to 8 turns and about 30 seconds. The screen says what it's doing: "Finding comedies…"
- It writes down what's already done. If the backup AI takes over, it gets that list and doesn't repeat a step.
- If one step fails, the others still happen, and it says which failed and why.
- Back stops it. Steps already done stay done, and "undo" puts settings back.
- If you switch profile midway, it stops. Nothing from your request lands in someone else's profile.

## 11. Better picks

Every suggestion goes through this on the TV, not in the AI:

1. **Must fit:** on your apps, right kind, right length, inside the age limit.
2. **Must not be:** something you dislike, finished or hid. A title you asked for by name skips this.
3. **Score:** how well it fits what you said (most), what you watch, the time of day, how well rated it is, and a little
   surprise so it isn't always the same.
4. **Mix:** no three alike. One of three is a bit outside your usual.
5. **Why:** each pick keeps its reason, so "why this one?" gets a true answer.

"Not for me" on a card swaps it for another and counts against it.

The Top Shelf's picks on the TV tab stay as they are for now. They could use the same taste later; I'd do that only after
you've seen Welly's are good.

## 12. Welly speaks first, a little

On the Welly tab only, under its hello: at most one line, changed at most every few hours. Never a pop-up, never over a
film, never a sound.

- "20 minutes left of last night's film."
- "Your show has a new episode today."
- "Your team plays at 7:30."
- "Rain from 5."
- "Happy birthday!"

It comes from the TV's own data, so nothing goes online for it. There's a switch to turn it off, and Guest never sees
personal ones.

## 13. New screens in Settings

```
Settings › Welly
┌───────────────────────────────────────────────┐
│ Learning                                 On    │  this profile
│ What Welly Remembers                     14 ›  │  this profile
│ Voice                             Automatic    │  this profile
│ My Room                             Upstairs    │  this profile
│ Suggestions                              On    │  the one line in section 12
│ Routines                                  2 ›  │
│ Clear Welly's Memory                           │  asks first
├───────────────────────────────────────────────┤
│ Welly for Each Profile                      ›  │  manager only
│ Gemini                                Ready    │
│ Ollama                              Not set up  │
└───────────────────────────────────────────────┘

What Welly Remembers
┌───────────────────────────────────────────────┐
│ You told me                                    │
│   You don't like horror                        │
│   HDMI 2 is the PlayStation                    │
│ I noticed                                      │
│   You watch comedies on weeknights             │
│   You like films under two hours               │
│ Watch diary                            212  ›  │
└───────────────────────────────────────────────┘
  OK on a line: Forget, or "That's wrong"

Welly for Each Profile        (manager only)
┌───────────────────────────────────────────────┐
│ (each profile)          Online / Mac / On TV   │
│ Kids' Highest Rating                      PG   │
│ Kids' Learning                           Off   │
└───────────────────────────────────────────────┘
```

The manager chooses each profile's brain, but never sees its memory.

On the Welly tab, a small mark shows where the brain runs, and the first-run setup's privacy page says it in plain words.

## 14. When something goes wrong

| If | Welly |
|---|---|
| No internet | Does what the TV can do alone, says what it can't |
| Gemini's free limit is used up | Uses the Mac if it's on, else the TV's plain requests, and says so once |
| An app won't open | Says so and offers another app that has the title |
| A title isn't on your apps | Says where it is, and offers a close one you do have |
| It heard you wrong | Shows what it heard, so you can correct it |
| The AI makes up a title | Can't be shown: every card comes from TMDB |
| A web page or title tries to give Welly orders | Text from outside is treated as facts, never as orders, and the permission check still stands |
| The memory file breaks | Keeps the last good copy; the worst case is one lost change |
| A profile is removed | Its Welly files go too |

## 15. LG and Samsung

The web version is simpler, because those TVs don't let an app do much.

| Works there | Google TV only, and Welly says so |
|---|---|
| Memory, likes, dislikes, voice, learning switch | Reminders, playback, volume, closing apps |
| Own history of what was opened from Welly | Finding titles by genre and length, recaps, cast, Family Pick |
| Opening apps, weather, scores, listings, lights | Dock, settings and undo by asking |
| The memory list, with forget and clear | Routines and background sounds |
| The same privacy rules about what's sent, and the Mac brain | Kids mode |

Web profiles with Online off get the plain requests that version can do.

## 16. Order of building

Each step is one PR, checked, then merged. Each is useful alone, so we can stop after any of them.

**Step 1: who may do what, and the new tools**
- One permission table for every tool and setting, checked by the code.
- Closes today's gaps: in Kids mode, Welly can open YouTube and the TV's settings without a passcode, and search has no
  age limit. Any profile, even Guest, can change whole-house settings through Welly.
- The new tools, shared with Claude's.
- "Are you sure?", undo, several steps, no double steps, safe profile switching.
- Section 3's "right now", house, TV and world facts.
- A brain for each profile, and the plain requests on the TV.

**Step 2: memory and taste**
- The new memory, diary, taste totals and moving the old notes over.
- Dislikes, voice, my room, learning switch, refusing secrets.
- Less sent online.
- The new Settings pages.

**Step 3: better picks and more knowledge**
- Filters, scores, mix and "why".
- Themes, series, next episode, trailers, your team.
- Wikipedia, if you say yes.

**Step 4: routines, and Welly speaks first**

**Step 5: LG and Samsung**

Your "Finish first" list stays open the whole time. Each step adds its TV checks to it, because the TV can't be reached
from here at the moment.

## 17. How it gets tested

**On the computer, every time**
- Permissions: every tool and every setting, for all four kinds of profile. A new tool without a rule fails the test.
- No leaks: two profiles with different memories; nothing from one may show up in the other's answers, files or what's
  sent online. Also when switching mid-question.
- Guest: nothing written to disk.
- Kids: titles above the limit, with no rating, or in an app that isn't allowed never come out.
- Memory: 200 and 500 limits, broken files, the old notes moving over, forget, clear, learning off.
- Secrets: sample codes, cards, emails and phone numbers are refused; "I like 1917" isn't.
- Taste: set examples with a known right answer.
- Several steps: a step that fails, a backup AI taking over, a step that must not run twice.
- What's sent online: a test reads the whole request and fails if a name, address, key or another profile's data is in it.
- Plain requests: about 100 sentences and what each must do.
- `tools/check.sh` passes and `./build.sh` ends with `Built Welly.apk`.

**On the TV, when it can be reached**
- The same question on each profile. A kids profile made for the test.
- The three-step request, with real lights.
- Speed, and memory use on this 2.45 GB TV.
- The 60-question test, which has never been run, plus about 40 new questions for this.
- Every new Settings page, by day and at night.

**How we'll know it's good:** 95 % of the questions right; no leaks at all; simple requests done in about 3 seconds with
Online, and three-step ones in about 10. Those times are goals. I haven't measured today's.

## 18. What you need to decide

| | Question | My pick | Why |
|---|---|---|---|
| 1 | Who gets the online brain? | Adults only. Kids, Guest and anyone under 18 get the TV's own, or your Mac | Google's terms |
| 2 | Free or paid Gemini? | Paid, once I've shown you what it would cost (not checked yet) | Google doesn't use paid questions to improve its products. Free works the same otherwise. Whoever owns the account must be 18 or over |
| 3 | Learning from watching? | On for adults and family, off for Kids and Guest | Each person can turn it off |
| 4 | Wikipedia for facts? | Yes | Free, no account, only the search words are sent |
| 5 | "Are you sure?" before turning the TV off or closing an app? | Yes | A misheard word shouldn't stop your film |
| 6 | Welly's one line on its tab? | On | Quiet, and easy to turn off |

Question 2 can wait: the code is the same either way.

**Not in this plan, on purpose:** buying or renting, messages and email, a camera, telling voices apart, popping up over
films, and an AI model running on the TV itself (earlier research here found it too slow and too big for this TV).

## 19. Notes for the builder

**Approaches considered**
- *Share `McpTools` in the app, filtered by role* (chosen): one set of tools, `WellyTools.setting()` already does this with
  a `Mcp.Caller` named Welly. New MCP tools reach Welly by adding a rule.
- *Copy the tools into `WellyTools`*: the two would drift. Rejected by the task.
- *Welly calls the TV's own `/mcp`*: needs Allow Claude on and a token, and adds a network hop. Rejected by the task.
- *Put permissions in the prompt only*: can be talked around. Rejected.

**Pieces**
- `WellyRules` (new, plain Java): `allow(role, tool, args)` → yes, ask, or no with a reason key. Covers `WellyTools`,
  `McpTools` and `Catalog` keys. Own-look keys are those `Prefs` keeps per profile (theme, sounds, photos, wallpaper, clock
  colour, Dock, top buttons, picture); check each key's storage when writing the table. Unknown → no. Applies to the
  caller "Welly" only: paired computers keep their own access levels.
- Permission is checked in `WellyTools.run`'s caller for Welly, not in the tool bodies, so ToolServer and Claude don't change.
  The kids app and rating limits go into the shared bodies, so Claude can't open a blocked app on a kids profile either.
- `WellyMemory` version 2: `{v:2, turns, told:[{id,kind,text,like,at}], diary, totals, tone, room, learn, line}`. Version 1
  is read and rewritten; "Opened …" facts go to the diary. Atomic save as today. `WatchLog` keeps its 30: other screens use it.
- `Taste` (new, plain Java): totals with a 90-day half-life, learned statements, scoring, filters, reasons. Genre, year,
  language, length and people come from one TMDB details call per title, kept with the diary entry.
- `WellyWords` (new, plain Java): the plain requests → tool calls. `shortcut: English only, add a language when someone
  with Online off needs it`.
- `WellyBrain`: brains per profile; 8 rounds; a 30 s total; a done-list passed to the next brain; a profile token checked
  before each tool call; `{name}` filled in on the TV; facts through one `know(topic)` tool instead of a longer prompt.
- Films: `certification_country=US&certification.lte` in discover; shows have no such filter, so each show's own content
  rating is read before its card is made. A search by name checks each result the same way.
- Text through `Ui.tr`; every catalogue; `Rtl` for drawing; new rows in `Catalog` and `tools/settings-keys.txt`.
- Memory text never goes in `AppLog`. Only tool names are logged, as now.
- Brain choice and kids' limits are manager-only in `RowAccess` and NEVER rows for Claude and Welly.
- Web: the same rules in ES5, in `web/welly.js` and `web/profiles.js`; take out the fallback city and the "him" wording.

**My calls, to correct while reading:** 200 things, 500 diary lines, one year, 5 titles before a guess, the 3-month half-life,
8 turns, 30 seconds, 10 routines, PG as the default kids limit, and the calendar and drive being the manager's.
