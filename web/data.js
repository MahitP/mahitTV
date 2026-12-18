/*
 * What the home screen shows, kept in localStorage so it opens with numbers:
 *  - the picks: what's trending this week and recent releases, only from the streaming apps on this TV (TMDB, with
 *    the person's own free key from config.properties, or typed on the TV), three per hour;
 *  - weather, sunrise and sunset (Open-Meteo, every 30 min) and optional crypto prices (Binance, every 5 min).
 * Settings changed on the TV (Prefs) win over config.properties, as on Android. Built without a city (--generic), the
 * TV's time zone gives the city, and its country the currency and the region (zones.js).
 */
var CONFIG = window.CONFIG || {};

/**
 * Weekday and month names for formatDate on TVs without Intl (strings.js), here where translate.py finds them.
 * "months" is the form next to a day ("28 октября"), as the catalogues' patterns use it.
 */
I18N.dateNames = function (kind) {
  if (kind === 'months') {
    return [tr('monthday|January'), tr('monthday|February'), tr('monthday|March'), tr('monthday|April'),
      tr('monthday|May'), tr('monthday|June'), tr('monthday|July'), tr('monthday|August'), tr('monthday|September'),
      tr('monthday|October'), tr('monthday|November'), tr('monthday|December')];
  }
  if (kind === 'shortMonths') {
    return [tr('month|Jan'), tr('month|Feb'), tr('month|Mar'), tr('month|Apr'), tr('month|May'), tr('month|Jun'),
      tr('month|Jul'), tr('month|Aug'), tr('month|Sep'), tr('month|Oct'), tr('month|Nov'), tr('month|Dec')];
  }
  if (kind === 'weekdays') {
    return [tr('weekday|Sunday'), tr('weekday|Monday'), tr('weekday|Tuesday'), tr('weekday|Wednesday'),
      tr('weekday|Thursday'), tr('weekday|Friday'), tr('weekday|Saturday')];
  }
  return [tr('weekday|Sun'), tr('weekday|Mon'), tr('weekday|Tue'), tr('weekday|Wed'), tr('weekday|Thu'),
    tr('weekday|Fri'), tr('weekday|Sat')];
};

var Place = (function () {
  'use strict';
  var EURO = /^(AT|BE|BG|CY|DE|EE|ES|FI|FR|GR|HR|IE|IT|LT|LU|LV|MT|NL|PT|SI|SK)$/;

  /** A time zone's main city: {country, lat, lon, name}, or null. */
  function zone(name) {
    var all = window.ZONES || {}, v = all[name], hops = 0;
    while (v && v.charAt(0) === '=' && hops++ < 3) { name = v.slice(1); v = all[name]; }
    if (!v) return null;
    var p = v.split(',');
    return {country: p[0], lat: p[1], lon: p[2], name: p[3] || name.slice(name.lastIndexOf('/') + 1).replace(/_/g, ' ')};
  }

  var tz = zone(TV.zone()), set = CONFIG.latitude !== '' && CONFIG.latitude !== undefined;
  var country = (CONFIG.tmdbRegion || (tz ? tz.country : '') || 'US').toUpperCase();
  return {
    lat: set ? CONFIG.latitude : tz ? tz.lat : '40.7128',
    lon: set ? CONFIG.longitude : tz ? tz.lon : '-74.0060',
    city: CONFIG.city || (!set && tz ? tz.name : ''),
    country: country,
    currency: (CONFIG.currency || (country === 'BR' ? 'BRL' : EURO.test(country) ? 'EUR' : 'USD')).toUpperCase(),
    /** Fahrenheit for TVs in the US (by their time zone, or their language when it doesn't tell). */
    fahrenheit: tz ? tz.country === 'US' : /-US$/i.test(navigator.language || '')
  };
})();

/** `ms` within a day, whichever side of zero. */
function floorDay(ms) { return ((ms % 86400000) + 86400000) % 86400000; }

