/*
 * The home's lights and plugs on LG and Samsung (HomeStore and HomeDrivers on Android): what was added, kept on this TV,
 * and the makers a web app can reach by plain HTTP on the home network: Philips Hue, WLED and Shelly. LIFX, WiZ and
 * Kasa need raw sockets, which these TVs don't give an app. Only private IPv4 addresses, and only once someone opens
 * Add Accessory or has added something. In a desktop browser (the preview, the website's demo) there's a sample home.
 * No DOM here: tools/web-devices-test.js runs it against pretend devices.
 */
var Devices = (function () {
  'use strict';

  var KEY = 'fmtv.home', TIMEOUT = 4000, SCAN_TIMEOUT = 1300, AT_ONCE = 32;
  var DEMO = TV.name === 'browser', data = null, states = {};
  var MAKERS = {hue: 'Philips Hue', wled: 'WLED', shelly: 'Shelly'};

  function sample() {
    var living = tr('Living Room'), kitchen = tr('Kitchen'), bedroom = tr('Bedroom');
    var list = [[living, 'Ceiling Light', 1, 80], [living, 'Floor Lamp', 1, 35], [living, 'TV Backlight', 1, 0], [living, 'Fan', 0, 100],
      [kitchen, 'Counter', 1, 0], [kitchen, 'Coffee Maker', 0, 0], [bedroom, 'Bedside Lamp', 1, 20]];
    return {v: 1, hubs: [], items: list.map(function (s, i) {
      states['s' + i] = {on: s[3] > 0, level: s[2] ? s[3] : -1, away: false, known: true};
      return {id: 's' + i, brand: 'sample', room: s[0], name: s[1], light: !!s[2], dims: !!s[2]};
    })};
  }

  function load() {
    if (data) return data;
    var v = null;
    if (DEMO) return (data = sample());
    try { v = JSON.parse(localStorage.getItem(KEY)); } catch (e) {}
    data = v && v.v === 1 && v.items && v.hubs ? v : {v: 1, hubs: [], items: []};
    return data;
  }

  function save() { if (!DEMO) try { localStorage.setItem(KEY, JSON.stringify(data)); } catch (e) {} }

  // MARK: - The network

  /** A private IPv4 address, as typed, or ''. Nothing else is ever asked. */
  function address(text) {
    var m = /^\s*(?:http:\/\/)?(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})\/?\s*$/.exec(text || '');
    if (!m) return '';
    var a = +m[1], b = +m[2];
    if (a > 255 || b > 255 || +m[3] > 255 || +m[4] > 255) return '';
    return a === 10 || a === 192 && b === 168 || a === 172 && b >= 16 && b <= 31 ? [a, b, +m[3], +m[4]].join('.') : '';
  }

  /** done(answer) with the parsed JSON, or done(null, HTTP status; 0 when nothing answered). */
  function ask(host, method, path, body, done, timeout) {
    if (!address(host)) { done(null, 0); return; }
    var x = new XMLHttpRequest(), over = false;
    function end(v, status) { if (!over) { over = true; done(v, status); } }
    try {
      x.open(method, 'http://' + host + path, true);
      x.timeout = timeout || TIMEOUT;
      if (body) x.setRequestHeader('Content-Type', 'application/json');
      x.onload = function () {
        var v = null;
        if (x.status === 200 && x.responseText.length < 600000) try { v = JSON.parse(x.responseText); } catch (e) {}
        end(v, x.status);
      };
      x.onerror = x.ontimeout = function () { end(null, 0); };
      x.send(body ? JSON.stringify(body) : null);
    } catch (e) { end(null, 0); }
  }

  /** What answers at this address: done(null) or {brand, host, id, name, hub, parts: [{ref, name, light, dims}], locked}. */
  function identify(host, done, timeout) {
    ask(host, 'GET', '/shelly', null, function (s, status) {
      if (s && s.mac && (s.gen || s.type)) { shelly(host, s, done); return; }
      if (!status) { done(null); return; }   // nothing there: don't wait for two more
      ask(host, 'GET', '/json/info', null, function (w) {
        if (w && w.mac && (w.brand === 'WLED' || w.leds)) {
          done({brand: 'wled', host: host, id: 'wled-' + w.mac, name: clean(w.name) || 'WLED', parts: [{ref: '', name: '', light: true, dims: true}]});
          return;
        }
        ask(host, 'GET', '/api/config', null, function (h) {
          done(h && h.bridgeid ? {brand: 'hue', host: host, id: 'hue-' + h.bridgeid, name: clean(h.name) || 'Philips Hue', hub: true, parts: []} : null);
        }, timeout);
      }, timeout);
    }, timeout);
  }

  function shelly(host, s, done) {
    var found = {brand: 'shelly', host: host, id: 'shelly-' + s.mac, name: clean(s.name) || 'Shelly', gen: s.gen || 1, locked: !!(s.auth_en || s.auth), parts: []};
    if (found.locked) { done(found); return; }
    ask(host, 'GET', found.gen > 1 ? '/rpc/Shelly.GetStatus' : '/status', null, function (v) {
      var i, k, m;
      if (v && found.gen > 1) {
        for (k in v) if ((m = /^(switch|light):(\d+)$/.exec(k))) found.parts.push({ref: m[1] + ':' + m[2], name: '', light: m[1] === 'light', dims: m[1] === 'light'});
      } else if (v) {
        for (i = 0; v.lights && i < v.lights.length; i++) found.parts.push({ref: 'light:' + i, name: '', light: true, dims: true});
        for (i = 0; !found.parts.length && v.relays && i < v.relays.length; i++) found.parts.push({ref: 'switch:' + i, name: '', light: false, dims: false});
      }
      for (i = 0; found.parts.length > 1 && i < found.parts.length; i++) found.parts[i].name = found.name + ' ' + (i + 1);
      done(found.parts.length ? found : null);   // a sensor: nothing to switch
    });
  }

  function clean(s) { return String(s || '').replace(/[\u0000-\u001f<>]/g, '').trim().slice(0, 40); }

  /**
   * Every address of the TV's own network, a few at once: found(thing) for each maker's device that isn't added yet, then
   * done(). Returns a function that stops it.
   */
  function search(ip, found, done) {
    var base = address(ip).split('.').slice(0, 3).join('.'), next = 1, busy = 0, stopped = false;
    if (!base) { setTimeout(function () { if (!stopped) done(); }, 0); return function () { stopped = true; }; }
    function more() {
      while (!stopped && busy < AT_ONCE && next < 255) one(base + '.' + next++);
      if (!stopped && !busy && next >= 255) { stopped = true; done(); }
    }
    function one(host) {
      if (host === ip) return;
      busy++;
      identify(host, function (f) {
        busy--;
        if (stopped) return;
        if (f && !has(f)) found(f);
        more();
      }, SCAN_TIMEOUT);
    }
    more();
    return function () { stopped = true; };
  }

  function has(f) {
    var d = load(), i;
    for (i = 0; i < d.hubs.length; i++) if (d.hubs[i].id === f.id) return true;
    for (i = 0; i < d.items.length; i++) if (d.items[i].device === f.id) return true;
    return false;
  }

  // MARK: - Adding

  /** A Shelly's or WLED's parts into a room. Returns what was added. */
  function add(f, room) {
    var d = load(), out = [];
    f.parts.forEach(function (p) {
      var id = f.id + (p.ref ? '-' + p.ref.replace(':', '') : '');
      if (get(id)) return;
      var it = {id: id, device: f.id, brand: f.brand, host: f.host, gen: f.gen || 0, ref: p.ref, name: p.name || f.name, room: room || '', light: p.light, dims: p.dims};
      d.items.push(it);
      out.push(it);
    });
    save();
    return out;
  }

  /** The bridge's button: done(true) once paired and its lights are in, done(false, pressed?) otherwise. */
  function pairHue(f, done) {
    ask(f.host, 'POST', '/api', {devicetype: 'welly#tv'}, function (v) {
      var r = v && v[0];
      if (!r || !r.success || !r.success.username) { done(null, r && r.error && r.error.type === 101 ? 'button' : 'away'); return; }
      var key = r.success.username;
      ask(f.host, 'GET', '/api/' + key + '/lights', null, function (lights) {
        if (!lights) { done(null, 'away'); return; }
        ask(f.host, 'GET', '/api/' + key + '/groups', null, function (groups) {
          var d = load(), rooms = {}, out = [], id, i;
          for (id in groups || {}) if (groups[id].type === 'Room') for (i = 0; i < groups[id].lights.length; i++) rooms[groups[id].lights[i]] = clean(groups[id].name);
          d.hubs.push({id: f.id, brand: 'hue', host: f.host, key: key, name: f.name});
          for (id in lights) {
            var l = lights[id], it = {id: f.id + '-' + id, device: f.id, brand: 'hue', host: f.host, ref: id, name: clean(l.name) || 'Philips Hue', room: rooms[id] || '',
              light: !/plug/i.test(l.type || ''), dims: !!(l.state && l.state.bri !== undefined)};
            if (get(it.id)) continue;
            d.items.push(it);
            out.push(it);
          }
          save();
          done(out);
        });
      });
    });
  }

  function hub(it) {
    var h = load().hubs;
    for (var i = 0; i < h.length; i++) if (h[i].id === it.device) return h[i];
    return null;
  }

  function get(id) {
    var l = load().items;
    for (var i = 0; i < l.length; i++) if (l[i].id === id) return l[i];
    return null;
  }

  function rooms() {
    var out = [];
    load().items.forEach(function (it) { if (it.room && out.indexOf(it.room) < 0) out.push(it.room); });
    return out;
  }

  function change(id, what, value) {
    var it = get(id);
    if (it) { it[what] = value; save(); }
  }

  /** The last light of a bridge takes the bridge's key with it. */
  function remove(id) {
    var d = load(), gone = get(id);
    d.items = d.items.filter(function (it) { return it.id !== id; });
    if (gone && !d.items.some(function (it) { return it.device === gone.device; })) d.hubs = d.hubs.filter(function (h) { return h.id !== gone.device; });
    delete states[id];
    save();
  }

  // MARK: - Reading and switching

  function state(id) { return states[id] || {on: false, level: -1, away: false, known: false}; }

  /** What a device says about its part `ref`: {on, level 0-100 or -1}, or null. */
  function read(it, v) {
    var m, part;
    if (it.brand === 'wled') return v.on === undefined ? null : {on: !!v.on, level: Math.round(v.bri / 2.55)};
    if (it.brand === 'hue') {
      part = v[it.ref];
      if (!part || !part.state) return null;
      return {on: !!part.state.on, level: part.state.bri === undefined ? -1 : Math.max(1, Math.round(part.state.bri / 2.54)), away: part.state.reachable === false};
    }
    if (it.gen > 1) { part = v[it.ref]; return part ? {on: !!part.output, level: part.brightness === undefined ? -1 : part.brightness} : null; }
    m = it.ref.split(':');
    part = (m[0] === 'light' ? v.lights : v.relays) || [];
    part = part[+m[1]];
    return part ? {on: !!part.ison, level: m[0] !== 'light' ? -1 : part.mode === 'color' ? part.gain : part.brightness} : null;
  }

  /** Reads every device once, whatever it has several parts of; changed() as each answers. */
  function refresh(changed) {
    var asked = {};
    load().items.forEach(function (it) {
      if (it.brand === 'sample' || asked[it.device]) return;
      asked[it.device] = true;
      var h = it.brand === 'hue' ? hub(it) : null;
      var path = it.brand === 'hue' ? '/api/' + (h ? h.key : '') + '/lights' : it.brand === 'wled' ? '/json/state' : it.gen > 1 ? '/rpc/Shelly.GetStatus' : '/status';
      ask(it.host, 'GET', path, null, function (v) {
        load().items.forEach(function (o) {
          if (o.device !== it.device) return;
          var s = v && read(o, v), old = state(o.id);
          states[o.id] = s ? {on: s.on, level: s.level === undefined ? -1 : s.level, away: !!s.away, known: true} : {on: old.on, level: old.level, away: true, known: true};
        });
        changed();
      });
    });
  }

  /** Switches one, at once on the screen; done(ok) once it answered. level: 1-100, or nothing to keep it. */
  function set(id, on, level, done) {
    var it = get(id), old = state(id), was = {on: old.on, level: old.level, away: old.away, known: old.known}, body, path, method = 'GET', m;
    if (!it) { if (done) done(false); return; }
    states[id] = {on: on, level: level > 0 ? level : old.level, away: false, known: true};
    if (it.brand === 'sample') { if (on && it.dims && states[id].level < 1) states[id].level = 60; if (done) done(true); return; }
    if (it.brand === 'wled') {
      method = 'POST'; path = '/json/state'; body = {on: on};
      if (level > 0) body.bri = Math.max(1, Math.round(level * 2.55));
    } else if (it.brand === 'hue') {
      var h = hub(it);
      method = 'PUT'; path = '/api/' + (h ? h.key : '') + '/lights/' + encodeURIComponent(it.ref) + '/state'; body = {on: on};
      if (level > 0) body.bri = Math.max(1, Math.round(level * 2.54));
    } else {
      m = it.ref.split(':');
      path = it.gen > 1 ? '/rpc/' + (m[0] === 'light' ? 'Light' : 'Switch') + '.Set?id=' + m[1] + '&on=' + on + (level > 0 ? '&brightness=' + level : '')
        : '/' + (m[0] === 'light' ? 'light' : 'relay') + '/' + m[1] + '?turn=' + (on ? 'on' : 'off') + (level > 0 ? '&brightness=' + level : '');
    }
    ask(it.host, method, path, body, function (v) {
      var ok = !!v && !(v[0] && v[0].error);
      if (!ok) { was.away = true; was.known = true; states[id] = was; }
      if (done) done(ok);
    });
  }

  /**
   * What "the lamp in the kitchen" names (SmartHome.named on Android): only what's a light, unless it's called by its own
   * name, so "all the lights off" never turns off the fridge's plug.
   */
  function named(room, thing) {
    var said = String(room || '').trim().toLowerCase().replace(/^(?:the|my) /, ''), kind = String(thing || '').trim().toLowerCase(), all = !said || said === 'all', where = null;
    if (!all) rooms().forEach(function (r) {
      var l = r.toLowerCase();
      if (l === said || where === null && said.length > 2 && l.indexOf(said) === 0) where = r;
    });
    return load().items.filter(function (it) {
      var name = it.name.toLowerCase();
      if (!all && where === null) return said.length > 2 && name.indexOf(said) >= 0;
      return (all || it.room === where) && (kind ? name.indexOf(kind) >= 0 : it.light);
    });
  }

  return {demo: DEMO, makers: MAKERS, items: function () { return load().items; }, get: get, rooms: rooms, state: state, address: address, identify: identify,
    search: search, has: has, add: add, pairHue: pairHue, change: change, remove: remove, refresh: refresh, set: set, named: named, clean: clean};
})();
