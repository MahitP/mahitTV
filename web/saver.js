/*
 * The screensaver (the approved plan, Step 2D): Photos (the picks, the default), Nature Clock (the depth-layered scenes),
 * Aurora, Apple Aerials, Black and Sleepy Welly, chosen in Settings → Appearance & Startup → Screensaver, or Shuffle (tvOS 27.2): one of
 * Aerials, Nature Clock, Photos and Aurora, a different one every 20 minutes through the day. home.js decides when it
 * shows (idle, Control Center, the S key) and what a key does to it; this file only draws it.
 *
 *   Saver.show(node, {photos, pick(p), watch}): starts the chosen mode in `node` (#saver)
 *   Saver.hide(node): stops it; once faded, lets go of its images and canvases
 *   Saver.key('left' | 'right' | 'down'): as tvOS 12's Aerials: ← → the previous or next place, ↓ its name in the
 *     bottom-left corner for 4 s. True when the mode used the key (Aerials and Nature Clock); else it wakes the TV.
 *
 * The nature scenes are adapted from tvOS-Launcher (Apache-2.0), Scenes.java: the photo, then a giant clock filled with
 * the scene's own blurred glass texture (a soft shadow under it, a light rim on it), then the foreground cutout over the
 * clock, so the clock sits inside the landscape; the date and weather in Inter above. No shade over the photo. The water
 * scene has no cutout: under its waterline the clock is drawn again, wetter. Clock styles: Tall Glass (Antonio) and
 * Rounded (Varela Round, drawn a little taller, as iOS's rounded clock). Fonts other than Inter are only used here.
 */