var Prefs = (function () {
  'use strict';
  var KEY = 'fmtv.prefs';
  var v = {};
  try { v = JSON.parse(localStorage.getItem(KEY)) || {}; } catch (e) {}
  function save() { try { localStorage.setItem(KEY, JSON.stringify(v)); } catch (e) {} }
  function pick(name, fallback) {
    if (OWN.indexOf(name) >= 0 && window.Profiles) return Profiles.store().get(name, fallback);
    return v[name] === undefined ? fallback : v[name];
  }
  // Kept per profile (docs/notes/MAHITTV-PROFILES-SPEC.md §1.3); the rest is for the whole TV.
  var OWN = ['theme', 'shelf', 'shelfConfig', 'wallpaper', 'clockScenes', 'clockColor', 'sounds', 'layout'];   // clockColor per profile, as Android's
  return {
    version: 0,
    language: function () { return pick('language', CONFIG.language || 'auto'); },
    temperature: function () { return pick('temperature', CONFIG.temperature || 'auto'); },
    theme: function () { return pick('theme', CONFIG.theme || 'auto'); },
    weather: function () { return pick('weather', true); },
    /** OK on the screensaver opens the title it shows, in its app; any other key only closes it (off by default). */
    saverWatch: function () { return pick('saverWatch', false) === true; },
    /** Text Size (tvOS 27's, for the whole TV): 'small' (90 %), 'default', 'large' (115 %) or 'xlarge' (130 %). */
    textSize: function () { var s = pick('textSize', 'default'); return /^(small|large|xlarge)$/.test(s) ? s : 'default'; },
    /** The same as a factor, for text drawn on a canvas (Android's Ui.textScale); CSS uses body.text-small/-large. */
    textScale: function () { var s = this.textSize(); return s === 'small' ? 0.9 : s === 'large' ? 1.15 : s === 'xlarge' ? 1.3 : 1; },
    /** Holiday Look (Holiday below): 'off' (the default), 'auto' (1 December to 6 January) or 'on'. */
    holiday: function () { var s = pick('holiday', 'off'); return s === 'auto' || s === 'on' ? s : 'off'; },
    /** An on/off setting that's off until turned on (the Holiday Look's extras, the sun tint); the widgets (glance.js)
     *  are on by default, as on Android. */
    flag: function (key) { return pick(key, /^glance(Forecast|Hourly|Date|Analog|Month)$/.test(key)) === true; },
    /** Any other setting, as stored (the Glance card's choices). */
    value: function (key, fallback) { return pick(key, fallback); },
    /** Weather Effects: 'off', 'live' (follows the forecast), 'rain' or 'snow'. */
    weatherFx: function () { var s = pick('weatherFx', 'off'); return /^(live|rain|snow)$/.test(s) ? s : 'off'; },
    /** The screensaver, for the whole TV: 'photos' (the picks, the default), 'shuffle', 'nature', 'aurora', 'aerials', 'black' or 'welly' (Sleepy Welly). */
    saverStyle: function () { var s = pick('saverStyle', 'photos'); return /^(shuffle|nature|aurora|aerials|black|welly)$/.test(s) ? s : 'photos'; },
    /** Nature Clock's scene: 'rotate' (a new one every minute; Android's id, and the web's old 'shuffle') or one of saver.js's SCENES ids. */
    saverScene: function () { var s = pick('saverScene', 'rotate'); return /^(night|golden|water|fog|dawn|mountains|dusk|glen|mist)$/.test(s) ? s : 'rotate'; },
    /** The scenes' clock colour (saver.js INKS): 'auto' (from the photo), a fixed colour or 'glass'. */
    clockColor: function () { var s = pick('clockColor', 'auto'); return /^(white|cream|sky|mint|lilac|rose|amber|ink|glass)$/.test(s) ? s : 'auto'; },
    /** Nature Clock's digits: 'tall' (Antonio, Tall Glass) or 'rounded' (Varela Round). */
    saverClock: function () { return pick('saverClock', 'tall') === 'rounded' ? 'rounded' : 'tall'; },
    /** The weather card's forecast: 'hours' (the next 6 hours) or 'days' (the next 5 days). */
    forecast: function () { return pick('forecast', 'hours') === 'days' ? 'days' : 'hours'; },
    /** The screen's brightness, 0–100 (Control Center's slider, [ and ]): a dimmer over everything below 100. */
    brightness: function () { var b = +pick('brightness', 100); return isNaN(b) ? 100 : Math.max(0, Math.min(100, b)); },
    /** The glass: 'liquid' (refractive rims and highlights, the default) or 'frosted' (a plain soft blur). */
    glass: function () { return pick('glass', 'liquid') === 'frosted' ? 'frosted' : 'liquid'; },
    /** The Top Shelf: 'app' (the focused app's Continue Watching), 'picks', 'all' (any app's) or 'off'. */
    topShelf: function () { var s = pick('topShelf', 'app'); return /^(picks|all|off)$/.test(s) ? s : 'app'; },
    /** Settings: 'full' (tvOS's two panes) or 'sidebar' (a Liquid Glass sidebar over the home screen). */
    settingsStyle: function () { return pick('settingsStyle', 'full') === 'sidebar' ? 'sidebar' : 'full'; },
    /** The welcome setup has run (false on a new TV, and after Run Setup Again). */
    setupDone: function () { return pick('setupDone', false) === true; },
    quotes: function () { return pick('quotes', CONFIG.showCrypto !== false); },
    coin: function (i) { var c = pick('coins', null); return c ? c[i] !== false : true; },
    /** All Apps as this profile arranged it (layout.js): {grid, folders}, or null. */
    layout: function () { return pick('layout', null); },
    /** The current profile's Dock: its own, else default_dock_apps, else null (the built-in list). */
    shelf: function () { return pick('shelf', null) || ((CONFIG.defaultDock && CONFIG.defaultDock.length) ? CONFIG.defaultDock.slice() : null); },
    /**
     * The profile's normalized wallpaper catalogue ID; Clock Scenes is the default, and every profile moved to it once
     * when it came (as on Android); after that their choice stays.
     */
    wallpaper: function () {
      if (window.Profiles && !pick('clockScenes', false)) {
        Profiles.store().set('clockScenes', true);
        Profiles.store().set('wallpaper', 'live:clock');
      }
      var raw = pick('wallpaper', 'live:clock');
      var clean = Wallpaper.normalize(raw);
      if (window.Profiles && clean !== raw) Profiles.store().set('wallpaper', clean);
      return clean;
    },
    /** Cartoons and anime out of the picks (Home Settings), or config.properties' hide_animation. */
    hideAnimation: function () { return pick('hideAnimation', CONFIG.hideAnimation === true) === true; },
    /** The weather's city, picked on the TV (Home Settings → City), or config.properties' (or the time zone's). */
    city: function () { return pick('city', Place.city); },
    latitude: function () { return pick('latitude', Place.lat); },
    longitude: function () { return pick('longitude', Place.lon); },
    /** The TMDB key typed on the TV (Home Settings → TMDB key), or config.properties' ('' for none). */
    tmdbKey: function () { return String(pick('tmdbKey', CONFIG.tmdbKey || '')).trim(); },
    /** True when the key in use was typed on the TV (Remove takes it back to config.properties'). */
    tmdbKeyOnTV: function () { return v.tmdbKey !== undefined; },
    /** Gemini's key, for Welly: typed on the TV, or config.properties'. */
    geminiKey: function () { return String(pick('geminiKey', CONFIG.geminiKey || '')).trim(); },
    geminiKeyOnTV: function () { return v.geminiKey !== undefined; },
    setCity: function (name, lat, lon) { v.city = name; v.latitude = lat; v.longitude = lon; save(); this.version++; },
    /** Streaming services (keys like "netflix") whose titles are left out of the picks. */
    serviceOff: function (key) { return pick('servicesOff', []).indexOf(key) >= 0; },
    setServiceOff: function (key, off) {
      var list = pick('servicesOff', []).filter(function (k) { return k !== key; });
      if (off) list.push(key);
      this.set('servicesOff', list);
    },
    openPicks: function () { return pick('openPicks', CONFIG.openPicksIn === 'nuvio' ? 'nuvio' : 'apps'); },
    /** The Liquid Glass intro at power-on (for the whole TV). */
    intro: function () { return pick('intro', true) !== false; },
    /** The interface's sounds (sound.js): the focus tick, select, the knock, toggles, sheets (Navigation sounds). */
    sounds: function () { return pick('sounds', true) !== false; },
    /** The profile in use (an index into CONFIG.profiles, or the default one). */
    profile: function () { return pick('profile', 0); },
    /** The shelf_apps of the build that last set the shelf, so a new one wins once over the TV's choice. */
    shelfConfig: function () { return pick('shelfConfig', ''); },
    set: function (name, value) {
      if (name === 'wallpaper') value = Wallpaper.normalize(value);
      // A wallpaper picked before the one-time move to Clock Scenes ran stays picked.
      if (name === 'wallpaper' && window.Profiles) Profiles.store().set('clockScenes', true);
      if (OWN.indexOf(name) >= 0 && window.Profiles) Profiles.store().set(name, value);
      else { v[name] = value; save(); }
      this.version++;
    },
    setCoin: function (i, on) {
      var c = (pick('coins', null) || [true, true, true, true]).slice();
      c[i] = on;
      this.set('coins', c);
    }
  };
})();

