# Welly AI, step 2: memory and taste

Spec: docs/superpowers/specs/2026-12-15-welly-ai-design.md, sections 6, 7 and 16.

Built 2026-12-15; `tools/check.sh` passes:

- [x] `WellyMemory` version 2 (200 things told, a year's diary, one shared instance per profile, old notes moved over, secrets refused)
- [x] `Taste` (taste totals from the diary), `WellyLearn` (learn, remember, forget, learning, dislikes, rooms)
- [x] Dislikes left out of search suggestions and Family Pick; own room for lights; `WellyRules` lines for forget and learning

Left:

- [x] `WellyBrain`: call `tools.learn.learn(memory, profile)` on its own thread when the Welly tab shows (at most once a minute): nothing calls it yet, so nothing is learned
- [x] `WellyBrain.system`/`profile`: the voice (`memory.talk()`), the name they asked for (veiled too), `Taste.line()` as a guess, at most 40 told lines, one guess question a day (`mayGuess`); send no imported titles (channels only); the "mine" room wording ("manager" is the manager's room for others)
- [x] The last brain in the chain needs more than 6 s
- [x] `WellyWords`: I like/hate X, call me X, forget that I…, stop learning, don't learn tonight, that wasn't me; "forget everything" opens welly.forget; these answered before any AI
- [x] Say once what it now remembers (`memory.hello()`)
- [x] Settings > Welly: What Welly Remembers (the picker list, OK deletes a line), learning switch, How Welly Talks, My Room, Youngest Kids (`Kids.setLittle`); Catalog and `tools/settings-keys.txt`
- [x] Tests: `WellyMemoryTest`, `TasteTest`, `WellyRulesTest` (own_room, a child naming a room), `WellyWordsTest`; add them to `tools/check.sh`
- [x] 28 translations, `CLAUDE.md`, README and how-it-works (what goes to Gemini), TODO "Finish first", `tools/check.sh`, PR

Left out on purpose: a manager-side "Kids' Learning" switch (a child's learning stays off), the routines and suggestions
rows (steps 3 and 4), the "I noticed" half of What Welly Remembers (the taste guess goes to the brain only; built in step 6, as What Welly Noticed).
