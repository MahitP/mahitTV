// Draws Welly's app icon and TV banner from Welly's own drawing (web/welly-bot.js), so they stay in step:
//   node tools/make_icon.js            writes every icon file
//   node tools/make_icon.js --preview  writes only a contact sheet to out/icon-preview.png
// Needs Playwright's Chromium (npm install; npx playwright install chromium).
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const root = path.join(__dirname, '..');
const bot = fs.readFileSync(path.join(root, 'web', 'welly-bot.js'), 'utf8');

// Light first, one accent: a soft white-to-mint squircle (Apple's continuous corner), Welly in its teal, resting and curious.
const PAGE = `<!DOCTYPE html><html><body style="margin:0;background:transparent">
<script>${bot}</script>
<script>
function welly(c, cx, cy, r, look) {
  var e = new WellyBot.Engine(), f = new WellyBot.Frame();
  e.setExpression('attentif', 0);
  if (look) e.setLook(look[0], look[1], 1, 0, 0);
  f = e.sample(30, f);
  c.save(); c.translate(cx, cy); c.scale(r, r); WellyBot.draw(c, f, 0); c.restore();
}
function squircle(c, s, rad) {   // a superellipse, n = 5, close to Apple's icon shape
  c.beginPath();
  for (var i = 0; i <= 360; i++) {
    var a = i * Math.PI / 180, x = Math.cos(a), y = Math.sin(a);
    var px = s / 2 + Math.sign(x) * Math.pow(Math.abs(x), 2 / 5) * s / 2, py = s / 2 + Math.sign(y) * Math.pow(Math.abs(y), 2 / 5) * s / 2;
    i ? c.lineTo(px, py) : c.moveTo(px, py);
  }
  c.closePath();
}
function background(c, w, h) {
  var g = c.createLinearGradient(0, 0, w * .35, h);
  g.addColorStop(0, '#FFFFFF'); g.addColorStop(1, '#DDF4EE');
  c.fillStyle = g; c.fillRect(0, 0, w, h);
  var glow = c.createRadialGradient(w * .5, h * .58, 0, w * .5, h * .58, Math.max(w, h) * .55);
  glow.addColorStop(0, 'rgba(47,191,160,.16)'); glow.addColorStop(1, 'rgba(47,191,160,0)');
  c.fillStyle = glow; c.fillRect(0, 0, w, h);
}
function shadow(c, cx, cy, r) {   // a soft contact shadow under Welly
  var g = c.createRadialGradient(cx, cy, 0, cx, cy, r);
  g.addColorStop(0, 'rgba(20,90,75,.20)'); g.addColorStop(1, 'rgba(20,90,75,0)');
  c.save(); c.scale(1, .28); c.fillStyle = g; c.beginPath(); c.arc(cx, cy / .28, r, 0, 7); c.fill(); c.restore();
}
// kind: 'icon' (a squircle with a margin: Android TV and the web), 'full' (edge to edge: LG and Samsung round it
// themselves), 'banner' (16:9, Welly and the wordmark).
function render(kind, w, h) {
  var cv = document.createElement('canvas'); cv.width = w; cv.height = h; var c = cv.getContext('2d');
  if (kind === 'banner') {
    background(c, w, h);
    var r = h * .17, cx = w * .25, cy = h * .5;
    shadow(c, cx, cy + r * 1.05, r * .95); welly(c, cx, cy, r, [10, -4]);
    c.fillStyle = '#1C1C1E'; c.font = '600 ' + Math.round(h * .21) + 'px -apple-system, "SF Pro Display", "Helvetica Neue", sans-serif';
    c.textBaseline = 'middle'; c.fillText('WellyTV', w * .4, h * .52);
  } else {
    var m = kind === 'icon' ? w * .06 : 0, s = w - 2 * m;
    c.save(); c.translate(m, m);
    if (kind === 'icon') { c.shadowColor = 'rgba(0,0,0,.18)'; c.shadowBlur = s * .04; c.shadowOffsetY = s * .015; squircle(c, s); c.fillStyle = '#fff'; c.fill(); c.shadowColor = 'transparent'; squircle(c, s); c.clip(); }
    background(c, s, s);
    var rr = s * .27;
    shadow(c, s / 2, s * .54 + rr * 1.02, rr * .9); welly(c, s / 2, s * .5, rr, [0, -6]);
    c.restore();
  }
  return cv.toDataURL('image/png');
}
</script></body></html>`;

const OUT = [
  ['icon', 192, 192, 'app/res/drawable-nodpi/icon.png'],
  ['banner', 640, 360, 'app/res/drawable-nodpi/banner.png'],
  ['full', 80, 80, 'webos/icon.png'],
  ['full', 130, 130, 'webos/largeIcon.png'],
  ['full', 512, 512, 'tizen/icon.png'],
  ['icon', 512, 512, 'docs/assets/icon-512.png'],
  ['icon', 180, 180, 'docs/assets/apple-touch-icon.png'],
  ['icon', 64, 64, 'docs/assets/favicon-64.png'],
];

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ deviceScaleFactor: 1 });
  await page.setContent(PAGE);
  const shot = (kind, w, h) => page.evaluate(([k, a, b]) => render(k, a, b), [kind, w, h]);
  const write = (file, data) => {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, Buffer.from(data.split(',')[1], 'base64'));
  };
  if (process.argv.includes('--preview')) {
    write(path.join(root, 'out', 'icon-preview-icon.png'), await shot('icon', 512, 512));
    write(path.join(root, 'out', 'icon-preview-banner.png'), await shot('banner', 640, 360));
    console.log('Wrote out/icon-preview-icon.png and out/icon-preview-banner.png');
  } else {
    for (const [kind, w, h, file] of OUT) write(path.join(root, file), await shot(kind, w, h));
    console.log('Wrote ' + OUT.length + ' icon files');
  }
  await browser.close();
})();