var Data = (function () {
  'use strict';

  function store(key, value) { try { localStorage.setItem('fmtv.' + key, JSON.stringify(value)); } catch (e) {} }
  function stored(key) { try { return JSON.parse(localStorage.getItem('fmtv.' + key)); } catch (e) { return null; } }

  /** GET a JSON document; done(error, json). */
  function get(url, headers, done) {
    var x = new XMLHttpRequest();
    var over = false;
    x.open('GET', url, true);
    x.timeout = 10000;
    for (var h in headers) if (headers.hasOwnProperty(h)) x.setRequestHeader(h, headers[h]);
    x.onreadystatechange = function () {
      if (x.readyState !== 4 || over) return;
      over = true;
      if (x.status !== 200) { done(new Error(x.status === 401 ? 'TMDB rejected the key' : 'HTTP ' + x.status)); return; }
      var json;
      try { json = JSON.parse(x.responseText); } catch (e) { done(e); return; }
      done(null, json);
    };
    x.ontimeout = x.onerror = function () { if (!over) { over = true; done(new Error('no connection')); } };
    x.send();
  }

  /**
   * Open-Meteo, over plain http where https fails: its certificate chains to Let's Encrypt's ISRG root, which 2015 and
   * 2016 TVs (Tizen 2.3 and 2.4) don't trust. Only the city's coordinates and the forecast go in the clear. Each call
   * tries https first, so a newer TV whose request once timed out doesn't stay on http.
   */
  function getMeteo(path, done) {
    get('https://' + path, {}, function (err, body) {
      // A certificate the TV doesn't trust ends as a network error: status 0, or onerror.
      if (err && /^(no connection|HTTP 0)$/.test(err.message)) {
        get('http://' + path, {}, done);
        return;
      }
      done(err, body);
    });
  }

  var listeners = [];
  function changed() { for (var i = 0; i < listeners.length; i++) listeners[i](); }

  // MARK: - Weather

  function place() { return Prefs.latitude() + ',' + Prefs.longitude(); }
  // Both forecasts in one answer, the next 48 hours and today plus 7 days: Home Settings → Forecast switches without
  // asking again, and offline too. The forecast overlay (weather.js) uses the longer lists and the extra fields.
  var QUERY = '&current=temperature_2m,weather_code,is_day,relative_humidity_2m,wind_speed_10m,uv_index'
      + '&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code,precipitation_probability_max,uv_index_max'
      + '&hourly=temperature_2m,weather_code,is_day,precipitation_probability&timezone=auto&forecast_days=8&forecast_hours=48';
  var weather = null, weatherAt = 0, fetchingWeather = false, weatherFailed = false;
  (function () {
    var w = stored('weather');
    // Fetched with another query (an older version): shown, and fetched again now.
    if (w && w.place === place()) { weather = parseWeather(w.body); weatherAt = w.query === QUERY ? w.at : 0; }
  })();

  /** "2026-10-20T18:31" at the location (Open-Meteo's local time) → epoch ms. */
  function localTime(iso, offsetSeconds) {
    var m = /^(\d+)-(\d+)-(\d+)T(\d+):(\d+)/.exec(iso || '');
    if (!m) return 0;
    return Date.UTC(+m[1], m[2] - 1, +m[3], +m[4], +m[5]) - offsetSeconds * 1000;
  }

  function parseWeather(o) {
    if (!o || !o.current) return null;
    var off = o.utc_offset_seconds || 0, dl = o.daily, now = Date.now();
    var w = {
      temp: o.current.temperature_2m, code: o.current.weather_code, isDay: o.current.is_day !== 0,
      max: dl.temperature_2m_max[0], min: dl.temperature_2m_min[0],
      sunrise: localTime(dl.sunrise[0], off), sunset: localTime(dl.sunset[0], off), hours: [], days: [],
      // The forecast overlay's: humidity (%), wind (km/h), 24 hours from this one, and 7 days from today.
      humidity: o.current.relative_humidity_2m, wind: o.current.wind_speed_10m, hours24: [], days7: [],
      // The Glance card's UV index: now and today's highest (null when unknown).
      uv: typeof o.current.uv_index === 'number' ? o.current.uv_index : null,
      uvMax: dl.uv_index_max && typeof dl.uv_index_max[0] === 'number' ? dl.uv_index_max[0] : null
    };
    // Every forecast day's weekday (0 Sunday), sunrise and sunset: the Glance card's sun and Shabbat times.
    w.sun = [];
    for (var sd = 0; dl.sunrise && dl.sunset && sd < dl.time.length; sd++) {
      var dp = dl.time[sd].split('-');
      w.sun.push({weekday: new Date(Date.UTC(+dp[0], dp[1] - 1, +dp[2], 12)).getUTCDay(), rise: localTime(dl.sunrise[sd], off),
        set: localTime(dl.sunset[sd], off)});
    }
    var hr = o.hourly, lastHour = -1, lastHour24 = -1;
    // The night the clocks go back has one hour twice (1 AM EDT, then 1 AM EST): keep the first, so no label repeats.
    for (var i = 0; hr && i < hr.time.length && w.hours.length < 6; i++) {
      var at = localTime(hr.time[i], off);
      if (at <= now || new Date(at).getHours() === lastHour) continue;
      lastHour = new Date(at).getHours();
      w.hours.push({at: at, temp: hr.temperature_2m[i], code: hr.weather_code[i], day: !hr.is_day || hr.is_day[i] !== 0});
    }
    var hourStart = now - 3600000;
    for (var h = 0; hr && h < hr.time.length && w.hours24.length < 24; h++) {
      var hat = localTime(hr.time[h], off);
      if (hat <= hourStart || new Date(hat).getHours() === lastHour24) continue;
      lastHour24 = new Date(hat).getHours();
      w.hours24.push({at: hat, temp: hr.temperature_2m[h], code: hr.weather_code[h], day: !hr.is_day || hr.is_day[h] !== 0,
        rain: hr.precipitation_probability ? hr.precipitation_probability[h] : null, now: w.hours24.length === 0});
    }
    for (var t = 0; dl.weather_code && t < dl.time.length && w.days7.length < 7; t++) {
      if (localTime(dl.time[t] + 'T12:00', off) + 12 * 3600000 <= now) continue;   // days already over at the city
      var q = dl.time[t].split('-');
      w.days7.push({at: new Date(+q[0], q[1] - 1, +q[2], 12).getTime(), max: dl.temperature_2m_max[t], min: dl.temperature_2m_min[t],
        code: dl.weather_code[t], rain: dl.precipitation_probability_max ? dl.precipitation_probability_max[t] : null,
        today: w.days7.length === 0});
    }
    // The next 5 days, from tomorrow (none in a forecast cached before the days). Only days that haven't started at
    // the city: today, and past days in a forecast cached offline, are left out.
    for (var j = 0; dl.weather_code && j < dl.time.length && w.days.length < 5; j++) {
      if (localTime(dl.time[j] + 'T12:00', off) - 12 * 3600000 <= now) continue;
      var p = dl.time[j].split('-');   // named by its noon on the TV's clock, right even with the city far away
      w.days.push({at: new Date(+p[0], p[1] - 1, +p[2], 12).getTime(), max: dl.temperature_2m_max[j],
        min: dl.temperature_2m_min[j], code: dl.weather_code[j]});
    }
    return w;
  }

  function refreshWeather() {
    var now = Date.now();
    if (fetchingWeather || (now - weatherAt < 30 * 60000 && now >= weatherAt)) return;
    fetchingWeather = true;
    var at = place();
    getMeteo('api.open-meteo.com/v1/forecast?latitude=' + Prefs.latitude() + '&longitude=' + Prefs.longitude() + QUERY, function (err, body) {
      fetchingWeather = false;
      if (at !== place()) { refreshWeather(); return; }   // another city was picked meanwhile
      if (err) { if (!weatherFailed) { weatherFailed = true; changed(); } return; }
      weatherFailed = false;
      weather = parseWeather(body);
      weatherAt = Date.now();
      store('weather', {place: at, body: body, at: weatherAt, query: QUERY});
      changed();
    });
  }

  // The Glance card's air quality (US AQI now), fetched only while that card is on, once an hour.
  var aqi = null, aqiAt = 0, aqiFor = '', fetchingAqi = false;
  function refreshAir() {
    var now = Date.now(), at = place();
    if (!Prefs.flag('glanceAir') || fetchingAqi || (at === aqiFor && now - aqiAt < 3600000 && now >= aqiAt)) return;
    fetchingAqi = true;
    getMeteo('air-quality-api.open-meteo.com/v1/air-quality?latitude=' + Prefs.latitude() + '&longitude=' + Prefs.longitude()
        + '&current=us_aqi', function (err, body) {
      fetchingAqi = false;
      if (err || !body || !body.current || typeof body.current.us_aqi !== 'number') return;
      aqi = Math.round(body.current.us_aqi);
      aqiAt = Date.now();
      aqiFor = at;
      changed();
    });
  }

  /** Scores (Glance card): one league's games from ESPN's public scoreboard, every 5 minutes while a league is picked. */
  var LEAGUES = {nfl: 'football/nfl', nba: 'basketball/nba', mlb: 'baseball/mlb', nhl: 'hockey/nhl', epl: 'soccer/eng.1', mls: 'soccer/usa.1',
    laliga: 'soccer/esp.1', seriea: 'soccer/ita.1', bundesliga: 'soccer/ger.1', ucl: 'soccer/uefa.champions', ncaaf: 'football/college-football', ncaab: 'basketball/mens-college-basketball', wnba: 'basketball/wnba'};
  var games = null, gamesAt = 0, gamesFor = '', fetchingGames = false;
  function refreshScores() {
    var now = Date.now(), league = Prefs.value('glanceScores', 'off');
    if (!LEAGUES[league] || fetchingGames || (league === gamesFor && now - gamesAt < 300000 && now >= gamesAt)) return;
    fetchingGames = true;
    get('https://site.api.espn.com/apis/site/v2/sports/' + LEAGUES[league] + '/scoreboard', {}, function (err, body) {
      fetchingGames = false;
      if (err || !body || !body.events) return;
      var out = [];
      for (var i = 0; i < body.events.length; i++) {
        var e = body.events[i], c = e.competitions && e.competitions[0], type = (e.status && e.status.type) || {}, g = {};
        if (!c || !c.competitors) continue;
        for (var t = 0; t < c.competitors.length; t++) {
          var team = c.competitors[t], name = team.team ? team.team.abbreviation : '';
          if (team.homeAway === 'home') { g.home = name; g.homeScore = team.score; } else { g.away = name; g.awayScore = team.score; }
        }
        g.state = type.state === 'in' ? 1 : type.state === 'post' ? 2 : 0;
        g.detail = type.shortDetail || '';
        g.start = Date.parse(e.date) || 0;
        if (g.home && g.away) out.push(g);
      }
      out.sort(function (a, b) {   // playing, then to come by start, then over
        var ra = a.state === 1 ? 0 : a.state === 0 ? 1 : 2, rb = b.state === 1 ? 0 : b.state === 0 ? 1 : 2;
        return ra !== rb ? ra - rb : a.start - b.start;
      });
      games = out;
      gamesAt = Date.now();
      gamesFor = league;
      changed();
    });
  }

  /** Places with this name (Open-Meteo, in the app's language): done(error, [{label, city, lat, lon}]). */
  function findCity(name, done) {
    var lang = I18N.lang.replace(/-.*/, '');   // Open-Meteo takes the language without the country
    getMeteo('geocoding-api.open-meteo.com/v1/search?count=10&format=json&language=' + lang + '&name='
        + encodeURIComponent(name.trim()), function (err, body) {
      if (err) { done(err); return; }
      var results = (body && body.results) || [], out = [], seen = {};
      for (var i = 0; i < results.length; i++) {
        var r = results[i], city = r.name || '';
        if (!city || typeof r.latitude !== 'number' || typeof r.longitude !== 'number') continue;
        var label = city, parts = [r.admin1, r.country];
        for (var j = 0; j < parts.length; j++) if (parts[j] && parts[j] !== city) label += ', ' + parts[j];
        if (seen['#' + label]) continue;   // places with the same name, state and country read the same
        seen['#' + label] = true;
        out.push({label: label, city: city, lat: r.latitude.toFixed(4), lon: r.longitude.toFixed(4)});
      }
      done(null, out);
    });
  }

  // MARK: - Prices

  var COINS = ['BTC', 'ETH', 'SOL', 'USDT'];
  var CURRENCY = Place.currency;
  var QUOTE = CURRENCY === 'USD' ? 'USDT' : CURRENCY;
  /** Binance refuses the whole request when it has no pairs in the currency (INR...): the prices go in dollars then. */
  function inDollars() {
    store('dollarsFor', CURRENCY);
    CURRENCY = 'USD';
    QUOTE = 'USDT';
  }
  /** A pair with no trade for a day: Binance halted it and keeps answering with the frozen last price (AUD since 2026-10-06). */
  function halted(list) {
    for (var i = 0; list && i < list.length; i++) if (list[i].closeTime > 0 && Date.now() - list[i].closeTime > 864e5) return true;
    return false;
  }
  if (stored('dollarsFor') === CURRENCY && CURRENCY !== 'USD') {
    CURRENCY = 'USD';
    QUOTE = 'USDT';
  }
  var prices = [NaN, NaN, NaN, NaN], changes = [NaN, NaN, NaN, NaN], pricesAt = 0, fetchingPrices = false;

  /** Indexes in COINS of the coins that are on (the dollar only in Brazilian reais, where Binance lists it). */
  function activeCoins() {
    var out = [];
    if (!Prefs.quotes()) return out;
    for (var i = 0; i < COINS.length; i++) if (Prefs.coin(i) && (i < 3 || CURRENCY === 'BRL')) out.push(i);
    return out;
  }

  function parsePrices(list) {
    var found = 0;
    for (var i = 0; list && i < list.length; i++) {
      for (var k = 0; k < COINS.length; k++) {
        if (list[i].symbol !== COINS[k] + QUOTE) continue;
        found++;
        var last = parseFloat(list[i].lastPrice), open = parseFloat(list[i].openPrice);
        prices[k] = last;
        changes[k] = open > 0 ? (last - open) / open * 100 : NaN;
      }
    }
    return found;
  }

  (function () {
    var p = stored('prices');
    if (p && p.quote === QUOTE && parsePrices(p.body)) pricesAt = p.at;
  })();

  function refreshPrices() {
    var coins = activeCoins(), now = Date.now();
    if (!coins.length || fetchingPrices || (now - pricesAt < 5 * 60000 && now >= pricesAt)) return;
    fetchingPrices = true;
    var symbols = coins.map(function (i) { return '%22' + COINS[i] + QUOTE + '%22'; }).join(',');
    var path = '/api/v3/ticker/24hr?type=MINI&symbols=%5B' + symbols + '%5D';
    // Binance.com refuses the US (HTTP 451); Binance.US answers the same call in dollars. data-api.binance.vision is
    // Binance's own address for public market data, with Binance.com's pairs on another domain and certificate chain:
    // it answers where a network blocks or intercepts api.binance.com (#375). A refusal skips it.
    var hosts = ['https://api.binance.com', 'https://data-api.binance.vision', 'https://api.binance.us'];
    (function next(h, refused) {
      get(hosts[h] + path, {}, function (err, body) {
        // A pair Binance doesn't list (HTTP 400): the prices go in dollars. Binance.US has only dollar pairs: its 400
        // counts only where Binance.com refuses the US (HTTP 451), not after a timeout or a 5xx there.
        if (err && err.message === 'HTTP 400' && QUOTE !== 'USDT' && (h < 2 || refused)) { fetchingPrices = false; inDollars(); refreshPrices(); return; }
        // Halted: dollars for this run, not saved like the 400's (the market may open again).
        if (!err && QUOTE !== 'USDT' && halted(body)) { fetchingPrices = false; CURRENCY = 'USD'; QUOTE = 'USDT'; refreshPrices(); return; }
        if (err || !parsePrices(body)) {
          var refusal = !!err && err.message === 'HTTP 451';
          if (h + 1 < hosts.length && !(err && err.message === 'HTTP 400')) next(refusal ? 2 : h + 1, refused || refusal);
          else fetchingPrices = false;
          return;
        }
        fetchingPrices = false;
        pricesAt = Date.now();
        store('prices', {quote: QUOTE, body: body, at: pricesAt});
        changed();
      });
    })(0);
  }

  // MARK: - Picks (TMDB)

  var KEY = Prefs.tmdbKey();
  var REGION = Place.country;
  var API = 'https://api.tmdb.org/3';   // TMDB's own mirror of api.themoviedb.org: some ISPs block the other name (#327)

  /** Service name on TMDB (part of it, lowercase) → our key, how to find its app on the TV (id, name), its name. */
  var SERVICES = [
    ['netflix', 'netflix', /^netflix$/, /netflix/i, 'Netflix'],
    ['prime video', 'prime', /^amazon$/, /prime video|amazon/i, 'Prime Video'],
    ['disney', 'disney', /disney/, /disney/i, 'Disney+'],
    ['hulu', 'hulu', /^hulu/, /hulu/i, 'Hulu'],
    ['paramount', 'paramount', /paramount|cbs/, /paramount/i, 'Paramount+'],
    ['peacock', 'peacock', /peacock/, /peacock/i, 'Peacock'],
    ['globoplay', 'globoplay', /globoplay/, /globoplay/i, 'Globoplay'],
    ['max', 'max', /(^|\.)hbo|wbd|\.max/, /^(hbo )?max$|hbo max/i, 'Max'],
    ['apple tv', 'appletv', /appletv|apple\.tv/, /apple tv/i, 'Apple TV'],
    ['hotstar', 'hotstar', /hotstar/, /hotstar/i, 'JioHotstar'],
    ['crunchyroll', 'crunchyroll', /crunchyroll/, /crunchyroll/i, 'Crunchyroll'],
    ['now tv', 'now', /nowtv|now\.tv/, /^now( tv)?$/i, 'NOW']
  ];

  var installed = [];   // the TV's apps, from TV.apps()

  /** A service whose app is on the TV and that the person hasn't switched off in Home Settings (Picks from). */
  function usable(key) { return !!appFor(key) && !Prefs.serviceOff(key); }

  /** The streaming services whose app is on this TV, as {key, name}, for Home Settings. */
  function services() {
    var out = [];
    for (var s = 0; s < SERVICES.length; s++) if (appFor(SERVICES[s][1])) out.push({key: SERVICES[s][1], name: SERVICES[s][4]});
    return out;
  }

  /** The installed app for a service key, or null. */
  function appFor(key) {
    for (var s = 0; s < SERVICES.length; s++) {
      if (SERVICES[s][1] !== key) continue;
      for (var i = 0; i < installed.length; i++) {
        if (SERVICES[s][2].test(installed[i].id) || SERVICES[s][3].test(installed[i].title)) return installed[i];
      }
    }
    return null;
  }

  /** "… Amazon Channel" is sold inside another app; Apple TV is only the streaming service (350; 2 is the store). */
  function service(providerName, providerId) {
    var n = (providerName || '').toLowerCase();
    if (n.indexOf(' channel') >= 0) return null;
    for (var i = 0; i < SERVICES.length; i++) {
      var s = SERVICES[i];
      if (s[1] === 'appletv' && providerId !== 350) continue;
      if (s[0] === 'max' ? /\bmax\b/.test(n) : n.indexOf(s[0]) >= 0) return s;
    }
    return null;
  }

  function tmdb(path, done, key) {
    key = key || KEY;
    var bearer = key.indexOf('eyJ') === 0;   // read access token (v4) or API key (v3)
    var url = API + path + (bearer ? '' : (path.indexOf('?') >= 0 ? '&' : '?') + 'api_key=' + encodeURIComponent(key));
    get(url, bearer ? {Authorization: 'Bearer ' + key, Accept: 'application/json'} : {Accept: 'application/json'}, done);
  }

  /** Asks TMDB whether a key works before it's saved: done(error), with error.rejected when TMDB said no. */
  function checkKey(key, done) {
    tmdb('/configuration', function (err) {
      if (err && /rejected/.test(err.message)) err.rejected = true;
      done(err || null);
    }, key);
  }

  var cache = stored('recs') || {};
  var picks = cache.picks || [], listAt = cache.listAt || 0, period = cache.period, listLang = cache.lang || '', stamp = cache.stamp || '';
  var fetchingRecs = false, failedAt = 0, recsError = '';

  function saveRecs() { store('recs', {picks: picks, listAt: listAt, period: period, lang: listLang, stamp: stamp}); }

  function hourPeriod(d) {
    var h = d.getHours();
    return h >= 5 && h < 12 ? 0 : h >= 12 && h < 18 ? 1 : 2;
  }

  function sourceStamp() {
    var s = KEY.length + ':' + KEY.slice(-6) + ':' + REGION + (Prefs.hideAnimation() ? ':no-animation' : '');
    for (var i = 0; i < SERVICES.length; i++) s += usable(SERVICES[i][1]) ? '1' : '0';
    return s;
  }

  function franchise(title) {
    var t = (title || '').toLowerCase(), cut = t.indexOf(':');
    if (cut < 0) cut = t.indexOf(' - ');
    return (cut > 0 ? t.slice(0, cut) : t).replace(/^\s+|\s+$/g, '');
  }

  /** This hour's three picks: movies ("movie"), shows ("tv") or both (null). */
  function now(kind) {
    var list = [];
    if (window.PREVIEW_PICKS) {   // preview builds without a key (preview/preview.js)
      for (var k = 0; k < PREVIEW_PICKS.length; k++) if (kind === null || kind === PREVIEW_PICKS[k].kind) list.push(PREVIEW_PICKS[k]);
      return kind === null ? list.slice(0, 3) : list;
    }
    if (!KEY) return list;
    for (var i = 0; i < picks.length; i++) {
      var p = picks[i];
      if ((kind === null || kind === p.kind) && (!p.detailed || (p.app && usable(p.app)))) list.push(p);
    }
    if (!list.length) return list;
    var hour = Math.floor(Date.now() / 3600000), out = [], seen = {}, n = 3;
    for (var j = 0; j < list.length && out.length < n; j++) {
      var q = list[(hour * n + j) % list.length], f = franchise(q.title);
      if (!seen[f]) { seen[f] = true; out.push(q); }
    }
    return out;
  }

  /** TMDB's language, as on Android: Latin American Spanish unless the TV is in Spain, and Germany's German. */
  function lang() {
    if (I18N.lang === 'es') return /-ES\b/i.test(navigator.language || '') ? 'es-ES' : 'es-MX';
    if (I18N.lang === 'de') return 'de-DE';   // TMDB's de-AT and de-CH have few translations of their own
    return I18N.locale();
  }

  function day(offset) {
    var d = new Date(Date.now() + offset * 86400000);
    function two(n) { return (n < 10 ? '0' : '') + n; }
    return d.getFullYear() + '-' + two(d.getMonth() + 1) + '-' + two(d.getDate());
  }

  /** TMDB's genres that it leaves in English in some languages. */
  function genre(name) {
    switch (name) {
      case 'Action & Adventure': return tr('genre|Action & Adventure');
      case 'Sci-Fi & Fantasy': return tr('genre|Sci-Fi & Fantasy');
      case 'War & Politics': return tr('genre|War & Politics');
      case 'Kids': return tr('genre|Kids');
      case 'News': return tr('genre|News');
      case 'Soap': return tr('genre|Soap');
      case 'Talk': return tr('genre|Talk');
      default: return name;
    }
  }

  /** The best backdrop: no text over it, the largest, then the best rated. */
  function bestBackdrop(images) {
    var list = images && images.backdrops, best = null, score = -1;
    for (var i = 0; list && i < list.length; i++) {
      var b = list[i];
      if (!b.file_path) continue;
      var s = (b.iso_639_1 === null ? 1e7 : 0) + Math.min(b.width || 0, 3840) * 100 + (b.vote_average || 0);
      if (s > score) { score = s; best = b.file_path; }
    }
    return best;
  }

  /** The age rating in the region (then the US): "PG-13", "TV-MA"; '' without one. */
  function certification(kind, o) {
    var regions = [REGION, 'US'];
    for (var r = 0; r < regions.length; r++) {
      if (kind === 'movie') {
        var rel = o.release_dates && o.release_dates.results || [];
        for (var i = 0; i < rel.length; i++) {
          if (rel[i].iso_3166_1 !== regions[r]) continue;
          var dates = rel[i].release_dates || [];
          for (var j = 0; j < dates.length; j++) if (dates[j].certification) return dates[j].certification;
        }
      } else {
        var cr = o.content_ratings && o.content_ratings.results || [];
        for (var k = 0; k < cr.length; k++) if (cr[k].iso_3166_1 === regions[r] && cr[k].rating) return cr[k].rating;
      }
    }
    return '';
  }

  /** The title's logo (a transparent title treatment): in the TV's language, else English, else one without text. */
  function bestLogo(images) {
    var list = images && images.logos || [], langs = [I18N.base, 'en', null];
    for (var l = 0; l < langs.length; l++) {
      for (var i = 0; i < list.length; i++) {
        var f = list[i].file_path || '';
        if (list[i].iso_639_1 === langs[l] && /\.png$/i.test(f)) return f;
      }
    }
    return '';
  }

  /** Genre, runtime or seasons, and the service it's on among the TV's apps. */
  function details(p, done) {
    tmdb('/' + p.kind + '/' + p.id + '?language=' + lang() + '&append_to_response=watch/providers,images,'
        + (p.kind === 'movie' ? 'release_dates' : 'content_ratings') + '&include_image_language=null,'
        + I18N.base + ',en', function (err, o) {
      if (err) { done(err); return; }
      var best = bestBackdrop(o.images);
      if (best) p.backdrop = best;
      if (o.poster_path) p.poster = o.poster_path;
      var parts = [];
      if (p.kind === 'tv') parts.push(tr('Series'));
      if (o.genres && o.genres.length) {
        parts.push(genre(o.genres[0].name));
      }
      if (p.kind === 'movie' && o.runtime > 0) {
        var h = Math.floor(o.runtime / 60), m = o.runtime % 60;
        parts.push(h ? trf('{h}h {m}m', {h: h, m: m}) : trf('{m}m', {m: m}));
      } else if (p.kind === 'tv' && o.number_of_seasons > 0) {
        parts.push(plural('plural|one:{n} season|other:{n} seasons', o.number_of_seasons));
      }
      var wp = o['watch/providers'], here = wp && wp.results && wp.results[REGION], flat = here && here.flatrate;
      p.app = null;
      for (var i = 0; flat && i < flat.length && !p.app; i++) {
        var s = service(flat[i].provider_name, flat[i].provider_id);
        if (s && usable(s[1])) { p.app = s[1]; p.service = s[4]; }
      }
      if (p.service && p.app) parts.push(p.service);
      p.meta = parts.join(' · ');
      var date = (p.kind === 'movie' ? o.release_date : o.first_air_date) || '';
      p.year = date.length >= 4 ? date.slice(0, 4) : '';
      p.overview = o.overview || '';
      p.rating = o.vote_average || 0;
      p.cert = certification(p.kind, o);
      p.logo = bestLogo(o.images);
      title(p, o, function () {
        p.detailed = true;
        done(null);
      });
    });
  }

  /**
   * Without a title in the TV's language TMDB answers with the original one, so a Korean series on a German TV reads
   * "닥터X: 하얀 마피아의 시대". Then the English title, when TMDB has one (one more request, only for those).
   */
  function title(p, o, done) {
    var field = p.kind === 'movie' ? 'title' : 'name', own = o[field] || p.title;
    p.title = own;
    if (I18N.lang === 'en' || !own || own !== o['original_' + field] || o.original_language === I18N.base
        || o.original_language === 'en') { done(); return; }
    tmdb('/' + p.kind + '/' + p.id + '?language=en-US', function (err, en) {
      if (!err && en && en[field]) p.title = en[field];
      done();
    });
  }

  /** TMDB's Animation genre (movies and shows: cartoons and anime), left out with Cartoons and anime off. */
  var ANIMATION = 16;

  function animated(o) {
    for (var i = 0; o.genre_ids && i < o.genre_ids.length; i++) if (o.genre_ids[i] === ANIMATION) return true;
    return false;
  }

  function addPick(list, o, kind) {
    if (!o.backdrop_path) return;
    if (Prefs.hideAnimation() && animated(o)) return;
    list.push({id: o.id, kind: kind, title: kind === 'movie' ? o.title : o.name, backdrop: o.backdrop_path, poster: o.poster_path || '', meta: '', app: null, detailed: false});
  }

  function keyOf(p) { return p.kind + ':' + p.id; }

  function alternate(out, seen, a, b, max) {
    for (var i = 0; i < Math.max(a.length, b.length) && out.length < max; i++) {
      if (i < a.length && !seen[keyOf(a[i])]) { seen[keyOf(a[i])] = true; out.push(a[i]); }
      if (i < b.length && out.length < max && !seen[keyOf(b[i])]) { seen[keyOf(b[i])] = true; out.push(b[i]); }
    }
  }

  /** Runs fn on each item one after the other (the TV's network is shared with what's playing). */
  function each(items, fn, done) {
    var i = 0;
    (function next() {
      if (i >= items.length) { done(); return; }
      fn(items[i++], next);
    })();
  }

  function fetchList(done) {
    tmdb('/watch/providers/movie?language=' + lang() + '&watch_region=' + REGION, function (err, res) {
      if (err) { done(err); return; }
      var ids = [];
      for (var i = 0; res.results && i < res.results.length; i++) {
        var s = service(res.results[i].provider_name, res.results[i].provider_id);
        if (s && usable(s[1])) ids.push(res.results[i].provider_id);
      }
      if (!ids.length) { done(new Error("none of the TV's streaming apps are on TMDB (or switched on in Picks from)")); return; }
      var common = '&language=' + lang() + '&watch_region=' + REGION + '&with_watch_monetization_types=flatrate&include_adult=false'
          + '&sort_by=popularity.desc&with_watch_providers=' + encodeURIComponent(ids.join('|'))
          + (Prefs.hideAnimation() ? '&without_genres=' + ANIMATION : '');
      var hot = {movie: [], tv: []}, fresh = {movie: [], tv: []};
      each(['movie', 'tv'], function (kind, next) {
        tmdb('/trending/' + kind + '/week?language=' + lang(), function (e, r) {
          var candidates = [];
          for (var j = 0; !e && j < r.results.length && j < 16; j++) addPick(candidates, r.results[j], kind);
          // Trending is only kept when it's on one of the TV's apps: the details say where.
          each(candidates, function (p, n) {
            details(p, function (de) { if (!de && p.app) hot[kind].push(p); n(); });
          }, next);
        });
      }, function () {
        tmdb('/discover/movie?vote_count.gte=30&primary_release_date.gte=' + day(-365) + '&primary_release_date.lte=' + day(0) + common, function (e1, r1) {
          for (var j = 0; !e1 && j < r1.results.length; j++) addPick(fresh.movie, r1.results[j], 'movie');
          tmdb('/discover/tv?vote_count.gte=20&air_date.gte=' + day(-90) + '&air_date.lte=' + day(0) + common, function (e2, r2) {
            for (var k = 0; !e2 && k < r2.results.length; k++) addPick(fresh.tv, r2.results[k], 'tv');
            var list = [], seen = {};
            alternate(list, seen, hot.movie, hot.tv, 24);
            alternate(list, seen, fresh.movie, fresh.tv, 24);
            if (!list.length) { done(new Error('TMDB returned no recommendations')); return; }
            picks = list;
            done(null);
          });
        });
      });
    });
  }

  /** Fetches the list when stale (6 h, a new period of the day, language, key or apps), then this hour's details. */
  function refreshRecs() {
    if (!KEY || fetchingRecs || !installed.length) return;
    var t = Date.now(), p = hourPeriod(new Date()), st = sourceStamp();
    if (st === stamp && failedAt && t - failedAt < 10 * 60000 && t >= failedAt) return;
    var stale = st !== stamp || p !== period || t - listAt > 6 * 3600000 || t < listAt || !picks.length || listLang !== I18N.lang;
    var wanted = all(), missing = false;
    for (var i = 0; i < wanted.length; i++) missing = missing || !wanted[i].detailed;
    if (!stale && !missing) return;
    fetchingRecs = true;
    stamp = st;
    function finish(err) {
      fetchingRecs = false;
      if (err) { recsError = err.message; failedAt = Date.now(); } else { recsError = ''; failedAt = 0; }
      saveRecs();
      changed();
    }
    function detailWanted() {
      var todo = all().filter(function (x) { return !x.detailed; });
      each(todo, function (x, next) { details(x, function () { next(); }); }, function () { finish(null); });
    }
    if (stale) {
      fetchList(function (err) {
        if (err) { finish(err); return; }
        listAt = Date.now();
        period = p;
        listLang = I18N.lang;
        detailWanted();
      });
    } else {
      detailWanted();
    }
  }

  /** This hour's picks for the three tabs, without repeats (the screensaver shows them too). */
  function all() {
    var out = [], seen = {}, kinds = [null, 'movie', 'tv'];
    for (var k = 0; k < kinds.length; k++) {
      var list = now(kinds[k]);
      for (var i = 0; i < list.length; i++) if (!seen[keyOf(list[i])]) { seen[keyOf(list[i])] = true; out.push(list[i]); }
    }
    return out;
  }

  /** The Top Shelf's pages: this hour's picks of the three lists, without repeats. */
  function shelf() {
    var out = [], seen = {}, kinds = [null, 'movie', 'tv'];
    for (var i = 0; i < kinds.length; i++) {
      var list = now(kinds[i]);
      for (var j = 0; j < list.length && out.length < 5; j++) {
        var key = list[j].kind + ':' + list[j].id;
        if (!seen[key]) { seen[key] = true; out.push(list[j]); }
      }
    }
    return out;
  }

  /** A title's TMDB backdrop path ('' when there's none or no key): the offer from another TV (Continue on any TV) borrows it. */
  function titleBackdrop(title, done) {
    if (!KEY || !title) { done(''); return; }
    tmdb('/search/multi?language=' + lang() + '&query=' + encodeURIComponent(title), function (err, o) {
      var r = !err && o && o.results || [];
      for (var i = 0; i < r.length; i++) {
        if ((r[i].media_type === 'movie' || r[i].media_type === 'tv') && r[i].backdrop_path) { done(r[i].backdrop_path); return; }
      }
      done('');
    });
  }

  /** Resolve with an injectable detail loader; the public path passes the existing TMDB details function. */
  function resolveWatchUsing(app, generation, loadDetails, done) {
    var finished = false;
    function finish(pick) {
      if (finished) return;
      finished = true;
      done(generation, pick || null);
    }
    try {
      app = Wallpaper.normalizeMediaApp(app);
      var log = window.Profiles ? Profiles.log() : [];
      var choice = Wallpaper.selectMedia(log, [], app, app && app.nowPlaying);
      if (!choice) { finish(null); return; }
      if (choice.source === 'nowPlaying') {
        var playing = {}, name;
        for (name in choice.item) if (choice.item.hasOwnProperty(name)) playing[name] = choice.item[name];
        playing.mediaSource = 'nowPlaying';
        finish(playing);
        return;
      }
      var item = choice.item, list = shelf();
      for (var i = 0; i < list.length; i++) {
        if (list[i].kind === item.kind && Number(list[i].id) === item.tmdb) {
          var reused = {}, field;
          for (field in list[i]) if (list[i].hasOwnProperty(field)) reused[field] = list[i][field];
          var priorService = reused.service || '';
          reused.app = app.appKey || reused.app;
          reused.service = app.service || item.service || '';
          reused.meta = Wallpaper.rebindService(reused.meta, priorService, reused.service);
          reused.link = null;
          reused.mediaSource = 'history';
          finish(reused);
          return;
        }
      }
      // Generic and preview builds never try TMDB. A matching seeded pick above is the only offline answer.
      if (!KEY) { finish(null); return; }
      var pick = {id: item.tmdb, kind: item.kind, title: item.title || '', app: app.appKey || '',
        service: item.app || '', detailed: false};
      loadDetails(pick, function (err) {
        if (err) { finish(null); return; }
        // The history match owns the focused app; TMDB supplies artwork and metadata, not a different destination.
        var priorService = pick.service || '';
        pick.app = app.appKey || pick.app;
        pick.service = app.service || item.service || pick.service;
        pick.meta = Wallpaper.rebindService(pick.meta, priorService, pick.service);
        pick.link = null;
        pick.mediaSource = 'history';
        finish(pick);
      });
    } catch (e) {
      finish(null);
    }
  }

  /** Resolve the current profile's newest title for one Dock app. done(generation, pickOrNull), exactly once. */
  function resolveWatch(app, generation, done) {
    resolveWatchUsing(app, generation, details, done);
  }

  // MARK: - Formatting

  function fmt(v, digits) {
    // Old WebKit (Tizen 2) has no Intl: toLocaleString ignores its options and prints every digit, without failing.
    // English separators there; a per-language table if someone asks.
    if (typeof Intl === 'undefined') return v.toFixed(digits).replace(/\B(?=(\d{3})+(?!\d))/g, ',');
    try { return v.toLocaleString(I18N.locale(), {minimumFractionDigits: digits, maximumFractionDigits: digits}); } catch (e) { return v.toFixed(digits); }
  }

  var SYMBOLS = {USD: '$', BRL: 'R$ ', EUR: '€', GBP: '£', JPY: '¥'};

  return {
    COINS: COINS,
    get city() { return Prefs.city(); },
    currency: CURRENCY,
    onChange: function (fn) { listeners.push(fn); },
    setApps: function (apps) { installed = apps; },
    appFor: appFor,
    usable: usable,
    services: services,
    refresh: function () { refreshWeather(); refreshPrices(); refreshRecs(); refreshAir(); refreshScores(); },
    /** The US air quality index now, or null (the Glance card's; asks for it when the card is on). */
    air: function () { refreshAir(); return aqiFor === place() ? aqi : null; },
    games: function () { refreshScores(); return gamesFor === Prefs.value('glanceScores', 'off') ? games : null; },
    settingsChanged: function () { pricesAt = 0; refreshPrices(); changed(); },
    findCity: findCity,
    /** Another city picked: its weather now (none shown until it comes). */
    cityChanged: function () { weather = null; weatherAt = 0; weatherFailed = false; refreshWeather(); changed(); },
    get weather() { return weather; },
    get weatherAt() { return weatherAt; },
    /** True once a fetch failed with no forecast to show: "No weather data", not "Loading…". */
    get weatherFailed() { return weatherFailed; },
    prices: prices,
    changes: changes,
    get pricesAt() { return pricesAt; },
    activeCoins: activeCoins,
    hasKey: function () { return !!KEY || !!window.PREVIEW_PICKS; },
    checkKey: checkKey,
    /** A key typed (or removed) on the TV: the picks come again with it, or go. */
    keyChanged: function () { KEY = Prefs.tmdbKey(); recsError = ''; failedAt = 0; refreshRecs(); changed(); },
    recsError: function () { return recsError; },
    picks: now,
    shelf: shelf,
    resolveWatch: resolveWatch,
    titleBackdrop: titleBackdrop,
    resolveWatchUsing: resolveWatchUsing,
    showcase: all,
    image: function (path, size) {
      if (path && path.indexOf('preview/') === 0) return path;   // a preview build's sample photo
      return path ? 'https://image.tmdb.org/t/p/' + (size || 'w1280') + path : '';
    },

    /** Night at the location: from sunset to sunrise (the last forecast; without one, 6:00 and 18:00). With sky, the
     *  real sky whatever the Theme says (Sleepy Welly's scene). */
    isNight: function (at, sky) {
      var theme = sky ? 'auto' : Prefs.theme();
      if (theme === 'dark') return true;
      if (theme === 'light') return false;
      if (/^h(19|20|21|22)$/.test(theme)) {   // your own hours: dark from "h20"'s 8 PM until 7 AM
        var hour = new Date(at).getHours();
        return hour >= +theme.substring(1) || hour < 7;
      }
      if (weather && weather.sunrise && weather.sunset) {   // instants, as Android's: a wrong time zone can't move the sun
        var rise0 = this.sunriseOfDay(at, weather.sunrise, weather.sunset);
        return at < rise0 || at >= rise0 + floorDay(weather.sunset - weather.sunrise);
      }
      var d = new Date(at), mins = d.getHours() * 60 + d.getMinutes();
      function hm(t, fallback) { if (!t) return fallback; var x = new Date(t); return x.getHours() * 60 + x.getMinutes(); }
      var rise = hm(weather && weather.sunrise, 360), set = hm(weather && weather.sunset, 1080);
      return mins < rise || mins >= set;
    },

    /** TimeCheck's sunriseOfDay: the sunrise of the sun's day `now` falls in, its night split halfway. */
    sunriseOfDay: function (now, sunrise, sunset) {
      var since = floorDay(now - sunrise), light = floorDay(sunset - sunrise), start = now - since;
      return since <= light + (86400000 - light) / 2 ? start : start + 86400000;
    },

    /** TimeCheck's zoneLooksWrong: `offsetMinutes` east of GMT can't be the time zone at `longitude`. */
    zoneLooksWrong: function (offsetMinutes, longitude) {
      var lon = parseFloat(longitude);
      if (isNaN(lon)) return false;
      var off = Math.abs(offsetMinutes / 60 - lon / 15) % 24;
      return Math.min(off, 24 - off) > 3.5;
    },

    compact: function (v) {
      if (isNaN(v)) return '—';
      if (v >= 1000000) return fmt(v / 1000000, 2) + 'M';
      if (v >= 10000) return fmt(v / 1000, 1) + 'k';
      if (v >= 1000) return fmt(v / 1000, 2) + 'k';
      if (v >= 100) return fmt(v, 0);
      return fmt(v, 2);
    },
    money: function (v) {
      var s = SYMBOLS[CURRENCY] || CURRENCY + ' ';
      if (isNaN(v)) return s + '—';
      return s + (v >= 1000 ? fmt(v, 0) : fmt(v, 2));
    },
    change: function (v) { return isNaN(v) ? '' : (v >= 0 ? '+' : '−') + fmt(Math.abs(v), 1) + '%'; },
    degrees: function (v) {
      if (v === undefined || v === null || isNaN(v)) return '—';
      var unit = Prefs.temperature();
      var f = unit === 'F' || (unit === 'auto' && Place.fahrenheit);
      return Math.round(f ? v * 9 / 5 + 32 : v) + '°';
    },
    /** The wind for the forecast overlay: mph where the temperature is in Fahrenheit, else km/h. */
    wind: function (kmh) {
      if (kmh === undefined || kmh === null || isNaN(kmh)) return '—';
      var unit = Prefs.temperature();
      if (unit === 'F' || (unit === 'auto' && Place.fahrenheit)) return trf('{n} mph', {n: Math.round(kmh * 0.621371)});
      return trf('{n} km/h', {n: Math.round(kmh)});
    },
    /** "3 PM", "15:00", "15 Uhr": the hourly forecast. */
    hour: function (at) { return formatDate('format|h a', at); },
    /** "Seg", "Mon", "Lun", "Mo", "Пн": the short day of the week, capitalized and without the abbreviation's dot. */
    weekday: function (at) {
      var s = formatDate('format|EEE', at).replace(/\.$/, '');
      return s.charAt(0).toUpperCase() + s.substring(1);
    },
    /** "5:21 AM", "05:21": the clock, sunrise and sunset. */
    time: function (at) { return formatDate('format|h:mm a', at); },
    /** "12 min ago" when the data is old (no internet), or empty. */
    staleness: function (at, every) {
      if (!at) return '';
      var age = Date.now() - at;
      if (age < every * 2) return '';
      var m = Math.floor(age / 60000), h = Math.floor(m / 60);
      return m < 60 ? trf('{n} min ago', {n: m}) : trf('{n} h ago', {n: h});
    },
    condition: function (code, day) {
      if (code === undefined || code === null || code < 0) return '';
      if (code === 0) return day ? tr('Clear') : tr('night|Clear');
      if (code === 1) return day ? tr('Mostly Sunny') : tr('Mostly Clear');
      if (code === 2) return tr('Partly Cloudy');
      if (code === 3) return tr('Cloudy');
      if (code === 45 || code === 48) return tr('Fog');
      if (code >= 51 && code <= 57) return tr('Drizzle');
      if (code === 65 || code === 67 || code === 82) return tr('Heavy Rain');
      if ((code >= 71 && code <= 77) || code === 85 || code === 86) return tr('Snow');
      if (code >= 95) return tr('Thunderstorms');
      return tr('Rain');
    },
    symbol: function (code, day) {
      if (code <= 1) return day ? 'sunny' : 'clear_night';
      if (code === 2) return day ? 'partly_cloudy_day' : 'partly_cloudy_night';
      if (code === 3) return 'cloud';
      if (code === 45 || code === 48) return 'foggy';
      if ((code >= 71 && code <= 77) || code === 85 || code === 86) return 'snowflake';
      if (code >= 95) return 'thunderstorm';
      return 'rainy';
    },
    coinName: function (i) { return i === 3 ? tr('Dollar') : ['Bitcoin', 'Ethereum', 'Solana'][i]; }
  };
})();

