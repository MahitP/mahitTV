/*
 * Continue on any TV, the LG and Samsung side (docs/superpowers/specs/2026-12-17-continue-on-any-tv-design.md, protocol.md).
 * A web app can't listen, so this TV is only ever the joiner of a pairing and a caller: it asks the paired TVs for their
 * places when Home opens, takes one with `take`, and tells them which app it opened (`left_off`, the app only).
 * State is in localStorage "welly.handoff". Never logs a title, a name, a key, a code or an address.
 * The family table and the picking rules follow Offers.java: tools/web-handoff-test.js compares the two.
 */
var Handoff = (function () {
  'use strict';

  var KEY = 'welly.handoff', H = window.HandoffCrypto;
  var PORT = 7084, WINDOW_MS = 4 * 3600000, SITTING_MS = 10 * 60000, MAX_HELD = 50, MAX_NOT_NOW = 50, MAX_TVS = 32;
  var SCAN_AT_ONCE = 16, SCAN_MS = 800, FIND_EVERY = 3600000, FORGET_MS = 600000, POLL_MS = 30000, CODE_MS = 120000;
  var TAKE_MS = 1500, LATE_MS = 8000, SKEW_MS = 10000;

  // Android packages, then LG webOS ids, then Samsung ids (Offers.java's table).
  var FAMILY = {
    netflix: ['com.netflix.ninja', 'netflix', '11101200001'],
    youtube: ['com.google.android.youtube.tv', 'com.liskovsoft.smarttubetv', 'com.liskovsoft.smarttubetv.beta', 'youtube.leanback.v4', '111299001912'],
    prime: ['com.amazon.amazonvideo.livingroom', 'amazon', '3201910019365'],
    disney: ['com.disney.disneyplus', 'com.disney.disneyplus-prod', '3201901017640'],
    max: ['com.wbd.stream', 'com.hbo.hbonow', 'hbo-max'],
    hulu: ['com.hulu.livingroomplus', 'hulu'],
    plex: ['com.plexapp.android', 'cdp-30'],
    jellyfin: ['org.jellyfin.androidtv'],
    spotify: ['com.spotify.tv.android'],
    apple_tv: ['com.apple.atve.androidtv.appletv'],
    paramount: ['com.cbs.ott'],
    peacock: ['com.peacocktv.peacockandroid'],
    crunchyroll: ['com.crunchyroll.crunchyroid']
  };
  var BY_ID = {};
  (function () {
    var f, i;
    for (f in FAMILY) if (FAMILY.hasOwnProperty(f)) for (i = 0; i < FAMILY[f].length; i++) BY_ID[FAMILY[f][i]] = f;
  })();

  function family(id) { return BY_ID.hasOwnProperty(id) ? BY_ID[id] : id; }

  // MARK: - State

  var st = null;
  var held = [], status = {}, seen = null, finding = false, poll = 0, mine = null;

  function blank() { return {tv: '', name: '', key: '', home: '', members: [], cont: true, share: true, lastFind: 0, forgotten: {}}; }

  function load() {
    if (st) return st;
    var raw = null;
    try { raw = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) {}
    st = blank();
    if (raw && typeof raw === 'object') {
      if (typeof raw.tv === 'string') st.tv = raw.tv;
      if (typeof raw.name === 'string') st.name = raw.name;
      if (typeof raw.key === 'string' && /^[0-9a-f]{64}$/.test(raw.key)) { st.key = raw.key; if (typeof raw.home === 'string') st.home = raw.home; }
      if (raw.members instanceof Array && st.key) for (var i = 0; i < raw.members.length && st.members.length < MAX_TVS; i++) addMember(st.members, raw.members[i]);
      if (raw.cont === false) st.cont = false;
      if (raw.share === false) st.share = false;
      if (+raw.lastFind > 0) st.lastFind = +raw.lastFind;
      if (raw.forgotten && typeof raw.forgotten === 'object') st.forgotten = raw.forgotten;
    }
    return st;
  }

  // The home key is kept as hex in localStorage: a web app has no keystore. It never goes in a URL, a log or the page's text.
  function save() {
    try { localStorage.setItem(KEY, JSON.stringify(load())); return true; } catch (e) { return false; }
  }

  function addMember(list, o) {
    if (!o || typeof o.tv !== 'string' || !/^[0-9a-f]{16}$/.test(o.tv) || o.tv === st.tv) return false;
    var port = o.port === undefined || o.port === null ? PORT : +o.port;
    var web = o.web === true;
    if (!web && !(allowed(o.host) && port >= 1024 && port <= 65535)) return false;
    for (var i = 0; i < list.length; i++) if (list[i].tv === o.tv) return false;
    list.push({tv: o.tv, name: typeof o.name === 'string' ? o.name.substring(0, 40) : '', host: web ? '' : o.host, port: web ? 0 : port, web: web, seen: +o.seen || 0});
    return true;
  }

  // MARK: - Where it may talk

  function private4(ip) {
    var m = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(ip || ''), n;
    if (!m) return false;
    n = [+m[1], +m[2], +m[3], +m[4]];
    if (n[0] > 255 || n[1] > 255 || n[2] > 255 || n[3] > 255) return false;
    return n[0] === 10 || (n[0] === 172 && n[1] >= 16 && n[1] <= 31) || (n[0] === 192 && n[1] === 168);
  }

  /**
   * ?handoff=127.0.0.1:PORT: a fake TV on this computer for the tests. Only a preview build made with a config (never the
   * public /demo/ one, which is --generic) honours it, and only for 127.x.
   */
  function standIn() {
    var m = /[?&]handoff=(127\.\d{1,3}\.\d{1,3}\.\d{1,3}):(\d{1,5})\b/.exec(location.search);
    return window.PREVIEW_PICKS && window.CONFIG && !CONFIG.generic && m ? {host: m[1], port: +m[2]} : null;
  }

  /** A private address, on a TV; in a browser only the stand-in's 127.x: the demo never goes near a visitor's network. */
  function allowed(ip) {
    if (private4(ip)) return !!window.TV && TV.name !== 'browser';
    return !!standIn() && /^127\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(ip || '');
  }

  /** '' when this TV can pair and seal, else a plain reason. */
  function unavailable() {
    if (!H) return tr('This TV can’t keep it secret.');
    try { H.random(1); } catch (e) { return tr('This TV can’t keep it secret.'); }
    return '';
  }

  // MARK: - HTTP (XMLHttpRequest: the oldest TVs have no fetch)

  function xhr(method, url, body, ms, done) {
    var x, finished = false, timer;
    function finish(code, text) { if (finished) return; finished = true; clearTimeout(timer); try { x.abort(); } catch (e) {} done(code, text); }
    try { x = new XMLHttpRequest(); x.open(method, url, true); } catch (e) { done(0, ''); return; }
    x.onreadystatechange = function () { if (x.readyState === 4) finish(x.status, x.responseText || ''); };
    x.onerror = function () { finish(0, ''); };
    timer = setTimeout(function () { finish(0, ''); }, ms);
    try {
      if (body !== null) x.setRequestHeader('Content-Type', 'text/plain');
      x.send(body);
    } catch (e) { finish(0, ''); }
  }

  function base(host, port) { return 'http://' + host + ':' + port; }

  function json(text) { try { var o = JSON.parse(text); return o && typeof o === 'object' ? o : null; } catch (e) { return null; } }

  // MARK: - Identity

  function tvId() {
    load();
    if (!st.tv) { st.tv = H.hex(H.random(8)); save(); }
    return st.tv;
  }

  function nameOrDefault() { return load().name || trf('TV {id}', {id: tvId().substring(0, 4)}); }

  // MARK: - Sealed messages

  function member(tv) { for (var i = 0; i < load().members.length; i++) if (st.members[i].tv === tv) return st.members[i]; return null; }

  function keyBytes() { return st.key ? H.fromHex(st.key) : null; }

  /** One sealed message to `m`; done(err, body): err is 'gone', 'clock', 'no' (refused: it doesn't know us) or 'bad'. */
  function send(m, kind, body, done, ms, withKey) {
    load();
    var key = withKey || keyBytes(), plain = {}, k, box;
    if (!key || m.web || !allowed(m.host)) { done('gone'); return; }
    for (k in body) if (body.hasOwnProperty(k)) plain[k] = body[k];
    plain.kind = kind;
    plain['for'] = m.tv;
    plain.name = nameOrDefault();
    try { box = H.seal(key, tvId(), Date.now(), plain); } catch (e) { done('bad'); return; }
    xhr('POST', base(m.host, m.port) + '/handoff/msg', box, ms || 2500, function (code, text) {
      var o;
      if (code === 403) { done('no'); return; }
      if (code !== 200) { done('gone'); return; }
      seen = seen || new H.Seen();
      o = H.open(key, text.replace(/\s+$/, ''), Date.now(), seen);
      if (o.status === H.CLOCK) { done('clock'); return; }
      if (o.status !== H.OK || !o.body || o.body.from !== m.tv) { done('bad'); return; }
      if (o.body.error === 'clock') { done('clock'); return; }
      m.seen = Date.now();
      done(null, o.body);
    });
  }

  // MARK: - Finding TVs (only when Add a TV opens, or when every known TV stopped answering: at most once an hour)

  function ownAddress(done) {
    var s = standIn();
    if (s) { done(s.host); return; }
    TV.about(function (info) { done(info && private4(info.ip) ? info.ip : ''); });
  }

  /** done(list): the Wellys that answered `hello`, not ours already. */
  function find(done, includeKnown) {
    if (finding) { done([]); return; }
    finding = true;
    load().lastFind = Date.now();
    save();
    var out = [], stand = standIn();
    function finish() { finding = false; done(out); }
    function check(host, port, next) {
      xhr('GET', base(host, port) + '/handoff/hello', null, SCAN_MS, function (code, text) {
        var o = code === 200 ? json(text) : null;
        if (o && typeof o.tv === 'string' && /^[0-9a-f]{16}$/.test(o.tv) && o.tv !== load().tv && (includeKnown || !member(o.tv))) {
          var p = +o.port;
          out.push({tv: o.tv, name: typeof o.name === 'string' ? o.name.substring(0, 40) : '', host: host, port: p >= 1024 && p <= 65535 ? p : port,
            paired: o.paired === true, pairing: o.pairing === true});
        }
        next();
      });
    }
    if (stand) { check(stand.host, stand.port, finish); return; }
    if (TV.name === 'browser') { finish(); return; }
    // shortcut: hosts on 7085–7093 are missed; scan them if a TV reports one
    ownAddress(function (ip) {
      var p = ip.split('.'), at = 1, running = 0, i, mine4 = +p[3];
      if (!ip) { finish(); return; }
      function more() {
        while (running < SCAN_AT_ONCE && at <= 254) {
          var n = at++;
          if (n === mine4) continue;
          running++;
          check(p[0] + '.' + p[1] + '.' + p[2] + '.' + n, PORT, function () { running--; more(); });
        }
        if (!running && at > 254) finish();
      }
      more();
    });
  }

  // MARK: - Pairing (this TV types the code: SPAKE2 joiner)

  /**
   * A pairing with `found` (an item of find()). The steps: begin → start → type. cancel() drops every late answer.
   * Errors come as plain words in err: closed, busy, wait, gone, bad, clock, untrusted, save, over, wrong (with tries).
   */
  function Pairing(found) {
    var self = this, gone = false, hostPaired = false;
    this.cancel = function () { gone = true; };
    function live(fn) { return function () { if (!gone) fn.apply(null, arguments); }; }

    /** done(err, leaving): leaving is true when this TV would leave its own home for that one. */
    this.begin = function (done) {
      if (unavailable()) { done('bad'); return; }
      xhr('GET', base(found.host, found.port) + '/handoff/hello', null, 2500, live(function (code, text) {
        var o = code === 200 ? json(text) : null;
        if (!o || o.tv !== found.tv) { done('gone'); return; }
        hostPaired = o.paired === true;
        if (o.pairing !== true) { done('closed'); return; }
        done(null, hostPaired && !!load().key);
      }));
    };

    this.start = function (done) {
      xhr('POST', base(found.host, found.port) + '/handoff/pair/start', JSON.stringify({tv: tvId(), name: nameOrDefault()}), 2500, live(function (code, text) {
        var o;
        if (code === 200) { done(null); return; }
        o = json(text);
        done(code !== 409 ? (code === 0 ? 'gone' : 'bad') : o && o.error === 'closed' ? 'closed' : o && o.error === 'busy' ? 'busy' : o && o.error === 'wait' ? 'wait' : 'bad');
      }));
    };

    /** The six letters U D L R. The big powers may take 10 to 30 s on an old TV: no timer of ours cuts them short. */
    this.type = function (letters, done) {
      H.spake2(true, letters, tvId(), found.tv, live(function (err, s) {
        if (err) { done('bad'); return; }
        xhr('POST', base(found.host, found.port) + '/handoff/pair/1', JSON.stringify({tv: tvId(), X: H.hex(s.message())}), 5000, live(function (code, text) {
          var o = json(text), y, proof, tries;
          if (code === 409) { done('over'); return; }
          y = o && typeof o.Y === 'string' ? H.fromHex(o.Y) : null;
          proof = o && typeof o.confirmH === 'string' ? H.fromHex(o.confirmH) : null;
          if (code !== 200 || !y || !proof) { done(code === 0 ? 'gone' : 'bad'); return; }
          tries = Math.max(0, +o.tries || 0);
          s.receive(y, live(function (okay) {
            if (!okay || !s.checkConfirm(proof)) { done(tries > 0 ? 'wrong' : 'over', tries); return; }
            second(s, tries, done);
          }));
        }));
      }));
    };

    function second(s, tries, done) {
      var session = s.sessionKey(), two = {tv: tvId(), confirmJ: H.hex(s.myConfirm()), web: true}, mineKey = load().key;
      if (mineKey && !hostPaired) {   // a TV with a home meets one with none: that one joins this home
        var all = [], i;
        for (i = 0; i < st.members.length; i++) all.push({tv: st.members[i].tv, name: st.members[i].name, host: st.members[i].host, port: st.members[i].port, web: st.members[i].web, seen: st.members[i].seen});
        two.box = H.seal(session, tvId(), Date.now(), {home_key: mineKey, home: st.home, members: all});
      }
      // The host says the code ran out if the 2 minutes passed while the powers ran: plainly, and a new code starts it again.
      xhr('POST', base(found.host, found.port) + '/handoff/pair/2', JSON.stringify(two), 8000, live(function (code, text) {
        var o;
        if (code === 409) { done('over'); return; }
        if (code === 403) { done('wrong', Math.max(0, tries - 1)); return; }
        if (code !== 200) { done(code === 0 ? 'gone' : 'bad'); return; }
        o = H.open(session, text.replace(/\s+$/, ''), Date.now(), new H.Seen());
        if (o.status === H.CLOCK) { done('clock'); return; }
        if (o.status !== H.OK || !o.body || o.body.from !== found.tv) { done('untrusted'); return; }
        done(joined(o.body, tries));
      }));
    }

    /** Both homes settled: returns null, or the reason it didn't save. */
    function joined(b, tries) {
      var h = {tv: found.tv, name: found.name, host: found.host, port: found.port, web: false, seen: Date.now()}, list, i, before, oldKey;
      load();
      before = st.members.slice();
      oldKey = st.key ? keyBytes() : null;
      delete st.forgotten[found.tv];
      if (b.joined === true) {
        if (!addMember(st.members, h)) { if (!member(found.tv)) return 'bad'; }
        held = [];
        status = {};
        if (!save()) return 'save';
        tellJoined(before, found.tv);   // the TVs here learn of the host, as Android's Link.tell
        askPermission();
        return null;
      }
      if (typeof b.home_key !== 'string' || !/^[0-9a-f]{64}$/.test(b.home_key) || typeof b.home !== 'string' || !b.home) return 'bad';
      st.key = b.home_key;
      st.home = b.home;
      st.members = [];
      addMember(st.members, h);
      list = b.members instanceof Array ? b.members : [];
      for (i = 0; i < list.length && st.members.length < MAX_TVS; i++) addMember(st.members, list[i]);
      held = [];
      status = {};
      if (!save()) return 'save';
      if (oldKey) tellLeft(before, oldKey);   // leaving the old home: its TVs are told under its key
      askPermission();
      return null;
    }
  }

  /**
   * LG: pausing what another TV took needs two permissions, which the TV asks for the first time they're used. Used once
   * now, while the person is here on Other TVs, not first over a show with nobody watching.
   */
  function askPermission() { if (window.TV && TV.name === 'webos') TV.foreground(function () {}); }

  /** This TV joined a host that had no home of its own: the TVs here that don't know the host yet are told (everyone, this TV as a web member). */
  function tellJoined(others, hostTv) {
    var all = [], i, m;
    for (i = 0; i < st.members.length; i++) { m = st.members[i]; all.push({tv: m.tv, name: m.name, host: m.host, port: m.port, web: m.web, seen: m.seen}); }
    all.push({tv: tvId(), name: nameOrDefault(), host: '', port: 0, web: true, seen: Date.now()});
    for (i = 0; i < others.length; i++) {
      if (others[i].web || others[i].tv === hostTv) continue;
      send(others[i], 'members', {home: st.home, members: all}, function () {});
    }
  }

  function tellLeft(old, key) {
    for (var i = 0; i < old.length; i++) if (!old[i].web) send(old[i], 'left', {}, function () {}, 2500, key);
  }

  // MARK: - Leaving

  /** Tells every TV `left`, then forgets the home whatever answered. done(missed): how many weren't told. */
  function leave(done) {
    load();
    var list = st.members.slice(), missed = 0, at = 0;
    function next() {
      if (at >= list.length) { forget(); done(missed); return; }
      var m = list[at++];
      if (m.web) { next(); return; }
      send(m, 'left', {}, function (err) { if (err) missed++; next(); });
    }
    function forget() {
      st.key = ''; st.home = ''; st.members = []; st.forgotten = {}; held = []; status = {}; mine = null; save();
    }
    next();
  }

  /** Forget one TV: here only (the others can't be reached to change the key; they keep listing this TV until it leaves). */
  function forgetTv(tv) {
    load();
    for (var i = 0; i < st.members.length; i++) if (st.members[i].tv === tv) { st.members.splice(i, 1); break; }
    st.forgotten[tv] = Date.now();   // `members` from the others don't bring it back for 10 minutes (Java's LEFT)
    if (!st.members.length) { st.key = ''; st.home = ''; }
    held = [];
    status = {};
    save();
  }

  // MARK: - Places

  function cut(s, n) { return typeof s === 'string' ? s.substring(0, n) : ''; }

  function profileKey(name) { return typeof name === 'string' ? name.replace(/^\s+|\s+$/g, '').toLowerCase().replace(/\s+/g, ' ') : ''; }

  /** A place off the wire as Handoff.received/Place.from read it; null when it makes no sense. */
  function received(o, now) {
    if (!o || typeof o !== 'object') return null;
    function t(k) { return typeof o[k] === 'string' ? o[k] : ''; }
    var p = {tv: t('tv'), tvName: cut(t('tvName'), 40), profile: profileKey(t('profile')), role: t('role'), pkg: t('pkg'), app: cut(t('app'), 80),
      family: t('family'), title: cut(t('title'), 200), link: t('link'), pos: Math.max(0, +o.pos || 0), dur: Math.max(0, +o.dur || 0),
      at: Math.min(+o.at || 0, now), playing: o.playing === true, exact: false};
    if (!p.tv || !p.profile || !p.family || p.role === 'guest') return null;
    if (p.link.length > 4096) p.link = '';
    return p;
  }

  function titleKey(p) { return p.family + '|' + p.title.toLowerCase(); }
  function placeKey(p) { return p.tv + '|' + p.profile + '|' + titleKey(p); }

  /** What's held: newest first, one per TV and profile, at most 50, none older than the window. */
  function merge(list, now) {
    var out = [], i, j, same;
    list.sort(function (a, b) { return b.at - a.at; });
    for (i = 0; i < list.length; i++) {
      if (now - list[i].at > WINDOW_MS) continue;
      same = false;
      for (j = 0; j < out.length; j++) if (out[j].tv === list[i].tv && out[j].profile === list[i].profile) same = true;
      if (!same && out.length < MAX_HELD) out.push(list[i]);
    }
    return out;
  }

  /** The place to offer to `who` ({name, role}), or null (Offers.pick). installed: families on this TV; hidden: hiddenKeys. */
  function pick(places, who, installed, notNow, now, hidden) {
    if (!who || who.role === 'guest') return null;
    var me = profileKey(who.name), best = null, i, p;
    for (i = 0; i < places.length; i++) {
      p = places[i];
      if (p.tv === load().tv || p.profile !== me || p.role === 'guest') continue;
      if (now - p.at > WINDOW_MS) continue;
      if (p.dur > 0 && p.pos * 100 >= p.dur * 95) continue;
      if (!installed[p.family] || notNow[placeKey(p)] || (hidden && hidden[titleKey(p)])) continue;
      if (!best || p.at > best.at) best = p;
    }
    return best;
  }

  /**
   * The titles hidden from Continue Watching ([{pkg, title, at: when hidden}], Profiles.hidden) that no place played since,
   * by titleKey, as WellyTools.offer reads Prefs.watchHidden.
   */
  function hiddenKeys(entries, places) {
    var out = {}, i, j, k, again;
    for (i = 0; i < entries.length; i++) {
      if (!entries[i] || !entries[i].title) continue;
      k = family(entries[i].pkg || '') + '|' + String(entries[i].title).toLowerCase();
      again = false;
      for (j = 0; j < places.length; j++) if (titleKey(places[j]) === k && places[j].at > (+entries[i].at || 0)) again = true;
      if (!again) out[k] = true;
    }
    return out;
  }

  /** [pattern, title-or-app, time-left-or-null], as Offers.label. */
  function label(p) {
    var titled = p.title !== '';
    return [titled ? 'Continue {title}' : 'Continue in {app}', titled ? p.title : (p.app || p.family), null];
  }

  // MARK: - Not now (per profile, as Offers.sift)

  function nnStore() { return Profiles.store(Profiles.current()); }
  function nnList() { var l = nnStore().get('handoffNotNow', []); return l instanceof Array ? l : []; }

  function dismiss(profile, p) {
    var l = nnList(), out = [], i;
    for (i = 0; i < l.length; i++) if (l[i].key !== placeKey(p)) out.push(l[i]);
    out.push({key: placeKey(p), at: p.at, playing: p.playing});
    while (out.length > MAX_NOT_NOW) out.shift();
    nnStore().set('handoffNotNow', out);
    tell(p, null, false);   // gone on the other TVs too (spec §4), but not taken: an LG there doesn't pause
  }

  /** The keys still dismissed; a newer report of the same sitting is followed, a later one brings the place back. */
  function sift(profile, places) {
    var l = nnList(), keys = {}, changed = false, i, j, n, p;
    for (i = 0; i < places.length; i++) {
      p = places[i];
      for (j = 0; j < l.length; j++) {
        n = l[j];
        if (n.key !== placeKey(p)) continue;
        if (p.at <= n.at) keys[n.key] = true;
        else if (p.at - n.at <= SITTING_MS && (n.playing || !p.playing)) { n.at = p.at; n.playing = p.playing; keys[n.key] = true; changed = true; }
        else { l.splice(j, 1); j--; changed = true; }
      }
    }
    if (changed) nnStore().set('handoffNotNow', l);
    return keys;
  }

  // MARK: - Asking the other TVs (Home opens)

  function recentlyForgotten(tv) { var t = load().forgotten[tv]; return !!t && Date.now() - t < FORGET_MS; }

  function adopt(b) {
    if (!b || typeof b.home !== 'string' || b.home !== st.home || !(b.members instanceof Array)) return;
    var changed = false;
    for (var i = 0; i < b.members.length && st.members.length < MAX_TVS; i++) if (b.members[i] && !recentlyForgotten(b.members[i].tv) && addMember(st.members, b.members[i])) changed = true;
    if (changed) save();
  }

  /** Asks every paired TV for its places; done(places, anyAnswered). Quiet: no sheet, nothing on the screen. */
  function ask(done, force) {
    load();
    if (!st.key || (!st.cont && !force) || unavailable()) { done([], false); return; }
    var list = st.members.slice(), at = 0, all = [], taken = [], answered = false, now = Date.now();
    function next() {
      if (at >= list.length) {
        held = merge(all, Date.now());
        done(held, answered, taken);
        return;
      }
      var m = list[at++];
      if (m.web) { next(); return; }
      send(m, 'places', {}, function (err, body) {
        var a = body && body.places instanceof Array ? body.places : [], i, p;
        status[m.tv] = err ? (err === 'clock' ? 'clock' : err === 'no' ? 'no' : 'off') : 'on';
        if (!err) {
          answered = true;
          adopt(body);
          for (i = 0; i < a.length && i < 200; i++) { p = received(a[i], now); if (p) all.push(p); }
          if (body.taken instanceof Array) for (i = 0; i < body.taken.length && i < 50; i++) if (body.taken[i] && typeof body.taken[i] === 'object') taken.push(body.taken[i]);
        }
        next();
      });
    }
    next();
  }

  /** Whether an ask to every paired TV failed this run (a TV not asked yet isn't silent: a cold start never scans). */
  function allSilent() {
    var any = false;
    for (var i = 0; i < load().members.length; i++) if (!st.members[i].web) { any = true; if (status[st.members[i].tv] !== 'off') return false; }
    return any;
  }

  /** Whether a paired TV said it doesn't know this TV any more (it rekeyed): this TV must be paired again. */
  function needsPairing() {
    for (var i = 0; i < load().members.length; i++) if (!st.members[i].web && status[st.members[i].tv] === 'no') return true;
    return false;
  }

  /**
   * Every known TV stopped answering this run: the net is searched again, at most once an hour (kept across restarts).
   * An address is believed only once a sealed answer came from it. done(moved): some TV answered at a new address.
   */
  function refind(done) {
    if (!allSilent() || Date.now() - load().lastFind < FIND_EVERY || TV.name === 'browser') { done(false); return; }
    var moved = false;
    find(function (list) {
      var at = 0;
      function next() {
        if (at >= list.length) { done(moved); return; }
        var f = list[at++], m = member(f.tv);
        if (!m || m.web) { next(); return; }
        send({tv: m.tv, name: m.name, host: f.host, port: f.port, web: false}, 'places', {}, function (err) {
          if (!err) { m.host = f.host; m.port = f.port; moved = true; save(); }
          next();
        });
      }
      next();
    }, true);
  }

  // MARK: - Taking a place

  /**
   * `take` on the TV that holds it: it pauses and hands the place back (null when nothing plays there any more).
   * done(err, place) within 1.5 s: the app opens whatever the answer. Then the others are told, as Android's withdraw:
   * the TV that paused it `moved` (its "Moved to" banner), the rest `gone`; an answer up to 8 s late still counts.
   */
  function take(p, who, done) {
    var m = member(p.tv), called = false, timer;
    function first(err, got) { if (called) return; called = true; clearTimeout(timer); done(err, got); }
    if (!m || m.web) { first('gone'); tell(p, null, true); return; }
    timer = setTimeout(function () { first('slow'); }, TAKE_MS);
    send(m, 'take', {profile: who.name, family: p.family}, function (err, body) {
      var got = !err && body && body.place ? received(body.place, Date.now()) : null;
      first(err || null, got);
      tell(p, got && got.tv === p.tv && got.profile === p.profile && got.family === p.family ? got : null, true);
    }, LATE_MS);
  }

  /** `p` is taken (or dismissed: `taken` false) here: `moved` to the TV that paused it (`got`), `gone` to the others. */
  function tell(p, got, taken) {
    load();
    if (!st.key) return;
    for (var i = 0; i < st.members.length; i++) {
      var m = st.members[i];
      if (m.web) continue;
      if (got && m.tv === p.tv) send(m, 'moved', {to: nameOrDefault(), place: got}, function () {});
      else send(m, 'gone', {tv: p.tv, profile: p.profile, family: p.family, title: p.title, taken: taken, at: p.at}, function () {});
    }
  }

  /** A video app of the table: music, Settings and ids nobody knows don't hand off (R7). */
  function video(id) { var f = BY_ID[id]; return !!f && f !== 'spotify'; }

  /** Tells the others this TV opened `app` ({id, title}): the app only (the web can't know the title). */
  function leftOff(who, app) {
    load();
    if (!st.key || !st.share || unavailable() || !who || who.role === 'guest' || !app || !app.id || !video(app.id)) return;
    var now = Date.now(), fam = family(app.id), i,
      place = {tv: tvId(), tvName: nameOrDefault(), profile: who.name, role: who.role, pkg: app.id, app: app.title || '', family: fam, title: '',
        link: '', pos: 0, dur: 0, playing: true, at: now, exact: false};
    mine = {family: fam, at: now, profile: profileKey(who.name), seenHeld: false};
    for (i = 0; i < st.members.length; i++) if (!st.members[i].web) send(st.members[i], 'left_off', {place: place}, function () {});
  }

  // MARK: - LG: pause what was taken (only while this page is alive)

  /**
   * Every 30 s, on an LG, this page asks the paired TVs for the places. Only when one says the place this TV sent was
   * taken (`taken`: a Google TV took it, or heard `gone` from the TV that did) and LG says that same app is still in front,
   * it's paused: never on a guess from what plays elsewhere (an OK on another TV is the only way anything pauses).
   * There is no `document.hidden` guard: the app in front is exactly when this page is hidden.
   * Whether webOS keeps a hidden web app's timers running is NOT known (unchecked on a TV): where it throttles or
   * suspends them, nothing pauses. Samsung can't be reached from outside, and never pauses.
   */
  function watch() {
    if (poll || !window.TV || TV.name !== 'webos') return;
    poll = setInterval(function () { watchOnce(); }, POLL_MS);
  }

  function watchOnce() {
    if (!mine || !load().key) return;
    var now = Date.now();
    if (now - mine.at > WINDOW_MS) { mine = null; return; }
    ask(function (places, answered, taken) {
      if (!answered || !mine) return;
      var hit = false, i, t;
      for (i = 0; i < taken.length; i++) {
        t = taken[i];
        // Its `at` is the one this TV sent, or the other TV's clock when this one's was ahead (never later): this sitting only.
        if (t.tv === st.tv && profileKey(t.profile) === mine.profile && t.family === mine.family && +t.at <= mine.at && +t.at >= mine.at - SKEW_MS) hit = true;
      }
      if (!hit) return;
      var was = mine;
      mine = null;
      TV.foreground(function (id) { if (id && family(id) === was.family) TV.pause(function () {}); });
    });
  }

  function pageOpen() { return !!load().key; }

  return {
    family: family, FAMILY: FAMILY, profileKey: profileKey, placeKey: placeKey, received: received, merge: merge, pick: pick, label: label, sift: sift, hiddenKeys: hiddenKeys,
    dismiss: dismiss, unavailable: unavailable, standIn: standIn, private4: private4, allowed: allowed,
    state: load, save: save, tvId: tvId, name: nameOrDefault, setName: function (n) { load().name = cut(n, 40).replace(/^\s+|\s+$/g, ''); save(); },
    members: function () { return load().members.slice(); }, status: function (tv) { return status[tv] || ''; },
    paired: function () { return !!load().key; }, reachable: function () { for (var i = 0; i < load().members.length; i++) if (!st.members[i].web) return true; return false; },
    cont: function () { return load().cont; }, setCont: function (on) { load().cont = !!on; save(); },
    share: function () { return load().share; }, setShare: function (on) { load().share = !!on; save(); },
    search: find, Pairing: Pairing, leave: leave, forget: forgetTv, ask: ask, refind: refind,  take: take, leftOff: leftOff, watch: watch, pageOpen: pageOpen,
    held: function () { return held.slice(); }, needsPairing: needsPairing, watchOnce: watchOnce, mineFor: function (m) { mine = m; }
  };
})();
