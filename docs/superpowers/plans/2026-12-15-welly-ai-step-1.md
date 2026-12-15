# Welly AI, step 1: permissions, new tools, brains

> Built in one session, task by task (superpowers:executing-plans). Approved by the owner with the design on 2026-12-15.

**Goal:** Welly does much more, only what the profile in use may, and never twice.

**Architecture:** Pure Java rules (`WellyRules`), plain requests (`WellyWords`) and privacy (`WellyVeil`) that plain Java
tests can run; `WellyBrain` checks every tool call against them; the new tools are Claude's own (`McpTools`), shared in
the app; facts come from one `know` tool (`WellyKnow`).

**Spec:** [2026-12-15-welly-ai-design.md](../specs/2026-12-15-welly-ai-design.md), steps marked 1.

## Global constraints

- Java 8 level, minSdk 26, no libraries. No new network source in this step.
- Claude's and Phone Remote's tools keep working as they do: the role rules are for Welly only. The kids app and rating
  limits are for everyone who calls the tools.
- On-screen text through `Ui.tr`, in all 29 catalogues. No memory text, words or names in `AppLog`.
- Passcodes, keys, Original, resets, Allow Claude, allowed apps and the daily limit: never, for any profile.

## Review focus

1. A profile switch while a question is running: nothing more runs, nothing is saved or shown.
2. A brain that dies after one of three steps: the next brain doesn't repeat it, and the answer doesn't claim all three.
3. "Yes" said a minute late, by another profile, or to another question: nothing happens.
4. A kids profile and a title with no US rating: left out.
5. A profile's name that's also a word in a title: the title still comes back whole.

## Tasks

- [x] **1. `WellyRules`** (`tools/WellyRulesTest.java`): `allow(String role, String tool, Map<String,String> args)` →
  `Answer{int allow; String why}`, `YES/ASK/NO`; `tools(role)`; `setting(key)` → `OWN/HOUSE/NEVER`. The test reads
  `WellyTools.schema()`'s names, `tools/mcp-coverage.txt` and `tools/settings-keys.txt`: one without a rule fails.
- [x] **2. Kids limits in the shared tools:** `Kids.fits(kind, rating)` (G, PG; TV-Y, TV-Y7, TV-G, TV-PG; none → no); search,
  open, My List, Family Pick, YouTube, TV settings, close app. Tested in `KidsTest`.
- [x] **3. `WellyVeil`** (test): profile names → `{name}`, `{p2}`…, IPv4 → `{ip1}`; and back, in answers and tool arguments.
- [x] **4. Shared tools and `know`:** `WellyTools.schema(role)` adds the `tv_` tools the rules allow; `WellyKnow.about(topic)`;
  `undo` for lights, volume, brightness, Dock, My List, sounds, timer, Do Not Disturb and settings; `did` for the last hour.
- [x] **5. `WellyTurn`** (test): one request: steps done, the same step not run twice, out of time, stopped, what failed.
- [x] **6. `WellyWords`** (test, about 100 sentences): plain English requests → tool calls.
- [x] **7. `WellyBrain`:** a brain per profile, rules before every call, "Are you sure?" for a minute, 8 rounds, 30 s, the
  done-list for the next brain, plain requests when no brain answers.
- [x] **8. Settings:** Settings › Welly › a row per profile for where its Welly thinks; manager only; not for Claude or Welly.
- [x] **9.** Catalogues, `CLAUDE.md`, `TODO.md`, `tools/check.sh`, `./build.sh`, PR.
