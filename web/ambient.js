/*
 * The TV tab's ambience, as Android's AmbientView (after couch-tv's ambient-weather.js and Christmas look, MIT): weather
 * particles (rain, snow, fog, storm flashes), holiday snow, fairy lights along the top, a holiday greeting and a tint
 * that follows the sun. Every part is off until turned on in Settings › Appearance › Holidays & Weather. ES5.
 */
var Ambient = (function () {
  var NONE = 0, RAIN = 1, SNOW = 2, FOG = 3, STORM = 4;
  var W = 1920, H = 1080, MAX_RAIN = 65, MAX_SNOW = 40, HOLIDAY_SNOW = 26, BULBS = 26;
  var COLORS = ['#ff6b5b', '#ffd479', '#5fd68d', '#ffe9b8'];
  var canvas = null, ctx = null, visible = null, timer = null, last = 0;
  var now = {kind: NONE, soft: false, lights: false, greeting: null, sun: 0};
  var parts = [], fog = [], flash = 0, nextFlash = 0;

  for (var i = 0; i < MAX_RAIN; i++) parts.push({});
  for (var f = 0; f < 4; f++) fog.push({});

  function rnd(a, b) { return a + Math.random() * (b - a); }

  /** What the weather effect shows for `mode` (off, live, rain, snow) and WMO `code`. */
  function kind(mode, code, holidaySnow) {
    var k = NONE;
    if (mode === 'rain') k = RAIN;
    else if (mode === 'snow') k = SNOW;
    else if (mode === 'live') {
      if (code === 95 || code === 96 || code === 99) k = STORM;
      else if (code >= 51 && code <= 67 || code >= 80 && code <= 82) k = RAIN;
      else if (code >= 71 && code <= 77 || code === 85 || code === 86) k = SNOW;
      else if (code === 45 || code === 48) k = FOG;
    }
    return k === NONE && holidaySnow ? SNOW : k;
  }

  /** 0 day (none), 1 night, 2 twilight, 3 sunrise/sunset, 4 golden hour (as AmbientView.sunPhase). */
  function sunPhase(at, rise, set) {
    if (!rise || !set || set <= rise) return 0;
    var hour = 3600000, from = at - rise, to = set - at;
    if (from < -hour || to < -hour) return 1;
    if (from < -hour / 4 || to < -hour / 4) return 2;
    if (from < hour / 4 || to < hour / 4) return 3;
    if (from < hour * 1.5 || to < hour * 1.5) return 4;
    return 0;
  }

  function count() { return now.kind === SNOW ? (now.soft ? HOLIDAY_SNOW : MAX_SNOW) : now.kind === RAIN || now.kind === STORM ? MAX_RAIN : 0; }

  function reset(p, anywhere) {
    if (now.kind === SNOW) {
      p.x = rnd(-50, W + 50); p.y = anywhere ? rnd(0, H) : -10; p.r = rnd(1.8, 3.8); p.v = rnd(1.2, 2.8);
      p.d = rnd(-0.4, 0.4); p.w = rnd(0, 6.283); p.a = rnd(0.25, 0.65);
    } else {
      p.x = rnd(-150, W + 150); p.l = rnd(28, 52); p.y = anywhere ? rnd(0, H) : -p.l; p.v = rnd(24, 36);
      p.a = rnd(0.12, 0.32); p.wd = rnd(1.2, 1.8);
    }
  }

  function moving() { return now.kind !== NONE || now.lights; }

  var TINTS = [null, ['rgba(8,12,24,0.32)', 'rgba(5,8,18,0.45)'], ['rgba(35,18,58,0.28)', 'rgba(14,18,42,0.38)'],
    ['rgba(245,100,65,0.22)', 'rgba(30,18,55,0.28)'], ['rgba(255,150,50,0.18)', 'rgba(0,0,0,0)']];

  function draw(dt, t) {
    var k = dt * 60, i, p;
    ctx.clearRect(0, 0, W, H);
    if (now.sun) {
      var g = ctx.createLinearGradient(0, 0, 0, H);
      g.addColorStop(0, TINTS[now.sun][0]);
      g.addColorStop(1, TINTS[now.sun][1]);
      ctx.fillStyle = g;
      ctx.fillRect(0, 0, W, H);
    }
    var n = count();
    if (now.kind === RAIN || now.kind === STORM) {
      ctx.strokeStyle = '#cde1ff';
      for (i = 0; i < n; i++) {
        p = parts[i];
        p.y += p.v * k; p.x += p.v * k * 0.16;
        if (p.y > H) reset(p, false);
        ctx.globalAlpha = p.a;
        ctx.lineWidth = p.wd;
        ctx.beginPath();
        ctx.moveTo(p.x, p.y);
        ctx.lineTo(p.x - p.l * 0.16, p.y - p.l);
        ctx.stroke();
      }
      ctx.globalAlpha = 1;
      if (now.kind === STORM) {
        if (t >= nextFlash && flash <= 0) { flash = rnd(0.2, 0.35); nextFlash = t + rnd(14000, 32000); }
        if (flash > 0) {
          flash = Math.max(0, flash - dt * 1.4);
          ctx.fillStyle = 'rgba(225,235,255,' + flash.toFixed(3) + ')';
          ctx.fillRect(0, 0, W, H);
        }
      }
    } else if (now.kind === SNOW) {
      ctx.fillStyle = '#f5faff';
      for (i = 0; i < n; i++) {
        p = parts[i];
        p.w += 0.025 * k; p.y += p.v * k; p.x += (Math.sin(p.w) * 0.75 + p.d) * k;
        if (p.y > H + 10 || p.x < -20 || p.x > W + 20) reset(p, false);
        ctx.globalAlpha = p.a * (now.soft ? 0.85 : 1);
        ctx.beginPath();
        ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
        ctx.fill();
      }
      ctx.globalAlpha = 1;
    } else if (now.kind === FOG) {
      for (i = 0; i < fog.length; i++) {
        p = fog[i];
        p.x += p.v * k;
        if (p.v > 0 && p.x - p.r > W) p.x = -p.r;
        if (p.v < 0 && p.x + p.r < 0) p.x = W + p.r;
        var fg = ctx.createRadialGradient(p.x, p.y, p.r * 0.1, p.x, p.y, p.r);
        fg.addColorStop(0, 'rgba(220,230,240,0.08)');
        fg.addColorStop(0.6, 'rgba(220,230,240,0.035)');
        fg.addColorStop(1, 'rgba(220,230,240,0)');
        ctx.fillStyle = fg;
        ctx.fillRect(p.x - p.r, p.y - p.r, p.r * 2, p.r * 2);
      }
    }
    if (now.lights) drawLights(t);
    if (now.greeting) drawGreeting();
  }

  function drawLights(t) {
    ctx.strokeStyle = 'rgba(220,235,220,0.22)';
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(0, 4);
    ctx.quadraticCurveTo(160, 28, 320, 8);
    for (var x = 320; x < W; x += 320) ctx.quadraticCurveTo(x + 160, (x / 320) % 2 === 1 ? -12 : 28, x + 320, 8);
    ctx.stroke();
    for (var i = 1; i < BULBS; i++) {
      var fr = i / BULBS, bx = 40 + fr * 1840, by = 8 + Math.abs(Math.sin(fr * 6 * Math.PI)) * 14 + 9;
      var tw = 0.55 + 0.45 * Math.sin(t / 2400 * 6.283 + (i % 3) * 2.1);
      ctx.fillStyle = COLORS[i % COLORS.length];
      ctx.globalAlpha = 0.22 * tw;
      ctx.beginPath(); ctx.arc(bx, by, 10, 0, Math.PI * 2); ctx.fill();
      ctx.globalAlpha = 0.6 + 0.4 * tw;
      ctx.beginPath(); ctx.arc(bx, by, 4.2, 0, Math.PI * 2); ctx.fill();
    }
    ctx.globalAlpha = 1;
  }

  function drawGreeting() {
    ctx.font = 'bold 26px -apple-system, "SF Pro Display", "Helvetica Neue", Arial, sans-serif';
    ctx.textBaseline = 'alphabetic';
    var tw = ctx.measureText(now.greeting).width, x = W - 64 - tw, y = 150;
    ctx.shadowColor = 'rgba(0,0,0,0.4)'; ctx.shadowBlur = 8; ctx.shadowOffsetY = 2;
    ctx.fillStyle = '#fff4df';
    ctx.fillText(now.greeting, x, y);
    ctx.shadowColor = 'rgba(0,0,0,0)'; ctx.shadowBlur = 0; ctx.shadowOffsetY = 0;
    ctx.fillStyle = 'rgba(255,217,132,0.95)';
    ctx.beginPath();
    for (var i = 0; i < 10; i++) {
      var a = -Math.PI / 2 + i * Math.PI / 5, r = i % 2 ? 4.5 : 10;
      var sx = x - 22 + Math.cos(a) * r, sy = y - 9 + Math.sin(a) * r;
      if (i) ctx.lineTo(sx, sy); else ctx.moveTo(sx, sy);
    }
    ctx.closePath();
    ctx.fill();
  }

  function frame() {
    timer = null;
    if (!ctx) return;
    var t = Date.now(), dt = Math.min(0.1, (t - last) / 1000);
    last = t;
    var shown = !visible || visible();
    if (shown) draw(dt, t);
    if (moving()) timer = setTimeout(frame, shown ? 33 : 500);   // ~30 fps; a slow look while hidden
  }

  return {
    NONE: NONE, RAIN: RAIN, SNOW: SNOW, FOG: FOG, STORM: STORM, kind: kind, sunPhase: sunPhase,
    init: function (node, isVisible) {
      canvas = node;
      visible = isVisible;
      if (canvas && canvas.getContext) ctx = canvas.getContext('2d');
    },
    /** {kind, soft, lights, greeting, sun}: what shows. Cheap when nothing changed. */
    set: function (o) {
      var restart = o.kind !== now.kind || o.soft !== now.soft;
      now = o;
      if (restart) {
        for (var i = 0; i < count(); i++) reset(parts[i], true);
        for (var j = 0; j < fog.length; j++) {
          fog[j].x = rnd(0, W); fog[j].y = rnd(H * 0.35, H * 0.95); fog[j].r = rnd(260, 480);
          fog[j].v = rnd(0.12, 0.28) * (Math.random() < 0.5 ? 1 : -1);
        }
        nextFlash = Date.now() + rnd(8000, 18000);
        flash = 0;
      }
      if (!ctx) return;
      var any = moving() || o.greeting || o.sun;
      canvas.style.display = any ? 'block' : 'none';
      if (timer) { clearTimeout(timer); timer = null; }
      last = Date.now();
      if (any) frame();
    }
  };
})();
