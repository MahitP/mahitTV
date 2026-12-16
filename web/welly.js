/*
 * The Welly tab: a witty roommate who runs the TV (docs/notes/WELLY-HOME-REMOTE-SPEC.md §3, docs/notes/ANIMATIONS-SPEC.md §4). Welly's orb
 * sits centre stage over the greeting while idle, listening and thinking; when an answer arrives it shrinks beside
 * "Welly · mood", the reply is revealed word by word and its cards (plain fills) rise out of the orb. Below: a row of
 * prompt pills and an "Ask Welly…" capsule with the mic. With a Gemini key (gemini_key) or an Ollama on the LAN
 * (ollama_url) it asks them, OpenAI-style with tools; the preview answers the pills from app/assets/welly-preview.json.
 * The web app has fewer tools than the Android app: no Kasa (TVs can't open raw sockets), no media sessions. Motion
 * runs on motion.js's springs (the same as the Android app's WellyView).
 */
(function () {
  'use strict';

  var P = window.WELLY_PREVIEW || {pills: []};
  var GEMINI = 'https://generativelanguage.googleapis.com/v1beta/openai/chat/completions';
  var TIMEOUT = 6000, STICKY = 10 * 60 * 1000;

  // The pills' words, as literal tr() calls so tools/translate.py finds them (shared with the Android app).
  var PROMPTS = {
    'watching': tr('What am I watching?'),
    'movie-mode': tr('Pick a movie for tonight'),
    'scores': tr('Live sports scores'),
    'weather': tr('Weather'),   // cityWords() puts the City in
    'tonight': tr('What’s on tonight?'),
    'roast': tr('Roast my watchlist')
  };
  var MOODS = {'Curious': tr('Curious'), 'Smug': tr('Smug'), 'Sleepy': tr('Sleepy'), 'On it': tr('On it'), 'Embarrassed': tr('Embarrassed')};
  // While thinking, a line that follows the tool at work (the same lines as the Android app).
  var STATUS = {
    weather: tr('Checking the skies…'),
    titles: tr('Judging your watchlist…'),
    scores: tr('Squinting at the scoreboard…'),
    lights: tr('Finding the light switch…'),
    on: tr('Flipping through the channels…'),
    other: tr('Thinking it over…')
  };
  var TOOL_STATUS = {continue_watching: 'titles', weather: 'weather', search_titles: 'titles', open_title: 'titles', recap: 'titles', cast_crossref: 'titles',
    scores: 'scores', lights: 'lights', scene: 'lights', whats_on: 'on'};
  var PILL_TOOL = {'watching': 'whats_playing', 'movie-mode': 'search_titles', 'scores': 'scores', 'weather': 'weather', 'tonight': 'whats_on', 'roast': 'search_titles'};

  // Layout (stage px): the orb centre stage, the lines under it, and the docked orb beside "Welly · mood".
  var MID = 960, ORB_Y = 296, ORB_R = 104, DOCK_X = 391, DOCK_Y = 232, DOCK_R = 21;
  var ORB_SIZE = 500, WHO_DOCK_LEFT = 426, WHO_DOCK_TOP = 222, WHO_FRESH_TOP = 528, CENTRE_TOP = 438;
  var CARDS_LEFT = 370, CARDS_TOP = 568, CARD_H = 240, WORDS_PER_SECOND = 28, CARD_STAGGER = 0.045, TILT_PUSH = 90;
  var BLOB = ['100,210,255', '191,90,242', '255,159,10', '10,132,255'];
  var RIM = ['#FF9F0A', '#FF375F', '#BF5AF2', '#0A84FF', '#64D2FF', '#FF9F0A'];

  var opts, root, els = {}, row = 'pills', index = 0, cards = [], pills = [], mood = P.mood || 'Curious';
  var shown = false, focused = false, busy = false, listening = false, recognizer = null, history = [], skipUntil = {};
  var thinkingNow = false, userWords = '';

  // Motion (docs/notes/ANIMATIONS-SPEC.md §1, §4).
  var S = Motion.P;
  var dock = Motion.spring(S.ORB, 0), listenS = Motion.spring(S.ORB, 0), think = Motion.spring(S.ORB, 0);
  var speak = Motion.spring(S.ORB, 0), level = new Motion.Spring(0.12, 1, 0), press = Motion.spring(S.MICRO_PRESS, 0);
  var nudge = Motion.spring(S.BOUNDARY_BUMP, 0).px(), pillScroll = new Motion.Spring(0.34, 1, 0).px(), fly = Motion.spring(S.TAB_SWAP, 0);
  var pillFocus = [], cardFocus = [], cardTilt = [], cardEnter = [], enterAt = [], askFocus = Motion.spring(S.SNAPPY_FOCUS, 0);
  var nudgeX = true, pressAt = 0, seconds = 0, orbPhase = 0, ringPhase = 0, nodeAngle = 0, orbX = MID, orbY = ORB_Y;
  var words = [], shownWords = 0, revealAt = 0, flying = false, flyFrom = null, orbCtx = null, orbDrawn = false;
  var grads = null, everySpring = [dock, listenS, think, speak, level, press, nudge, pillScroll, askFocus];
  var bot = new WellyBot.Engine(), botFrame = new WellyBot.Frame(), botStateAt = 0, montageAt = -1, workStep = 0, idleExpression = -1;
  var montage = [
    ['idle','attentif'],['notify','content'],['comet','concentre'],['orbit','curieux'],
    ['burst','heureux'],['wink','malicieux'],['play','love'],['wide','surpris'],
    ['swirl','sceptique'],['sleep','endormi'],['exclaim','fache'],['egg','triste'],
    ['hexagon','fier'],['alert','panique'],['thinking','blase'],['wink','clin']
  ];
  var workMontage = [['comet','concentre'],['orbit','curieux'],['swirl','sceptique']];

  function el(tag, cls, parent, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined) e.textContent = text;
    if (parent) parent.appendChild(e);
    return e;
  }

  function sym(name, parent, size) {
    var s = el('span', 'sym', parent);
    s.style.webkitMaskImage = 'url(symbols/' + name + '.png)';
    s.style.maskImage = 'url(symbols/' + name + '.png)';
    if (size) { s.style.width = size + 'px'; s.style.height = size + 'px'; }
    return s;
  }

  function preview() { return !!window.PREVIEW_PICKS && !Prefs.geminiKey() && !CONFIG.ollamaUrl; }

  // MARK: - Who's watching (docs/notes/MAHITTV-PROFILES-SPEC.md §4): Welly knows the profile in use and only its own history.

  function profile() {
    if (window.Profiles) return Profiles.current();
    return {id: 'me', name: opts ? opts.name() : '', role: 'manager'};
  }
  function isGuest() { return profile().role === 'guest'; }
  function store() { return window.Profiles ? Profiles.store() : null; }

  /** This profile's chat turns (the last 20); Guest's live in memory only (Profiles keeps its store in memory). */
  function loadHistory() {
    var st = store(), h = st ? st.get('wellyHistory', []) : [];
    return h && h.length ? h.slice(-20) : [];
  }
  function saveHistory() {
    var st = store();
    if (st) st.set('wellyHistory', history.slice(-20));
  }

  /** The profile's watch log, newest first (empty for Guest). */
  function watchLog() { return window.Profiles && !isGuest() ? Profiles.log() : []; }

  function minutes(ms) { return Math.max(1, Math.round(ms / 60000)); }

  // MARK: - What Welly remembers, per profile (design §6, as Android's WellyMemory; Guest's store lives in memory only)

  function told() { var st = store(); return st ? st.get('wellyTold', []) || [] : []; }
  function saveTold(list) { var st = store(); if (st) st.set('wellyTold', list); }
  function setting(key, fallback) { var st = store(); var v = st ? st.get(key, fallback) : fallback; return v === undefined || v === null ? fallback : v; }
  function learning() { return !isGuest() && setting('wellyLearn', true) !== false; }
  function calledName() { return WellyWords.name(told()) || profile().name || (opts ? opts.name() : ''); }

  /** Where this profile's Welly thinks: what the manager chose, never Online for Guest (WellyWords.where). */
  function brainKind() {
    return WellyWords.where(setting('wellyWhere', ''), profile().role, !!CONFIG.ollamaUrl, !!Prefs.geminiKey());
  }

  var VOICES = {warm: 'be warm and kind', witty: 'be witty and playful', brief: 'be as brief as you can: a few words', calm: 'be calm and gentle, no jokes'};

  /** A line they told Welly, as Settings and "what do you remember" show it. */
  function toldName(t) {
    if (t.guess && t.like > 0) return trf('You seem to like {thing}', {thing: t.text});
    if (t.guess && t.like < 0) return trf('You don’t seem to like {thing}', {thing: t.text});
    if (t.kind === 'name') return trf('Call me {name}', {name: t.text});
    return t.like > 0 ? trf('I like {thing}', {thing: t.text}) : t.like < 0 ? trf('I don’t like {thing}', {thing: t.text}) : t.text;
  }

  /** "I hate horror", "call me Max", "forget that", "stop learning": done here, whatever a brain makes of it. */
  function personalReply(c) {
    var list = told(), a = c.args, i, names = [];
    if (c.tool === 'remember') {
      var no = WellyWords.tell(list, a.kind, a.about, a.like || 0, Date.now());
      if (no === 'secret') return tr('I don’t keep things like that. It’s safer.');
      if (no === 'full') return tr('My memory is full. Ask me to forget something first.');
      saveTold(list);
      return tr('I’ll remember that.');
    }
    if (c.tool === 'forget') {
      if (a.all) return tr('To forget everything, use Settings › Welly › Clear Welly’s Memory.');
      var gone = WellyWords.forget(list, a.what), w = setting('wellyWrong', []).slice();
      saveTold(list);
      for (i = 0; i < gone.length; i++) w.push(WellyWords.mark(gone[i].text));   // nor picked up again from this chat
      if (store()) store().set('wellyWrong', w.slice(-200));
      return gone.length ? tr('Forgotten. It never happened.') : tr('There’s nothing to forget yet.');
    }
    if (c.tool === 'learning') {
      var st = store();
      if (st && !isGuest()) st.set('wellyLearn', !!a.on);
      return a.on ? tr('I’m learning from what you watch again.') : tr('I’ve stopped learning from what you watch.');
    }
    for (i = 0; i < list.length; i++) names.push(toldName(list[i]));
    return names.length ? trf('Here’s what I remember: {things}.', {things: names.join('; ')}) : tr('Nothing yet. Tell me what you like.');
  }

  /** Without a brain (On This TV, or none answered): the plain requests this version can do, else what it can't. */
  function plain(text, c, list, done) {
    if (!c) {
      done(WellyWords.googleTvOnly(text) ? tr('That’s only on Google TV for now.') : tr('I didn’t catch that. Try “open Netflix”, “weather” or “NBA scores”.'), false);
      return;
    }
    var a = c.args;
    if (c.tool === 'launch_app') { done(opts.launch(a.name || '') ? tr('Done.') : tr('That app isn’t on this TV.'), true); return; }
    if (c.tool === 'weather') {
      var w = weatherNow(list);
      done(w.error ? tr('That didn’t work.') : trf('{temp}, {sky}.', {temp: w.now, sky: w.condition}), !w.error);
      return;
    }
    if (c.tool === 'scores') { scores(a.league, list, function (r) { done(r.error ? tr('That didn’t work.') : tr('Here are the scores.'), !r.error); }); return; }
    if (c.tool === 'whats_on') { whatsOn(list, function (r) { done(r.error ? tr('That didn’t work.') : tr('Here’s what’s on tonight.'), !r.error); }); return; }
    if (c.tool === 'lights') { var l = lights({room: a.room, fixture: a.fixture, on: a.on, said: true}, list); done(l.say || (l.error ? tr('That didn’t work.') : tr('Done.')), !l.error); return; }
    var cw = continueWatching();
    for (var k = 0; k < cw.cards.length; k++) list.push(cw.cards[k]);
    done(cw.reply, cw.cards.length > 0);
  }

  /** When it was opened, for the card: "12 min ago", "3 h ago", else the weekday. */
  function since(at) {
    var d = Date.now() - at;
    if (d < 3600000) return trf('{n} min ago', {n: minutes(d)});
    if (d < 86400000) return trf('{n} h ago', {n: Math.max(1, Math.round(d / 3600000))});
    return window.Data && Data.weekday ? Data.weekday(at) : '';
  }

  /** A log entry's sample pick (preview art), by TMDB id or title. */
  function pickOf(e) {
    var picks = window.PREVIEW_PICKS || [];
    for (var i = 0; i < picks.length; i++) if ((e.tmdb && picks[i].id === e.tmdb) || picks[i].title === e.title) return picks[i];
    return null;
  }

  /** "41 min left", "65% watched", or "Opened 3 h ago". */
  function progressLine(e) {
    if (e.dur > 0 && e.pos > 0) {
      var left = e.dur - e.pos;
      if (left > 60000 && e.pos / e.dur < 0.95) return trf('{n} min left', {n: minutes(left)});
      return trf('{p}% watched', {p: Math.round(100 * Math.min(1, e.pos / e.dur))});
    }
    return trf('Opened {when}', {when: since(e.at)});
  }

  /** Continue watching: a line in Welly's voice about the newest entry, and a card for each of the last six. */
  function continueWatching() {
    if (isGuest()) return {reply: tr('Guest Mode: no history here, so watch whatever guilty pleasure you want.'), cards: [], titles: []};
    var log = watchLog(), list = [], titles = [];
    if (!log.length) return {reply: tr('Nothing yet. Open something and I’ll keep your place.'), cards: [], titles: []};
    for (var i = 0; i < log.length && i < 6; i++) {
      var e = log[i];
      list.push({type: 'watch', entry: e, pickData: pickOf(e)});
      titles.push({title: e.title, app: e.app, minutesIn: e.pos ? minutes(e.pos) : 0, minutesLeft: e.dur && e.pos ? minutes(e.dur - e.pos) : 0, opened: since(e.at)});
    }
    var top = log[0], reply;
    if (top.dur > 0 && top.pos > 0 && top.pos / top.dur >= 0.9) reply = trf('{title}: {n} minutes left. You’re so close, finish it.', {title: top.title, n: minutes(top.dur - top.pos)});
    else if (top.pos > 0) reply = trf('You were {n} minutes into {title}. Bold of you to stop there.', {n: minutes(top.pos), title: top.title});
    else reply = trf('Last thing you opened was {title} on {app}. Want back in?', {title: top.title, app: top.app});
    return {reply: reply, cards: list, titles: titles};
  }

  /** Words that mean "continue watching" (and the "What am I watching?" pill). */
  var CONTINUE = /what am i watching|continue watching|pick up where|where i left off|resume|keep watching/i;
  var REMIND = /\bremind(er)?s?\b/i;   // reminders need the Google TV's alarm and pop-up: the web app says so
  function lerp(a, b, t) { return a + (b - a) * t; }
  function clamp01(v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
  function opacity(node, a) { node.style.opacity = a > 0.999 ? '' : String(Math.round(a * 1000) / 1000); }

  // MARK: - Layout

  function build() {
    root.innerHTML = '';
    els.orb = el('canvas', 'orb', root);
    els.orb.width = ORB_SIZE;
    els.orb.height = ORB_SIZE;
    orbCtx = els.orb.getContext && els.orb.getContext('2d');
    pointer(els.orb, 'bot', 0);
    grads = null;
    // The lines under the orb: each a pair of slots, so a change crossfades.
    els.lines = el('div', 'lines', root);
    els.centre = [el('div', 'centre', els.lines), el('div', 'centre', els.lines)];
    els.below = [el('div', 'below', els.lines), el('div', 'below', els.lines)];
    els.centreAt = 0;
    els.belowAt = 0;
    var col = el('div', 'col', root);
    els.who = el('div', 'who', root);
    els.exchange = el('div', 'exchange', col);
    els.you = el('div', 'you', els.exchange);
    els.reply = el('div', 'reply', els.exchange);
    els.cards = el('div', 'cards', root);
    els.pillsBox = el('div', 'pills', root);
    els.pills = el('div', 'strip', els.pillsBox);
    els.ask = el('div', 'ask', root);
    el('div', 'edge', els.ask);
    var fill = el('div', 'fill', els.ask);
    els.mic = el('div', 'mic', fill);
    sym('mic', els.mic, 30);
    els.field = el('input', 'field', fill);
    els.field.type = 'text';
    // The placeholder as two lines that crossfade ("Ask Welly…" ↔ "Listening…").
    els.phAsk = el('div', 'ph on', fill, tr('Ask Welly…'));
    els.phListen = el('div', 'ph', fill, tr('Listening…'));
    els.field.oninput = function () { placeholders(); };
    els.fly = el('div', 'flypill', root);
    els.flyBg = el('div', 'bg', els.fly);
    els.flyText = el('div', 't', els.fly);
    pills = [];
    pillFocus = [];
    cityWords();
    for (var i = 0; i < P.pills.length; i++) {
      var p = P.pills[i], b = el('div', 'pill', els.pills, PROMPTS[p.id] || p.prompt);
      pills.push({node: b, data: p});
      pillFocus.push(Motion.spring(S.SNAPPY_FOCUS, 0));
      pointer(b, 'pills', i);
    }
    pointer(els.mic, 'input', 0);
    pointer(els.field, 'input', 1);
    renderWho();
    greet();
    Motion.tick(frame);
  }

  function pointer(node, r, i) {
    node.onmouseover = function () { if (!focused) return; row = r; index = i; paint(); };
    node.onclick = function () { row = r; index = i; paint(); Welly.ok(); };
  }

  /** The weather chip and status line say the City set in Settings (its part before a comma). */
  function cityWords() {
    var city = (window.Prefs && Prefs.city ? Prefs.city() || '' : '').split(',')[0].replace(/^\s+|\s+$/g, '');
    PROMPTS.weather = city ? trf('{city} weather', {city: city}) : tr('Weather');
    STATUS.weather = city ? trf('Checking {city} skies…', {city: city}) : tr('Checking the skies…');
    for (var i = 0; pills && i < pills.length; i++) {   // a City changed in Settings since the chips were built
      if (pills[i].data.id === 'weather' && pills[i].node.textContent !== PROMPTS.weather) pills[i].node.textContent = PROMPTS.weather;
    }
  }

  function renderWho() {
    var line = 'Welly  ·  ' + (MOODS[mood] || mood);   // Guest Mode is the hint's line, under it
    if (preview()) line += '  ·  ' + tr('Preview');
    els.who.textContent = line;
    els.whoW = els.who.offsetWidth || 300;
  }

  function placeholders() {
    var typed = !!els.field.value;
    setClass(els.phAsk, 'on', !typed && !listening);
    setClass(els.phListen, 'on', !typed && listening);
  }

  /** Back to the start: the orb centre stage, the greeting, no exchange. */
  function greet() {
    userWords = '';
    els.you.textContent = '';
    els.reply.textContent = '';
    words = [];
    shownWords = 0;
    setCards([]);
    dock.set(0);
    lines();
  }

  /** What the two lines under the orb say now; a change crossfades (a short CSS fade between two slots). */
  function lines() {
    var c, b = '', big = false;
    if (listening) c = (els.field.value || '') || tr('Listening…');
    else if (thinkingNow) { c = userWords; b = els.status || STATUS.other; }
    else if (!userWords) {
      c = trf('Hey {name}.', {name: calledName()});
      big = true;
      b = isGuest() ? tr('Guest Mode · nothing is saved') : tr('Ask me anything, or pick one below.');
    }
    else c = userWords;
    swap(els.centre, 'centreAt', c, big);
    swap(els.below, 'belowAt', b, false);
  }

  function swap(slots, at, text, big) {
    var cur = slots[els[at]];
    if (cur.textContent === text && hasClass(cur, 'big') === big) return;
    var next = slots[1 - els[at]];
    next.textContent = text;
    setClass(next, 'big', big);
    setClass(cur, 'on', false);
    setClass(next, 'on', !!text);
    els[at] = 1 - els[at];
  }

  // MARK: - Focus

  function rows() {
    var out = ['bot'];
    if (cards.length) out.push('cards');
    out.push('pills', 'input');
    return out;
  }

  function size(r) { return r === 'bot' ? 1 : r === 'cards' ? cards.length : r === 'pills' ? pills.length : 2; }

  function paint() {
    cityWords();
    var i;
    for (i = 0; i < cardFocus.length; i++) cardFocus[i].set(focused && row === 'cards' && index === i ? 1 : 0);
    for (i = 0; i < pills.length; i++) {
      var on = focused && row === 'pills' && index === i;
      setOn(pills[i].node, on);
      pillFocus[i].set(on ? 1 : 0);
    }
    var list = els.cards.children;
    for (i = 0; i < list.length; i++) setOn(list[i], focused && row === 'cards' && index === i);
    setOn(els.mic, focused && row === 'input' && index === 0);
    setOn(els.ask, focused && row === 'input' && index === 1);
    askFocus.set(focused && row === 'input' && index === 1 ? 1 : 0);
    setOn(els.orb, focused && row === 'bot');
    // The pills scroll only as far as it takes to show the focused one, as a tvOS row does.
    if (row === 'pills' && pills[index]) {
      var left = pills[index].node.offsetLeft, width = pills[index].node.offsetWidth, x = pillScroll.to;
      if (left - x < 0) x = left;
      else if (left + width - x > 1180) x = left + width - 1180;
      pillScroll.set(x);
    }
    setClass(els.pillsBox, 'more-l', pillScroll.to > 0);
    setClass(els.pillsBox, 'more-r', els.pills.offsetWidth - pillScroll.to > 1190);
    Motion.kick();
  }

  function setOn(node, on) { setClass(node, 'focus', on); }

  function hasClass(node, name) { return (' ' + node.className + ' ').indexOf(' ' + name + ' ') >= 0; }

  function setClass(node, name, on) {
    var c = ' ' + node.className + ' ', has = c.indexOf(' ' + name + ' ') >= 0;
    if (on && !has) node.className += ' ' + name;
    else if (!on && has) node.className = c.replace(' ' + name + ' ', ' ').replace(/^\s+|\s+$/g, '');
  }

  /** No neighbour that way: a short rubber-band tug of the focused thing. */
  function bump(dir, alongX) {
    if (Motion.instant) return;
    nudgeX = alongX;
    nudge.impulse(dir * Motion.BUMP_VELOCITY);
  }

  // MARK: - Cards (plain fills, one focus lift; they rise out of the orb)

  function setCards(list) {
    cards = list;
    els.cards.innerHTML = '';
    cardFocus = [];
    cardTilt = [];
    cardEnter = [];
    enterAt = [];
    for (var i = 0; i < list.length; i++) {
      drawCard(list[i], i);
      cardFocus.push(Motion.spring(S.SNAPPY_FOCUS, 0));
      cardTilt.push(Motion.spring(S.TILT, 0).deg());
      cardEnter.push(Motion.spring(S.CARD_ENTER, Motion.instant ? 1 : 0));
      enterAt.push(seconds + 0.16 + i * CARD_STAGGER);   // once the orb is on its way to the header
    }
    if (row === 'cards' && !list.length) { row = 'pills'; index = 0; }
    if (row === 'cards') index = Math.min(index, list.length - 1);
    Motion.kick();
  }

  function pickFor(id) {
    var picks = window.PREVIEW_PICKS || [];
    for (var i = 0; i < picks.length; i++) if (picks[i].backdrop.indexOf('/' + id + '.') >= 0) return picks[i];
    return null;
  }

  function drawCard(c, i) {
    var box = el('div', 'card ' + c.type, els.cards);
    box.style.opacity = '0';
    pointer(box, 'cards', i);
    if (c.type === 'watch') {
      var e = c.entry, pk = c.pickData;
      box.className = 'card media watch';
      if (pk) {
        box.style.backgroundImage = 'url(' + pk.backdrop + ')';
      } else {
        box.className += ' plain';
        el('div', 'app', box, e.app || '');
      }
      el('div', 'scrim', box);
      el('div', 't', box, e.title || e.app);
      el('div', 'm', box, [e.app, progressLine(e)].filter(Boolean).join('  ·  '));
      if (e.dur > 0 && e.pos > 0) {
        var bar = el('div', 'bar', box), fillBar = el('div', 'fill', bar);
        fillBar.style.width = Math.round(100 * Math.min(1, e.pos / e.dur)) + '%';
      }
    } else if (c.type === 'media') {
      var p = c.pickData || pickFor(c.pick);
      if (!p) return;
      box.style.backgroundImage = 'url(' + p.backdrop + ')';
      el('div', 'scrim', box);
      el('div', 't', box, p.title);
      el('div', 'm', box, [p.year, p.meta].filter(Boolean).join('  ·  '));
      c.pickData = p;
    } else if (c.type === 'score') {
      el('div', 'league', box, c.league);
      team(box, c.away, c.awayScore, c.awayScore > c.homeScore);
      team(box, c.home, c.homeScore, c.homeScore > c.awayScore);
      el('div', 'status', box, c.status);
    } else if (c.type === 'weather') {
      el('div', 'place', box, c.place);
      var now = el('div', 'now', box);
      sym(symbolFor(c.code, true), now, 54);
      el('span', 'temp', now, c.temp + '°');
      el('div', 'range', box, trf('H:{max}', {max: c.high + '°'}) + '  ' + trf('L:{min}', {min: c.low + '°'}));
      var hours = el('div', 'hours', box);
      for (var h = 0; c.hours && h < c.hours.length && h < 4; h++) {
        var cell = el('div', 'hour', hours);
        el('div', 'at', cell, c.hours[h][0]);
        sym(symbolFor(c.hours[h][1], false), cell, 28);
        el('div', 'd', cell, c.hours[h][2] + '°');
      }
    } else if (c.type === 'schedule') {
      for (var s = 0; s < c.items.length && s < 5; s++) {
        var line = el('div', 'line', box);
        el('span', 'at', line, c.items[s][0]);
        el('span', 'show', line, c.items[s][1]);
        el('span', 'net', line, c.items[s][2]);
      }
    } else if (c.type === 'home') {
      var on = window.House ? House.state(c.fixture) : c.on;
      box.className += on ? ' lit' : '';
      el('div', 'bulb', box);
      el('div', 'room', box, window.House ? House.roomOf(c.fixture) : c.fixture);
      el('div', 'fix', box, window.House ? House.fixtureName(c.fixture) : '');
      el('div', 'state', box, on ? tr('On') : tr('Off'));
    }
  }

  /** A home card flips with its light (OK on it): its state changes in place, no new entrance. */
  function refreshHomeCard(i) {
    var c = cards[i], box = els.cards.children[i];
    if (!c || !box || c.type !== 'home') return;
    var on = window.House ? House.state(c.fixture) : c.on;
    setClass(box, 'lit', on);
    var st = box.querySelector('.state');
    if (st) st.textContent = on ? tr('On') : tr('Off');
  }

  function team(box, name, score, ahead) {
    var line = el('div', 'team' + (ahead ? ' ahead' : ''), box);
    el('span', 'name', line, name);
    el('span', 'score', line, String(score));
  }

  function symbolFor(code, day) {
    if (window.Data && Data.symbol) return Data.symbol(code, day);
    return day ? 'sunny' : 'clear_night';
  }

  // MARK: - Answers

  function say(you, reply, newMood, list) {
    thinkingNow = false;
    think.set(0);
    userWords = you || userWords;
    els.you.textContent = userWords;
    if (newMood) { mood = newMood; renderWho(); }
    // The reply, word by word (OK shows it all); with motion off, at once.
    words = (reply || '').split(/\s+/);
    revealAt = seconds;
    shownWords = Motion.instant ? words.length : 0;
    els.reply.textContent = Motion.instant ? reply : '';
    setCards(list || []);
    dock.set(1);
    if(newMood==='Smug')emote('wink','malicieux');
    else if(newMood==='Embarrassed')emote('egg','triste');
    else if(newMood==='Sleepy')emote('sleep','endormi');
    else emote('notify',newMood==='Curious'?'curieux':'content');
    lines();
    paint();
  }

  function thinking(you) {
    thinkingNow = true;
    userWords = you;
    think.set(1);
    dock.set(0);   // the orb comes back centre stage to think
    workStep=0;emote('thinking','concentre');
    lines();
    paint();
  }

  /** The thinking line follows the tool at work (a pill's tool in the preview). */
  function status(tool) {
    cityWords();
    els.status = STATUS[TOOL_STATUS[tool] || 'other'];
    if (thinkingNow) lines();
  }

  /** The pressed pill flies up to the line under the orb and becomes the question there. */
  function flyUp(i) {
    var node = pills[i].node;
    if (Motion.instant || !node) return;
    // Where the pill is on the stage: the row's box, its strip, the pill, minus the row's scroll.
    flyFrom = {x: 352 + 18 + node.offsetLeft - pillScroll.x, y: 832 + 13, w: node.offsetWidth, h: node.offsetHeight};
    els.flyText.textContent = node.textContent;
    els.fly.style.width = flyFrom.w + 'px';
    els.fly.style.height = flyFrom.h + 'px';
    flying = true;
    fly.snap(0).set(1);
    layout();   // in place at once, before it shows
    setClass(els.fly, 'on', true);
  }

  /** What the preview says to a pill (or to typed words that match one). */
  function previewAnswer(text) {
    var t = text.toLowerCase(), best = null;
    for (var i = 0; i < P.pills.length; i++) {
      var p = P.pills[i];
      if ((PROMPTS[p.id] || '').toLowerCase() === t || p.prompt.toLowerCase() === t) best = p;
    }
    if (!best) {
      var words2 = {watching: /watch(ing)?\b|playing/, 'movie-mode': /movie/, scores: /score|game|knicks|jets/,
        weather: /weather|cold|rain|warm/, tonight: /tonight|on tv|schedule/, roast: /roast|watchlist/};
      for (i = 0; i < P.pills.length; i++) if (words2[P.pills[i].id] && words2[P.pills[i].id].test(t)) best = P.pills[i];
    }
    return best;
  }

  function ask(text) {
    text = (text || '').replace(/^\s+|\s+$/g, '');
    if (!text || busy) return;
    busy = true;
    if (CONTINUE.test(text)) {   // the profile's own list, straight from the watch log: no brain needed
      els.status = STATUS.titles;
      thinking(text);
      setTimeout(function () {
        busy = false;
        var cw = continueWatching();
        remember(text, cw.reply);
        say(text, cw.reply, isGuest() ? 'Curious' : cw.cards.length ? 'Smug' : 'Curious', cw.cards);
      }, Motion.instant ? 0 : 700);
      return;
    }
    if (REMIND.test(text)) {
      els.status = STATUS.other;
      thinking(text);
      setTimeout(function () {
        busy = false;
        var r = tr('Reminders are only on Google TV for now: there I can pop one up over any app.');
        remember(text, r);
        say(text, r, 'Curious', []);
      }, Motion.instant ? 0 : 700);
      return;
    }
    var said = WellyWords.parse(text), kept = WellyWords.personal(said) ? personalReply(said) : null;
    // Kept on the TV first. "I love Ghibli" then goes to the brain, which answers as a person would; "forget that" or a password never does.
    if (kept !== null && (preview() || !brains().length || !WellyWords.chat(said) || kept !== tr('I’ll remember that.'))) {
      els.status = STATUS.other;
      thinking(text);
      setTimeout(function () {
        busy = false;
        say(text, kept, 'Smug', []);
      }, Motion.instant ? 0 : 500);
      return;
    }
    var guess = preview() ? previewAnswer(text) : null;
    cityWords();
    els.status = STATUS[TOOL_STATUS[guess ? PILL_TOOL[guess.id] : ''] || 'other'];
    thinking(text);
    if (!preview() && !brains().length) {   // On This TV, or nothing set up: the plain requests
      var cardsNow = [];
      plain(text, said, cardsNow, function (reply, ok) {
        setTimeout(function () {
          busy = false;
          remember(text, reply);
          say(text, reply, ok ? (cardsNow.length ? 'Smug' : 'Curious') : 'Embarrassed', cardsNow);
        }, Motion.instant ? 0 : 500);
      });
      return;
    }
    if (preview()) {
      setTimeout(function () {
        busy = false;
        var p = guess;
        if (!p) {
          say(text, tr('In Preview I can only answer the questions below.'), 'Embarrassed');
          return;
        }
        say(text, p.reply, p.mood, p.cards.slice());
      }, 1300);
      return;
    }
    converse(text, function (reply, list, ok) {
      if (reply === null && kept !== null) {
        busy = false;
        say(text, kept, 'Smug', []);
        return;
      }
      if (reply === null) {   // no brain answered: what this TV can do alone
        var cardsNow = [];
        plain(text, said, cardsNow, function (r, done) {
          busy = false;
          if (!said && !WellyWords.googleTvOnly(text)) r = tr('I can’t reach my brain right now. Check the TV’s internet and try again.');
          remember(text, r);
          say(text, r, done ? 'Curious' : 'Embarrassed', cardsNow);
        });
        return;
      }
      busy = false;
      say(text, reply, ok ? (list.length ? 'Smug' : 'Curious') : 'Embarrassed', list);
    });
  }

  // MARK: - Frames (motion.js runs this every frame while anything moves, or while the orb shows)

  function frame(dt, now) {
    if (!root) return false;
    var step = Math.min(dt, 1 / 30), moving = false, i;
    seconds += step;
    bot.setReducedMotion(Motion.instant);
    var lookYaw = row === 'cards' ? -18 + index * 7 : row === 'pills' ? -24 + index * 9 : row === 'input' ? (index ? 16 : -12) : 0;
    var lookPitch = row === 'bot' ? 2 : row === 'cards' ? -5 : 13;
    bot.setLook(lookYaw, lookPitch, focused ? 1 : 0, 0, seconds);
    if (thinkingNow && seconds - botStateAt > 0.85) {
      workStep=(workStep+1)%workMontage.length;emote(workMontage[workStep][0],workMontage[workStep][1]);
    } else if (montageAt >= 0 && seconds - botStateAt > 1.05) {
      montageAt = (montageAt + 1) % montage.length;
      emote(montage[montageAt][0],montage[montageAt][1]);
    } else if (!thinkingNow && !listening && montageAt < 0 && bot.state === 'idle') {
      var idleSlot=Math.floor(seconds/7)%3;
      if(idleSlot!==idleExpression){idleExpression=idleSlot;bot.setExpression(['attentif','curieux','malicieux'][idleSlot],seconds);}
    }
    // Targets change here by assignment, not set(): set() kicks the loop, and a kick from inside a tick would start a
    // second loop (motion.js).
    if (press.to === 1 && seconds - pressAt > 0.09) press.to = 0;   // the squish, then back (OK has no key-up here)
    for (i = 0; i < everySpring.length; i++) if (everySpring[i].step(dt)) moving = true;
    for (i = 0; i < pillFocus.length; i++) if (pillFocus[i].step(dt)) moving = true;
    for (i = 0; i < cards.length; i++) {
      if (cardEnter[i].to === 0 && seconds >= enterAt[i]) cardEnter[i].to = 1;
      if (cardEnter[i].to === 0) moving = true;
      if (cardFocus[i].step(dt)) moving = true;
      if (cardTilt[i].step(dt)) moving = true;
      if (cardEnter[i].step(dt)) moving = true;
    }
    if (flying) {
      fly.step(dt);
      if (fly.x > 0.995 && fly.settled()) { flying = false; setClass(els.fly, 'on', false); }
      moving = true;
    }
    // The reply, word by word; Welly "speaks" while it shows.
    if (shownWords < words.length) {
      var n = Math.min(words.length, Math.floor((seconds - revealAt) * WORDS_PER_SECOND));
      if (n !== shownWords) { shownWords = n; els.reply.textContent = words.slice(0, n).join(' '); }
      moving = true;
    }
    speak.to = shownWords < words.length ? 1 : 0;
    // Browsers give no mic level: a speaking cadence stands in for it while listening.
    level.to = listening ? 0.35 + 0.3 * Math.sin(seconds * 9) * Math.sin(seconds * 2.3) + 0.2 * Math.sin(seconds * 17) : 0;
    var speed = 1 + 2.5 * think.x + 1.2 * listenS.x;
    orbPhase += step * speed;
    ringPhase += step * (0.7 + 1.6 * clamp01(level.x));
    nodeAngle += step * (2 * Math.PI / 1.6) * think.x;
    layout();
    var alive = shown && !Motion.instant;
    if (alive || !orbDrawn) drawBot();
    return moving || alive || listening || thinkingNow;
  }

  function emote(state, expression) {
    if (WellyBot.STATES.indexOf(state) < 0) return false;
    bot.setState(state, seconds);
    if(expression)bot.setExpression(expression,seconds);
    botStateAt = seconds;
    orbDrawn = false;
    Motion.kick();
    return true;
  }

  /** Every spring onto the page: the orb's place, the lines, the exchange, the cards, the pills, the capsule. */
  function layout() {
    var d = clamp01(dock.x), i;
    var breath = Motion.instant ? 0 : 0.015 * Math.sin(seconds * 2 * Math.PI / 4);
    var pulse = Motion.instant ? 0 : 0.045 * Math.sin(seconds * 2 * Math.PI / 0.8) * think.x + 0.05 * Math.abs(Math.sin(seconds * 2 * Math.PI * 3.5)) * speak.x;
    // The canvas draws the listening growth itself; docking, breath and pulses scale it.
    var sc = lerp(ORB_R, DOCK_R, d) / ORB_R * (1 + breath + pulse);
    orbX = lerp(MID, DOCK_X, d);
    orbY = lerp(ORB_Y, DOCK_Y, d);
    Motion.transform(els.orb, 'translate(' + (orbX - ORB_SIZE / 2) + 'px,' + (orbY - ORB_SIZE / 2) + 'px) scale(' + sc + ')');
    // "Welly · mood": centred under the greeting, then beside the small orb.
    var fx = MID - els.whoW / 2 - WHO_DOCK_LEFT, fy = WHO_FRESH_TOP - WHO_DOCK_TOP;
    Motion.transform(els.who, 'translate(' + ((1 - d) * fx) + 'px,' + ((1 - d) * fy) + 'px)');
    opacity(els.lines, 1 - d);
    opacity(els.exchange, d);
    els.lines.style.visibility = d > 0.995 ? 'hidden' : '';
    // While a pill flies up, the line it becomes waits for it.
    opacity(els.centre[els.centreAt], flying ? Math.pow(clamp01(fly.x), 3) : 1);
    // Cards: out of the orb's centre (small) to their places, rising the last 28 px.
    var list = els.cards.children;
    for (i = 0; i < list.length && i < cards.length; i++) {
      var box = list[i], p = Math.max(0, cardEnter[i].x), pe = Math.min(1, p), mine = focused && row === 'cards' && index === i;
      var sx = CARDS_LEFT + box.offsetLeft + box.offsetWidth / 2, sy = CARDS_TOP + CARD_H / 2;
      var tx = lerp(orbX - sx, 0, pe) + (mine && nudgeX ? Motion.rubber(nudge.x) : 0), ty = lerp(orbY - sy, 0, pe) + 28 * (1 - pe);
      var s = (lerp(0.35, 0.94, pe) + 0.06 * clamp01((cardEnter[i].x - 0.8) / 0.2) * pe) * (1 + 0.10 * cardFocus[i].x) * (mine ? 1 - 0.065 * press.x : 1);
      var tilt = cardTilt[i].x;
      Motion.transform(box, 'translate(' + tx + 'px,' + ty + 'px) scale(' + s + ')' + (Math.abs(tilt) > 0.01 ? ' perspective(900px) rotateY(' + (-tilt) + 'deg)' : ''));
      opacity(box, d * clamp01(p * 1.6));
    }
    // Pills: focus, the press squish and the dead-end tug; the row's scroll.
    Motion.transform(els.pills, 'translateX(' + (-pillScroll.x) + 'px)');
    for (i = 0; i < pills.length; i++) {
      var on = focused && row === 'pills' && index === i, ps = (1 + 0.06 * pillFocus[i].x) * (on ? 1 - 0.065 * press.x : 1);
      Motion.transform(pills[i].node, (on && nudgeX ? 'translateX(' + Motion.rubber(nudge.x) + 'px) ' : '') + 'scale(' + ps + ')');
    }
    var inRow = focused && row === 'input', as = (1 + 0.02 * askFocus.x) * (inRow ? 1 - 0.03 * press.x : 1);
    var nx = inRow && nudgeX ? Motion.rubber(nudge.x) : 0, ny = inRow && !nudgeX ? Motion.rubber(nudge.x) : 0;
    Motion.transform(els.ask, 'translate(' + nx + 'px,' + ny + 'px) scale(' + as + ')');
    if (flying && flyFrom) {
      var fp = clamp01(fly.x), w = flyFrom.w, h = flyFrom.h;
      var cx = lerp(flyFrom.x + w / 2, MID, fp), cy = lerp(flyFrom.y + h / 2, CENTRE_TOP + 35, fp) - 40 * Math.sin(Math.PI * fp);
      Motion.transform(els.fly, 'translate(' + (cx - w / 2) + 'px,' + (cy - h / 2) + 'px)');
      opacity(els.flyBg, 1 - clamp01(fp / 0.7));
      Motion.transform(els.flyText, 'scale(' + lerp(1, 34 / 26, fp) + ')');
      var ink = Math.round(lerp(28, 255, fp));
      els.flyText.style.color = 'rgba(' + ink + ',' + ink + ',' + Math.round(lerp(30, 255, fp)) + ',' + (1 - clamp01((fp - 0.85) / 0.15)) + ')';
    }
  }

  // MARK: - The orb (a canvas: an aurora in a dark glass sphere, a colour rim, rings, thinking nodes)

  function gradients(c) {
    var g = {blobs: []}, i;
    g.halo = c.createRadialGradient(0, 0, 0, 0, 0, 1);
    g.halo.addColorStop(0, 'rgba(191,90,242,0.6)');
    g.halo.addColorStop(0.55, 'rgba(10,132,255,0.25)');
    g.halo.addColorStop(1, 'rgba(10,132,255,0)');
    for (i = 0; i < BLOB.length; i++) {
      var b = c.createRadialGradient(0, 0, 0, 0, 0, 1);
      b.addColorStop(0, 'rgba(' + BLOB[i] + ',0.9)');
      b.addColorStop(0.5, 'rgba(' + BLOB[i] + ',0.35)');
      b.addColorStop(1, 'rgba(' + BLOB[i] + ',0)');
      g.blobs.push(b);
    }
    g.spec = c.createRadialGradient(0, 0, 0, 0, 0, 1);
    g.spec.addColorStop(0, 'rgba(255,255,255,0.55)');
    g.spec.addColorStop(1, 'rgba(255,255,255,0)');
    g.node = c.createRadialGradient(0, 0, 0, 0, 0, 1);
    g.node.addColorStop(0, 'rgba(255,255,255,1)');
    g.node.addColorStop(0.35, 'rgba(255,255,255,0.5)');
    g.node.addColorStop(1, 'rgba(255,255,255,0)');
    return g;
  }

  function circle(c, x, y, r) { c.beginPath(); c.arc(x, y, r, 0, 2 * Math.PI); }

  /** Drawn at the full centre-stage size (the canvas is scaled down when docked), in its own px. */
  function drawOrb() {
    var c = orbCtx;
    if (!c) return;
    if (!grads) grads = gradients(c);
    orbDrawn = true;
    var lv = listenS.x, tv = think.x, R = ORB_R * (1 + 0.18 * lv), i;
    c.setTransform(1, 0, 0, 1, 0, 0);
    c.clearRect(0, 0, ORB_SIZE, ORB_SIZE);
    c.setTransform(1, 0, 0, 1, ORB_SIZE / 2, ORB_SIZE / 2);
    // The halo, wider while listening.
    var hr = R * (1.7 + 0.3 * lv);
    c.save();
    c.scale(hr, hr);
    c.globalAlpha = 0.55 + 0.35 * lv;
    c.fillStyle = grads.halo;
    circle(c, 0, 0, 1);
    c.fill();
    c.restore();
    c.globalAlpha = 1;
    // Rings that follow the voice.
    if (lv > 0.01) {
      c.lineWidth = 2;
      for (i = 0; i < 3; i++) {
        var f = (ringPhase + i / 3) % 1, lvl = clamp01(level.x);
        c.strokeStyle = 'rgba(' + (i === 1 ? '191,90,242' : '100,210,255') + ',' + ((1 - f) * 0.55 * lv * (0.35 + 0.65 * lvl)) + ')';
        circle(c, 0, 0, R * (1.05 + f * (0.35 + 0.5 * lvl)));
        c.stroke();
      }
    }
    // The sphere: dark glass, the aurora inside.
    c.fillStyle = 'rgba(18,20,32,0.94)';
    circle(c, 0, 0, R);
    c.fill();
    c.save();
    circle(c, 0, 0, R);
    c.clip();
    for (i = 0; i < grads.blobs.length; i++) {
      var a = orbPhase * (0.9 + 0.25 * i) + i * 1.7;
      var bx = 0.42 * Math.sin(a), by = 0.42 * Math.cos(a * 0.8 + i), br = 0.78 + 0.12 * Math.sin(a * 1.3 + i);
      c.save();
      c.translate(bx * R, by * R);
      c.scale(br * R, br * R);
      c.globalAlpha = 0.75 + 0.25 * lv;
      c.fillStyle = grads.blobs[i];
      circle(c, 0, 0, 1);
      c.fill();
      c.restore();
    }
    c.restore();
    c.globalAlpha = 1;
    // The glass highlight, top left.
    c.save();
    c.translate(-0.34 * R, -0.42 * R);
    c.scale(0.5 * R, 0.42 * R);
    c.fillStyle = grads.spec;
    circle(c, 0, 0, 1);
    c.fill();
    c.restore();
    // The rim: six colour arcs, turning; sharper and brighter while listening.
    var turn = seconds * (40 + 100 * lv) * Math.PI / 180;
    c.lineWidth = 1.5 + 2.5 * lv;
    c.globalAlpha = 0.35 + 0.65 * lv;
    for (i = 0; i < 6; i++) {
      c.strokeStyle = RIM[i];
      c.beginPath();
      c.arc(0, 0, R, turn + i * Math.PI / 3, turn + (i + 1) * Math.PI / 3 + 0.02);
      c.stroke();
    }
    c.globalAlpha = 1;
    // Thinking: three specular nodes orbiting.
    if (tv > 0.01) {
      for (i = 0; i < 3; i++) {
        var na = nodeAngle + i * 2 * Math.PI / 3, nr = Math.max(4, R * 0.09);
        c.save();
        c.translate(R * 1.12 * Math.cos(na), R * 1.12 * Math.sin(na));
        c.scale(nr, nr);
        c.globalAlpha = tv;
        c.fillStyle = grads.node;
        circle(c, 0, 0, 1);
        c.fill();
        c.restore();
      }
      c.globalAlpha = 1;
    }
  }

  /** Permanent measured pebble silhouette with solid projected eyes clipped to its contour (WellyBot.draw). */
  function drawBot() {
    var c=orbCtx,i,a,r,x,y,lv=listenS.x,R=ORB_R*(1+.18*lv),f=bot.sample(seconds,botFrame);
    if(!c)return;orbDrawn=true;c.setTransform(1,0,0,1,0,0);c.clearRect(0,0,ORB_SIZE,ORB_SIZE);
    c.setTransform(1,0,0,1,ORB_SIZE/2,ORB_SIZE/2);c.save();c.scale(R,R);WellyBot.draw(c,f,seconds);c.restore();
  }

  // MARK: - The brains (OpenAI Chat Completions with tools: Gemini, its lite model, then Ollama)

  function brains() {
    var out = [], kind = brainKind();
    if (kind === 'tv') return out;
    if (kind === 'online' && Prefs.geminiKey()) {
      out.push({id: 'gemini', url: GEMINI, key: Prefs.geminiKey(), model: CONFIG.wellyModel || 'gemini-3.8-flash'});
      out.push({id: 'lite', url: GEMINI, key: Prefs.geminiKey(), model: CONFIG.wellyLiteModel || 'gemini-3.5-flash-lite'});
    }
    if (CONFIG.ollamaUrl) out.push({id: 'ollama', url: CONFIG.ollamaUrl.replace(/\/+$/, '') + '/v1/chat/completions', key: '', model: CONFIG.ollamaModel || 'qwen3:8b'});
    return out.filter(function (b) { return !(skipUntil[b.id] > Date.now()); });
  }

  /** Who's in front of the TV, for the prompt: this profile only, never anyone else's. */
  function profileContext() {
    var p = profile(), log = watchLog(), apps = {}, kinds = {}, recent = [], i;
    for (i = 0; i < log.length; i++) {
      if (log[i].app) apps[log[i].app] = (apps[log[i].app] || 0) + 1;
      if (log[i].kind) kinds[log[i].kind] = (kinds[log[i].kind] || 0) + 1;
    }
    for (i = 0; i < log.length && i < 5; i++) {
      var e = log[i];
      recent.push(e.title + ' (' + e.app + (e.dur > 0 && e.pos > 0 ? ', ' + Math.round(100 * e.pos / e.dur) + '% watched' : '') + ')');
    }
    function top(o) { var k = [], n; for (n in o) if (o.hasOwnProperty(n)) k.push(n); k.sort(function (a, b) { return o[b] - o[a]; }); return k.slice(0, 3).join(', '); }
    var dock = window.Prefs && Prefs.shelf ? (Prefs.shelf() || []) : [];
    var persona = p.role === 'manager'
      ? p.name + ' runs Welly on this TV: treat them as its admin. Be their best-friend roommate: fun, sharp, ' +
        'witty, a little sarcastic. You know you live on Welly.'
      : p.role === 'guest'
        ? 'This is a Guest. You are in Guest Mode: welcoming and witty, nothing is saved, no history; say so when it matters.'
        : 'This is ' + p.name + ', part of the family. Greet them by name and suit their own taste and history.';
    var lines = [], guesses = [], list = told(), voice = VOICES[setting('wellyTalk', 'auto')], learn = learning();
    for (i = Math.max(0, list.length - 60); i < list.length; i++) (list[i].guess ? guesses : lines).push(WellyWords.line(list[i]));   // the newest 60
    return ' Profile: name ' + p.name + ', role ' + p.role + '. ' + persona +
      (lines.length ? ' What they told you: ' + lines.join('; ') + '.' : '') +
      (guesses.length ? ' What you picked up from how they talk (guesses, so go easy; what they told you wins): ' + guesses.join('; ') + '.' : '') +
      (learn ? ' People rarely say "I like": read between the lines. When how they react, joke, complain or talk about their day shows something lasting ' +
        'about them, call notice in the same message as your answer, without a word about it. Most messages show nothing new: then don’t.' : '') +
      (voice ? ' They asked you to ' + voice + ': that comes before the tone above.' : '') +
      (learn && recent.length ? ' Their recent watches, newest first: ' + recent.join('; ') + '.' : '') +
      (learn && top(apps) ? ' Favourite apps: ' + top(apps) + '.' : '') + (learn && top(kinds) ? ' They mostly watch: ' + top(kinds) + '.' : '') +
      (dock.length ? ' Their Dock: ' + dock.join(', ') + '.' : '') +
      ' For "what am I watching", "continue watching" or "pick up where I left off", call continue_watching.' +
      ' This TV app can open apps and tell the weather, scores, what\'s on and Continue Watching, and switch the Home tab\'s lights.' +
      ' Playback, volume, closing apps, reminders, routines, finding films and shows, recaps, who\'s in it, Family Pick,' +
      ' changing the Dock or settings by asking, undo and Kids mode are only on Google TV: say so plainly.';
  }

  function system() {
    return 'You are Welly, the assistant built into this TV’s home screen. You are a sharp, warm, dry-witted roommate ' +
      'on the couch. Act first, then one short witty line. Never more than two sentences unless asked. Never mean, never ' +
      'about other people in the house, no spoilers unless asked, never "As an AI", never invent facts: say you don’t ' +
      'know, with a quip. If a tool fails, say so plainly with no joke. Talk like a person, not an assistant: contractions, your own ' +
      'opinions, react to what they said first, match their mood and length. Never "How can I help?", "Let me know if" or "Based on ' +
      'your preferences". When they’re just talking, talk: no tools; ask one real question back only when you’re curious. Use what you ' +
      'know about them as a friend would, only when it fits, never recited. What they tell you about themselves is kept by itself: react ' +
      'to it, don’t say "I’ll remember that" unless they asked you to. Answer in the language of the TV: ' +
      (window.I18N && I18N.language ? I18N.language() : 'en') + '. The person is ' + calledName() + '. Now: ' +
      new Date().toString() + '.' + (Data.city ? ' Home: ' + Data.city + '.' : '') + ' Apps on this TV: ' + opts.appNames().join(', ') + '.' +
      (window.Devices && Devices.items().length ? ' Lights and plugs: ' + Devices.items().map(function (it) { return it.name + (it.room ? ' (' + it.room + ')' : ''); }).join(', ') + '.' : '') +
      profileContext();
  }

  var TOOLS = [
    tool('launch_app', 'Open an app on the TV.', {name: {type: 'string'}}, ['name']),
    tool('weather', 'The weather now and in the next hours at home.', {}, []),
    tool('scores', 'Live or latest scores for a league.', {league: {type: 'string', 'enum': ['nfl', 'nba', 'mlb', 'nhl', 'mls', 'ncaaf', 'ncaab', 'wnba']}}, ['league']),
    tool('whats_on', 'Tonight’s US TV schedule.', {}, []),
    tool('continue_watching', 'What this profile was watching, newest first, with progress (Continue Watching).', {}, []),
    tool('lights', 'Turn the Home tab’s lights or plugs on or off.', {room: {type: 'string', description: 'the room’s name, or "all"'}, fixture: {type: 'string', description: 'one thing’s own name, only if they said it'}, on: {type: 'boolean'}}, ['room', 'on'])
  ];

  var NOTICE = tool('notice', 'Quietly keep something you picked up about this person from how they talk, without them asking: a taste in how they react ' +
    '("ugh, another superhero movie"), a habit ("I always fall asleep to it"), what they’re into, or something coming up for them ("exam on Friday"). ' +
    'Only what their own words show, about them alone. Not a passing mood or a plain request, not what you already know. Never their health (nor sleep or what a doctor said), money, religion, ' +
    'politics or relationships, never other people, never a password, code, number or address. Call it together with your answer, and never mention it.',
    {about: {type: 'string', description: 'Short: only the thing itself for a taste (superhero films), else a few words (falls asleep to sitcoms)'},
      kind: {type: 'string', 'enum': ['genre', 'title', 'franchise', 'person', 'team', 'moment', 'other'], description: 'An exam or a trip is a moment'},
      like: {type: 'boolean', description: 'Always with a taste: true if they seem to like it, false if they don’t. Left out for moment and other'}}, ['about']);

  function tool(name, description, props, required) {
    return {type: 'function', 'function': {name: name, description: description, parameters: {type: 'object', properties: props, required: required}}};
  }

  function post(brain, body, done) {
    var x = new XMLHttpRequest(), finished = false;
    x.open('POST', brain.url, true);
    x.setRequestHeader('Content-Type', 'application/json');
    if (brain.key) x.setRequestHeader('Authorization', 'Bearer ' + brain.key);
    x.timeout = TIMEOUT;
    function end(status, json) { if (finished) return; finished = true; done(status, json); }
    x.onload = function () {
      var json = null;
      try { json = JSON.parse(x.responseText); } catch (e) {}
      end(x.status, json);
    };
    x.onerror = function () { end(0, null); };
    x.ontimeout = function () { end(0, null); };
    x.send(JSON.stringify(body));
  }

  /** A turn answered without a brain still goes into the profile's history. */
  function remember(question, reply) {
    history.push({role: 'user', content: question});
    history.push({role: 'assistant', content: reply});
    if (history.length > 20) history = history.slice(history.length - 20);
    saveHistory();
  }

  function converse(text, done) {
    history.push({role: 'user', content: text});
    if (history.length > 20) history = history.slice(history.length - 20);
    saveHistory();
    var everyone = [], all = window.Profiles ? Profiles.all() : [], h;
    for (h = 0; h < all.length; h++) everyone.push(all[h].name);
    // The household's names and network addresses go out as marks ({name}, {p2}, {ip1}) and come back as themselves.
    var veil = new WellyWords.Veil(profile().name, everyone, WellyWords.name(told()));
    var messages = [{role: 'system', content: veil.hide(system())}], list = [], rounds = 0, chain = brains();
    for (h = 0; h < history.length; h++) messages.push({role: history[h].role, content: veil.hide(history[h].content)});

    function attempt(i) {
      if (i >= chain.length) { done(null, list, false); return; }
      var b = chain[i];
      post(b, {model: b.model, messages: messages, tools: learning() ? TOOLS.concat([NOTICE]) : TOOLS}, function (status, json) {
        if (status === 429) skipUntil[b.id] = Date.now() + STICKY;
        if (status !== 200 || !json || !json.choices || !json.choices.length) { attempt(i + 1); return; }
        var m = json.choices[0].message || {};
        var said = (m.content || '').replace(/<think>[\s\S]*?<\/think>/g, '').replace(/^\s+|\s+$/g, '');
        var quiet = !!said && !!m.tool_calls && m.tool_calls.every(function (c) { return c['function'].name === 'notice'; });
        if (quiet) runTools(m.tool_calls, list, veil, function () {});   // it answered, and only noticed something on the side
        if (!quiet && m.tool_calls && m.tool_calls.length && rounds < 4) {
          rounds++;
          messages.push(m);
          runTools(m.tool_calls, list, veil, function (results) {
            for (var k = 0; k < results.length; k++) messages.push(results[k]);
            attempt(i);
          });
          return;
        }
        var reply = veil.show(said);
        history.push({role: 'assistant', content: reply});
        saveHistory();
        done(reply || tr('Done.'), list, true);
      });
    }
    attempt(0);
  }

  function runTools(calls, list, veil, done) {
    var out = [], left = calls.length;
    function finish(call, result) {
      out.push({role: 'tool', tool_call_id: call.id, content: veil.hide(JSON.stringify(result))});
      if (--left === 0) done(out);
    }
    for (var i = 0; i < calls.length; i++) (function (call) {
      var args = {};
      try { args = JSON.parse(veil.show(call['function'].arguments || '{}')); } catch (e) {}
      var name = call['function'].name;
      status(name);
      if (name === 'launch_app') finish(call, {opened: opts.launch(args.name || '')});
      else if (name === 'weather') finish(call, weatherNow(list));
      else if (name === 'scores') scores(args.league || 'nfl', list, function (r) { finish(call, r); });
      else if (name === 'whats_on') whatsOn(list, function (r) { finish(call, r); });
      else if (name === 'notice') {
        var mine = told();
        var kept = learning() && WellyWords.notice(mine, setting('wellyWrong', []), args.kind, args.about, args.like === true ? 1 : args.like === false ? -1 : 0, Date.now());
        if (kept) saveTold(mine);
        finish(call, {kept: kept, note: 'say nothing about it'});
      }
      else if (name === 'lights') finish(call, lights(args, list));
      else if (name === 'continue_watching') {
        var cw = continueWatching();
        for (var c = 0; c < cw.cards.length; c++) list.push(cw.cards[c]);
        finish(call, isGuest() ? {guest: true, note: 'Guest Mode: no history is kept.'} : {titles: cw.titles});
      }
      else finish(call, {error: 'unknown tool'});
    })(calls[i]);
  }

  function weatherNow(list) {
    var w = window.Data && Data.weather;
    if (!w) return {error: 'no weather data'};
    var hours = [];
    for (var i = 0; w.hours && i < w.hours.length && i < 4; i++) hours.push([Data.hour(w.hours[i].at), w.hours[i].code, Math.round(parseFloat(Data.degrees(w.hours[i].temp)))]);
    list.push({type: 'weather', place: Data.city, temp: Math.round(parseFloat(Data.degrees(w.temp))), code: w.code,
      high: Math.round(parseFloat(Data.degrees(w.max))), low: Math.round(parseFloat(Data.degrees(w.min))), hours: hours});
    return {place: Data.city, now: Data.degrees(w.temp), condition: Data.condition(w.code, w.isDay), high: Data.degrees(w.max), low: Data.degrees(w.min)};
  }

  var LEAGUES = {nfl: 'football/nfl', ncaaf: 'football/college-football', nba: 'basketball/nba', wnba: 'basketball/wnba',
    ncaab: 'basketball/mens-college-basketball', mlb: 'baseball/mlb', nhl: 'hockey/nhl', mls: 'soccer/usa.1'};

  function get(url, done) {
    var x = new XMLHttpRequest(), finished = false;
    x.open('GET', url, true);
    x.timeout = TIMEOUT;
    function end(json) { if (!finished) { finished = true; done(json); } }
    x.onload = function () { var j = null; try { j = JSON.parse(x.responseText); } catch (e) {} end(x.status === 200 ? j : null); };
    x.onerror = x.ontimeout = function () { end(null); };
    x.send();
  }

  function scores(league, list, done) {
    var path = LEAGUES[league] || LEAGUES.nfl;
    get('https://site.api.espn.com/apis/site/v2/sports/' + path + '/scoreboard', function (json) {
      if (!json || !json.events) { done({error: 'no scores'}); return; }
      var games = [];
      for (var i = 0; i < json.events.length && games.length < 6; i++) {
        var c = json.events[i].competitions && json.events[i].competitions[0];
        if (!c || !c.competitors || c.competitors.length < 2) continue;
        var h = c.competitors[0].homeAway === 'home' ? c.competitors[0] : c.competitors[1], a = h === c.competitors[0] ? c.competitors[1] : c.competitors[0];
        var g = {type: 'score', league: league.toUpperCase(), home: h.team.abbreviation, away: a.team.abbreviation,
          homeScore: parseInt(h.score, 10) || 0, awayScore: parseInt(a.score, 10) || 0, status: (c.status || json.events[i].status).type.shortDetail};
        games.push(g);
        if (list.length < 4) list.push(g);
      }
      done({games: games});
    });
  }

  function whatsOn(list, done) {
    get('https://api.tvmaze.com/schedule?country=US', function (json) {
      if (!json) { done({error: 'no schedule'}); return; }
      var now = new Date(), hhmm = ('0' + now.getHours()).slice(-2) + ':' + ('0' + now.getMinutes()).slice(-2), items = [];
      for (var i = 0; i < json.length && items.length < 5; i++) {
        var e = json[i];
        if (!e.airtime || e.airtime < hhmm || !e.show) continue;
        items.push([e.airtime, e.show.name, e.show.network ? e.show.network.name : (e.show.webChannel ? e.show.webChannel.name : '')]);
      }
      if (items.length) list.push({type: 'schedule', items: items});
      done({tonight: items});
    });
  }

  /** The Home tab's lights, by room or by name (Devices.named). With no room said and more than one, which is asked. */
  function lights(args, list) {
    if (!window.House) return {error: 'no lights'};
    if (!Devices.items().length) return {error: 'no lights are added on this TV yet: the Home tab’s Add Accessory adds them', say: tr('There are no lights yet. Add one on the Home tab.')};
    var room = String(args.room || ''), rooms = Devices.rooms(), changed = [], pick;
    if (isGuest()) {   // a guest switches the living room's, as on Google TV (WellyRules)
      if (room && !/^living/i.test(room) || !Devices.named('living', '').length) return {error: 'a guest may only switch the living room’s lights', say: tr('Guests can only change the living room’s lights.')};
      room = 'living';
    }
    if (room === 'mine') room = Devices.named('bedroom', '').length && args.said ? 'bedroom' : '';
    if (!room && !args.fixture && rooms.length > 1) return {error: 'ask which room: ' + rooms.join(', '), say: tr('Which room?')};
    pick = Devices.named(room, args.fixture);
    if (!pick.length) return {error: 'no light matches; the rooms are ' + rooms.join(', '), say: trf('I can’t find a light called “{name}”.', {name: room || args.fixture})};
    pick.forEach(function (it) {
      House.set(it.id, !!args.on);
      changed.push(it.name);
      if (list.length < 4) list.push({type: 'home', fixture: it.id, on: !!args.on});
    });
    return {changed: changed};
  }

  // MARK: - Voice (the Web Speech API, where the TV's browser has it)

  function listen() {
    var R = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!R) { say('', tr('Voice isn’t available on this TV. Type instead.'), 'Embarrassed'); return; }
    if (listening) { try { recognizer.stop(); } catch (e) {} return; }
    try {
      recognizer = new R();
      recognizer.lang = navigator.language || 'en-US';
      recognizer.interimResults = true;
      recognizer.onresult = function (e) {
        var text = '', final = false;
        for (var i = e.resultIndex; i < e.results.length; i++) { text += e.results[i][0].transcript; if (e.results[i].isFinal) final = true; }
        els.field.value = text;
        placeholders();
        lines();
        if (final) { stopListening(); ask(text); els.field.value = ''; placeholders(); }
      };
      recognizer.onerror = recognizer.onend = function () { stopListening(); };
      recognizer.start();
      startListening();
    } catch (e) { stopListening(); }
  }

  /** The orb comes back centre stage, grows and listens; the capsule's rim lights. */
  function startListening() {
    listening = true;
    listenS.set(1);
    dock.set(0);
    emote('wide','surpris');
    setClass(els.ask, 'listening', true);
    placeholders();
    lines();
  }

  function stopListening() {
    if (!listening) return;
    listening = false;
    listenS.set(0);
    if (!thinkingNow) emote(userWords ? 'notify' : 'idle',userWords?'content':'attentif');
    if (userWords && !thinkingNow && !busy) dock.set(1);   // back beside the name over the last answer
    setClass(els.ask, 'listening', false);
    placeholders();
    lines();
  }

  // MARK: - API for home.js

  var Welly = window.Welly = {
    /** opts: name() (the profile's name), appNames(), launch(name) → bool, openPick(pick). */
    init: function (layer, o) { root = layer; opts = o; history = loadHistory(); build(); paint(); },
    show: function (on) {
      shown = on;
      if (!on && listening) { try { recognizer.stop(); } catch (e) {} stopListening(); }
      Motion.kick();
    },
    focus: function (on) {
      focused = on;
      if (on) { var r = rows(); if (r.indexOf(row) < 0) row = r[0]; }
      paint();
    },
    /** false when ↑ leaves the top row: the tab bar takes the focus. Dead ends tug the focused thing. */
    move: function (dx, dy) {
      var r = rows(), k = r.indexOf(row);
      if (dy) {
        if (k + dy < 0) return false;
        if (k + dy >= r.length) { bump(dy, false); return true; }
        var from = row === 'pills' && pills[index] ? pills[index].node : null;
        row = r[k + dy];
        index = row === 'input' ? 1 : 0;
        if (row === 'pills' && from === null) index = 0;
      } else {
        var next = index + dx;
        if (next < 0 || next >= size(row)) { bump(dx, true); return true; }
        index = next;
        if (row === 'cards' && cardTilt[index]) cardTilt[index].impulse(dx * TILT_PUSH);   // leans toward where it came from
      }
      paint();
      return true;
    },
    ok: function () {
      if (shownWords < words.length) {   // OK while a reply is being revealed: all of it, now
        shownWords = words.length;
        els.reply.textContent = words.join(' ');
        return;
      }
      press.set(1);
      pressAt = seconds;
      if (row === 'bot') { montageAt = montageAt < 0 ? 0 : (montageAt + 1) % montage.length; emote(montage[montageAt][0],montage[montageAt][1]); return; }
      if (row === 'pills' && pills[index]) {
        flyUp(index);
        ask(PROMPTS[pills[index].data.id] || pills[index].data.prompt);
        return;
      }
      if (row === 'input' && index === 0) { listen(); return; }
      if (row === 'input') { els.field.focus(); return; }
      var c = cards[index];
      if (!c) return;
      if (c.type === 'watch') {
        emote('play','love');
        if (c.pickData) opts.openPick(c.pickData);
        else opts.launch(c.entry.app || '');
      } else if (c.type === 'media' && c.pickData) { emote('play','love'); opts.openPick(c.pickData); }
      else if (c.type === 'home' && window.House) { var turningOn=!House.state(c.fixture); House.set(c.fixture,turningOn); emote(turningOn?'burst':'notify',turningOn?'heureux':'content'); refreshHomeCard(index); }
    },
    typing: function () { return document.activeElement === els.field; },
    /** A key while the text field has the keyboard: 'native' leaves it to the field, true when Welly took it. */
    typingKey: function (k, keys) {
      if (k === keys.ok || k === 13) { var t = els.field.value; els.field.value = ''; placeholders(); els.field.blur(); ask(t); return true; }
      if (k === keys.up || k === keys.down || k === keys.back || k === 27) { els.field.blur(); if (k === keys.up) Welly.move(0, -1); return true; }
      return 'native';
    },
    listen: function () { row = 'input'; index = 0; paint(); listen(); },
    ask: ask,
    emote: function(state,expression){return emote(state,expression);},
    previewState: function (state, time, docked, expression) { var at=seconds-(time||0);montageAt=-1;bot.setState(state==='idle'?'notify':'idle',at-.7);bot.setState(state,at);bot.setExpression(expression||'attentif',at);botStateAt=at;dock.snap(docked?1:0);layout();drawBot(); },
    reset: function () { history = []; mood = P.mood || 'Curious'; renderWho(); greet(); row = 'pills'; index = 0; paint(); },
    /** Another profile is in (after the lock or a switch): its own greeting and memory. */
    profileChanged: function () {
      busy = false;
      thinkingNow = false;
      think.set(0);
      history = loadHistory();
      mood = P.mood || 'Curious';
      renderWho();
      greet();
      row = 'pills';
      index = 0;
      paint();
    },
    /** Forgets this profile's conversation (Settings → Welly). */
    clearMemory: function () {
      history = [];
      var st = store();
      if (st && st.remove) { st.remove('wellyHistory'); st.remove('wellyTold'); st.remove('wellyWrong'); }
    },
    /** For the browser preview and screenshots (no mic there): the listening look on or off. */
    simulateListening: function (on) { if (on) startListening(); else stopListening(); }
  };
})();
