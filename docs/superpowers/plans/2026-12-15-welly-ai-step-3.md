# Welly AI, step 3: better picks and more knowledge

Spec: docs/superpowers/specs/2026-12-15-welly-ai-design.md, sections 3.6, 3.7, 9, 11 and 16.

Built 2026-12-15; `tools/check.sh` passes. All of it is decided on the TV, never by the AI: the AI only passes what was asked for.

- [x] `WellyPicks` (pure): leave out seen and hidden, score (what they asked for most, then their taste, today's kind of
      watching, the rating, TMDB's order, a little surprise that changes daily), mix (no three alike in a row, one of the
      first three outside their usual), and why each came; `WellyPicksTest`
- [x] `search_titles`: more filters (`year_from`, `year_to`, `min_rating`, `theme` through TMDB keywords, `similar_to`
      through TMDB's recommendations, `when` = soon or cinemas), 12 candidates instead of 6, ranked by `WellyPicks`, a
      `why` on each result, `on_your_apps` and, when it isn't, where it can be rented or bought
- [x] `title_info` (one new tool): `series` (the rest of a film series, in order, from TMDB's collection), `next_episode`
      (the show's next and last air dates), `trailer` (plays it in SmartTube or YouTube: kids only where YouTube is allowed)
- [x] `rate` (new): "not for me" counts against the first card of the last search and swaps it for the next;
      "I loved that" counts for what they watched last (or a title they name); both kept in WellyMemory as a title they
      like or not
- [x] `scores` with `team`: the team's last result and next game (ESPN's team schedule), the remembered team when none
      is named ("how did my team do?")
- [x] `know` topic `watched`: their diary by month ("what did I watch in October?", "have I seen this?")
- [x] `WellyWords`: not for me, I loved that, how did my team do, play the trailer, when's the next episode
- [x] `WellyRules` lines, `WellySay` lines, 28 translations, CLAUDE.md, how-it-works, TODO "Finish first", PR

- [x] `wikipedia` (owner's yes, 2026-12-15): the best match's description and lead in the TV's language, else English; only the search words are sent
