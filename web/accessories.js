/*
 * The Home tab on LG and Samsung, after Apple's Home app (AccessoryGrid and AccessorySheet on Android): a summary, each
 * room with its lights and plugs as tiles, Add Accessory last. OK switches a tile at once (and back, with the reason, if
 * it doesn't answer); holding OK opens its sheet. With nothing added, one sentence and one button. The devices are
 * devices.js's; home.js sends the keys here while the focus is on the tab (House), and the sheet takes them first while
 * it's open.
 */
(function () {
  'use strict';

  var COLS = 4, X = 80, TILE_W = 422, GAP = 24, STEP_Y = 148, FIRST = 168, HEADER = 56, SECTION_GAP = 34, VIEW_H = 950, REFRESH = 15000;
  var page = null, tiles = [], at = 0, focused = false, shown = false, timer = 0, tell = null;

  function el(tag, cls, parent, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined) e.textContent = text;
    if (parent) parent.appendChild(e);
    return e;
  }

  function sym(name, parent) {
    if (name === 'plus') return el('span', 'plus', parent);   // drawn: no symbol for it
    var s = el('span', 'sym', parent);
    s.style.webkitMaskImage = s.style.maskImage = 'url(symbols/' + name + '.png)';
    return s;
  }

  function cls(e, name, on) { if (on) e.classList.add(name); else e.classList.remove(name); }
  function move(e, x, y) { e.style.left = x + 'px'; e.style.top = y + 'px'; }
  function slide(e, y) { e.style.webkitTransform = e.style.transform = 'translateY(' + y + 'px)'; }
  function manager() { return !window.Profiles || (Profiles.current() || {}).role === 'manager'; }
  function percent(n) { return trf('percent|{n}%', {n: n}); }

  function stateText(it) {
    var s = Devices.state(it.id);
    if (s.away) return tr('Not responding');
    if (!s.known) return '…';
    return !s.on ? tr('Off') : it.dims && s.level > 0 ? percent(s.level) : tr('On');
  }

  function summary() {
    var lights = 0, plugs = 0, away = 0, out = [];
    Devices.items().forEach(function (it) {
      var s = Devices.state(it.id);
      if (s.away) away++; else if (s.on && it.light) lights++; else if (s.on) plugs++;
    });
    if (lights) out.push(plural('plural|one:{n} light on|other:{n} lights on', lights));
    if (plugs) out.push(plural('plural|one:{n} plug on|other:{n} plugs on', plugs));
    if (!out.length) out.push(tr('Everything is off'));
    if (away) out.push(trf('{n} not responding', {n: away}));
    return out.join('  ·  ');
  }

  // MARK: - The tiles

  function tile(it, x, y) {
    var e = el('div', 'acc' + (it ? it.light ? '' : ' plug' : ' add'), page), i = tiles.length;
    move(e, x, y);
    sym(!it ? 'plus' : it.light ? 'lightbulb' : 'power', el('span', 'ic', e));
    el('span', 'n', e, it ? it.name : tr('Add Accessory'));
    if (it) el('span', 's', e);
    e.setAttribute('role', 'button');
    e.onmouseover = function () { if (focused) { at = i; aim(); } };
    e.onclick = function () { at = i; aim(); House.toggle(); };
    tiles.push({el: e, it: it, x: x, y: y});
  }

  function build() {
    if (!page) return;
    var list = Devices.items(), was = tiles[at] && tiles[at].it && tiles[at].it.id, y = FIRST, col = 0, rooms = Devices.rooms(), i;
    page.innerHTML = '';
    tiles = [];
    if (!list.length) {
      var first = el('div', 'first', page);
      sym('lightbulb', el('div', 'ic', first));
      el('div', 'big', first, tr('Your Home, on Your TV'));
      el('div', 'small', first, tr('Add your lights and plugs, then turn them on and off from the sofa.'));
      var go = el('div', 'go', first, tr('Add Accessory'));
      go.onclick = function () { House.toggle(); };
      el('div', 'makers', first, 'Philips Hue  ·  WLED  ·  Shelly');
      tiles.push({el: go, it: null, x: 0, y: 0});
      at = 0;
      aim();
      return;
    }
    el('div', 'title', page, tr('Home'));
    el('div', 'sum', page);
    rooms.concat(['']).forEach(function (room) {
      var here = list.filter(function (it) { return (it.room || '') === room; });
      if (!here.length) return;
      if (tiles.length) { y += STEP_Y - GAP + SECTION_GAP; col = 0; }
      if (room || rooms.length) { move(el('div', 'head', page, room || tr('Other')), X, y); y += HEADER; }
      here.forEach(function (it) {
        if (col === COLS) { col = 0; y += STEP_Y; }
        tile(it, X + col++ * (TILE_W + GAP), y);
      });
    });
    if (col === COLS) { col = 0; y += STEP_Y; }
    tile(null, X + col * (TILE_W + GAP), y);
    page.style.height = y + STEP_Y + 'px';
    at = Math.min(at, tiles.length - 1);
    for (i = 0; was && i < tiles.length; i++) if (tiles[i].it && tiles[i].it.id === was) at = i;
    states();
    aim();
  }

  function states() {
    var s = page && page.querySelector('.sum');
    tiles.forEach(function (t) {
      if (!t.it) return;
      var v = Devices.state(t.it.id), text = stateText(t.it);
      cls(t.el, 'on', v.on && !v.away);
      cls(t.el, 'away', v.away);
      t.el.querySelector('.s').textContent = text;
      t.el.setAttribute('aria-label', t.it.name + ', ' + (t.it.room ? t.it.room + ', ' : '') + text);
    });
    if (s) s.textContent = summary();
  }

  function aim() {
    tiles.forEach(function (t, i) { cls(t.el, 'focus', focused && i === at); });
    var t = tiles[at], tall = page ? parseFloat(page.style.height) || 0 : 0;
    // The focused row sits inside the safe area; a first row shows the title over it.
    var y = !t || !focused || t.y < FIRST + HEADER + 1 ? 0 : Math.max(0, Math.min(tall - VIEW_H + 40, t.y - 400));
    if (page) slide(page, -Math.round(y));
  }

  function again() {
    clearTimeout(timer);
    if (!shown) return;
    Devices.refresh(states);
    timer = setTimeout(again, REFRESH);
  }

  function nudge(dx, dy) {
    var e = tiles[at] && tiles[at].el;
    Sound.bump(0.5 + 0.2 * dx);
    if (!e || (window.Motion && Motion.instant)) return;
    e.style.webkitTransform = e.style.transform = 'translate(' + dx * 8 + 'px,' + dy * 8 + 'px) scale(1.05)';
    setTimeout(function () { e.style.webkitTransform = e.style.transform = ''; }, 90);
  }

  function item(id) { return Devices.get(id); }

  window.House = {
    init: function (layer, toast) {
      tell = toast;
      page = el('div', 'page', el('div', 'view', layer));
      build();
    },
    show: function (on) {
      if (on === shown) return;
      shown = on;
      if (on) build();
      again();
    },
    focus: function (on) {
      if (on === focused) return;
      focused = on;
      if (!on) at = 0;   // coming back down starts at the top, where the tab bar is
      aim();
    },
    /** false when there's nothing that way and the press was ↑: the tab bar takes the focus. */
    move: function (dx, dy) {
      var from = tiles[at], best = -1, least = 1e9;
      tiles.forEach(function (t, i) {
        var ax = (t.x - from.x) * dx, ay = (t.y - from.y) * dy;
        if (i === at || dx && (ax < 1 || t.y !== from.y) || dy && ay < 1) return;
        var score = dx ? ax : ay * 100 + Math.abs(t.x - from.x);
        if (score < least) { least = score; best = i; }
      });
      if (best < 0) { if (dy < 0) return false; nudge(dx, dy); return true; }
      at = best;
      aim();
      Sound.tick(tiles[at].x / 1920);
      return true;
    },
    toggle: function () {
      var t = tiles[at];
      if (!t) return;
      if (!t.it) { if (manager()) add(); else tell(tr('Only the manager’s profile can set this up.')); return; }
      var want = !Devices.state(t.it.id).on;
      Sound.toggle(want);
      cls(t.el, 'press', true);
      setTimeout(function () { cls(t.el, 'press', false); }, 120);
      House.set(t.it.id, want);
    },
    set: function (id, on) {
      Devices.set(id, on, 0, function (ok) {
        states();
        if (!ok && item(id)) tell(item(id).name + ': ' + tr('Not responding'));
      });
      states();
    },
    holdable: function () { return !!(tiles[at] && tiles[at].it && manager()); },
    hold: function () { details(tiles[at].it.id); },
    /** For tools/screenshots.js and motion_strips.js: the focus on this accessory. */
    select: function (id) { for (var i = 0; i < tiles.length; i++) if (tiles[i].it && tiles[i].it.id === id) at = i; aim(); },
    state: function (id) { return Devices.state(id).on; },
    named: Devices.named,
    roomOf: function (id) { return (item(id) || {}).room || ''; },
    fixtureName: function (id) { return (item(id) || {}).name || ''; },
    add: add,
    /** One line typed in the sheet (a person's name in Settings); its OK or the keyboard's Enter answers. */
    ask: function (title, value, done, hint, line) {
      function go(t) { close(); done(t); }
      sheet({title: title, line: line, field: {value: value, hint: hint || tr('Name'), done: go},
        rows: [{label: tr('Done'), icon: 'check', color: 'green', go: function () { var f = input(); if (f && f.value.trim()) go(f.value.trim()); }}]});
    }
  };

  // MARK: - The sheet: a title, a line and rows; it has the keys first while it's open (Back goes one step back)

  var node = null, rows = [], row = 0, back = null, stop = null, seq = 0, bar = 0;

  /** p: {title, line, rows: [{label, value, icon, color, go, side, danger, level}], field: {value, hint, done}, spin, ok, back}. */
  function sheet(p) {
    var same = !!node, i;
    if (!node) {
      node = el('div', 'layer', document.getElementById('stage'));
      node.id = 'accsheet';
      node.setAttribute('role', 'dialog');
      el('div', 'veil', node);
      el('div', 'card', node);
      Sound.sheet(true, 0.5);
      setTimeout(function () { if (node) cls(node, 'open', true); }, 20);
    }
    var card = node.querySelector('.card'), keep = p.keep ? row : 0;
    card.innerHTML = '';
    el('div', 't', card, p.title);
    if (p.line) el('div', 'l', card, p.line);
    if (p.spin) el('div', 'spin', card);
    if (p.ok) sym('check', el('div', 'ok', card));
    rows = [];
    back = p.back || close;
    if (p.field) rows.push({field: p.field});
    rows = rows.concat(p.rows || []);
    var list = el('div', 'list', card), holder = el('div', 'holder', list);
    list.style.height = Math.min(6.5, rows.length) * 96 + (rows.length ? 0 : 12) + 'px';
    for (i = 0; i < rows.length; i++) line(rows[i], i, holder);
    row = Math.min(keep, Math.max(0, rows.length - 1));
    point();
    if (p.field) setTimeout(function () { var f = input(); if (f) f.focus(); }, same ? 0 : 60);
  }

  function line(r, i, holder) {
    var e = el('div', 'r' + (r.field ? ' field' : r.danger ? ' danger' : ''), holder);
    r.el = e;
    if (r.field) {
      var f = el('input', '', e);
      f.type = 'text';
      f.value = r.field.value || '';
      f.placeholder = r.field.hint || '';
      f.setAttribute('aria-label', r.field.hint || '');
      f.setAttribute('autocomplete', 'off');
      f.setAttribute('spellcheck', 'false');
    } else {
      sym(r.icon || 'home', el('span', 'ic ' + (r.color || ''), e));
      el('span', 'n', e, r.label);
      if (r.level) { el('i', '', el('span', 'track', e)); level(r); }
      if (r.value) el('span', 'v', e, r.value);
    }
    e.onmouseover = function () { row = i; point(); };
    e.onclick = function () { row = i; point(); choose(); };
  }

  function level(r) {
    var i = r.el.querySelector('.track i'), n = r.level(), v = r.el.querySelector('.v') || el('span', 'v', r.el);
    i.style.webkitTransform = i.style.transform = 'scaleX(' + n / 100 + ')';
    v.textContent = percent(n);
  }

  function input() { return node && node.querySelector('input'); }

  function point() {
    rows.forEach(function (r, i) { cls(r.el, 'focus', i === row); });
    var holder = node.querySelector('.holder'), list = node.querySelector('.list');
    var most = Math.max(0, rows.length * 96 - 8 - parseFloat(list.style.height));
    slide(holder, -Math.max(0, Math.min(most, row * 96 - 240)));
  }

  function choose() {
    var r = rows[row], f = input();
    if (!r) return;
    if (r.field) {
      if (document.activeElement !== f) { f.focus(); return; }
      f.blur();
      if (f.value.trim()) r.field.done(f.value.trim());
      return;
    }
    if (f && document.activeElement === f) f.blur();
    if (r.go) { Sound.select(); r.go(); }
  }

  function close() {
    var n = node;
    halt();
    seq++;
    if (!n) return;
    node = null;
    if (document.activeElement && document.activeElement.blur) document.activeElement.blur();
    Sound.sheet(false, 0.5);
    cls(n, 'open', false);
    setTimeout(function () { if (n.parentNode) n.parentNode.removeChild(n); }, 260);
    build();
    again();
  }

  function halt() { if (stop) stop(); stop = null; clearTimeout(bar); }

  document.addEventListener('keydown', function (e) {
    if (!node) return;
    var k = e.keyCode, f = input(), typing = f && document.activeElement === f, K = TV.keys;
    if (typing && k !== K.up && k !== K.down && k !== K.ok && k !== K.back && k !== 27) { e.stopPropagation(); return; }   // the letters, ← →
    if (k === K.up || k === K.down) {
      var to = row + (k === K.down ? 1 : -1);
      if (!rows[to]) Sound.bump(0.5);
      else { if (typing) f.blur(); row = to; Sound.tick(0.5); point(); }
    } else if ((k === K.left || k === K.right) && rows[row] && rows[row].side) rows[row].side(k === K.right ? 1 : -1);
    else if (k === K.ok) { if (!e.repeat) choose(); }
    else if (k === K.back || k === 27 || k === 8) { if (typing) f.blur(); back(); }
    e.preventDefault();
    e.stopPropagation();
  }, true);

  // MARK: - Add Accessory

  /** What answered on the TV's own network, as it answers; then Search Again and an address to type. */
  function add() {
    var found = [], mine = ++seq, over = false;
    halt();
    if (Devices.demo) {
      sheet({title: tr('Add Accessory'), line: tr('This is a demo, so its lights aren’t real. On your TV, this finds the ones on your Wi-Fi.'),
        rows: [{label: tr('OK'), icon: 'check', color: 'green', go: close}]});
      return;
    }
    function draw() {
      if (mine !== seq) return;
      var list = found.map(function (f) {
        return {label: f.name, value: Devices.makers[f.brand], icon: f.hub ? 'home' : f.parts[0] && !f.parts[0].light ? 'power' : 'lightbulb',
          color: f.hub || !f.parts[0] || f.parts[0].light ? 'amber' : 'blue', go: function () { picked(f); }};
      });
      if (over) list.push({label: tr('Try Again'), icon: 'sync', go: add});
      list.push({label: tr('Enter an Address'), icon: 'wifi', go: function () { byAddress(''); }});
      sheet({title: tr('Add Accessory'), spin: !over, keep: true, rows: list,
        line: !over ? tr('Looking for lights, plugs and hubs on your Wi-Fi…') : found.length ? tr('Choose what to add.')
          : tr('Nothing new found. Check that it’s on, set up in its own app, and on the same Wi-Fi as this TV.') + ' '
            + tr('LIFX, WiZ, Kasa and Home Assistant work with WellyTV on Google TV.')});
    }
    draw();
    TV.about(function (info) {
      if (mine !== seq) return;
      stop = Devices.search(info.ip || '', function (f) { found.push(f); draw(); }, function () { over = true; draw(); });
    });
  }

  function byAddress(typed, problem) {
    halt();
    seq++;
    sheet({title: tr('Enter an Address'), line: problem || tr('It’s in the maker’s app, in the device’s settings: four numbers, such as 192.168.1.20.'), back: add,
      field: {value: typed, hint: '192.168.1.20', done: function (text) {
        var host = Devices.address(text), mine;
        if (!host) { byAddress(text, tr('That isn’t an address on your home network. It looks like 192.168.1.20, and the accessory’s own app shows it.')); return; }
        mine = ++seq;
        sheet({title: tr('Enter an Address'), line: tr('Checking…'), spin: true, back: function () { byAddress(text); }});
        Devices.identify(host, function (f) {
          if (mine !== seq) return;
          if (!f) byAddress(text, tr('Nothing WellyTV knows answered there. Check the address and that it’s on.'));
          else if (Devices.has(f)) byAddress(text, tr('That one is already added.'));
          else picked(f);
        });
      }}});
  }

  function picked(f) {
    halt();
    if (f.locked) {
      sheet({title: f.name, line: tr('It has a password. Turn the password off in the Shelly app, then add it again.'), back: add,
        rows: [{label: tr('Try Again'), icon: 'sync', go: add}]});
    } else if (f.brand === 'hue') hue(f);
    else chooseRoom(f.name, '', function (room) { added(Devices.add(f, room)); }, add);
  }

  /** The bridge's round button, asked for every 2 s, a minute at most. */
  function hue(f) {
    var mine = ++seq, until = Date.now() + 60000;
    sheet({title: 'Philips Hue', line: tr('Press the round button on top of your Hue Bridge.'), spin: true, back: add});
    function ask() {
      Devices.pairHue(f, function (list, why) {
        if (mine !== seq) return;
        if (list) { added(list); return; }
        if (Date.now() < until && why === 'button') { bar = setTimeout(ask, 2000); return; }
        sheet({title: 'Philips Hue', line: why === 'button' ? tr('The button wasn’t pressed in time.') : tr('The bridge stopped answering.'), back: add,
          rows: [{label: tr('Try Again'), icon: 'sync', go: function () { hue(f); }}]});
      });
    }
    ask();
  }

  function ideas() {
    return [tr('Living Room'), tr('Kitchen'), tr('Bedroom'), tr('Dining Room'), tr('Bathroom'), tr('Office'), tr('Hallway'), tr('Kids’ Room')];
  }

  function chooseRoom(title, now, done, from) {
    var mine = Devices.rooms(), list = mine.concat(ideas().filter(function (r) { return mine.indexOf(r) < 0; }));
    sheet({title: title, line: tr('Which room is it in?'), back: from, rows: list.map(function (r, i) {
      return {label: r, icon: 'home', color: i < mine.length ? 'amber' : '', value: r === now ? '✓' : '', go: function () { done(r); }};
    }).concat([{label: tr('Another Room'), icon: 'plus', go: function () {
      sheet({title: tr('Another Room'), field: {hint: tr('Name'), done: function (t) { if (Devices.clean(t)) done(Devices.clean(t)); }},
        back: function () { chooseRoom(title, now, done, from); }});
    }}])});
  }

  function added(list) {
    var one = list.length === 1 ? list[0] : null;
    build();
    again();
    Sound.toggle(true);
    sheet({title: one ? one.name : plural('plural|one:{n} accessory added.|other:{n} accessories added.', list.length), ok: true,
      line: one && one.room ? trf('Added to {room}.', {room: one.room}) : tr('The Home tab turns them on and off.'),
      rows: [{label: tr('Done'), icon: 'check', color: 'green', go: close}, {label: tr('Add Another'), icon: 'plus', go: add}]
        .concat(one ? [{label: tr('Rename'), icon: 'info', go: function () { rename(one.id); }}] : [])});
  }

  // MARK: - One accessory

  function details(id) {
    var it = item(id), list = [], wait = 0;
    if (!it) { close(); return; }
    if (it.dims) list.push({label: tr('Brightness'), icon: 'sunny', color: 'amber', level: function () { var s = Devices.state(id); return s.on ? Math.max(1, s.level) : 0; },
      side: function (d) {
        var s = Devices.state(id), now = s.on ? s.level : 0, n = Math.max(0, Math.min(100, Math.round(now / 10) * 10 + d * 10)), r = rows[row];
        if (n === now) { Sound.bump(0.5); return; }
        Sound.tick(0.3 + n / 250);
        s.on = n > 0;
        if (n) s.level = n;
        level(r);
        states();
        clearTimeout(wait);   // one request once the arrows rest, not one a step
        wait = setTimeout(function () { Devices.set(id, n > 0, n, function (ok) { states(); if (!ok) tell(it.name + ': ' + tr('Not responding')); }); }, 250);
      }});
    list.push({label: tr('Room'), value: it.room || tr('None'), icon: 'home', color: 'amber', go: function () {
      chooseRoom(it.name, it.room, function (r) { Devices.change(id, 'room', r); build(); details(id); }, function () { details(id); });
    }});
    list.push({label: tr('Rename'), icon: 'info', go: function () { rename(id, true); }});
    list.push({label: tr('Show As'), value: it.light ? tr('Light') : tr('Plug'), icon: it.light ? 'lightbulb' : 'power', color: it.light ? 'amber' : 'blue',
      go: function () { var r = row; Devices.change(id, 'light', !it.light); build(); details(id); row = r; point(); }});
    list.push({label: tr('Remove'), icon: 'delete', color: 'red', danger: true, go: function () {
      sheet({title: trf('Remove {name}?', {name: it.name}), line: tr('It leaves the Home tab. The device itself doesn’t change.'), back: function () { details(id); },
        rows: [{label: tr('Cancel'), icon: 'info', go: function () { details(id); }}, {label: tr('Remove'), icon: 'delete', color: 'red', danger: true, go: function () { Devices.remove(id); close(); }}]});
    }});
    sheet({title: it.name, line: Devices.makers[it.brand] || '', rows: list});
  }

  function rename(id, from) {
    var it = item(id);
    sheet({title: tr('Rename'), back: function () { if (from) details(id); else close(); },
      field: {value: it.name, hint: tr('Name'), done: function (t) { if (Devices.clean(t)) Devices.change(id, 'name', Devices.clean(t)); build(); details(id); }}});
  }
})();
