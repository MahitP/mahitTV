/*
 * Welly's rules on LG and Samsung (docs/superpowers/specs/2026-12-15-welly-ai-design.md §15), the same as Google TV's:
 * the plain requests done without an AI (WellyWords), secrets never kept (WellyMemory.secret), names and network
 * addresses hidden from any brain (WellyVeil), and who may use Gemini (WellyBrain.where). Pure ES5, no DOM, so
 * tools/web-welly-words-test.js runs it in node. shortcut: English phrases only, as on Google TV; add a language
 * when someone with Online off needs it.
 */
var WellyWords = (function () {
  'use strict';

  /** Lower case, no "hey Welly", no trailing please or punctuation. */
  function tidy(text) {
    return String(text || '').toLowerCase().replace(/[’‘]/g, "'").replace(/^\s*(?:hey |hi |ok |okay )?welly[,!]?\s*/, '')
      .replace(/^\s+|\s+$/g, '').replace(/[.!?]+$/, '').replace(/,? (?:please|thanks|thank you)$/, '').replace(/^please /, '');
  }

  function call(tool, args) { return {tool: tool, args: args || {}}; }

  /** "max power" → "Max Power": the words came lower-cased. */
  function capitals(name) {
    return name.replace(/(^| )(\S)/g, function (m, sp, ch) { return sp + ch.toUpperCase(); });
  }

  var GENRES = /\b(?:action|adventure|animat|anime|cartoon|comed(?:y|ies)|sitcom|crime|heist|gangster|documentar|drama|fantasy|horror|scary|slasher|myster|whodunit|detective|romance|romantic|rom-?com|sci-?fi|science fiction|thriller|war|western)/;

  /** A taste said in passing; null for "I'm into it". */
  function taste(what, like) {
    return /^(?:it|this|that|these|those|them|you|him|her|he|she|they|which|what|who)(?: |$)/.test(what) ? null : call('remember', {kind: 'taste', about: what, like: like});
  }

  var LEAGUES = {nfl: 'nfl', football: 'nfl', nba: 'nba', basketball: 'nba', mlb: 'mlb', baseball: 'mlb', nhl: 'nhl', hockey: 'nhl',
    mls: 'mls', soccer: 'mls', ncaaf: 'ncaaf', ncaab: 'ncaab', wnba: 'wnba'};

  /** "the kitchen", "my room" ('mine'), "the whole house" ('all'): the rest is the room's or the light's own name. */
  function place(words) {
    var w = String(words || '').replace(/^(?:all )?(?:the |my )?/, '').replace(/^(?:whole |entire )/, '').replace(/^\s+|\s+$/g, '');
    if (/^my (?:bed)?room$/.test(words)) return 'mine';
    return /^(?:house|home|everywhere|everything|all)$/.test(w) ? 'all' : w === 'lounge' ? 'living room' : w;
  }

  /** kind: "lamp" narrows it to what's called that; "light" doesn't. all: the whole sentence, for "all the lights". */
  function light(on, where, kind, all) {
    var out = {on: on === 'on', room: where ? place(where) : /\ball\b/.test(all) ? 'all' : ''};
    if (kind !== 'light') out.fixture = kind;
    return call('lights', out);
  }

  // What they say about themselves, kept on the TV before any AI hears it; then what the web app can do alone.
  var RULES = [
    [/^what do you (?:remember|know) about me$|^what have you learn(?:ed|t) about me$/, function () { return call('know', {topic: 'about_me'}); }],
    [/^(?:that'?s wrong,? |actually,? |no,? )?i (?:really |do |actually )?(love|like|adore|enjoy|hate|can'?t stand|don'?t like|do not like|dislike|am not into|'?m not into) (?!(?:it|this|that|them|you|him|her)(?: |$)|to )(.+?)(?: now| too| a lot| so much| anymore)?$/,
      function (m) { return call('remember', {kind: 'taste', about: m[2], like: /^(?:love|like|adore|enjoy)$/.test(m[1]) ? 1 : -1}); }],
    [/^(?:call me|my name is) (.+)$/, function (m) { return call('remember', {kind: 'name', about: capitals(m[1])}); }],
    [/^my (?:favou?rite )?team is (?:the )?(.+)$/, function (m) { return call('remember', {kind: 'team', about: capitals(m[1]), like: 1}); }],
    [/^my (?:all.?time )?(?:favou?rite|fave) (?:actor|actress|director|movie|film|show|series|sitcom|franchise)(?: ever| of all time)? (?:is|are|has to be|would be) (.+)$/, function (m) { return taste(m[1], 1); }],
    [/^(.+?) (?:is|are) my (?:all.?time )?(?:favou?rites?|fave|comfort show|guilty pleasure)(?: ever| of all time)?$|^i'?m (?:a )?(?:such a )?(?:big|huge|massive) fan of (.+)$|^i'?m (?:really |so |totally )?(?:obsessed with|hooked on|into) (.+)$|^i'?m a (?:big|huge|massive) (.+?) fan$/,
      function (m) { return taste(m[1] || m[2] || m[3] || m[4], 1); }],
    [/^i'?m (?:so |really |kind of |a bit )?(?:sick|tired|bored) of (.+)$|^(.+?) (?:bores?|scares?|creeps?) me(?: out| to death)?$|^i(?:'?ve)? never (?:really )?(?:liked|got(?:ten)? into) (.+)$/,
      function (m) { var what = m[1] || m[2] || m[3]; return GENRES.test(what) ? taste(what, -1) : null; }],
    [/^remember (?:that )?(.+)$/, function (m) { return call('remember', {kind: 'other', about: m[1]}); }],
    [/^forget (?:everything|all of it|all about me|what you know about me)$|^(?:wipe|clear|erase) (?:your|my) memory$/, function () { return call('forget', {all: true}); }],
    [/^forget (?:that|it|this)$/, function () { return call('forget', {}); }],
    [/^forget (?:that )?(.+)$/, function (m) { return call('forget', {what: m[1]}); }],
    [/^(?:stop|don'?t|do not) learn(?:ing)?(?: (?:from )?(?:what i watch|me|anything))?$/, function () { return call('learning', {on: false}); }],
    [/^(?:(?:start|keep) learning|(?:you can )?learn again)(?: (?:from )?(?:what i watch|me))?(?: again)?$/, function () { return call('learning', {on: true}); }],
    [/^(?:what am i watching|what was i watching|continue watching|pick up where i left off|resume where i left off)$/, function () { return call('continue_watching'); }],
    [/^(?:open|launch|start|go to|switch to) (?:the )?(.+?)(?: app)?$/, function (m) { return call('launch_app', {name: m[1]}); }],
    [/\bweather\b|\bforecast\b|^is it (?:going to )?(?:rain|snow|cold|hot|warm)|^will it (?:rain|snow)|temperature outside/, function () { return call('weather'); }],
    [/\b(nfl|nba|mlb|nhl|mls|ncaaf|ncaab|wnba|football|basketball|baseball|hockey|soccer)\b.*\bscores?\b|\bscores?\b.*\b(nfl|nba|mlb|nhl|mls|ncaaf|ncaab|wnba|football|basketball|baseball|hockey|soccer)\b|^(?:live )?(?:sports )?scores$/,
      function (m) { return call('scores', {league: LEAGUES[m[1] || m[2]] || 'nfl'}); }],
    [/^what'?s on(?: tv)?(?: tonight)?$|^what is on(?: tv)?(?: tonight)?$|^tv (?:schedule|listings)(?: tonight)?$/, function () { return call('whats_on'); }],
    [/^(?:turn|switch|put) (on|off) (?:all )?(?:the )?(light|lamp|bulb)s?(?: in (.+))?$/, function (m) { return light(m[1], m[3], m[2], m[0]); }],
    [/^(?:turn|switch|put) (?:all )?(?:the )?(light|lamp|bulb)s? (on|off)(?: in (.+))?$|^(?:all )?(?:the )?(light|lamp|bulb)s? (on|off|out)$/,
      function (m) { return light(m[2] || m[5], m[3], m[1] || m[4], m[0]); }],
    [/^(?:turn|switch|put) (on|off) ((?!.*\b(?:turn|switch|and|then|open|play)\b).{2,34}) (light|lamp|bulb)s?$/, function (m) { return light(m[1], m[2], m[3], ''); }],
    [/^(?:(?:turn|switch|put) )?((?!.*\b(?:turn|switch|and|then|open|play)\b).{2,34}) (light|lamp|bulb)s? (on|off|out)$/, function (m) { return light(m[3], m[1], m[2], ''); }],
    [/^(?:turn|switch|put) (on|off) (?:the |my )?(fan|heater|coffee (?:maker|machine)|kettle|humidifier|christmas tree|plug)$/, function (m) { return light(m[1], m[2], 'light', ''); }]
  ];

  // What only the Google TV app can do (§15): said so plainly when no brain is answering.
  var GOOGLE_TV = /^(?:pause|resume|stop|play|skip|rewind|fast forward|mute|unmute|undo)\b|\bvolume\b|\b(?:louder|quieter)\b|^turn (?:it )?(?:up|down)$|^(?:close|quit) |sleep timer|do not disturb|^remind me|^when i say |^(?:find|search|recommend|suggest)\b|something to watch|^(?:a|an) (?:movie|film|show)\b|^who(?:'?s| is) (?:that|in this)|what'?s this (?:song|music)|^catch me up|\brecap\b|\btrailer\b|next episode|^turn (?:the )?tv off|^turn off the tv|\bstandby\b|\bmy list\b|\broutines?\b/;

  /** The plain request, or null when it's none of them. */
  function parse(text) {
    var w = tidy(text);
    if (!w) return null;
    for (var i = 0; i < RULES.length; i++) {
      var m = RULES[i][0].exec(w);
      var c = m && RULES[i][1](m);
      if (c) return c;
    }
    return null;
  }

  /** Something a person would react to ("I love Ghibli"), so a brain words the answer; "forget that" is just done. */
  function chat(c) { return !!c && c.tool === 'remember'; }

  /** What they say about themselves: done on the TV, never sent to a brain. */
  function personal(c) {
    return !!c && (c.tool === 'remember' || c.tool === 'forget' || c.tool === 'learning' || c.tool === 'know');
  }

  function googleTvOnly(text) { return GOOGLE_TV.test(tidy(text)); }

  // MARK: - Never kept: passwords, codes, card, bank, ID and phone numbers, emails and home addresses (WellyMemory.SECRETS)

  var SECRETS = /\b(?:pass ?(?:word|code|port)|pin (?:code|number|is)|my pin|social security|ssn|cvv|routing number|(?:bank )?account number|api key|secret key)\b|[\w.+-]+@[\w-]+\.\w+|(?:\d[ -]?){7,}|\b\d{1,5} (?:\w+ ){1,3}(?:street|st|avenue|ave|road|rd|lane|ln|drive|dr|court|ct|boulevard|blvd|way|place|pl)\b/i;

  function secret(text) { return SECRETS.test(String(text || '')); }

  // MARK: - The memory list, the same shape as Android's `told`: {id, kind, text, like, at}

  var TOLD = 200, ONE = ['name', 'team'];

  /** Keeps it in `list` (changed in place): '' when kept, else 'secret' or 'full'. */
  function tell(list, kind, text, like, now) {
    var t = String(text || '').replace(/^\s+|\s+$/g, '').slice(0, 200), k = kind || 'other';
    if (!t) return 'empty';
    if (secret(t)) return 'secret';
    for (var i = list.length - 1; i >= 0; i--) {
      if (list[i].kind === k && ONE.indexOf(k) >= 0 || list[i].text.toLowerCase() === t.toLowerCase()) list.splice(i, 1);
    }
    if (list.length >= TOLD) dropGuess(list);   // what they say comes before what was guessed
    if (list.length >= TOLD) return 'full';
    add(list, k, t, like, now);
    return '';
  }

  function add(list, kind, text, like, now) {
    var id = 1;
    for (var i = 0; i < list.length; i++) if (list[i].id >= id) id = list[i].id + 1;
    var t = {id: id, kind: kind, text: text, like: like > 0 ? 1 : like < 0 ? -1 : 0, at: now};
    list.push(t);
    return t;
  }

  function dropGuess(list) {
    for (var i = 0; i < list.length; i++) if (list[i].guess) { list.splice(i, 1); return; }
  }

  // Health, money, religion, politics and relationships are never picked up quietly (WellyMemory.DELICATE).
  var DELICATE = /\b(?:insomnia|sleep(?:s|ing)? (?:poorly|badly|issues?|problems?|troubles?)|(?:can'?t|trouble|hard time) sleep(?:ing)?|sick|ill|pains?|injur\w*|headaches?|migraines?|diet\w*|weight|calories|allerg\w*|period|depress\w*|anxiety|anxious|diagnos\w*|medicat\w*|medicine|illness|disease|cancer|diabet\w*|adhd|autis\w*|therap\w*|pregnan\w*|surgery|hospital|doctor|suicid\w*|drunk|alcohol\w*|drugs?|salary|debts?|loans?|mortgage|broke|bankrupt\w*|christian\w*|catholic\w*|muslim\w*|islam\w*|hindu\w*|jew(?:s|ish)?|buddhis\w*|atheis\w*|religio\w*|church|mosque|temple|republicans?|democrats?|liberals?|conservatives?|politic\w*|vot(?:e|es|ed|ing)|trump|biden|girlfriend|boyfriend|crush|dating|divorc\w*|break ?up|broke up|affair|gay|lesbian|bisexual|trans(?:gender)?)\b/i;
  /** What's forgotten is remembered only as a number: enough not to pick it up again. */
  function mark(text) {
    for (var h = 0, t = text.toLowerCase(), i = 0; i < t.length; i++) h = (h * 31 + t.charCodeAt(i)) | 0;
    return h;
  }

  var NOTICED = 60, MOMENT = 14 * 86400000;

  /** Picked up from how they talk (WellyMemory.notice): false when not kept. `wrong`: the marks of what they took back. */
  function notice(list, wrong, kind, text, like, now) {
    var t = String(text || '').replace(/^\s+|\s+$/g, ''), k = kind || 'other', n = 0, i;
    if (!like && ['genre', 'title', 'franchise', 'person', 'team'].indexOf(k) >= 0) k = 'other';   // a habit, not a title
    var plain = ['genre', 'title', 'franchise', 'person', 'team'].indexOf(k) < 0;
    if (!t || t.length > 120 || secret(t) || plain && DELICATE.test(t) || wrong.indexOf(mark(t)) >= 0) return false;
    for (i = list.length - 1; i >= 0; i--) {
      var same = list[i].text.toLowerCase() === t.toLowerCase() || list[i].kind === k && ONE.indexOf(k) >= 0;
      if (same && !list[i].guess) return false;
      if (same || list[i].kind === 'moment' && now - list[i].at > MOMENT) list.splice(i, 1);
    }
    for (i = 0; i < list.length; i++) if (list[i].guess) n++;
    if (n >= NOTICED) dropGuess(list);
    if (list.length >= TOLD) return false;
    add(list, k, t, like, now).guess = true;
    return true;
  }

  /** Forgets the newest line (no `what`), or every line that mentions `what`; returns what went. */
  function forget(list, what) {
    var gone = [], w = String(what || '').toLowerCase();
    if (!w) return list.length ? list.splice(list.length - 1, 1) : [];
    for (var i = list.length - 1; i >= 0; i--) if (list[i].text.toLowerCase().indexOf(w) >= 0) gone.push(list.splice(i, 1)[0]);
    return gone;
  }

  /** As the model reads it (WellyMemory.Told.line). */
  function line(t) {
    if (t.guess) return t.like > 0 ? 'Seems to like ' + t.text : t.like < 0 ? 'Seems not to like ' + t.text : t.text + (t.kind === 'moment' ? ' (heard on ' + new Date(t.at).toDateString() + ')' : '');
    return t.kind === 'name' ? 'Call them ' + t.text : t.kind === 'team' ? 'Their team: ' + t.text
      : t.like > 0 ? 'Likes ' + t.text : t.like < 0 ? "Doesn't like " + t.text : t.text;
  }

  function name(list) {
    for (var i = 0; i < list.length; i++) if (list[i].kind === 'name') return list[i].text;
    return '';
  }

  // MARK: - The veil: the household's names and network addresses as marks in all a brain is sent (WellyVeil)

  var LETTER = 'A-Za-z0-9\\u00C0-\\uFFFF';

  function quote(s) { return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }

  /** `me` is {name}, the rest {p2}, {p3}…; `also` is another name for me ("call me Max"). */
  function Veil(me, others, also) {
    var real = {}, names = [], marks = [], n = 2, i;
    function add(mark, who) {
      who = String(who || '').replace(/^\s+|\s+$/g, '');
      if (who.length < 2) return;
      if (!real[mark]) real[mark] = who;
      names.push(new RegExp('(^|[^' + LETTER + '{])' + quote(who) + '(?=$|[^' + LETTER + '}])', 'g'));
      marks.push(mark);
    }
    if (String(me || '').length >= 2) real['{name}'] = me;   // {name} shows as the profile's own name, whatever they're called
    if (also && also !== me) add('{name}', also);
    add('{name}', me);
    for (i = 0; others && i < others.length; i++) if (others[i] && others[i] !== me) add('{p' + n++ + '}', others[i]);
    this.hide = function (text) {
      var s = String(text == null ? '' : text), k;
      for (k = 0; k < names.length; k++) s = s.replace(names[k], '$1' + marks[k]);
      return s.replace(/(^|[^\d.])((?:\d{1,3}\.){3}\d{1,3})(?![\d.])/g, function (m0, before, ip) {
        for (var key in real) if (real.hasOwnProperty(key) && key.indexOf('{ip') === 0 && real[key] === ip) return before + key;
        var j = 1;
        while (real['{ip' + j + '}']) j++;
        real['{ip' + j + '}'] = ip;
        return before + '{ip' + j + '}';
      });
    };
    /** The marks back as what they stand for; one the brain made up is left out. */
    this.show = function (text) {
      var gone = false;
      var s = String(text == null ? '' : text).replace(/\{\s*(name|p\d+|ip\d+)\s*\}/gi, function (m0, key) {
        var r = real['{' + key.toLowerCase() + '}'];
        if (r === undefined) { gone = true; return ''; }
        return r;
      });
      return gone ? s.replace(/ {2,}/g, ' ').replace(/\s+([,.!?])/g, '$1').replace(/^\s+|\s+$/g, '') : s;
    };
  }

  // MARK: - Where a profile's Welly thinks (WellyBrain.where): Gemini never for Guest (Google's terms)

  /** 'online', 'mac' or 'tv' for what was chosen, the role and what's set up. */
  function where(chosen, role, mac, online) {
    var adults = role === 'manager' || role === 'standard';
    if (chosen === 'tv' || chosen === 'mac' && mac || chosen === 'online' && adults && online) return chosen;
    return adults && online && chosen !== 'mac' ? 'online' : mac ? 'mac' : 'tv';
  }

  return {tidy: tidy, parse: parse, personal: personal, chat: chat, notice: notice, mark: mark, googleTvOnly: googleTvOnly, secret: secret, tell: tell, forget: forget,
    line: line, name: name, Veil: Veil, where: where, TOLD: TOLD};
})();
