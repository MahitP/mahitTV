# Welly AI, step 5: LG and Samsung

Spec: docs/superpowers/specs/2026-12-15-welly-ai-design.md, sections 15, 2, 5, 6 and 19 ("Web").

Built 2026-12-15; `tools/check.sh` passes.

The web app's Welly (web/welly.js) follows the same rules as Google TV's, with what that version can do.

- [x] `web/welly-words.js` (new, pure ES5, `tools/web-welly-words-test.js`): the plain requests (memory phrases, open an
      app, weather, scores, what's on, lights, continue watching), the Google TV-only ones it names, `secret()` (the same
      patterns as `WellyMemory.secret`), `Veil` (names and IP addresses swapped for marks, as `WellyVeil`), and `where()`
      (Gemini never for Guest, as `WellyBrain.where`)
- [x] Memory per profile in its own store: things told (200, newest 40 in the prompt, secrets refused), the voice, the
      learning switch; "I hate X", "call me X", "forget that", "stop learning" done on the TV before any AI
- [x] The brain per profile: Online, Your Mac or On This TV; Guest never Online; the plain requests answer when there's
      no brain or it can't be reached; everything sent goes through the veil
- [x] The prompt: no fallback city, no "him"; Google TV-only things (playback, volume, closing apps, reminders,
      routines, title search, recaps, cast, Family Pick, Dock and settings by asking, undo, Kids mode) are said to be
      Google TV only
- [x] Settings › Welly: Where Welly Thinks (manager), How Welly Talks, Learn From What I Watch, What Welly Remembers
      (OK forgets a line), the existing Clear
- [x] 28 translations, CLAUDE.md, how-it-works, TODO "Finish first" (on an LG or Samsung, or the demo), PR
