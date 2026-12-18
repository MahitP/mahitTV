/*
 * The people who use the TV (docs/notes/MAHITTV-PROFILES-SPEC.md §1), the same as the Android app's ProfileManager and WatchLog:
 * accounts from profiles= in config.properties (the build only ever puts sha256(salt + PIN) in CONFIG), who is in, the
 * 10-minute grace period, each profile's own settings in localStorage['mahittv.profile.<id>'] (Guest's in memory
 * only), and each one's private watch log for Welly's "Continue watching".
 */
var Profiles = (function () {
  'use strict';

  var TRIES = 5, WAIT_MS = 30000, LOG_MAX = 30;
  var STATE = 'mahittv.state', PEOPLE = 'mahittv.people', MAX = 8;
  var list = null, unlocked = false, guest = {}, wrong = {}, waitUntil = {};
  var probe = null, probeCtx = null;

  // Profile characters (tvOS 26's, our way; Android's Characters, keep the two tables in step): Welly's family, each its
  // own colour, backdrop and mood, drawn with WellyBot once and kept as a data URL. [id, body, top, bottom, mood].
  var CHARACTERS = [
    ['welly-1', '#2FBFA0', '#D8F5EC', '#9FE3CF', 'heureux'], ['welly-2', '#F2A516', '#FFF1CC', '#FFD98A', 'content'],
    ['welly-3', '#E85A8C', '#FFE0EA', '#FFB3CB', 'love'], ['welly-4', '#3D8BE8', '#DDEBFF', '#A9CCFF', 'curieux'],
    ['welly-5', '#8B62E8', '#EDE4FF', '#CDB8FF', 'malicieux'], ['welly-6', '#F2683C', '#FFE6D9', '#FFC2A6', 'surpris'],
    ['welly-7', '#5FA83A', '#E6F5D6', '#C2E3A3', 'clin'], ['welly-8', '#6A7BEA', '#26346A', '#0E1530', 'endormi']];
  var faces = {};

  function characterNames() {
    return [tr('character|Welly'), tr('character|Sunny'), tr('character|Berry'), tr('character|Sky'), tr('character|Plum'),
      tr('character|Ember'), tr('character|Moss'), tr('character|Snooze')];
  }

  function characterAt(id) {
    for (var i = 0; i < CHARACTERS.length; i++) if (CHARACTERS[i][0] === id) return CHARACTERS[i];
    return null;
  }

  /** The character's picture (a 256 px square as a data URL), '' for none or where the TV can't draw it. */
  function face(id) {
    var ch = characterAt(id);
    if (!ch) return '';
    if (faces[id]) return faces[id];
    if (!window.WellyBot) return '';
    try {
      var size = 256, cv = document.createElement('canvas'), c;
      cv.width = cv.height = size;
      c = cv.getContext('2d');
      var g = c.createLinearGradient(0, 0, 0, size);
      g.addColorStop(0, ch[2]);
      g.addColorStop(1, ch[3]);
      c.fillStyle = g;
      c.fillRect(0, 0, size, size);
      var bot = new WellyBot.Engine();   // a still frame of the mood, looking out
      bot.setReducedMotion(true);
      bot.setExpression(ch[4], 0);
      var f = bot.sample(2, new WellyBot.Frame()), r = size * 0.34, cy = size * 0.52;
      f.lid = 1;
      c.save();   // a soft shadow where it sits
      c.translate(size / 2, cy + r * 0.97);
      c.scale(1, 0.12);
      c.beginPath();
      c.arc(0, 0, r * 0.75, 0, 2 * Math.PI);
      c.restore();
      c.fillStyle = 'rgba(0,0,0,0.15)';
      c.fill();
      c.save();
      c.translate(size / 2, cy);
      c.scale(r, r);
      WellyBot.draw(c, f, 0, ch[1]);
      c.restore();
      faces[id] = cv.toDataURL('image/png');
    } catch (e) {
      return '';
    }
    return faces[id];
  }

  function read(key, fallback) {
    try { var v = JSON.parse(localStorage.getItem(key)); return v === null || v === undefined ? fallback : v; } catch (e) { return fallback; }
  }
  function write(key, value) { try { localStorage.setItem(key, JSON.stringify(value)); } catch (e) {} }
  function remove(key) { try { localStorage.removeItem(key); } catch (e) {} }

  // MARK: - SHA-256 (ES5; old TVs have no SubtleCrypto)

  var K = [0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98,
    0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6,
    0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3,
    0xd5a79147, 0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e,
    0x92722c85, 0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070, 0x19a4c116,
    0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814,
    0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2];

  function utf8(text) {
    var out = [], s = unescape(encodeURIComponent(text));
    for (var i = 0; i < s.length; i++) out.push(s.charCodeAt(i));
    return out;
  }

  function sha256(text) {
    var bytes = utf8(text), n = bytes.length, i, j;
    bytes.push(0x80);
    while (bytes.length % 64 !== 56) bytes.push(0);
    var bits = n * 8;
    for (i = 7; i >= 0; i--) bytes.push(i > 3 ? 0 : (bits >>> (i * 8)) & 0xff);
    var h = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19], w = [];
    function rotr(x, r) { return (x >>> r) | (x << (32 - r)); }
    for (var off = 0; off < bytes.length; off += 64) {
      for (i = 0; i < 16; i++) w[i] = (bytes[off + i * 4] << 24) | (bytes[off + i * 4 + 1] << 16) | (bytes[off + i * 4 + 2] << 8) | bytes[off + i * 4 + 3];
      for (i = 16; i < 64; i++) {
        var s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3), s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
        w[i] = (w[i - 16] + s0 + w[i - 7] + s1) | 0;
      }
      var a = h[0], b = h[1], c = h[2], d = h[3], e = h[4], f = h[5], g = h[6], hh = h[7];
      for (j = 0; j < 64; j++) {
        var t1 = (hh + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) + ((e & f) ^ (~e & g)) + K[j] + w[j]) | 0;
        var t2 = ((rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) + ((a & b) ^ (a & c) ^ (b & c))) | 0;
        hh = g; g = f; f = e; e = (d + t1) | 0; d = c; c = b; b = a; a = (t1 + t2) | 0;
      }
      h[0] = (h[0] + a) | 0; h[1] = (h[1] + b) | 0; h[2] = (h[2] + c) | 0; h[3] = (h[3] + d) | 0;
      h[4] = (h[4] + e) | 0; h[5] = (h[5] + f) | 0; h[6] = (h[6] + g) | 0; h[7] = (h[7] + hh) | 0;
    }
    var hex = '';
    for (i = 0; i < 8; i++) hex += ('00000000' + (h[i] >>> 0).toString(16)).slice(-8);
    return hex;
  }

  function salt() {
    var s = '';
    for (var i = 0; i < 32; i++) s += Math.floor(Math.random() * 16).toString(16);
    return s;
  }

  // MARK: - The accounts

  function all() {
    if (list) return list;
    var src = (window.CONFIG && CONFIG.profiles) || [];
    list = [];
    for (var i = 0; i < src.length; i++) {
      var p = src[i];
      if (!p.id) continue;   // the old Name:avatar form has no id: treat it as a plain profile
      list.push({id: p.id, name: p.name, role: p.role || 'standard', pin: p.pin || '', avatar: p.avatar || ''});
    }
    if (!list.length && src.length) {
      for (i = 0; i < src.length; i++) list.push({id: 'p' + i, name: src[i].name, role: i ? 'standard' : 'manager', pin: '', avatar: src[i].avatar || ''});
    }
    if (!list.length) {
      list.push({id: 'me', name: tr('Me'), role: 'manager', pin: '', avatar: ''});
      list.push({id: 'guest', name: tr('Guest'), role: 'guest', pin: '', avatar: ''});
    }
    // As changed in Settings > Profiles > People (Android's People): the build's passcodes and pictures stay.
    var saved = read(PEOPLE, null), built = list, out = [], managers = 0;
    if (saved && saved.length) {
      for (i = 0; i < saved.length && i < MAX; i++) {
        var q = saved[i], was = null;
        if (!q || !/^[A-Za-z0-9_-]{1,40}$/.test(q.id) || !cleanName(q.name)) continue;
        for (var j = 0; j < built.length; j++) if (built[j].id === q.id) was = built[j];
        if (q.role === 'manager') managers++;
        out.push({id: q.id, name: cleanName(q.name), role: q.role || 'standard', pin: was ? was.pin : '', avatar: was ? was.avatar : ''});
      }
      if (managers) list = out;
    }
    return list;
  }

  function cleanName(s) { return String(s || '').replace(/\s+/g, ' ').replace(/^ | $/g, '').slice(0, 20); }

  function savePeople(l) {
    var out = [];
    for (var i = 0; i < l.length; i++) out.push({id: l[i].id, name: l[i].name, role: l[i].role});
    write(PEOPLE, out);
    list = null;
    if (window.Prefs) Prefs.version++;
    return true;
  }

  function lastManager(p) {
    var n = 0, l = all();
    for (var i = 0; i < l.length; i++) if (l[i].role === 'manager') n++;
    return p.role === 'manager' && n === 1;
  }

  function byId(id) {
    var l = all();
    for (var i = 0; i < l.length; i++) if (l[i].id === id) return l[i];
    return null;
  }

  function state() { return read(STATE, {}); }
  function saveState(s) { write(STATE, s); }

  function current() {
    return byId(state().current) || all()[0];
  }

  // MARK: - Each profile's own settings

  /** A profile's own store: get(name, fallback), set(name, value), all(). Guest's lives in memory. */
  function store(p) {
    p = p || current();
    if (p.role === 'guest') {
      return {
        get: function (k, d) { return guest[k] === undefined ? d : guest[k]; },
        set: function (k, v) { guest[k] = v; },
        remove: function (k) { delete guest[k]; }
      };
    }
    var key = 'mahittv.profile.' + p.id;
    return {
      get: function (k, d) { var o = read(key, {}); return o[k] === undefined ? d : o[k]; },
      set: function (k, v) { var o = read(key, {}); o[k] = v; write(key, o); },
      remove: function (k) { var o = read(key, {}); delete o[k]; write(key, o); }
    };
  }

  // MARK: - PINs

  function pinSaltOf(p) { var s = store(p); return s.get('pinSet', false) ? s.get('pinSalt', '') : (CONFIG.pinSalt || ''); }
  function pinHashOf(p) { var s = store(p); return s.get('pinSet', false) ? s.get('pinHash', '') : p.pin; }

  // MARK: - The watch log (Welly's "Continue watching"), newest first

  /** Without the titles hidden from Continue Watching (the app menu): those come back when opened again. */
  function log() {
    var all = rawLog(), out = [];
    for (var i = 0; i < all.length; i++) if (!all[i].hid) out.push(all[i]);
    return out;
  }

  function rawLog() { return current().role === 'guest' ? [] : store().get('watchLog', []); }

  function saveLog(l) { if (current().role !== 'guest') store().set('watchLog', l.slice(0, LOG_MAX)); }

  /** Preview builds (the public demo): the default profile gets a history and a Dock, once (the sample picks' titles). */
  function seedPreview() {
    if (!window.PREVIEW_PICKS) return;
    var now = Date.now(), h = 3600000;
    function seed(id, rows, dock) {
      var p = byId(id);
      if (!p) return;
      var s = store(p);
      if (s.get('previewSeeded', false)) return;
      var out = [];
      for (var i = 0; i < rows.length; i++) {
        var r = rows[i];
        out.push({title: r[0], tmdb: r[1], kind: r[2], app: r[3], appKey: r[4], at: now - (i * 20 + 2) * h, pos: r[5] * 60000, dur: r[6] * 60000});
      }
      s.set('watchLog', out);
      s.set('shelf', dock);
      s.set('previewSeeded', true);
    }
    seed('me', [['Orbital', 9003, 'tv', 'Disney+', 'disney', 41, 52], ['Neon Meridian', 9000, 'movie', 'Apple TV', 'appletv', 63, 124],
      ['The Long Dunes', 9001, 'tv', 'Netflix', 'netflix', 12, 48]],
      ['netflix', 'amazon', 'youtube.leanback.v4', 'com.apple.appletv', 'com.disney.disneyplus-prod', 'com.crunchyroll.webapp']);
  }

  var api = {
    sha256: sha256,
    all: all,
    full: function () { return all().length >= MAX; },
    /** Adding and changing people: false where it can't be (no name, the list full, the last manager, who's in now). */
    add: function (name, role) {
      var l = all().slice(), n = cleanName(name);
      if (!n || l.length >= MAX || role === 'guest' && byId('guest')) return false;
      l.push({id: role === 'guest' ? 'guest' : 'p' + Date.now().toString(36), name: n, role: role});
      return savePeople(l);
    },
    rename: function (p, name) {
      if (!cleanName(name)) return false;
      p.name = cleanName(name);
      return savePeople(all());
    },
    setRole: function (p, role) {
      if (p.role === 'guest' || lastManager(p) && role !== 'manager') return false;
      p.role = role;
      return savePeople(all());
    },
    drop: function (p) {
      if (p.id === current().id || lastManager(p)) return false;
      remove('mahittv.profile.' + p.id);
      return savePeople(all().filter(function (x) { return x.id !== p.id; }));
    },
    byId: byId,
    current: current,
    index: function () { return Math.max(0, all().indexOf(current())); },
    manager: function () { var l = all(); for (var i = 0; i < l.length; i++) if (l[i].role === 'manager') return l[i]; return l[0]; },
    store: store,
    /**
     * A round avatar (a disc on transparent corners) is drawn larger, so its disc fills the rounded square instead of
     * floating in it (the `roundface` class). Where the image can't be read back (file:// on some TVs), it stays as it is.
     */
    fitAvatar: function (p, face) {
      var img = new Image();
      var strip = function () { face.className = face.className.replace(/\s*\broundface\b/g, ''); };
      strip();
      img.onload = function () {
        try {
          // One small canvas kept on the CPU (willReadFrequently): reading back a GPU canvas stalls the page for a moment
          // per avatar, right while the cards come in.
          if (!probe) {
            probe = document.createElement('canvas');
            probe.width = probe.height = 16;
            probeCtx = probe.getContext('2d', {willReadFrequently: true}) || probe.getContext('2d');
          }
          probeCtx.clearRect(0, 0, 16, 16);
          probeCtx.drawImage(img, 0, 0, 16, 16);
          var d = probeCtx.getImageData(0, 0, 16, 16).data;
          strip();   // an earlier call's image may have landed first
          if (d[3] < 40 && d[(15 * 16 + 15) * 4 + 3] < 40) face.className += ' roundface';
        } catch (e) {}
      };
      img.src = this.avatarUrl(p);
    },

    /** The avatar's URL: the character picked (Settings > Profiles > Picture), else the photo. */
    avatarUrl: function (p) {
      return face(this.character(p)) || this.photoUrl(p);
    },
    /** The photo: profiles/<id>.png (yours), the named avatar, memoji/guest, else a bundled default. */
    photoUrl: function (p) {
      var files = (window.CONFIG && CONFIG.profileAvatars) || [];
      if (files.indexOf(p.id + '.png') >= 0) return 'profiles/' + p.id + '.png';
      if (p.avatar) return 'avatars/' + p.avatar;
      if (p.role === 'manager' && CONFIG.defaultAvatar === 'memoji.png') return 'avatars/memoji.png';
      if (p.role === 'guest') return 'avatars/guest.png';
      return 'avatars/default-' + (all().indexOf(p) % 4 + 1) + '.png';
    },
    /** The character p picked as its picture, '' for its photo. */
    character: function (p) {
      p = p || current();
      if (!p || p.role === 'guest') return '';
      var id = store(p).get('character', '');
      return characterAt(id) ? id : '';
    },
    setCharacter: function (id) {
      var p = current();
      if (p && p.role !== 'guest') store(p).set('character', characterAt(id) ? id : '');
    },
    /** The Picture list: [id, name, swatch, picture] for the photo, then each character. */
    pictures: function (p) {
      p = p || current();
      var files = (window.CONFIG && CONFIG.profileAvatars) || [], names = characterNames();
      var out = [['', files.indexOf(p.id + '.png') >= 0 ? tr('Your Photo') : tr('picture|Default'), null, this.photoUrl(p)]];
      for (var i = 0; i < CHARACTERS.length; i++) out.push([CHARACTERS[i][0], names[i], null, face(CHARACTERS[i][0])]);
      return out;
    },
    /** Nobody signed in: "Who's Watching?" (when the app starts, or after Lock). Coming back from an app keeps them. */
    needsLock: function () { return !unlocked; },
    touch: function () { var s = state(); s.lastActive = Date.now(); saveState(s); },
    unlock: function (p) {
      var before = current();
      if (before.role === 'guest' && before.id !== p.id) guest = {};
      var s = state();
      s.current = p.id;
      s.lastActive = Date.now();
      saveState(s);
      unlocked = true;
      if (window.Prefs) Prefs.version++;
    },
    lock: function () {
      unlocked = false;
      if (current().role === 'guest') guest = {};
    },
    unlocked: function () { return unlocked; },
    needsPin: function (p) { return p.role !== 'guest' && !!pinHashOf(p); },
    waitLeft: function (p) { return Math.max(0, (waitUntil[p.id] || 0) - Date.now()); },
    /** Checks a passcode; five wrong in a row and the profile waits 30 s. */
    checkPin: function (p, digits) {
      if (!api.needsPin(p)) return true;
      if (api.waitLeft(p) > 0) return false;
      var ok = sha256(pinSaltOf(p) + digits) === pinHashOf(p);
      if (ok) { wrong[p.id] = 0; return true; }
      wrong[p.id] = (wrong[p.id] || 0) + 1;
      if (wrong[p.id] >= TRIES) { wrong[p.id] = 0; waitUntil[p.id] = Date.now() + WAIT_MS; }
      return false;
    },
    /** A remote passcode (six presses of the arrows, UDLR, as Android's PasscodePad) or, from before them, four digits. */
    setPin: function (p, digits) {
      if (p.role === 'guest') return;
      var s = store(p), sl = digits ? salt() : '';
      s.set('pinSalt', sl);
      s.set('pinHash', digits ? sha256(sl + digits) : '');
      s.set('pinKind', !digits ? '' : /^[UDLR]+$/.test(digits) ? 'remote' : 'digits');
      s.set('pinLength', digits ? digits.length : 0);
      s.set('pinSet', true);
    },
    /** Whether p's passcode is typed with the arrows; older PINs (and config.properties') keep the 0–9 row. */
    remotePin: function (p) { return p.role !== 'guest' && store(p).get('pinSet', false) && store(p).get('pinKind', '') === 'remote'; },
    pinLength: function (p) { return store(p).get('pinLength', 0) || (api.remotePin(p) ? 6 : 4); },
    /** Back to the default profiles: every profile's store, the watch logs and the picks cache (Settings, manager PIN). */
    resetAll: function () {
      var l = all();
      for (var i = 0; i < l.length; i++) remove('mahittv.profile.' + l[i].id);
      remove(STATE);
      remove(PEOPLE);
      list = null;
      remove('fmtv.recs');
      guest = {};
      unlocked = false;
      if (window.Prefs) Prefs.version++;
    },
    log: log,
    /** Opened from Welly: a title (a pick) or an app. The same title again moves to the top. */
    launched: function (title, tmdb, kind, app, appKey, pkg) {
      if (current().role === 'guest') return;
      var l = rawLog(), e = null;
      for (var i = 0; i < l.length; i++) {
        if ((tmdb && l[i].tmdb === tmdb) || (!tmdb && title && l[i].title === title)) { e = l.splice(i, 1)[0]; break; }
      }
      e = e || {pos: 0, dur: 0};
      e.title = title || '';
      e.tmdb = tmdb || e.tmdb || 0;
      e.kind = kind || '';
      e.app = app || '';
      e.appKey = appKey || '';
      e.pkg = pkg || e.pkg || '';
      e.at = Date.now();
      delete e.hid;   // opened again: back on Continue Watching
      delete e.hidAt;
      l.unshift(e);
      saveLog(l);
    },
    /** Hide from Continue Watching (the app menu): the title (Wallpaper.selectMedia's item) until it's opened again. */
    hide: function (item) {
      var l = rawLog();
      for (var i = 0; i < l.length; i++) {
        if ((item.tmdb && Number(l[i].tmdb) === Number(item.tmdb)) || (!item.tmdb && item.title && l[i].title === item.title)) { l[i].hid = true; l[i].hidAt = Date.now(); }
      }
      saveLog(l);
    },
    /** What's hidden from Continue Watching, for Handoff.hiddenKeys: [{pkg, title, at: when it was hidden}]. */
    hidden: function () {
      var l = rawLog(), out = [];
      for (var i = 0; i < l.length; i++) if (l[i].hid) out.push({pkg: l[i].pkg || '', title: l[i].title || '', at: +l[i].hidAt || +l[i].at || 0});
      return out;
    },
    clearLog: function () { if (current().role !== 'guest') store().remove('watchLog'); },
    seedPreview: seedPreview
  };
  return api;
})();
