// web/devices.js (the LG and Samsung Home tab's makers) against pretend Hue, WLED and Shelly devices: what's found, added,
// read and sent, and which addresses are never asked. Run by tools/check.sh: node tools/web-devices-test.js
'use strict';
var fs = require('fs'), vm = require('vm'), path = require('path');
var checks = 0;
function ok(v, what) { checks++; if (!v) { console.error('web-devices-test: ' + what); process.exit(1); } }

var asked = [], pressed = false, dead = {}, kept = {};
var hue = {1: {name: 'Sofa', type: 'Extended color light', state: {on: true, bri: 254, reachable: true}}, 2: {name: 'Heater', type: 'On/Off plug-in unit', state: {on: false, reachable: true}}};
var wled = {on: false, bri: 128}, gen2 = {'switch:0': {output: false}, 'light:0': {output: true, brightness: 40}, sys: {}};
function answer(method, host, p, body) {
  if (dead[host]) return null;
  if (host === '192.168.1.10') {
    if (p === '/api/config') return {bridgeid: 'AB', name: 'Bridge'};
    if (p === '/api') return pressed ? [{success: {username: 'k3y'}}] : [{error: {type: 101}}];
    if (p === '/api/k3y/lights') return hue;
    if (p === '/api/k3y/groups') return {1: {type: 'Room', name: 'Den', lights: ['1']}, 2: {type: 'Zone', name: 'Up', lights: ['2']}};
    var m = /^\/api\/k3y\/lights\/(\d)\/state$/.exec(p);
    if (m && method === 'PUT') { for (var k in body) hue[m[1]].state[k] = body[k]; return [{success: {}}]; }
    return 404;
  }
  if (host === '192.168.1.11') {
    if (p === '/json/info') return {mac: 'cc', brand: 'WLED', name: 'Shelf <b>'};
    if (p === '/json/state') { for (var w in body || {}) wled[w] = body[w]; return wled; }
    return 404;
  }
  if (host === '192.168.1.12') {
    if (p === '/shelly') return {mac: 'dd', gen: 2, name: 'Hall'};
    if (p === '/rpc/Shelly.GetStatus') return gen2;
    if (p.indexOf('/rpc/Switch.Set') === 0) { gen2['switch:0'].output = /on=true/.test(p); return {was_on: false}; }
    return 404;
  }
  if (host === '192.168.1.13') return p === '/shelly' ? {mac: 'ee', type: 'SHSW-1', auth: true} : 401;
  return null;
}
function XHR() {}
XHR.prototype = {open: function (m, url) { this.m = m; this.url = url; }, setRequestHeader: function () {},
  send: function (body) {
    var u = /^http:\/\/([^/]+)(\/.*)$/.exec(this.url), v = answer(this.m, u[1], u[2], body && JSON.parse(body));
    asked.push(u[1]);
    if (v === null) { this.onerror(); return; }
    this.status = typeof v === 'number' ? v : 200;
    this.responseText = typeof v === 'number' ? 'no' : JSON.stringify(v);
    this.onload();
  }};
function open(name) {
  var box = {TV: {name: name}, tr: function (s) { return s; }, XMLHttpRequest: XHR, setTimeout: function (f) { f(); },
    localStorage: {getItem: function (k) { return kept[k] || null; }, setItem: function (k, v) { kept[k] = v; }}};
  vm.createContext(box);
  vm.runInContext(fs.readFileSync(path.join(__dirname, '..', 'web', 'devices.js'), 'utf8'), box);
  return box.Devices;
}

var d = open('webos'), found = {}, over = false;
ok(d.items().length === 0, 'starts empty');
['8.8.8.8', '192.168.1.300', 'example.com', '127.0.0.1', '172.32.0.1', '192.168.1.5.evil.com', ''].forEach(function (a) { ok(!d.address(a), 'refused: ' + a); });
ok(d.address(' http://192.168.1.11/ ') === '192.168.1.11' && d.address('10.0.0.7') && d.address('172.16.0.1'), 'private addresses');
d.identify('8.8.8.8', function (f) { ok(f === null && asked.length === 0, 'a public address is never asked'); });

d.search('192.168.1.50', function (f) { found[f.brand + (f.locked ? '-locked' : '')] = f; }, function () { over = true; });
ok(over && found.hue && found.wled && found.shelly && found['shelly-locked'], 'the search finds all four');
ok(asked.indexOf('192.168.1.50') < 0, 'not the TV itself');
ok(found.wled.name === 'Shelf b', 'a name is plain text');

ok(d.add(found.wled, 'Den').length === 1 && d.add(found.wled, 'Den').length === 0, 'added once');
ok(d.add(found.shelly, 'Hall').length === 2, 'each of its parts');
d.pairHue(found.hue, function (r, why) { ok(!r && why === 'button', 'waits for the button'); });
pressed = true;
d.pairHue(found.hue, function (r) { ok(r.length === 2 && r[0].room === 'Den' && r[1].room === '' && !r[1].light, 'Hue lights with their rooms'); });
ok(d.has(found.hue) && d.has(found.wled), 'known now');

d.refresh(function () {});
ok(d.state('hue-AB-1').on && d.state('hue-AB-1').level === 100 && d.state('wled-cc').level === 50 && d.state('shelly-dd-light0').level === 40, 'read');
d.set('wled-cc', true, 20, function (r) { ok(r && wled.on && wled.bri === 51, 'WLED set'); });
d.set('hue-AB-1', false, 0, function (r) { ok(r && hue[1].state.on === false, 'Hue set'); });
d.set('shelly-dd-switch0', true, 0, function (r) { ok(r && gen2['switch:0'].output, 'Shelly set'); });
dead['192.168.1.11'] = true;
d.set('wled-cc', false, 0, function (r) { ok(!r && d.state('wled-cc').on && d.state('wled-cc').away, 'no answer: back as it was'); });

function ids(l) { return l.map(function (i) { return i.id; }).sort().join(); }
ok(ids(d.named('all', '')) === 'hue-AB-1,shelly-dd-light0,wled-cc', 'all the lights leaves plugs alone');
ok(ids(d.named('the den', '')) === 'hue-AB-1,wled-cc' && ids(d.named('', 'heater')) === 'hue-AB-2' && ids(d.named('heater', '')) === 'hue-AB-2', 'by room, by name');
ok(d.named('attic', '').length === 0, 'no such room');

d.change('wled-cc', 'name', 'Books');
var again = open('tizen');
ok(again.items().length === 5 && again.get('wled-cc').name === 'Books', 'kept on the TV');
again.remove('hue-AB-1');
ok(kept['fmtv.home'].indexOf('k3y') > 0, 'the bridge stays while one of its lights does');
again.remove('hue-AB-2');
ok(kept['fmtv.home'].indexOf('k3y') < 0, 'its key goes with its last light');
var demo = open('browser');
ok(demo.items().length === 7 && demo.demo, 'the demo home');
console.log('web-devices-test: ' + checks + ' checks passed');
