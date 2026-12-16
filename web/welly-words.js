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

  var LEAGUES = {nfl: 'nfl', football: 'nfl', nba: 'nba', basketball: 'nba', mlb: 'mlb', baseball: 'mlb', nhl: 'nhl', hockey: 'nhl',
    mls: 'mls', soccer: 'mls', ncaaf: 'ncaaf', ncaab: 'ncaab', wnba: 'wnba'};

  var ROOMS = {'living room': 'living', 'lounge': 'living', 'my room': 'mine', 'bedroom': 'mine', "parents' room": 'parents',
    'parents room': 'parents', "my parents' room": 'parents', 'everywhere': 'all', 'the house': 'all', 'the whole house': 'all'};

  // What they say about themselves, kept on the TV before any AI hears it; then what the web app can do alone.
  var RULES = [
    [/^what do you (?:remember|know) about me$|^what have you learn(?:ed|t) about me$/, function () { return call('know', {topic: 'about_me'}); }],
    [/^(?:that'?s wrong,? |actually,? |no,? )?i (?:really |do |actually )?(love|like|adore|enjoy|hate|can'?t stand|don'?t like|do not like|dislike|am not into|'?m not into) (?!(?:it|this|that|them|you|him|her)(?: |$)|to )(.+?)(?: now| too| a lot| so much| anymore)?$/,
      function (m) { return call('remember', {kind: 'taste', about: m[2], like: /^(?:love|like|adore|enjoy)$/.test(m[1]) ? 1 : -1}); }],
    [/^(?:call me|my name is) (.+)$/, function (m) { return call('remember', {kind: 'name', about: capitals(m[1])}); }],
    [/^my (?:favou?rite )?team is (?:the )?(.+)$/, function (m) { return call('remember', {kind: 'team', about: capitals(m[1]), like: 1}); }],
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
    [/^(?:turn|switch) (?:all )?(?:the )?lights? (on|off)(?: in (?:the )?(.+))?$|^(?:turn|switch) (on|off) (?:all )?(?:the )?lights?(?: in (?:the )?(.+))?$|^lights? (on|off)$/,
      function (m) {
        var on = (m[1] || m[3] || m[5]) === 'on', where = m[2] || m[4] || '';
        var room = where ? ROOMS[where] || ROOMS[where.replace(/^the /, '')] || '' : '';
        return call('lights', {on: on, room: /\ball\b/.test(m[0]) ? 'all' : room});
      }]
  ];

  // What only the Google TV app can do (§15): said so plainly when no brain is answering.
  var GOOGLE_TV = /^(?:pause|resume|stop|play|skip|rewind|fast forward|mute|unmute|undo)\b|\bvolume\b|\b(?:louder|quieter)\b|^turn (?:it )?(?:up|down)$|^(?:close|quit) |sleep timer|do not disturb|^remind me|^when i say |^(?:find|search|recommend|suggest)\b|something to watch|^(?:a|an) (?:movie|film|show)\b|^who(?:'?s| is) (?:that|in this)|what'?s this (?:song|music)|^catch me up|\brecap\b|\btrailer\b|next episode|^turn (?:the )?tv off|^turn off the tv|\bstandby\b|\bmy list\b|\broutines?\b/;

  /** The plain request, or null when it's none of them. */
  function parse(text) {
    var w = tidy(text);
    if (!w) return null;
    for (var i = 0; i < RULES.length; i++) {
      var m = RULES[i][0].exec(w);
      if (m) return RULES[i][1](m);
    }
    return null;
  }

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
    if (list.length >= TOLD) return 'full';
    var id = 1;
    for (i = 0; i < list.length; i++) if (list[i].id >= id) id = list[i].id + 1;
    list.push({id: id, kind: k, text: t, like: like > 0 ? 1 : like < 0 ? -1 : 0, at: now});
    return '';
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

  return {tidy: tidy, parse: parse, personal: personal, googleTvOnly: googleTvOnly, secret: secret, tell: tell, forget: forget,
    line: line, name: name, Veil: Veil, where: where, TOLD: TOLD};
})();