var Saver = (function () {
  'use strict';

  var on = false, timer = 0, natureTimer = 0, cleanup = 0, shuffleTimer = 0, captionTimer = 0;
  // What the showing mode answers to Saver.key: the place on screen now, and a skip to the previous (−1) or next (+1).
  var place = null, skip = null, captionNode = null;

  function el(tag, cls, parent, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined && text !== null) e.textContent = text;
    if (parent) parent.appendChild(e);
    return e;
  }

  function has(e, c) { return (' ' + e.className + ' ').indexOf(' ' + c + ' ') >= 0; }

  function setClass(e, c, yes) {
    if (yes && !has(e, c)) e.className = (e.className + ' ' + c).replace(/^\s+/, '');
    else if (!yes && has(e, c)) e.className = (' ' + e.className + ' ').replace(' ' + c + ' ', ' ').replace(/^\s+|\s+$/g, '');
  }

  function T(e, t) { e.style.webkitTransform = e.style.transform = t; }

  /** A slow drift from rest: the reset applies first, so it runs every time. */
  function kenBurns(e, fade, seconds, to) {
    e.style.webkitTransition = e.style.transition = fade;
    T(e, 'none');
    void e.offsetWidth;
    if (Motion.instant) return;
    var curve = ' ' + seconds + 's cubic-bezier(0.37, 0, 0.63, 1)';
    e.style.webkitTransition = fade + ', -webkit-transform' + curve;
    e.style.transition = fade + ', transform' + curve;
    T(e, to);
  }

  function lite() { return has(document.documentElement, 'lite'); }

  // MARK: - The clock over photos, the aurora, the aerials and black

  /** Holiday Look's snow: a few dozen soft flakes, each its own slow CSS fall (only transform animates). */
  function snow(node) {
    var box = el('div', 'snow', node);
    for (var i = 0; i < 28; i++) {
      var f = el('i', '', box), size = 3 + Math.random() * 5, fall = 16 + Math.random() * 18;
      f.style.left = (Math.random() * 100) + '%';
      f.style.width = f.style.height = size + 'px';
      f.style.opacity = (0.35 + Math.random() * 0.45).toFixed(2);
      f.style.webkitAnimationDuration = f.style.animationDuration = fall + 's';
      f.style.webkitAnimationDelay = f.style.animationDelay = (-Math.random() * fall) + 's';
    }
  }

  function domClock(node) {
    var clock = el('div', 'clock', node);
    el('div', 'time', clock);
    el('div', 'date', clock);
    el('div', 'title', clock);
    el('div', 'hint', clock);
    return clock;
  }

  function tickClock(clock) {
    var now = Date.now();
    clock.firstChild.textContent = formatDate('format|h:mm', now);
    clock.children[1].textContent = Holiday.date(formatDate('format|EEEE, MMMM d', now), now);
  }

  function zoomIn(node, cls) {
    var zoom = el('div', 'zoom' + (cls ? ' ' + cls : ''), node);
    T(zoom, Motion.instant ? '' : 'scale(1.06)');
    setTimeout(function () { T(zoom, ''); }, 30);
    // Under everything, the Frosted Horizon: never a black screen while an image loads, or if one doesn't.
    el('div', 'hz hz-day', zoom);
    el('div', 'hz hz-night', zoom);
    return zoom;
  }

  /** Photos: the picks drifting, 12 s each, with the title and, with Watch on, "Press OK to watch". */
  function photos(node, o) {
    var list = o.photos || [], zoom = zoomIn(node), a = el('div', 'photo', zoom), b = el('div', 'photo', zoom), front = a, index = 0;
    setClass(node, 'bare', !list.length);
    if (list.length) el('div', 'shade', node);   // a light shade under the clock, only over photos
    var clock = domClock(node), hint = clock.children[3];
    function next() {
      if (!on) return;
      var p = list.length ? list[index++ % list.length] : null, back = front === a ? b : a;
      if (p) {
        back.style.backgroundImage = 'url(' + Data.image(p.backdrop, 'original') + ')';
        T(back, 'none');
        clock.children[2].textContent = p.title;
        if (o.pick) o.pick(p);
        var app = o.watch && Data.appFor(p.app);
        hint.textContent = app ? trf('Press OK to watch on {app} · any other button to close', {app: app.title}) : '';
        setTimeout(function () {
          kenBurns(back, 'opacity 2.4s', 24, 'scale(1.08) translateX(-1.5%)');
          setClass(back, 'on', true);
          setClass(front, 'on', false);
          front = back;
        }, 60);
      }
      tickClock(clock);
      timer = setTimeout(next, 12000);
    }
    next();
  }

  /** Aurora: soft bands of light drifting over a night sky (transform only), the glass clock over them. */
  function aurora(node) {
    var zoom = zoomIn(node), sky = el('div', 'aurora', zoom);
    el('div', 'band b1', sky);
    el('div', 'band b2', sky);
    el('div', 'band b3', sky);
    setClass(node, 'aurora-on', true);
    var clock = domClock(node);
    (function minute() {
      if (!on) return;
      tickClock(clock);
      timer = setTimeout(minute, 15000);
    })();
  }

  var AERIALS = ['aerials/coast.jpg', 'aerials/valley.jpg', 'aerials/earth.jpg', 'aerials/aurora.jpg'];
  // Where each still was filmed (wallpaper.js's titles), for the caption: place names, as Apple shows them.
  var AERIAL_PLACES = ['Iceland Coast', 'Yosemite Valley', 'New York from Above', 'North America Aurora'];

  /** Apple Aerials: the four aerial stills, 30 s each, a slow Ken Burns and a 3 s cross-fade. */
  function aerials(node) {
    var zoom = zoomIn(node), a = el('div', 'photo', zoom), b = el('div', 'photo', zoom), front = a, index = Math.floor(Math.random() * AERIALS.length);
    setClass(node, 'aerials-on', true);
    el('div', 'shade', node);
    var clock = domClock(node);
    var shown = 0;
    function next() {
      if (!on) return;
      clearTimeout(timer);
      var back = front === a ? b : a;
      shown = index % AERIALS.length;
      back.style.backgroundImage = 'url(' + AERIALS[index++ % AERIALS.length] + ')';
      T(back, 'none');
      setTimeout(function () {
        kenBurns(back, 'opacity 3s', 34, 'scale(1.1) translateX(1.5%)');
        setClass(back, 'on', true);
        setClass(front, 'on', false);
        front = back;
      }, 60);
      tickClock(clock);
      timer = setTimeout(next, 30000);
    }
    next();
    place = function () { return AERIAL_PLACES[shown]; };
    skip = function (dir) { index = (shown + dir + AERIALS.length) % AERIALS.length; next(); };
    (function minute() {
      if (!on) return;
      tickClock(clock);
      natureTimer = setTimeout(minute, 15000);
    })();
  }

  /** Black: a dim clock that moves a little every minute, so nothing stays lit in one place. */
  function black(node) {
    setClass(node, 'black', true);
    var clock = domClock(node);
    var moves = 0;
    (function tickBlack() {
      if (!on) return;
      tickClock(clock);
      if (moves++ % 4 === 0) {   // every minute (the clock itself every 15 s)
        // Right and up only: it rests at the bottom-left corner, so a move left or down would push it off screen.
        var dx = Math.round(Math.random() * 360), dy = -Math.round(Math.random() * 220);
        T(clock, 'translate(' + dx + 'px, ' + dy + 'px)');
      }
      timer = setTimeout(tickBlack, 15000);
    })();
  }

  // MARK: - Sleepy Welly (Android's WellyNap): Welly napping on a hill, our take on tvOS's Snoopy

  var NAP = {breath: 4.6, peekFirst: 26, peekEvery: 52, peekLength: 2.6, z: 4.2, r: 116,
    back: [864, 724, 384, 540], front: [994, 805, 1152, 576]};

  function hillY(x, h) { var d = (x - h[2]) / h[3]; return h[0] - (h[0] - h[1]) * Math.exp(-d * d); }

  /** How open the peeking eye is t seconds in: 0 asleep, 1 at the top of a peek (eased in and out). */
  function napPeek(t) {
    if (t < NAP.peekFirst) return 0;
    var p = (t - NAP.peekFirst) % NAP.peekEvery, x;
    if (p >= NAP.peekLength) return 0;
    x = p < 0.35 ? p / 0.35 : p > NAP.peekLength - 0.5 ? (NAP.peekLength - p) / 0.5 : 1;
    return x * x * (3 - 2 * x);
  }

  function welly(node) {
    var canvas = el('canvas', 'scene', node), c = canvas.getContext && canvas.getContext('2d');
    if (!c || !window.WellyBot) { black(node); return; }
    canvas.width = 1920;
    canvas.height = 1080;
    setTimeout(function () { setClass(canvas, 'on', true); }, 30);
    var bot = new WellyBot.Engine(), f = new WellyBot.Frame(), start = Date.now(), still = Motion.instant;
    bot.setExpression('endormi', 0);
    bot.setReducedMotion(still);
    var seed = 7, i, stars = [], clouds = [];
    function rnd() { seed = seed * 16807 % 2147483647; return (seed - 1) / 2147483646; }
    for (i = 0; i < 80; i++) stars.push({x: rnd() * 1920, y: Math.pow(rnd(), 1.4) * 0.62 * 1080, r: 1.1 + rnd() * 1.7, rate: 0.25 + rnd() * 0.6, phase: rnd() * 6.28});
    for (i = 0; i < 3; i++) clouds.push({x: 0.12 + i * 0.36 + rnd() * 0.1, y: (0.38 + rnd() * 0.1) * 1080, s: 0.75 + rnd() * 0.5, v: 5 + rnd() * 6});
    var night = null, minute = -1, sky, glow, frontFill, ink, time = '', date = '';
    // The crescent, cut once: the disc, less a slightly smaller one up and to its right.
    var moon = document.createElement('canvas'), mc = moon.getContext('2d');
    moon.width = moon.height = 120;
    mc.fillStyle = '#F4EBD0'; mc.beginPath(); mc.arc(60, 60, 54, 0, 2 * Math.PI); mc.fill();
    mc.globalCompositeOperation = 'destination-out';
    mc.beginPath(); mc.arc(60 + 54 * 0.42, 60 - 54 * 0.2, 54 * 0.9, 0, 2 * Math.PI); mc.fill();

    function palette() {
      sky = c.createLinearGradient(0, 0, 0, 1080);
      var stops = night ? ['#060A18', '#0D1830', '#1B2A45'] : ['#6FA3D6', '#A9CDEA', '#E9F1F4'];
      sky.addColorStop(0, stops[0]); sky.addColorStop(0.55, stops[1]); sky.addColorStop(1, stops[2]);
      glow = c.createRadialGradient(1560, 230, 0, 1560, 230, night ? 190 : 460);
      if (night) { glow.addColorStop(0, 'rgba(244,235,208,0.22)'); glow.addColorStop(1, 'rgba(244,235,208,0)'); }
      else { glow.addColorStop(0, 'rgba(255,246,224,0.6)'); glow.addColorStop(0.4, 'rgba(255,241,214,0.2)'); glow.addColorStop(1, 'rgba(255,241,214,0)'); }
      frontFill = c.createLinearGradient(0, NAP.front[1], 0, 1080);
      frontFill.addColorStop(0, night ? '#15213A' : '#EDE3C6');
      frontFill.addColorStop(1, night ? '#0A1220' : '#D8C9A3');
      ink = night ? '255,255,255' : '29,43,69';
    }

    function hill(h, fill) {
      c.beginPath();
      c.moveTo(0, 1080);
      for (var j = 0; j <= 64; j++) c.lineTo(1920 * j / 64, hillY(1920 * j / 64, h));
      c.lineTo(1920, 1080);
      c.closePath();
      c.fillStyle = fill;
      c.fill();
    }

    function circle(x, y, r) { c.moveTo(x + r, y); c.arc(x, y, r, 0, 2 * Math.PI); }

    function frame() {
      if (!on) return;
      var now = Date.now(), t = (now - start) / 1000, m = still ? 0 : t, j, a;
      if (Math.floor(now / 60000) !== minute) {
        minute = Math.floor(now / 60000);
        time = formatDate('format|h:mm', now);
        date = Holiday.date(formatDate('format|EEEE, MMMM d', now), now);
        var n = Data.isNight(now, true);
        if (n !== night) { night = n; palette(); }
      }
      c.fillStyle = sky;
      c.fillRect(0, 0, 1920, 1080);
      if (night) {
        for (j = 0; j < stars.length; j++) {
          var s = stars[j];
          c.fillStyle = 'rgba(255,255,255,' + (still ? 0.6 : 0.35 + 0.55 * (0.5 + 0.5 * Math.sin(m * s.rate + s.phase))).toFixed(3) + ')';
          c.beginPath(); circle(s.x, s.y, s.r); c.fill();
        }
        c.drawImage(moon, 1560 - 60, 230 - 60);
      } else {
        c.fillStyle = 'rgba(255,248,226,0.95)';   // the sun: a soft disc in its glow
        c.beginPath(); circle(1560, 230, 58); c.fill();
        var span = 1920 + 480;
        c.fillStyle = 'rgba(255,255,255,0.85)';
        for (j = 0; j < clouds.length; j++) {
          var cl = clouds[j], x = (cl.x * span + cl.v * m) % span - 240;
          c.save();
          c.translate(x, cl.y);
          c.scale(cl.s, cl.s);
          c.beginPath(); c.rect(-140, -120, 300, 138); c.clip();   // a flat base
          c.beginPath(); circle(-70, 10, 46); circle(-12, -22, 62); circle(54, -4, 50); circle(104, 18, 34); c.fill();
          c.restore();
        }
      }
      c.fillStyle = glow;
      c.fillRect(0, 0, 1920, 1080);
      hill(NAP.back, night ? '#1A2840' : '#B9D3B4');
      hill(NAP.front, frontFill);

      // Welly: lying down, breathing; one eye opens for a peek about once a minute.
      var breath = Math.sin(m * 2 * Math.PI / NAP.breath), peek = still ? 0 : napPeek(t);
      bot.sample(t, f);
      f.bodyScaleX = 1.1 - 0.016 * breath;
      f.bodyScaleY = 0.86 + 0.034 * breath;
      f.rotation = -0.06;
      f.centerX = f.centerY = 0;
      f.lid = 1;
      f.eyeOpen0 = 0.08;
      f.eyeOpen1 = 0.08 + 0.8 * peek;
      f.gazeYaw *= 1 - peek;
      f.gazePitch = f.gazePitch * (1 - peek) + 2 * peek;
      var r = NAP.r, cx = NAP.front[2], crest = NAP.front[1], cy = crest - r * f.bodyScaleY * 0.94;
      c.save();
      c.translate(cx, crest + 2);
      c.scale(r * 1.45 * f.bodyScaleX / 2, r * 0.08);
      c.fillStyle = night ? 'rgba(0,0,0,0.35)' : 'rgba(32,48,64,0.15)';
      c.beginPath(); circle(0, 0, 1); c.fill();
      c.restore();
      c.save();
      c.translate(cx, cy);
      c.scale(r, r);
      WellyBot.draw(c, f, t);
      c.restore();

      // Three z's rising up and to the right; they rest while Welly peeks.
      c.textAlign = 'center';
      for (j = 0; j < 3; j++) {
        var p = still ? (j + 0.5) / 3 : (m / NAP.z + j / 3) % 1;
        a = (p < 0.18 ? p / 0.18 : 1 - (p - 0.18) / 0.82) * 0.8 * (1 - peek);
        if (a <= 0.01) continue;
        var zx = cx + r * 0.62 + p * 140 + Math.sin(p * Math.PI * 2) * 12, zy = cy - r * 0.72 - p * 190;
        c.save();
        c.translate(zx, zy);
        c.rotate(-12 * Math.PI / 180);
        c.font = '600 ' + Math.round((26 + p * 30) * Prefs.textScale()) + 'px Inter, sans-serif';
        c.fillStyle = 'rgba(' + ink + ',' + a.toFixed(3) + ')';
        c.fillText('z', 0, 0);
        c.restore();
      }

      // The date and the time, top left, drifting a little against burn-in (as the other clocks).
      var phase = 2 * Math.PI * t / 600, dx = still ? 0 : 40 * Math.sin(phase), dy = still ? 0 : 26 * Math.sin(2 * phase + 0.7);
      c.textAlign = 'left';
      var ts = Prefs.textScale();   // Text Size: the time grows down from the date, as on Android
      c.font = '600 ' + Math.round(34 * ts) + 'px Inter, sans-serif';
      c.fillStyle = 'rgba(' + ink + ',0.78)';
      c.fillText(date, 80 + dx, 150 + dy);
      c.font = '600 ' + Math.round(150 * ts) + 'px Inter, sans-serif';
      c.fillStyle = 'rgba(' + ink + ',0.92)';
      c.fillText(time, 76 + dx, 150 + 22 + 108 * ts + dy);
      // Old TVs (lite) get a frame a quarter second: the breath and the z's still move, gently.
      timer = setTimeout(frame, lite() ? 250 : 50);
    }
    frame();
  }

  // MARK: - Nature Clock: the depth-layered scenes

  /*
   * Each spec is in tvOS-Launcher's units of 1/540 of the height: clock top, clock size, left (0: centred), date top,
   * date left, then [water line, dark clock, dark date].
   */
  var SCENES = [
    {id: 'night', clockTop: 62, size: 178, left: 0, dateTop: 42, dateLeft: 0, ink: '#DEECFF', dateInk: '#DEECFF'},
    {id: 'golden', clockTop: 76, size: 195, left: 0, dateTop: 53, dateLeft: 0, ink: '#383127', dateInk: '#FFF0DC'},
    {id: 'water', clockTop: 134, size: 210, left: 0, dateTop: 108, dateLeft: 0, water: true, ink: '#D8F0FF', dateInk: '#263138'},
    {id: 'fog', clockTop: 86, size: 235, left: 48, dateTop: 58, dateLeft: 52, darkClock: true, darkDate: true, ink: '#273438', dateInk: '#273438'},
    {id: 'dawn', clockTop: 115, size: 200, left: 0, dateTop: 88, dateLeft: 0, ink: '#382E27', dateInk: '#382E27'},
    // better-tab's four (MIT): the clock where better-tab places it, as a share of the picture's height.
    {id: 'mountains', clockTop: 90, size: 230, left: 0, dateTop: 64, dateLeft: 0, ink: '#D1F5FF', dateInk: '#D1F5FF'},
    {id: 'dusk', clockTop: 136, size: 212, left: 0, dateTop: 110, dateLeft: 0, ink: '#FFE4D2', dateInk: '#FFE4D2'},
    {id: 'glen', clockTop: 101, size: 212, left: 0, dateTop: 75, dateLeft: 0, darkDate: true, ink: '#EAF7FF', dateInk: '#273238'},
    {id: 'mist', clockTop: 82, size: 212, left: 0, dateTop: 56, dateLeft: 0, darkClock: true, darkDate: true, ink: '#273738', dateInk: '#273738'}
  ];
  // ink, dateInk: Android's ClockInk.auto for each photo, worked out once from it (again if a photo changes).
  // Clock Colour's choices, as ClockInk.IDS and COLORS ('auto' and 'glass' have none).
  var INKS = [['auto'], ['white', '#FFFFFF'], ['cream', '#F7EAD2'], ['sky', '#BFDDFF'], ['mint', '#BEEFD9'], ['lilac', '#D9CCFF'],
    ['rose', '#FFC8D6'], ['amber', '#FFD48A'], ['ink', '#1C1F24'], ['glass']];
  /** [clock, date] for the scene as Prefs.clockColor says; null for the frosted glass. */
  function inkOf(sc) {
    var choice = Prefs.clockColor();
    if (choice === 'auto') return [sc.ink, sc.dateInk];
    for (var i = 0; i < INKS.length; i++) if (INKS[i][0] === choice && INKS[i][1]) return [INKS[i][1], INKS[i][1]];
    return null;
  }
  /** True for a light colour (#RRGGBB): its shadow is dark; a dark one gets a faint light glow. */
  function lightInk(hex) {
    var n = parseInt(hex.slice(1), 16);
    return 0.2126 * (n >> 16 & 255) + 0.7152 * (n >> 8 & 255) + 0.0722 * (n & 255) > 150;
  }
  var images = {};
  // The clock's glass, made once and reused every minute (the water scene's wet copy has its own): no canvas per draw.
  var glassCanvas = null, wetCanvas = null, wetSource = null;

  /** The clock's font: Tall Glass (Antonio Light) or Rounded (Varela Round, 0.78 of the size, 1.24 taller). */
  function face(px, home) {
    return !home && Prefs.saverClock() === 'rounded' ? {font: '400 ' + Math.round(px * 0.78) + 'px "Varela Round", Inter, sans-serif', tall: 1.24, family: 'Varela Round'}
      : {font: '300 ' + px + 'px Antonio, Inter, sans-serif', tall: 1, family: 'Antonio'};
  }

  /** Text drawn `tall` times its height, standing on its baseline. */
  function tallText(g, text, x, base, tall, stroke) {
    if (tall !== 1) g.setTransform(1, 0, 0, tall, 0, base * (1 - tall));
    if (stroke) g.strokeText(text, x, base); else g.fillText(text, x, base);
    if (tall !== 1) g.setTransform(1, 0, 0, 1, 0, 0);
  }

  /** A scene's three images (the cutout may be missing: the water scene has none, and old TVs may not read WebP). */
  function sceneImages(sc, then) {
    var got = images[sc.id];
    if (got) { if (got.ready) then(got); else got.waiting.push(then); return; }
    got = images[sc.id] = {bg: new Image(), glass: new Image(), fg: sc.water ? null : new Image(), ready: false, waiting: [then]};
    var left = got.fg ? 3 : 2;
    function one() {
      if (--left > 0) return;
      got.ready = true;
      for (var i = 0; i < got.waiting.length; i++) got.waiting[i](got);
      got.waiting = [];
    }
    got.bg.onload = got.bg.onerror = one;
    got.glass.onload = got.glass.onerror = one;
    got.bg.src = 'scenes/scene-' + sc.id + '.jpg';
    got.glass.src = 'scenes/scene-' + sc.id + '-glass.jpg';
    if (got.fg) { got.fg.onload = one; got.fg.onerror = function () { got.fg = null; one(); }; got.fg.src = 'scenes/scene-' + sc.id + '-fg.webp'; }
  }

  // As Android's Nature.zoom (owner's wish 2026-12-14): the photo, its cut-out and its glass closer, the clock as it was.
  var ZOOM = 1.12, ZOOM_Y = 0.6;
  function drawZoomed(g, img) {
    var w = img.naturalWidth || img.width, h = img.naturalHeight || img.height;
    g.drawImage(img, (w - w / ZOOM) / 2, (h - h / ZOOM) * ZOOM_Y, w / ZOOM, h / ZOOM, 0, 0, 1920, 1080);
  }

  function loaded(img) { return img && img.complete && img.naturalWidth > 0; }

  /** The clock's glass: the scene's glass texture screen-sized, a diagonal sheen over it, cut to the digits. */
  function glassDigits(img, text, x, base, f, cap, wet, dark) {
    var c = wet ? wetCanvas : glassCanvas;
    if (!c) {
      c = document.createElement('canvas');
      c.width = 1920;
      c.height = 1080;
      if (wet) wetCanvas = c; else glassCanvas = c;
    }
    var g = c.getContext('2d');
    g.globalCompositeOperation = 'source-over';
    g.clearRect(0, 0, 1920, 1080);
    g.font = f.font;
    g.fillStyle = '#FFF';
    tallText(g, text, x, base, f.tall, false);
    g.globalCompositeOperation = 'source-in';
    if (loaded(img)) {
      var src = img;
      if (wet) {   // blurrier under the water: the texture shrunk to 120 × 68 and stretched back
        if (!wetSource) {
          wetSource = document.createElement('canvas');
          wetSource.width = 120;
          wetSource.height = 68;
        }
        src = wetSource;
        src.getContext('2d').drawImage(img, 0, 0, 120, 68);
      }
      drawZoomed(g, src);
    }
    var sheen = g.createLinearGradient(0, 0, 864, 1080);
    sheen.addColorStop(0, 'rgba(255, 255, 255, 0.27)');
    sheen.addColorStop(0.35, 'rgba(255, 255, 255, 0.11)');
    sheen.addColorStop(0.65, 'rgba(255, 255, 255, 0.04)');
    sheen.addColorStop(1, 'rgba(255, 255, 255, 0.1)');
    g.fillStyle = sheen;
    g.fillRect(0, 0, 1920, 1080);
    // The frost: airy at the top of the digits, milkier at the bottom, so the glass reads over any sky.
    var frost = g.createLinearGradient(0, base - cap, 0, base);
    frost.addColorStop(0, dark ? 'rgba(255, 255, 255, 0.18)' : 'rgba(218, 224, 255, 0.28)');
    frost.addColorStop(0.52, dark ? 'rgba(255, 255, 255, 0.32)' : 'rgba(236, 232, 255, 0.44)');
    frost.addColorStop(1, dark ? 'rgba(255, 255, 255, 0.5)' : 'rgba(255, 242, 252, 0.64)');
    g.fillStyle = frost;
    g.fillRect(0, base - cap, 1920, cap);
    g.globalCompositeOperation = 'source-over';
    return c;
  }

  /**
   * One scene, drawn whole into `canvas` (once a minute: the clock changes; nothing moves in between). `minDate`: the
   * home screen's Clock Scenes put the date's baseline no higher than this, under the tab bar, and the clock moves down
   * with it (couch-tv's fitDate); they always use Tall Glass.
   */
  function drawScene(canvas, sc, im, minDate) {
    var g = canvas.getContext('2d'), u = 2, now = Date.now(), w = Data.weather;
    g.clearRect(0, 0, 1920, 1080);
    if (loaded(im.bg)) drawZoomed(g, im.bg);
    var text = formatDate('format|h:mm', now).replace(/\s?[AaPp]\.?\s?[Mm]\.?$/, ''), f = face(sc.size * u, !!minDate);
    g.font = f.font;
    // Antonio's digits are tall: its own measure where the browser has one, else 0.86 of the size.
    var metrics = g.measureText(text), tw = metrics.width, px = parseInt(f.font.split(' ')[1], 10);
    var cap = (metrics.actualBoundingBoxAscent || px * (f.tall === 1 ? 0.86 : 0.72)) * f.tall;
    var dateBase = Math.max((46 + 19) * u, (sc.dateTop + 19) * u), drop = Math.max(0, (minDate || 0) - dateBase);
    dateBase += drop;
    var top = Math.max((sc.clockTop + 19) * u + drop, dateBase + 14 * u), base = top + cap;
    var left = sc.left && !minDate;   // on the home screen every clock is centred: the widgets frame it
    var x = left ? sc.left * u : (1920 - tw) / 2;
    var waterY = sc.water ? 1080 * 0.55 : 1080, ink = inkOf(sc);
    if (ink) {   // a flat colour, as the iPhone's Lock Screen, with a soft shadow; fainter under the waterline
      g.fillStyle = ink[0];
      g.shadowColor = lightInk(ink[0]) ? 'rgba(0, 0, 0, 0.25)' : 'rgba(255, 255, 255, 0.19)';
      g.shadowBlur = 44;
      g.shadowOffsetY = 4;
      g.save();
      g.beginPath();
      g.rect(0, 0, 1920, waterY);
      g.clip();
      tallText(g, text, x, base, f.tall, false);
      g.restore();
      if (sc.water) {
        g.save();
        g.beginPath();
        g.rect(0, waterY, 1920, 1080 - waterY);
        g.clip();
        g.globalAlpha = 0.47;
        tallText(g, text, x, base, f.tall, false);
        g.globalAlpha = 1;
        g.restore();
      }
      g.shadowColor = 'rgba(0, 0, 0, 0)';
    } else {
    // The clock: its shadow, the glass, the rim (above the waterline); under it, the wet copy.
    g.save();
    g.beginPath();
    g.rect(0, 0, 1920, waterY);
    g.clip();
    g.fillStyle = 'rgba(0, 0, 0, 0.2)';
    tallText(g, text, x, base + 4 * u, f.tall, false);
    g.drawImage(glassDigits(im.glass, text, x, base, f, cap, false, sc.darkClock), 0, 0);
    var rim = g.createLinearGradient(0, base - cap, 0, base);
    rim.addColorStop(0, sc.darkClock ? 'rgba(255, 255, 255, 0.82)' : 'rgba(244, 248, 255, 0.9)');
    rim.addColorStop(0.5, sc.darkClock ? 'rgba(255, 255, 255, 0.63)' : 'rgba(232, 236, 255, 0.73)');
    rim.addColorStop(1, sc.darkClock ? 'rgba(255, 255, 255, 0.9)' : 'rgba(255, 255, 255, 0.98)');
    g.globalAlpha = 0.85;
    g.lineWidth = 2.6;
    g.strokeStyle = rim;
    tallText(g, text, x, base, f.tall, true);
    g.globalAlpha = 1;
    g.restore();
    if (sc.water) {
      g.save();
      g.beginPath();
      g.rect(0, waterY, 1920, 1080 - waterY);
      g.clip();
      g.globalAlpha = 0.62;
      g.drawImage(glassDigits(im.glass, text, x, base, f, cap, true, sc.darkClock), 0, 0);
      g.globalAlpha = 1;
      g.restore();
    }
    }
    if (im.fg && loaded(im.fg)) drawZoomed(g, im.fg);
    // The date and the weather, above the clock.
    var line = Holiday.date(formatDate('format|EEEE, MMMM d', now), now);
    if (w) line = trf('{date} · {temp} {sky}', {date: line, temp: Data.degrees(w.temp), sky: Data.condition(w.code, w.isDay)});
    g.font = '600 ' + Math.round(13.5 * u * Prefs.textScale()) + 'px Inter, sans-serif';   // the scene's digits stay: the cut-out fits them
    g.textAlign = left ? 'left' : 'center';
    var dark = ink ? !lightInk(ink[1]) : sc.darkDate;
    g.fillStyle = ink ? ink[1] : dark ? 'rgba(22, 32, 29, 0.78)' : 'rgba(240, 242, 248, 0.92)';
    if (!dark) { g.shadowColor = 'rgba(0, 0, 0, 0.45)'; g.shadowBlur = 14; g.shadowOffsetY = 3; }
    g.fillText(line, left ? sc.dateLeft * u : 960, dateBase);
    g.shadowColor = 'rgba(0, 0, 0, 0)';
    g.textAlign = 'left';
  }

  function nature(node) {
    var zoom = zoomIn(node, 'nature');
    var a = el('canvas', 'scene', zoom), b = el('canvas', 'scene', zoom), front = a;
    a.width = b.width = 1920;
    a.height = b.height = 1080;
    // One chosen scene, or Shuffle: a new scene every minute (a 2.4 s cross-fade) from a random start.
    var chosen = Prefs.saverScene(), fixed = -1, startAt = Math.floor(Math.random() * SCENES.length);
    for (var i = 0; i < SCENES.length; i++) if (SCENES[i].id === chosen) fixed = i;
    var shown = -1, drawnAt = '', offset = 0;
    function frame() {
      if (!on) return;
      clearTimeout(natureTimer);
      var minute = formatDate('format|h:mm', Date.now());
      var base = fixed >= 0 ? fixed : startAt + Math.floor(Date.now() / 60000);
      var want = ((base + offset) % SCENES.length + SCENES.length) % SCENES.length;
      if (want !== shown) {
        var sc = SCENES[want], next = shown < 0 ? front : front === a ? b : a;
        shown = want;
        sceneImages(sc, function (im) {
          if (!on) return;
          drawScene(next, sc, im);
          drawnAt = minute;
          next.sc = sc;
          next.im = im;
          setClass(next, 'on', true);
          if (next !== front) setClass(front, 'on', false);
          front = next;
        });
      } else if (minute !== drawnAt && front.sc) {
        drawScene(front, front.sc, front.im);
        drawnAt = minute;
      }
      natureTimer = setTimeout(frame, 1000);
    }
    frame();
    place = function () { return shown < 0 ? '' : sceneName(SCENES[shown].id); };
    skip = function (dir) { offset += dir; frame(); };
    // The clock's font may arrive after the first frame: draw again once it's in. Old TVs have no document.fonts and
    // load a web font only for text on the page: a hidden line in it asks for it, then the clock is drawn again.
    function redraw() { if (on && front.sc) drawScene(front, front.sc, front.im); }
    var f = face(100);
    if (document.fonts && document.fonts.load) {
      document.fonts.load(f.font).then(redraw, function () {});
    } else {
      var probe = el('span', 'font-probe', node, '0123456789:');
      probe.style.fontFamily = f.family;
      setTimeout(redraw, 1500);
      setTimeout(redraw, 4000);
    }
  }

  /** A scene's name, as the Scene list in Settings has it. */
  function sceneName(id) {
    return id === 'night' ? tr('saver|Night') : id === 'golden' ? tr('Golden Hour') : id === 'water' ? tr('Waterline')
      : id === 'fog' ? tr('Fog') : id === 'mountains' ? tr('Mountain Night') : id === 'dusk' ? tr('Prairie Dusk')
      : id === 'glen' ? tr('Green Valley') : id === 'mist' ? tr('Misty Lake') : tr('Rainforest Dawn');
  }

  // MARK: - The place's name (tvOS 12): bottom left, 32 px above the safe area, gone after 4 s

  function caption() {
    var text = place && place();
    if (!on || !text || !captionNode) return;
    captionNode.textContent = text;
    setClass(captionNode, 'on', true);
    // The clock rests in the same corner: it steps aside while the name shows (Apple's shows only the name there).
    setClass(captionNode.parentNode, 'placing', true);
    clearTimeout(captionTimer);
    captionTimer = setTimeout(function () {
      if (!captionNode) return;
      setClass(captionNode, 'on', false);
      setClass(captionNode.parentNode, 'placing', false);
    }, 4000);
  }

  function key(which) {
    if (on && which === 'up' && shownNode) {   // the next look in Settings' order, for the rest of this run
      chosen = nextLook(shownStyle);
      show(shownNode, shownOptions);
      return true;
    }
    if (!on || !place) return false;
    if ((which === 'left' || which === 'right') && skip) skip(which === 'left' ? -1 : 1);
    else if (which !== 'down') return false;
    caption();
    return true;
  }

  // MARK: - Showing and hiding

  // Shuffle's rotation, as tvOS 27.2's: Aerials, Portraits (our Nature Clock), Memories (the photos) and the Aurora.
  var SHUFFLE = ['aerials', 'nature', 'photos', 'aurora'], SHUFFLE_MS = 20 * 60000;

  // ↑ (docs/notes/TODO.md Phase 3, as DreamView.nextLook): the looks in Settings' order; the one ↑ chose for this run, if any.
  var LOOKS = ['photos', 'nature', 'aurora', 'aerials', 'black', 'welly'];
  var chosen = null, shownNode = null, shownOptions = null, shownStyle = null;

  function nextLook(now) {
    var list = [];
    for (var i = 0; i < LOOKS.length; i++) if (LOOKS[i] !== 'nature' || !lite()) list.push(LOOKS[i]);
    for (var j = 0; j < list.length; j++) if (list[j] === now) return list[(j + 1) % list.length];
    return list[0];
  }

  /** The look to show: the one ↑ chose, the chosen one, or Shuffle's for this part of the day. */
  function styleNow() {
    if (chosen) return chosen;
    var style = Prefs.saverStyle();
    if (style !== 'shuffle') return style;
    var list = [];
    for (var i = 0; i < SHUFFLE.length; i++) if (SHUFFLE[i] !== 'nature' || !lite()) list.push(SHUFFLE[i]);
    return list[Math.floor(Date.now() / SHUFFLE_MS) % list.length];
  }

  function show(node, o) {
    o = o || {};
    clearTimeout(cleanup);
    clearTimeout(timer);
    clearTimeout(natureTimer);
    clearTimeout(shuffleTimer);
    clearTimeout(captionTimer);
    on = true;
    place = skip = null;
    node.innerHTML = '';
    node.className = node.className.replace(/\s*(bare|black|aurora-on|aerials-on|placing)\b/g, '');
    node.style.webkitTransition = node.style.transition = '';
    var style = styleNow();
    if (Holiday.active() && style !== 'black') snow(node);
    // Shuffle: when this part of the day ends, the next look takes over.
    if (Prefs.saverStyle() === 'shuffle' && !chosen) {
      shuffleTimer = setTimeout(function () { if (on) show(node, o); }, SHUFFLE_MS - Date.now() % SHUFFLE_MS + 500);
    }
    // Tizen 2.4 (lite) can't hold the scenes' full-screen canvases: it keeps the Photos screensaver.
    if (style === 'nature' && lite()) style = 'photos';
    shownNode = node;
    shownOptions = o;
    shownStyle = style;
    if (style === 'nature') nature(node);
    else if (style === 'aurora') aurora(node);
    else if (style === 'aerials') aerials(node);
    else if (style === 'black') black(node);
    else if (style === 'welly') welly(node);
    else photos(node, o);
    captionNode = el('div', 'place', node);
    setClass(node, 'on', true);
  }

  function hide(node) {
    on = false;
    chosen = shownNode = shownOptions = null;
    place = skip = captionNode = null;
    clearTimeout(timer);
    clearTimeout(natureTimer);
    clearTimeout(shuffleTimer);
    clearTimeout(captionTimer);
    setClass(node, 'on', false);
    // Once it has faded, the screensaver lets go of its photos, scenes and canvases (old TVs have little memory).
    cleanup = setTimeout(function () {
      if (on) return;
      var canvases = node.getElementsByTagName('canvas');
      for (var i = 0; i < canvases.length; i++) canvases[i].width = canvases[i].height = 0;
      node.innerHTML = '';
      node.className = node.className.replace(/\s*(bare|black|aurora-on|aerials-on)\b/g, '');
      images = {};
      glassCanvas = wetCanvas = wetSource = null;
    }, 1400);
  }

  /** The home screen's Clock Scenes (home.js): scene `i` drawn whole into `canvas`, the date under the tab bar. */
  function homeScene(canvas, i, then) {
    var sc = SCENES[i];
    sceneImages(sc, function (im) { drawScene(canvas, sc, im, 156); if (then) then(); });
  }

  /** The scene that suits the hour to start with, as Android's Nature.first: the night ones, morning, day, evening. */
  /** The scene for this moment, from the clock alone (as Android's Nature.forTime): one that suits the part of the day,
   *  the next of them every quarter hour, on the quarter. */
  function firstScene(now) {
    var d = new Date(now), hour = d.getHours(), quarter = hour * 4 + Math.floor(d.getMinutes() / 15);
    var part = hour < 6 || hour >= 20 ? ['night', 'mountains'] : hour < 10 ? ['dawn', 'mist']
      : hour < 16 ? ['fog', 'water', 'glen'] : ['golden', 'dusk'];
    var id = part[quarter % part.length];
    for (var i = 0; i < SCENES.length; i++) if (SCENES[i].id === id) return i;
    return 0;
  }

  /**
   * This quarter hour's Clock Scene, blurred (its -glass.jpg), into `parent`: the house's picture behind "Who's
   * Watching?", the welcome, and Settings and Recent Apps with Clock Scenes (Android: Backdrop.sceneNow). It fades in
   * over the Horizon once loaded, veiled for the ink, and drifts slowly (home.css .scenewall).
   */
  function wall(parent) {
    var node = document.createElement('div'), pic = document.createElement('div'), img = new Image();
    node.className = 'scenewall';
    pic.className = 'pic';
    node.appendChild(pic);
    parent.appendChild(node);
    img.onload = function () {
      pic.style.backgroundImage = 'url(' + img.src + ')';
      node.className = 'scenewall on';
    };
    img.src = 'scenes/scene-' + SCENES[firstScene(Date.now())].id + '-glass.jpg';
    return node;
  }

  /**
   * What Home shows, blurred, behind Settings and Recent Apps (as Android): the Clock Scene, else a copy of the
   * backdrop's blurred canvas (#bgA/#bgB: the wallpaper's still or a pick); nothing over the plain Horizon.
   */
  function shownWall(parent) {
    if ((' ' + document.body.className + ' ').indexOf(' clock-scenes ') >= 0) return wall(parent);
    var shown = document.querySelector('#bgA.on') || document.querySelector('#bgB.on');
    if (!shown) return null;
    var node = document.createElement('div'), copy = document.createElement('canvas');
    copy.width = shown.width;
    copy.height = shown.height;
    copy.getContext('2d').drawImage(shown, 0, 0);
    copy.className = 'pic';
    node.className = 'scenewall on';
    node.appendChild(copy);
    parent.appendChild(node);
    return node;
  }

  return {show: show, hide: hide, key: key, showing: function () { return on; }, SCENES: SCENES, INKS: INKS, homeScene: homeScene, firstScene: firstScene, wall: wall, shownWall: shownWall};
})();
