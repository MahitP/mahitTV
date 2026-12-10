/*
 * The Glance card on the TV tab (GlanceView.java and Glance.java on Android): a glass card under the clock with a
 * greeting, world clocks, the word and the quote of the day, the bin night, a countdown and the moon, each off until
 * turned on. With more than one on it changes every 12 seconds. ES5, like the rest of web/.
 */
var Glance = (function () {
  'use strict';

  var COUNTDOWNS = ['newyear', 'valentine', 'easter', 'mother', 'father', 'halloween', 'thanksgiving', 'christmas'];
  var ZONES = ['Europe/London', 'Europe/Paris', 'Europe/Berlin', 'Europe/Moscow', 'Asia/Dubai', 'Asia/Kolkata',
    'Asia/Singapore', 'Asia/Hong_Kong', 'Asia/Tokyo', 'Australia/Sydney', 'Pacific/Auckland', 'Pacific/Honolulu',
    'America/Los_Angeles', 'America/Chicago', 'America/New_York', 'America/Sao_Paulo'];

  function cityName(i) {
    switch (i) {
      case 0: return tr('London');
      case 1: return tr('Paris');
      case 2: return tr('Berlin');
      case 3: return tr('Moscow');
      case 4: return tr('Dubai');
      case 5: return tr('New Delhi');
      case 6: return tr('Singapore');
      case 7: return tr('Hong Kong');
      case 8: return tr('Tokyo');
      case 9: return tr('Sydney');
      case 10: return tr('Auckland');
      case 11: return tr('Honolulu');
      case 12: return tr('Los Angeles');
      case 13: return tr('Chicago');
      case 14: return tr('New York');
      case 15: return tr('São Paulo');
      default: return tr('state|Off');
    }
  }

  function countdownName(w) {
    switch (w) {
      case 'newyear': return tr("New Year's Day");
      case 'valentine': return tr("Valentine's Day");
      case 'easter': return tr('Easter');
      case 'mother': return tr("Mother's Day");
      case 'father': return tr("Father's Day");
      case 'halloween': return tr('Halloween');
      case 'thanksgiving': return tr('Thanksgiving');
      case 'christmas': return tr('Christmas');
      default: return tr('state|Off');
    }
  }

  var AQI_COLORS = ['#30d158', '#ffd60a', '#ff9f0a', '#ff453a', '#bf5af2', '#a2384a'];

  function h24() { return new Date().getHours(); }

  function uvName(u) {
    if (u < 3) return tr('uv|Low');
    if (u < 6) return tr('uv|Moderate');
    if (u < 8) return tr('uv|High');
    if (u < 11) return tr('uv|Very High');
    return tr('uv|Extreme');
  }

  function aqiName(l) {
    switch (l) {
      case 0: return tr('air|Good');
      case 1: return tr('air|Moderate');
      case 2: return tr('air|Unhealthy for Sensitive Groups');
      case 3: return tr('air|Unhealthy');
      case 4: return tr('air|Very Unhealthy');
      default: return tr('air|Hazardous');
    }
  }

  function monthCard(now) {
    var title;
    try { title = now.toLocaleDateString(I18N.lang, {month: 'long', year: 'numeric'}); } catch (e) { title = ''; }
    // Without Intl (Tizen 2.4) the options are ignored and the whole date comes back: the month's name and the year then.
    if (!title || /\d{1,2}\D+\d{4}|\d{4}\D+\d{1,2}\D+\d{1,2}/.test(title)) title = I18N.dateNames('months')[now.getMonth()] + ' ' + now.getFullYear();
    // shortcut: Sunday first for the languages whose countries mostly start the week on it, else Monday; Intl's weekInfo isn't on TVs.
    var first = /^(en|pt|ja|ko|zh-TW|th|hi|id)/.test(I18N.lang) ? 0 : 1, names = I18N.dateNames('short');
    var html = '<table class="g-month"><tr>', i;
    for (i = 0; i < 7; i++) html += '<th>' + esc(names[(first + i) % 7].replace('.', '')) + '</th>';
    html += '</tr><tr>';
    var lead = (new Date(now.getFullYear(), now.getMonth(), 1).getDay() - first + 7) % 7;
    var days = new Date(now.getFullYear(), now.getMonth() + 1, 0).getDate();
    for (i = 0; i < lead + days; i++) {
      if (i > 0 && i % 7 === 0) html += '</tr><tr>';
      var day = i - lead + 1;
      html += i < lead ? '<td></td>' : '<td' + (day === now.getDate() ? ' class="today"' : '') + '>' + day + '</td>';
    }
    return card(title, html + '</tr></table>');
  }

  function moonName(p) {
    switch (p) {
      case 0: return tr('New Moon');
      case 1: return tr('Waxing Crescent');
      case 2: return tr('First Quarter');
      case 3: return tr('Waxing Gibbous');
      case 4: return tr('Full Moon');
      case 5: return tr('Waning Gibbous');
      case 6: return tr('Last Quarter');
      default: return tr('Waning Crescent');
    }
  }

  // MARK: - Dates (the same arithmetic as Glance.java)

  function epochDay(y, m, d) { return Math.round(Date.UTC(y, m - 1, d) / 86400000); }

  /** Day of the month of the nth weekday (1 Sunday … 7 Saturday) of a month (1–12). */
  function nthWeekday(y, m, wd, n) {
    var first = new Date(Date.UTC(y, m - 1, 1)).getUTCDay() + 1;
    return 1 + (wd - first + 7) % 7 + (n - 1) * 7;
  }

  function easter(y) {
    var a = y % 19, b = Math.floor(y / 100), c = y % 100, d = Math.floor(b / 4), e = b % 4, f = Math.floor((b + 8) / 25);
    var g = Math.floor((b - f + 1) / 3), h = (19 * a + b - d - g + 15) % 30, i = Math.floor(c / 4), k = c % 4;
    var l = (32 + 2 * e + 2 * i - h - k) % 7, m = Math.floor((a + 11 * h + 22 * l) / 451), x = h + l - 7 * m + 114;
    return [Math.floor(x / 31), x % 31 + 1];
  }

  function date(w, y) {
    switch (w) {
      case 'newyear': return [1, 1];
      case 'valentine': return [2, 14];
      case 'easter': return easter(y);
      case 'mother': return [5, nthWeekday(y, 5, 1, 2)];
      case 'father': return [6, nthWeekday(y, 6, 1, 3)];
      case 'halloween': return [10, 31];
      case 'thanksgiving': return [11, nthWeekday(y, 11, 5, 4)];
      default: return [12, 25];
    }
  }

  function daysUntil(w, y, m, d) {
    var today = epochDay(y, m, d), t = date(w, y), target = epochDay(y, t[0], t[1]);
    if (target < today) { t = date(w, y + 1); target = epochDay(y + 1, t[0], t[1]); }
    return target - today;
  }

  function week(day) { return Math.floor((day + 4) / 7); }   // Sunday-started; 1970-01-01 was a Thursday
  function recycling(anchor, day) { return ((week(day) - anchor) % 2 + 2) % 2 === 0; }

  var SYNODIC = 29.530588853, NEW_MOON = 947182440000;
  function moonAge(ms) { var d = (ms - NEW_MOON) / 86400000; return ((d % SYNODIC) + SYNODIC) % SYNODIC; }
  function moonPhase(age) { return Math.floor(age / SYNODIC * 8 + 0.5) % 8; }
  function daysToFull(age) { var to = SYNODIC / 2 - age; if (to < -0.5) to += SYNODIC; return Math.max(0, Math.round(to)); }
  function ofDay(day, n) { return ((day * 7 + 3) % n + n) % n; }

  function today() { var n = new Date(); return epochDay(n.getFullYear(), n.getMonth() + 1, n.getDate()); }

  /** Word, part of speech, meaning (English, as on Android). */
  var WORDS = [
    ["Petrichor", "noun", "the earthy smell after rain falls on dry ground"],
    ["Serendipity", "noun", "finding something good without looking for it"],
    ["Ephemeral", "adjective", "lasting a very short time"],
    ["Luminous", "adjective", "giving off a soft, steady light"],
    ["Halcyon", "adjective", "calm, peaceful and happy, often of times past"],
    ["Sonder", "noun", "the feeling that every stranger has a life as full as yours"],
    ["Mellifluous", "adjective", "sweet and smooth to hear"],
    ["Quixotic", "adjective", "hopeful and idealistic beyond what is practical"],
    ["Sanguine", "adjective", "cheerful and confident, even when things are hard"],
    ["Eloquent", "adjective", "speaking or writing clearly and movingly"],
    ["Resilient", "adjective", "able to recover quickly from difficulty"],
    ["Wanderlust", "noun", "a strong wish to travel"],
    ["Solace", "noun", "comfort in a sad or worrying time"],
    ["Ebullient", "adjective", "full of energy and excitement"],
    ["Penumbra", "noun", "the partly shaded edge of a shadow"],
    ["Lucid", "adjective", "clear and easy to understand"],
    ["Vellichor", "noun", "the quiet charm of a used bookshop"],
    ["Effervescent", "adjective", "bubbly, lively and enthusiastic"],
    ["Aplomb", "noun", "calm self-confidence under pressure"],
    ["Gossamer", "noun", "something very light, thin and delicate"],
    ["Nostalgia", "noun", "a fond longing for the past"],
    ["Tenacious", "adjective", "holding on firmly; not giving up"],
    ["Zenith", "noun", "the highest point of something"],
    ["Candor", "noun", "honesty that is open and direct"],
    ["Ineffable", "adjective", "too great to be put into words"],
    ["Verdant", "adjective", "green with grass or plants"],
    ["Brevity", "noun", "using few words; shortness"],
    ["Cascade", "noun", "a small waterfall, or a rush of things one after another"],
    ["Diligent", "adjective", "careful and hard-working"],
    ["Euphoria", "noun", "a feeling of intense happiness"],
    ["Felicity", "noun", "great happiness, or a well-chosen phrase"],
    ["Gregarious", "adjective", "fond of company; sociable"],
    ["Hiraeth", "noun", "a longing for a home you can't go back to"],
    ["Idyllic", "adjective", "extremely happy, peaceful or picturesque"],
    ["Jubilant", "adjective", "feeling or showing great joy"],
    ["Kinetic", "adjective", "relating to motion"],
    ["Labyrinth", "noun", "a complicated network of paths"],
    ["Meander", "verb", "to follow a winding course"],
    ["Nebula", "noun", "a cloud of gas and dust in space"],
    ["Oblivion", "noun", "the state of being unaware or forgotten"],
    ["Panacea", "noun", "a cure for every problem"],
    ["Quintessential", "adjective", "the most perfect example of something"],
    ["Reverie", "noun", "a pleasant daydream"],
    ["Saunter", "verb", "to walk in a slow, relaxed way"],
    ["Tranquil", "adjective", "free from disturbance; calm"],
    ["Ubiquitous", "adjective", "found everywhere"],
    ["Vivacious", "adjective", "attractively lively"],
    ["Whimsical", "adjective", "playfully quaint or fanciful"],
    ["Onomatopoeia", "noun", "a word that sounds like what it names, like buzz"],
    ["Zephyr", "noun", "a soft, gentle breeze"]
  ];

  /** Short lines from authors long in the public domain, and proverbs. */
  var QUOTES = [
    ["Well begun is half done.", "Aristotle"],
    ["The journey of a thousand miles begins with a single step.", "Lao Tzu"],
    ["It does not matter how slowly you go as long as you do not stop.", "Confucius"],
    ["Luck is what happens when preparation meets opportunity.", "Seneca"],
    ["Whatever you are, be a good one.", "Abraham Lincoln"],
    ["Act as if what you do makes a difference. It does.", "William James"],
    ["Do what you can, with what you have, where you are.", "Theodore Roosevelt"],
    ["Knowing is not enough; we must apply.", "Johann Wolfgang von Goethe"],
    ["Write it on your heart that every day is the best day in the year.", "Ralph Waldo Emerson"],
    ["Go confidently in the direction of your dreams.", "Henry David Thoreau"],
    ["The secret of getting ahead is getting started.", "Mark Twain"],
    ["Well done is better than well said.", "Benjamin Franklin"],
    ["Very little is needed to make a happy life.", "Marcus Aurelius"],
    ["Patience is bitter, but its fruit is sweet.", "Aristotle"],
    ["He who has a why to live can bear almost any how.", "Friedrich Nietzsche"],
    ["Simplicity is the ultimate sophistication.", "Leonardo da Vinci"],
    ["The only true wisdom is in knowing you know nothing.", "Socrates"],
    ["Keep your face always toward the sunshine.", "Walt Whitman"],
    ["Nothing is impossible to a willing heart.", "John Heywood"],
    ["Life is really simple, but we insist on making it complicated.", "Confucius"],
    ["Great things are done by a series of small things brought together.", "Vincent van Gogh"],
    ["Adopt the pace of nature: her secret is patience.", "Ralph Waldo Emerson"],
    ["A smooth sea never made a skilled sailor.", "English proverb"],
    ["Energy and persistence conquer all things.", "Benjamin Franklin"],
    ["The best time to plant a tree was twenty years ago. The next best time is now.", "Chinese proverb"],
    ["Dwell on the beauty of life.", "Marcus Aurelius"],
    ["The mind is everything. What you think you become.", "Buddha"],
    ["Quality is not an act, it is a habit.", "Aristotle"],
    ["No act of kindness, no matter how small, is ever wasted.", "Aesop"],
    ["Be not afraid of going slowly; be afraid only of standing still.", "Chinese proverb"]
  ];

  // MARK: - The card

  // Two columns of glass tiles framing the clock (GlanceView): cards alternate left and right; a column shows two where
  // they fit above the Dock, and its tiles take turns every 12 s, the columns 6 s apart.
  var el, isVisible, cards = [], cols = [], turn = 0, MAX_H = 754 - 196;

  function esc(s) { return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'); }

  var LEAGUE_NAMES = {nfl: 'NFL', nba: 'NBA', mlb: 'MLB', nhl: 'NHL', epl: 'Premier League', mls: 'MLS'};

  function card(title, body) { return (title ? '<div class="g-title">' + esc(title) + '</div>' : '') + body; }

  /** A world clock's time, or null where the TV has no Intl time zones (Tizen 2.x). */
  function zoneTime(now, zone) {
    try { return new Intl.DateTimeFormat(undefined, {hour: 'numeric', minute: '2-digit', timeZone: zone}).format(now); } catch (e) { return null; }
  }

  /** The lit part of a moon of radius r around (r, r): cycle fraction f, 0 new, 0.5 full. */
  function moonSvg(f, r) {
    var waning = f > 0.5, g = waning ? 1 - f : f, rx = r * Math.cos(2 * Math.PI * g), a = Math.abs(rx).toFixed(2), d = '';
    if (g >= 0.02) d = 'M' + r + ' 0A' + r + ' ' + r + ' 0 0 1 ' + r + ' ' + 2 * r + 'A' + a + ' ' + r + ' 0 0 ' + (rx > 0 ? 0 : 1) + ' ' + r + ' 0Z';
    return '<svg class="g-moon" width="' + 2 * r + '" height="' + 2 * r + '" viewBox="0 0 ' + 2 * r + ' ' + 2 * r + '">' +
      '<circle cx="' + r + '" cy="' + r + '" r="' + r + '" fill="rgba(255,255,255,0.2)"/>' +
      (d ? '<path d="' + d + '" fill="#f2ebdd"' + (waning ? ' transform="translate(' + 2 * r + ' 0) scale(-1 1)"' : '') + '/>' : '') + '</svg>';
  }

  function build() {
    var l = [], now = new Date(), y = now.getFullYear(), m = now.getMonth() + 1, d = now.getDate(), day = epochDay(y, m, d), i;
    if (Prefs.flag('glanceGreeting')) {
      var p = window.Profiles ? Profiles.current() : null, name = p && p.name ? String(p.name).replace(/^\s+|\s+$/g, '') : '', h = now.getHours();
      var part = h >= 5 && h < 12 ? 0 : h >= 12 && h < 18 ? 1 : 2, text;
      if (part === 0) text = name ? trf('Good morning, {name}', {name: name}) : tr('Good morning');
      else if (part === 1) text = name ? trf('Good afternoon, {name}', {name: name}) : tr('Good afternoon');
      else text = name ? trf('Good evening, {name}', {name: name}) : tr('Good evening');
      l.push(card(null, '<div class="g-big g-greet">' + esc(text) + '</div>'));
    }
    var wx = Data.weather;
    if (wx && Prefs.flag('glanceForecast')) {
      var evening = h24() >= 18 && wx.days.length > 0, fd = evening ? wx.days[0] : wx;
      l.push(card(evening ? tr('Tomorrow') : tr('Today'), '<div class="g-big g-mid">' + esc(trf('H:{max}', {max: Data.degrees(fd.max)}) + '   ' +
        trf('L:{min}', {min: Data.degrees(fd.min)})) + '</div><div class="g-line">' + esc(Data.condition(fd.code, evening || wx.isDay)) + '</div>'));
    }
    if (wx && Prefs.flag('glanceRain')) {
      var soon = -1, hrs = wx.hours24;
      for (i = 0; i < Math.min(12, hrs.length); i++) if (hrs[i].rain !== null && hrs[i].rain >= 50) { soon = i; break; }
      var rc = wx.code, now2 = rc >= 51 && rc <= 67 || rc >= 80 && rc <= 82 || rc >= 95, body;
      if (now2) body = '<div class="g-big g-mid">' + esc(tr('Raining now')) + '</div>';
      else if (soon >= 0) body = '<div class="g-big g-mid">' + esc(trf('Around {time}', {time: Data.time(hrs[soon].at)})) + '</div><div class="g-line">' +
        esc(trf('{n}% chance of rain', {n: hrs[soon].rain})) + '</div>';
      else body = '<div class="g-big g-mid">' + esc(tr('No rain soon')) + '</div><div class="g-line">' + esc(tr('In the next 12 hours')) + '</div>';
      l.push(card(tr('Rain Soon'), body));
    }
    var sun = wx && wx.sun ? wx.sun : [], t = now.getTime(), k;
    if (sun.length && Prefs.flag('glanceSun')) {
      var next = null;
      for (k = 0; k < sun.length && !next; k++) {
        if (sun[k].rise > t) next = trf('Sunrise {time}', {time: Data.time(sun[k].rise)});
        else if (sun[k].set > t) next = trf('Sunset {time}', {time: Data.time(sun[k].set)});
      }
      var light = Math.round((sun[0].set - sun[0].rise) / 60000);
      if (next) l.push(card(tr('Sunrise & Sunset'), '<div class="g-big g-mid">' + esc(next) + '</div><div class="g-line">' +
        esc(trf('{h} h {m} min of daylight', {h: Math.floor(light / 60), m: light % 60})) + '</div>'));
    }
    if (sun.length && Prefs.flag('glanceShabbat')) {
      // Candle lighting 18 minutes before Friday's sunset, Havdalah 42 minutes after Saturday's (Glance.shabbat).
      for (k = 0; k + 1 < sun.length; k++) {
        if (sun[k].weekday !== 5 || sun[k + 1].weekday !== 6 || sun[k + 1].set + 42 * 60000 <= t) continue;
        var candles = sun[k].set - 18 * 60000, end = sun[k + 1].set + 42 * 60000;
        l.push(card(tr('Shabbat'), (t >= candles ? '<div class="g-big g-mid">' + esc(tr('Shabbat Shalom')) + '</div>'
          : '<div class="g-big g-mid">' + esc(Data.time(candles)) + '</div><div class="g-line">' +
            esc(trf('Candle lighting, {day}', {day: I18N.dateNames('weekdays')[5]})) + '</div>') +
          '<div class="g-line">' + esc(trf('Havdalah {time}', {time: Data.time(end)})) + '</div>'));
        break;
      }
    }
    if (wx && wx.uv !== null && wx.uv !== undefined && Prefs.flag('glanceUv')) {
      var u = Math.round(wx.uv);
      l.push(card(tr('UV Index'), '<div class="g-big g-mid">' + esc(u + ' · ' + uvName(u)) + '</div>' +
        (wx.uvMax !== null ? '<div class="g-line">' + esc(trf("Today's highest: {n}", {n: Math.round(wx.uvMax)})) + '</div>' : '')));
    }
    var air = Prefs.flag('glanceAir') ? Data.air() : null;
    if (air !== null) {
      var lv = air <= 50 ? 0 : air <= 100 ? 1 : air <= 150 ? 2 : air <= 200 ? 3 : air <= 300 ? 4 : 5;
      l.push(card(tr('Air Quality'), '<div class="g-big g-mid g-bins"><i style="background:' + AQI_COLORS[lv] + '"></i>' + air + '</div>' +
        '<div class="g-line">' + esc(aqiName(lv)) + '</div>'));
    }
    var league = Prefs.value('glanceScores', 'off'), games = LEAGUE_NAMES[league] ? Data.games() : null;
    if (games && games.length) {
      var lines = '';
      for (i = 0; i < Math.min(4, games.length); i++) {
        var g = games[i];
        lines += '<div class="g-score">' + esc(g.state === 0 ? g.away + '  @  ' + g.home : g.away + '  ' + g.awayScore + ' – ' + g.homeScore + '  ' + g.home) + '</div>'
          + '<div class="g-line' + (g.state === 1 ? ' g-live' : '') + '">' + esc(g.state === 0 && g.start ? Data.time(g.start) : g.detail) + '</div>';
      }
      l.push(card(LEAGUE_NAMES[league], lines));
    }
    var rows = '', seen = {};
    for (i = 1; i <= 3; i++) {
      var z = Prefs.value('glanceClock' + i, 'off'), c = ZONES.indexOf(z), t = c >= 0 && !seen[z] ? zoneTime(now, z) : null;
      if (t) { seen[z] = true; rows += '<div class="g-clock"><span>' + esc(cityName(c)) + '</span><b>' + esc(t) + '</b></div>'; }
    }
    if (rows) l.push(card(tr('World Clocks'), rows));
    if (Prefs.flag('glanceWord')) {
      var w = WORDS[ofDay(day, WORDS.length)];
      l.push(card(tr('Word of the Day'), '<div class="g-big">' + esc(w[0]) + '</div><div class="g-line">' + esc(w[1] + ' · ' + w[2]) + '</div>'));
    }
    if (Prefs.flag('glanceQuote')) {
      var q = QUOTES[ofDay(day + 11, QUOTES.length)];
      l.push(card(tr('Quote of the Day'), '<div class="g-quote">“' + esc(q[0]) + '”</div><div class="g-line g-dim">— ' + esc(q[1]) + '</div>'));
    }
    var bin = parseInt(Prefs.value('glanceBins', 'off'), 10);
    if (bin >= 1 && bin <= 7) {
      var days = (bin - (now.getDay() + 1) + 7) % 7;
      var when = days === 0 ? tr('Tonight') : days === 1 ? tr('Tomorrow night') : trf('{day} night', {day: I18N.dateNames('weekdays')[bin - 1]});
      var recycle = !Prefs.flag('glanceRecycle') || recycling(Prefs.value('glanceRecycleWeek', 0), day + days);
      l.push(card(tr('Bin Night'), '<div class="g-big">' + esc(when) + '</div><div class="g-line g-bins"><i class="trash"></i>' + esc(tr('Trash')) +
        (recycle ? '<i class="recycle"></i>' + esc(tr('Recycling')) : '') + '</div>'));
    }
    var which = Prefs.value('glanceCountdown', 'off');
    if (COUNTDOWNS.indexOf(which) >= 0) {
      var n = daysUntil(which, y, m, d), nm = countdownName(which);
      l.push(card(tr('Countdown'), '<div class="g-big">' + esc(n === 0 ? nm : plural('plural|one:{n} day|other:{n} days', n)) + '</div>' +
        '<div class="g-line">' + esc(n === 0 ? tr('Today') : trf('until {name}', {name: nm})) + '</div>'));
    }
    if (Prefs.flag('glanceMonth')) l.push(monthCard(now));
    if (Prefs.flag('glanceMoon')) {
      var age = moonAge(now.getTime()), ph = moonPhase(age), full = daysToFull(age);
      var line = ph === 4 || full === 0 ? tr('Full moon tonight') : full === 1 ? tr('Full moon tomorrow')
        : plural('plural|one:Full moon in {n} day|other:Full moon in {n} days', full);
      l.push(card(tr('Moon'), moonSvg(age / SYNODIC, 30) + '<div class="g-big g-moonname">' + esc(moonName(ph)) + '</div><div class="g-line">' + esc(line) + '</div>'));
    }
    return l;
  }

  /** Column c's page from its card `start`: one tile, and the next one too if both fit. */
  function fill(c) {
    var col = cols[c], list = col.cards, html = '';
    col.shown = 0;
    if (!list.length) { col.node.innerHTML = ''; return; }
    col.node.innerHTML = '<div class="gtile">' + list[col.start] + '</div>';
    col.shown = 1;
    if (list.length > 1 && col.start + 1 < list.length) {
      html = '<div class="gtile">' + list[col.start + 1] + '</div>';
      col.node.insertAdjacentHTML('beforeend', html);
      if (col.node.offsetHeight > MAX_H) col.node.removeChild(col.node.lastChild);
      else col.shown = 2;
    }
  }

  function render() {
    el.style.display = cards.length ? 'block' : 'none';
    for (var c = 0; c < 2; c++) {
      cols[c].cards = [];
      for (var i = c; i < cards.length; i += 2) cols[c].cards.push(cards[i]);
      if (cols[c].start >= cols[c].cards.length) cols[c].start = 0;
      fill(c);
    }
  }

  /** Builds the cards again from the settings; on start, every 30 s and when a setting changes. */
  function update() {
    if (!el) return;
    cards = build();
    render();
  }

  function init(element, visible) {
    el = element;
    isVisible = visible;
    for (var c = 0; c < 2; c++) {
      var node = document.createElement('div');
      node.className = 'gcol ' + (c ? 'r' : 'l');
      el.appendChild(node);
      cols.push({node: node, cards: [], start: 0, shown: 0});
    }
    setInterval(function () { el.style.visibility = isVisible() ? 'visible' : 'hidden'; }, 500);
    setInterval(function () {
      var col = cols[turn++ % 2], c = col === cols[0] ? 0 : 1;
      if (col.shown >= col.cards.length || !isVisible()) return;
      col.node.style.opacity = '0';
      setTimeout(function () {
        col.start = col.start + col.shown >= col.cards.length ? 0 : col.start + col.shown;
        fill(c);
        col.node.style.opacity = '1';
      }, 260);
    }, 6000);
    update();
  }

  return {init: init, update: update, COUNTDOWNS: COUNTDOWNS, ZONES: ZONES, cityName: cityName, countdownName: countdownName,
    week: week, today: today};
})();