/**
 * Holiday Look (Holiday.java, after couch-tv's Christmas look, kept within docs/notes/TODO.md §0): a warm glow on the TV tab's
 * art, and on the screensaver the date's holiday line and gentle snow. Off by default.
 */
var Holiday = {
  active: function (now) {
    var d = new Date(now || Date.now()), m = d.getMonth() + 1, mode = Prefs.holiday();
    return mode === 'on' || (mode === 'auto' && (m === 12 || (m === 1 && d.getDate() <= 6)));
  },
  /** The countdown 1–23 December, Merry Christmas 24–25, Happy New Year 31 Dec – 1 Jan, else Happy Holidays. */
  line: function (now) {
    var d = new Date(now || Date.now()), m = d.getMonth() + 1, day = d.getDate();
    if (m === 12 && day <= 23) return plural('plural|one:{n} day until Christmas|other:{n} days until Christmas', 25 - day);
    if (m === 12 && (day === 24 || day === 25)) return tr('Merry Christmas');
    if ((m === 12 && day === 31) || (m === 1 && day === 1)) return tr('Happy New Year');
    return tr('Happy Holidays');
  },
  /** The date with today's line beside it while the look shows. */
  date: function (date, now) {
    return Holiday.active(now) ? trf('{date}  ·  {holiday}', {date: date, holiday: Holiday.line(now)}) : date;
  }
};
