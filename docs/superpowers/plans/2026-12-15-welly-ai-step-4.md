# Welly AI, step 4: routines, and Welly speaks first

Spec: docs/superpowers/specs/2026-12-15-welly-ai-design.md, sections 9 (Routines), 12 and 13.

Built 2026-12-15; `tools/check.sh` passes. Nothing new goes online.

- [x] `WellyMemory`: each profile's routines (name → steps in plain words, at most 10) and the Suggestions switch (on);
      kept like the voice and room, so clearing what Welly remembers leaves them; Guest keeps none
- [x] `routine` tool (save, list, delete; `WellyRules` "yyyn", no Guest): a step is kept only if Welly understands it on
      its own (`WellyWords.steps`), so a routine runs the same with or without an AI; undo puts it back
- [x] `WellyWords`: "when I say movie night, lights off and open Netflix" (the shortest name, up to 4 words, after which
      every step is understood), "what routines do I have", "delete movie night"; personal, so done on the TV
- [x] `WellyBrain.think`: a routine's name runs its steps through `plain()`, so each step's rule is checked again and
      "Are you sure?" steps still ask
- [x] `WellyLine` (pure): one line under the hello, best first: a birthday they told Welly, the newest film half-watched
      in the last 3 days, rain in the next 12 hours (the forecast already on the TV); a line stays up to 3 hours while it
      holds; nothing personal for Guest; `WellyLineTest`
- [x] `WellyView`: works the line out on its own thread when the tab shows; never a pop-up, a sound or over a film
- [x] Settings › Welly: Suggestions (switch) and Routines (count; OK on one deletes it), Catalog keys
      `welly.suggestions`, `welly.routines`
- [x] Tests, 28 translations, CLAUDE.md, how-it-works, TODO "Finish first", PR

Left for later (the spec's examples that need data the TV doesn't keep yet): "your show has a new episode today" and
"your team plays at 7:30" (the team's schedule is online, ESPN). Both built in step 6, 2026-12-15.
