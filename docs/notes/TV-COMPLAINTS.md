# What people hate about TV systems, and what WellyTV should add

Researched 2026-12-16. Nothing here is built; the owner picks.

**Where this comes from.** Reddit blocks Claude, so no thread was read directly: Reddit's view comes through articles
that describe its threads. X was read on its own trend page. Hacker News comments were read directly (about 150, last
3 years). The rest is press and surveys; some surveys come from companies that sell TV data, and some were seen only as
search summaries (marked *). Comments are opinions, not counts.

## The complaints, and where WellyTV stands

| Complaint | Evidence | WellyTV today |
|---|---|---|
| Ads on the home screen | The loudest one everywhere. Two X posts about removing them: 8.8 and 4.5 million views [1]. 39 % of 398 Android Authority readers gave Google TV an F [2] | Solved |
| Slow, and slower every year | X [1], Hacker News [3], Android Authority [2] | Mostly solved; smoothness is being checked again on the TCL |
| Tracking and listening | LG's autumn 2026 backlash [4]*; tracking of what's on screen in most comments about privacy [3] | Tracking apps go off, but **nobody can see that** |
| Updates make it worse | Google TV added YouTube Shorts with no off switch [2]; an update stopped Projectivy taking over Home for some [5] | Checked and repaired after each start, but **only a short notice** |
| Can't find something to watch | 12 minutes of searching on average; nearly 3 in 4 want one guide [6] | Partly: Welly, the Top Shelf, My List |
| Can't find the game | 46 % have missed one because they couldn't find where it was on [7]*; 52 % of fans can't tell which app has it [6] | **Gap**: scores, but not where to watch |
| Paying for services nobody opens | 59.9 % pay for at least one unused subscription [8]* | **Gap** |
| Kids' limits are weak | Google TV has no limit per app [9]*; parents can't find the controls [3] | Partly: allowed apps, one daily limit for everything |
| Parents and grandparents get lost | The biggest X post was about the author's parents' TV [1]; LG now sells a TV for seniors [10]* | **Gap** |
| Other home screens can't start on an HDMI input | Hacker News, 2026-12-04 [11] | **Gap**: At Power-On has Home and Live TV only |
| Loud ads, quiet speech | Common, and California has a law since July 2026 [12]* | Not ours (below) |

## What to add, best first

1. **Where's the Game.** Each game in Scores, and Welly's answers, say where it's on ("8:00 PM · Prime Video"); OK opens that
   app if it's on the TV. Checked 2026-12-16: the ESPN scoreboard WellyTV already reads lists a channel for 16 of 16 NFL,
   12 of 13 NBA, 4 of 4 NHL and 5 of 5 Premier League games. No new source. US channels only. *Small to medium.*
2. **Simple Mode**, per profile, for a parent or grandparent: up to six big tiles, big text, no tabs or Settings, Home always
   comes back here, and a Help tile. It can reuse Kids mode's allowed apps and bigger Dock. *Medium.*
3. **Privacy & Health report** in Settings: which ad and tracking apps are off, what the last TV update turned back on and
   WellyTV turned off again, whether Home is still ours, and every service WellyTV itself talks to. The checks exist
   (`HomeMode.verifyNow`); this shows them. It can't promise the TV sends nothing. *Small to medium.*
4. **Pick for Me.** One press gives one title with its reason and Play; → gives another, three at most. Today that takes a
   question to Welly; its picks already exist (`WellyPicks`, `ForYou`). *Small.*
5. **Tonight.** One page: new episodes of your shows, your teams' games, what's on My List, reminders, half-watched titles.
   It's the "one guide" people ask for, from data the TV already has. Best after 1 and 4. *Medium.*
6. **Are You Using It?** "Nobody has opened this service here in 45 days." Once a month at most, off with one press, worked out
   on the TV from opening times only. It can't see other devices, so it asks, never says "cancel". *Small.*
7. **A limit per app for kids** (YouTube 30 minutes, the rest free), on top of the daily one. *Small to medium.*
8. **Start on an input.** At Power-On gets HDMI 1 to 4, and inputs get your own names ("PlayStation"). *Small.*

## Leave out

- **Evening out loud ads**: streaming apps' sound can't be changed reliably from a home screen, and WellyTV never changes the TV's sound
  settings. The Quick Panel already opens them.
- **Blocking ads inside Netflix, YouTube and so on**: not ours to change. SmartTube is already supported.
- **More rows, feeds or AI pictures**: exactly what people are complaining about.

## The one to watch

CleanYourTV does the same job: an Apple TV-like home screen set up by Claude Code with one prompt. Its site claims over
65,000 GitHub stars and 549 tested TV models (its own numbers) [13]. It shows how many people want this. From the pages read, it
has a light launcher and a very easy install; it doesn't mention profiles, an assistant, a Home tab, passcodes or LG and Samsung, where WellyTV is
far ahead. **What WellyTV should learn from it is the install: one sentence to paste.** That belongs with the public
release (TODO section 12).

## Sources

1. [X's trend page](https://x.com/i/trending/2111623136777023488), read 2026-12-16; [TechCrunch](https://techcrunch.com/2026/10/19/people-are-using-ai-to-make-their-smart-tvs-dumb-again/)
2. [Android Authority, April 2026](https://www.androidauthority.com/google-tv-in-trouble-april-2026-update-makes-worse-3662027/)
3. Hacker News comments, for example [slow](https://news.ycombinator.com/item?id=44008056), [updates](https://news.ycombinator.com/item?id=49816359), [tracking](https://news.ycombinator.com/item?id=46320772), [parents](https://news.ycombinator.com/item?id=48368955)
4. [Techdirt, September 2026](https://www.techdirt.com/2026/09/15/lg-tvs-snoop-your-local-network-listen-to-you-when-off/)
5. [Android Authority on a Reddit thread, March 2026](https://www.androidauthority.com/google-tv-update-blocks-projectivy-override-3649445/): a handful of people; not clear if it was on purpose
6. [TheDesk on Gracenote's survey of 3,000](https://thedesk.net/2026/11/gracenote-streamers-want-single-guide-data-streaming-tv/)
7. [Bango's survey of 2,500 in the US](https://www.sportsvideo.org/2026/06/17/bango-research-51-of-gen-z-say-highlights-are-replacing-live-games/)
8. [Self Financial, 1,272 in the US](https://www.self.inc/info/cost-of-unused-paid-subscriptions/)
9. [TVCP's guide](https://tvcp.app/blog/screen-time-limits-android-tv-google-tv/) (it sells such an app)
10. [TechRadar on LG Easy TV](https://www.techradar.com/televisions/lgs-new-easy-tv-for-seniors-seems-to-admit-what-we-all-know-smart-tvs-have-become-too-complicated)
11. [Hacker News](https://news.ycombinator.com/item?id=50765642)
12. [The Hollywood Reporter](https://www.hollywoodreporter.com/business/business-news/streaming-ads-quieter-1236630965/)
13. [cleanyour.tv](https://cleanyour.tv/)
