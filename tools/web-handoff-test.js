/* web/handoff-crypto.js: the LG and Samsung side of Continue on any TV: SHA-256, HMAC, AES-GCM, big powers, the sealed box and SPAKE2, against
   the FIPS/RFC vectors, node's own crypto, and the vectors pinned by tools/SealTest.java and tools/Spake2Test.java. */
'use strict';
var fs = require('fs'), vm = require('vm'), path = require('path'), nodeCrypto = require('crypto');
var src = fs.readFileSync(path.join(__dirname, '..', 'web', 'handoff-crypto.js'), 'utf8') + '\nwindow.H = HandoffCrypto;';
function load(withRandom) {
  var box = {window: {}, setTimeout: setTimeout, Date: Date, Uint8Array: Uint8Array};
  if (withRandom) box.crypto = nodeCrypto.webcrypto;
  vm.runInNewContext(src, box);
  return box.window.H;
}
var H = load(true), checks = 0;
function ok(v, m) { checks++; if (!v) throw new Error(m); }
function bytes(s) { return Array.prototype.slice.call(Buffer.from(s, 'utf8')); }
function hex(b) { return H.hex(b); }
function fromHex(s) { return H.fromHex(s); }
function fill(n, b) { var a = []; while (a.length < n) a.push(b); return a; }
function rnd(n) { return Array.prototype.slice.call(nodeCrypto.randomBytes(n)); }
function big(b) { return BigInt('0x' + (hex(b) || '0')); }
function pad(v, n) { var s = v.toString(16); while (s.length < n * 2) s = '0' + s; return fromHex(s); }
function pm(p, e, m) { var r = 1n; p %= m; while (e > 0n) { if (e & 1n) r = r * p % m; p = p * p % m; e >>= 1n; } return r; }
function eq(a, b, m) { ok(JSON.stringify(a) === JSON.stringify(b), m + ': ' + JSON.stringify(a) + ' vs ' + JSON.stringify(b)); }
function p(fn) { return new Promise(function (res, rej) { fn(function (err, v) { if (err) rej(err); else res(v); }); }); }

function sync() {
  // SHA-256 (FIPS 180-4)
  ok(hex(H.sha256(bytes('abc'))) === 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad', 'sha abc');
  ok(hex(H.sha256([])) === 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855', 'sha empty');
  ok(hex(H.sha256(bytes('abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq'))) === '248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1', 'sha 448 bits');
  ok(hex(H.sha256(fill(1000000, 97))) === 'cdc76e5c9914fb9281a1c7e284d73e67f1809a48a497200e046d39ccc7112cd0', 'sha million a');
  for (var n = 0; n < 200; n += 7) { var m = rnd(n); ok(hex(H.sha256(m)) === nodeCrypto.createHash('sha256').update(Buffer.from(m)).digest('hex'), 'sha vs node ' + n); }
  // HMAC (RFC 4231)
  ok(hex(H.hmac(fill(20, 0x0b), bytes('Hi There'))) === 'b0344c61d8db38535ca8afceaf0bf12b881dc200c9833da726e9376c2e32cff7', 'hmac 1');
  ok(hex(H.hmac(bytes('Jefe'), bytes('what do ya want for nothing?'))) === '5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843', 'hmac 2');
  ok(hex(H.hmac(fill(20, 0xaa), fill(50, 0xdd))) === '773ea91e36800e46854db8ebd09181a72959098b3ef8c122d9635514ced565fe', 'hmac 3');
  ok(hex(H.hmac(fill(131, 0xaa), bytes('Test Using Larger Than Block-Size Key - Hash Key First'))) === '60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54', 'hmac 6 (long key)');
  for (n = 0; n < 150; n += 11) { var k = rnd(n || 1), d = rnd(n); ok(hex(H.hmac(k, d)) === nodeCrypto.createHmac('sha256', Buffer.from(k)).update(Buffer.from(d)).digest('hex'), 'hmac vs node ' + n); }
  // AES-256-GCM: the spec's test case 14, then node's own, in every shape
  eq(hex(H.aesGcmSeal(fill(32, 0), fill(12, 0), fill(16, 0), [])), 'cea7403d4d606b6e074ec5d3baf39d18' + 'd0d1c8a799996bf0265b98b5d48ab919', 'gcm test case 14');
  [0, 1, 15, 16, 17, 31, 32, 100, 1000].forEach(function (len) {
    [0, 5, 16, 33].forEach(function (alen) {
      var key = rnd(32), nonce = rnd(12), plain = rnd(len), aad = rnd(alen);
      var mine = H.aesGcmSeal(key, nonce, plain, aad);
      var c = nodeCrypto.createCipheriv('aes-256-gcm', Buffer.from(key), Buffer.from(nonce)); c.setAAD(Buffer.from(aad));
      var theirs = Buffer.concat([c.update(Buffer.from(plain)), c.final(), c.getAuthTag()]);
      ok(hex(mine) === theirs.toString('hex'), 'gcm vs node ' + len + '/' + alen);
      eq(H.aesGcmOpen(key, nonce, mine, aad), plain, 'gcm open ' + len + '/' + alen);
      if (mine.length) { var t = mine.slice(); t[t.length - 1] ^= 1; ok(H.aesGcmOpen(key, nonce, t, aad) === null, 'gcm tag flipped'); }
      ok(H.aesGcmOpen(key, nonce, mine, aad.concat([1])) === null, 'gcm other aad');
    });
  });
  // big powers against BigInt
  var pBig = big(H.P);
  [[3n, 5n, 7n], [2n, 0n, 13n], [5n, 1n, 11n], [123456789n, 987654321n, 4294967291n], [2n, (1n << 64n) - 59n, (1n << 61n) - 1n]].forEach(function (t) {
    var mb = pad(t[2], Math.max(1, Math.ceil(t[2].toString(16).length / 2)));
    var got = H.bigModPow(pad(t[0], mb.length), pad(t[1] || 0n, 1), mb);
    ok(big(got) === pm(t[0], t[1], t[2]), 'small modpow ' + t);
  });
  for (var i = 0; i < 4; i++) {
    var b = rnd(256), e = rnd(i === 0 ? 4 : 256);
    ok(big(H.bigModPow(b, e, H.P)) === pm(big(b) % pBig, big(e), pBig), 'p-sized modpow ' + i);
  }
  ok(big(H.bigModPow(pad(2n, 256), pad(pBig - 1n, 256), H.P)) === 1n, 'Fermat');
  ok(big(H.Q) === (pBig - 1n) / 2n, 'q = (p-1)/2');
  // a base at or above the modulus is reduced, not mangled
  [pBig, pBig + 5n, (1n << 2048n) - 1n].forEach(function (v, n) {
    ok(big(H.bigModPow(pad(v, 256), pad(65537n, 3), H.P)) === pm(v, 65537n, pBig), 'base >= modulus ' + n);
  });
  // a lone surrogate is one ? as Java's getBytes gives (no exceptions, no U+FFFD)
  eq(H.utf8('a\uD83Db'), [0x61, 0x3f, 0x62], 'lone high surrogate'); eq(H.utf8('\uDE00'), [0x3f], 'lone low surrogate');
  eq(H.utf8('\uD83D'), [0x3f], 'high surrogate at the end'); eq(H.utf8('x\uDE00\uD83D'), [0x78, 0x3f, 0x3f], 'low then high');
  eq(H.utf8('\uD83D\uDE00'), [0xf0, 0x9f, 0x98, 0x80], 'a pair is one character');
  // Seal
  var key = fill(32, 0x11), now = 1700000000000, body = {kind: 'places'};
  var vector = H.seal(key, 'tv1', now, body, fill(12, 0x22));
  ok(vector === '012222222222222222222222226cd56c20aeabbd65c74fb25d2bc39af733b1ab9005ec8e71703b7cd92bcd4762315d91336498c9ee7e68dd1dd6687905ce4fdfb2b1ddc5793a35c3807a84d64139', 'seal vector (SealTest.java)');
  ok(H.open(key, vector, now, new H.Seen()).status === H.OK, 'Java vector opens');
  var box = H.seal(key, 'tv1', now, body), o = H.open(key, box, now, new H.Seen());
  ok(o.status === H.OK && o.body.kind === 'places' && o.body.from === 'tv1' && o.body.at === now, 'round trip');
  ok(!('from' in body), 'the caller body is untouched');
  var bx = fromHex(box), c = nodeCrypto.createDecipheriv('aes-256-gcm', Buffer.from(key), Buffer.from(bx.slice(1, 13)));
  c.setAAD(Buffer.from('welly-handoff-1')); c.setAuthTag(Buffer.from(bx.slice(bx.length - 16)));
  ok(JSON.parse(Buffer.concat([c.update(Buffer.from(bx.slice(13, bx.length - 16))), c.final()]).toString()).from === 'tv1', 'node opens our box');
  var uni = H.open(key, H.seal(key, 'tvé😀', now, {t: 'café 中'}), now, new H.Seen());
  ok(uni.status === H.OK && uni.body.t === 'café 中' && uni.body.from === 'tvé😀', 'unicode');
  [0, 1, 13, box.length / 2 - 1, 20].forEach(function (at) {
    var t = box.split(''); t[at * 2 + 1] = t[at * 2 + 1] === '0' ? '1' : '0';
    ok(H.open(key, t.join(''), now, new H.Seen()).status === H.BAD, 'tampered byte ' + at);
  });
  [null, undefined, '', 'zz', 'abc', '١٢', '01'].forEach(function (j) { ok(H.open(key, j, now, new H.Seen()).status === H.BAD, 'junk ' + j); });
  ok(H.open(fill(32, 0x12), box, now, new H.Seen()).status === H.BAD, 'wrong key');
  ok(H.open(key, box.toUpperCase(), now, new H.Seen()).status === H.OK, 'upper-case hex is read, as Seal.hex does');
  ok(H.open(key, H.seal(key, 'tv1', now - 121000, body), now, new H.Seen()).status === H.CLOCK, 'past');
  ok(H.open(key, H.seal(key, 'tv1', now + 121000, body), now, new H.Seen()).status === H.CLOCK, 'future');
  ok(H.open(key, H.seal(key, 'tv1', now - 120000, body), now, new H.Seen()).status === H.OK, 'two minutes exactly');
  var seen = new H.Seen();
  ok(H.open(key, box, now, seen).status === H.OK && H.open(key, box, now, seen).status === H.REPLAY && H.open(key, box, now + 60000, seen).status === H.REPLAY, 'replay');
  var later = new H.Seen(), nn = fill(12, 7);
  ok(later.fresh(nn, now) && !later.fresh(nn, now + 299000) && later.fresh(nn, now + 300001 + 299000 + 2), 'forgotten after 5 minutes');
  var many = new H.Seen(); for (i = 0; i < 2500; i++) many.fresh([i & 255, i >> 8, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10], now);
  ok(many.size() <= 2000, 'memory is capped');
  [0, 16, 31, 33].forEach(function (len) {
    var threw = false; try { H.seal(fill(len, 1), 'tv1', now, body); } catch (e) { threw = true; }
    ok(threw && H.open(fill(len, 1), box, now, new H.Seen()).status === H.BAD, 'key of ' + len);
  });
  function raw(json) { var nonce = fill(12, 9); return H.hex([1].concat(nonce, H.aesGcmSeal(key, nonce, bytes(json), bytes('welly-handoff-1')))); }
  ok(H.open(key, raw('{"kind":"x","from":"tv1"}'), now, new H.Seen()).status === H.BAD, 'no at is BAD');
  ok(H.open(key, raw('{"kind":"x","at":' + now + '}'), now, new H.Seen()).status === H.BAD, 'no from is BAD');
  ok(H.open(key, raw('[1]'), now, new H.Seen()).status === H.BAD && H.open(key, raw('nope'), now, new H.Seen()).status === H.BAD, 'not an object is BAD');
  // no secure random: refuse, never Math.random
  var N = load(false), threw = false;
  try { N.seal(key, 'tv1', now, body); } catch (e) { threw = /secure random/.test(e.message); }
  ok(threw, 'seal without random refuses');
  ok(N.seal(key, 'tv1', now, body, fill(12, 0x22)) === vector, 'a chosen nonce needs no random');
  threw = false; try { N.newCode(); } catch (e) { threw = true; }
  ok(threw, 'newCode without random refuses');
  ok(H.arrows('UDLRUD') === '↑↓←→↑↓', 'arrows');
  for (i = 0; i < 40; i++) ok(/^[UDLR]{6}$/.test(H.newCode()), 'code shape');
}

var VX = '9eae6c8e01a406503720ac3969d095c15f3797afabdfda8ae3f8dcc48875569c6a757a22f5b3b654ffb1f4e960a489d9416fe257b2478058822021473c5d16df12a148ea22d32eab29de61ded53f545ec4c74a475f74f911451661174c3226bddc86373ff13cef7c3ea44f37554d554d51507a2ca30096efd66553135a26393b7b68f181c4b789e1f587033778f6f9d30202f20bcd06b0e447b99ecb85e36228af41a7ab08a5873abb74f7d3cf441f736dd3e5451688b7be7efa3156ac28571395453678deb9dfef877496f96cda815bff5f44db46427984fedde0be118a1d6d769b5c9dbc3dc407514d2ad7e1513cf60216e0727d64057270632439046ae9bb';
var VY = '8adbcdf8eda4c53f74e16fc800c3bc410f4f779cb7306c856e8d02228b50680ff76d660e67558efb0cbcbf89bf52a8ae0f960663293fa3ecf60a08ada99effc873e9881900b41ed3b44c223d3e5cc17e9e0a42e4eeebc02bfb7ba37148554a9f915e777dc20bca54e75fd95c56b48a5eca4471569275ff06ad81f331d13f277596e9a8439434893e4815c3e07818903d1b193afdf9fa1fd6c1e36212e4aaca711b3968595f408bd50680941b8c3de60f76b50164a2203caef60cd6eeddb2c842aa9e9c6933ca0a0edad136454d99529f9a6439523e7f696a7015142bb963b97f1ec47d5a9eead5883ed18ece5179779b0dbe03967cb1bc1ea3482d3a71348b71';
var CJ = '6cee989499f1c77620534060bb54bc48a9541dce623b88e9a2506a4b7a392e37', CH = '3bd06f157b6e9620b596035a7eb46c74513cc785e0457611c6fb880b6a53e91d'; // from Spake2 (Java), x = 3, y = 5, UDLRUD
var ZX = '7d2e42a8a3150f4c9e489ca655d15a97139987d3d6b230aa3e5961b2a355616701f6c431eafee15421e3887689a06130a0145571ecae5e6f7a4d4004939ee9d2f03128a2b15eaee518b8bb3dc97e542fce69d343971b3e542244c0ceda4c60c23b2a8672b39fcae1e975c33204f29ac32d97f83db73d3f34050d2673a00d4835ce54dad7d3a44d2fe90f05336854c17f339c4d5c4b558da4457f48175008615ecc2532976c5d6e12b541a8616671ce9e9f89b4ded2c40859a766af056f3df474c376525a56e89bb688503823dd065095792bc5a5dfce870d4026aa9f5f1526c64bf45cb66c2134242ace646f1389398e07698ab5a23fa100d8c5d3b0fce35801';
var ZY = '41e06de0a6eb2702b467531fee35bec1445e38b313acb9ed1782feb5f9e7eac0fef06128dc326abfd0f34d355c99984dc0b77fc8bbd21a39cd23abab204944e7778efe4284a4bc655aafbd0591038afdace85d38bfa131196f485eee5e98f15d170c2460c9db8140eb974d1a2547e52d6066d729c4a6a6a7f0359cd1c882d91fef6100d8690d96c3c1af3cf7bcef63b306b0a6b353e3f0c7fd74e5c9ce9765cdeaf6f6738e1107d10be2a347285e2e69b53c0baa56b1058a06ac71410ff75333d7f9d1a6d4f925e362900f90dccca487e596558292072d3dc87b22291d5c8faf46141bb17b7ca503da9be22f0f9730969c25e79859a4f3d77368aa060ad69794';
var ZS = 'e36a0e1eaa2c55d306e34381cd68e2cd1c133ca999a2d9668abbeac32e9739ee', ZCJ = '0560f85c42d1ef7fe4b0a9c163377ba0b391623cfd366be978300dcbccb6bbcc', ZCH = 'ed219b9d70b7d36239dd26ebd82b5e3ed2d2512a9230c66155bef40d7fe31dc4'; // the same for LURUDU, whose w starts with a zero byte
var VS = '66d403aaba8cea5911ef41ea7e428d2fdc4791efce0dc1af8e803eac6e4b08db';

function mk(joiner, code, secret) { return p(function (cb) { H.spake2(joiner, code, 'J', 'H', cb, secret); }); }
function rx(s, theirs) { return p(function (cb) { s.receive(theirs, function (v) { cb(null, v); }); }); }
function throws(fn) { try { fn(); } catch (e) { return true; } return false; }

async function pairing() {
  var t0 = Date.now(), j = await mk(true, 'UDLRUD'), h = await mk(false, 'UDLRUD');
  ok(j.message().length === 256 && h.message().length === 256, 'messages are 256 bytes');
  ok(await rx(j, h.message()) && await rx(h, j.message()), 'messages accepted');
  var pairMs = Date.now() - t0;
  eq(j.sessionKey(), h.sessionKey(), 'same code, same key'); ok(j.sessionKey().length === 32, '32 bytes');
  ok(j.checkConfirm(h.myConfirm()) && h.checkConfirm(j.myConfirm()) && !j.checkConfirm(j.myConfirm()) && !j.checkConfirm(null), 'confirms');
  var j2 = await mk(true, 'UDLRUD'), h2 = await mk(false, 'UDLRUU');
  ok(await rx(j2, h2.message()) && await rx(h2, j2.message()), 'a wrong code still passes the group check');
  ok(!j2.checkConfirm(h2.myConfirm()) && !h2.checkConfirm(j2.myConfirm()) && JSON.stringify(j2.sessionKey()) !== JSON.stringify(h2.sessionKey()), 'wrong code: nothing agrees');
  ok(JSON.stringify(j.sessionKey()) !== JSON.stringify(j2.sessionKey()), 'a new exchange, a new key');
  // the pinned vector (tools/Spake2Test.java): x = 3, y = 5
  var vj = await mk(true, 'UDLRUD', [3]), vh = await mk(false, 'UDLRUD', [5]);
  ok(hex(vj.message()) === VX, 'vector X'); ok(hex(vh.message()) === VY, 'vector Y');
  ok(await rx(vj, vh.message()) && await rx(vh, vj.message()), 'vector exchange');
  ok(hex(vj.sessionKey()) === VS && hex(vh.sessionKey()) === VS, 'vector session key');
  // the confirms, from the Java side (Spake2Test's x = 3, y = 5): J proves itself, H proves itself, never each other's
  ok(hex(vj.myConfirm()) === CJ && hex(vh.myConfirm()) === CH, 'vector confirms');
  ok(vh.checkConfirm(fromHex(CJ)) && vj.checkConfirm(fromHex(CH)) && !vh.checkConfirm(fromHex(CH)), 'vector confirms check');
  // a code whose w starts with a zero byte (SHA-256 of the code, so a leading 00 must still count as a full 32 bytes)
  var zj = await mk(true, 'LURUDU', [3]), zh = await mk(false, 'LURUDU', [5]);
  ok(hex(zj.message()) === ZX && hex(zh.message()) === ZY, 'zero-lead w: X and Y');
  ok(await rx(zj, zh.message()) && await rx(zh, zj.message()), 'zero-lead w: exchange');
  ok(hex(zj.sessionKey()) === ZS && hex(zh.sessionKey()) === ZS, 'zero-lead w: session key');
  ok(hex(zj.myConfirm()) === ZCJ && hex(zh.myConfirm()) === ZCH, 'zero-lead w: confirms');
  // two exchanges at once (the slices interleave): each still agrees with its own peer, none with the other
  var pr = await Promise.all([mk(true, 'UDLRUD'), mk(false, 'UDLRUD'), mk(true, 'LLRRUD'), mk(false, 'LLRRUD')]);
  var rs = await Promise.all([rx(pr[0], pr[1].message()), rx(pr[1], pr[0].message()), rx(pr[2], pr[3].message()), rx(pr[3], pr[2].message())]);
  ok(rs.every(function (v) { return v; }), 'two exchanges at once: accepted');
  eq(pr[0].sessionKey(), pr[1].sessionKey(), 'two at once: first pair agrees'); eq(pr[2].sessionKey(), pr[3].sessionKey(), 'two at once: second pair agrees');
  ok(JSON.stringify(pr[0].sessionKey()) !== JSON.stringify(pr[2].sessionKey()), 'two at once: the pairs differ');
  // bad messages: 0, 1, p-1, p, p+1, a non-residue, empty, too long, the identity after unblinding
  var pB = big(H.P), nonRes = 2n; while (pm(nonRes, (pB - 1n) / 2n, pB) === 1n) nonRes++;
  var bad = [0n, 1n, pB - 1n, pB, pB + 1n, nonRes];
  for (var i = 0; i < bad.length; i++) { var x = await mk(true, 'UDLRUD'); ok(!(await rx(x, pad(bad[i], 256))), 'refused ' + i); }
  ok(!(await rx(await mk(true, 'UDLRUD'), [])), 'empty refused');
  ok(!(await rx(await mk(true, 'UDLRUD'), fill(300, 1))), 'too long refused');
  var id = await mk(true, 'UDLRUD', [3]);
  ok(!(await rx(id, await p(function (cb) { H.blinded(false, 'UDLRUD', pad(1n, 256), cb); }))), 'identity after unblinding refused');
  var once = await mk(true, 'UDLRUD');
  ok(!(await rx(once, pad(1n, 256))), 'failed receive');
  ok(throws(function () { once.receive(h.message(), function () {}); }), 'second receive');
  ok(throws(function () { once.sessionKey(); }) && throws(function () { j.receive(h.message(), function () {}); }), 'one exchange per object');
  ok(throws(function () { once.myConfirm(); }), 'no confirm after a failed exchange');
  // without secure random a pairing refuses
  var N = load(false), err = await new Promise(function (res) { N.spake2(true, 'UDLRUD', 'J', 'H', function (e) { res(e); }); });
  ok(err && /secure random/.test(err.message), 'pairing without random refuses');
  // timings
  var t1 = Date.now(); await p(function (cb) { H.bigModPowAsync(rnd(256), rnd(256), H.P, cb); });
  var one = Date.now() - t1, t2 = Date.now(), r = await mk(true, 'LLLLLL');
  var start = Date.now() - t2;
  console.log('timing (node ' + process.version + '): one 2048-bit power ' + one + ' ms, a side\'s start ' + start + ' ms, a full pairing of both sides ' + pairMs + ' ms');
}

/* offerOnHome: the preview build in a real browser against a fake TV (hello, places, take, left_off) that speaks the sealed
 * protocol with the web's own crypto. Home opens with the other TV's place focused; OK asks that TV to `take` it and opens
 * the app; the app opened is told to the others (the app only); a home with no Google TV says so on the Other TVs page;
 * the family table is the Java one; and in a browser nothing but the loopback stand-in is ever called. */
async function offerOnHome() {
  var http = require('http'), child = require('child_process'), assert = require('assert'), chromium = require('playwright').chromium;
  var root = path.join(__dirname, '..'), site = path.join(root, 'out', 'webos');
  var types = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.jpg': 'image/jpeg', '.png': 'image/png', '.svg': 'image/svg+xml', '.ttf': 'font/ttf'};
  child.execFileSync('python3', ['webos/build.py', '--preview', '--config', 'config.example.properties'], {cwd: root, stdio: 'ignore'});
  var web = http.createServer(function (req, res) {
    var file = path.join(site, decodeURIComponent(req.url.split('?')[0]).replace(/^\/+/, '') || 'index.html');
    if (!file.startsWith(site) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404); res.end(); return; }
    res.writeHead(200, {'Content-Type': types[path.extname(file)] || 'application/octet-stream'});
    fs.createReadStream(file).pipe(res);
  });
  var homeKey = rnd(32), fakeId = hex(rnd(8)), webId = hex(rnd(8)), seenBoxes = new H.Seen(), heard = [], pending = null;
  var fake = http.createServer(function (req, res) {
    var chunks = [];
    res.setHeader('Access-Control-Allow-Origin', '*');
    req.on('data', function (c) { chunks.push(c); });
    req.on('end', function () {
      if (req.url === '/handoff/hello') { res.end(JSON.stringify({tv: fakeId, name: 'Bedroom', port: fake.address().port, paired: true, pairing: false})); return; }
      if (req.url !== '/handoff/msg') { res.statusCode = 404; res.end(); return; }
      var o = H.open(homeKey, Buffer.concat(chunks).toString('utf8').trim(), Date.now(), seenBoxes), b = o.body, answer;
      if (o.status !== H.OK || b.from !== webId || b['for'] !== fakeId) { res.statusCode = 403; res.end(); return; }
      heard.push(b);
      answer = b.kind === 'places' ? {ok: true, places: pending ? [pending] : [], members: [], home: 'home1'}
        : b.kind === 'take' ? {ok: true, place: pending} : {ok: true};
      res.end(H.seal(homeKey, fakeId, Date.now(), answer));
    });
  });
  await new Promise(function (d) { web.listen(0, '127.0.0.1', d); });
  await new Promise(function (d) { fake.listen(0, '127.0.0.1', d); });
  var browser = await chromium.launch({headless: true}), problems = [];
  async function open(state, query) {
    var page = await browser.newPage({viewport: {width: 1920, height: 1080}}), requests = [];
    page.on('pageerror', function (e) { problems.push(e.message); });
    page.on('request', function (r) { requests.push(r.url()); });
    await page.addInitScript(function (st) {
      if (!sessionStorage.getItem('kept')) { localStorage.clear(); sessionStorage.setItem('kept', '1'); if (st) localStorage.setItem('welly.handoff', JSON.stringify(st)); }
      window.__opened = [];
      window.open = function (u) { window.__opened.push(String(u)); return null; };
    }, state);
    await page.goto('http://127.0.0.1:' + web.address().port + '/index.html?nolock&nodwell' + (query || ''));
    return {page: page, requests: requests};
  }
  var paired = {tv: webId, name: '', key: hex(homeKey), home: 'home1', cont: true, share: true,
    members: [{tv: fakeId, name: 'Bedroom', host: '127.0.0.1', port: fake.address().port, web: false, seen: 0}]};
  try {
    // Home opens with the offer focused; OK takes it
    var a = await open(paired, '&handoff=127.0.0.1:' + fake.address().port), page = a.page;
    await page.waitForTimeout(1200);
    var me = await page.evaluate(function () { return Profiles.current().name; });
    pending = {tv: fakeId, tvName: 'Bedroom', profile: me, role: 'manager', pkg: 'com.netflix.ninja', app: 'Netflix', family: 'netflix', title: 'Severance',
      link: '', pos: 0, dur: 0, playing: true, at: Date.now(), exact: false};
    await page.reload();   // Home opens again: it asks the paired TV
    await page.waitForTimeout(1800);
    var look = await page.evaluate(function () { return {zone: WellyHooks.state.zone, hero: document.getElementById('hero').textContent, details: document.getElementById('details').textContent}; });
    ok(look.zone === 'hero', 'offerOnHome: the offer has the focus: ' + look.zone);
    ok(/Continue Severance/.test(look.hero), 'offerOnHome: it says what to continue: ' + look.hero);
    ok(/From Bedroom/.test(look.details), 'offerOnHome: and where from: ' + look.details);
    heard.length = 0;
    await page.keyboard.press('Enter');
    await page.waitForTimeout(1200);
    var kinds = heard.map(function (b) { return b.kind; });
    ok(kinds.indexOf('take') >= 0, 'offerOnHome: OK asks that TV to take it: ' + kinds);
    var take = heard.filter(function (b) { return b.kind === 'take'; })[0];
    ok(take.profile === me && take.family === 'netflix', 'offerOnHome: take names the profile and the app family');
    ok((await page.evaluate(function () { return window.__opened.length; })) >= 1, 'offerOnHome: the app opens');
    var left = heard.filter(function (b) { return b.kind === 'left_off'; })[0];
    ok(left && left.place.family === 'netflix' && left.place.title === '' && left.place.dur === 0 && left.place.tv === webId, 'offerOnHome: what it opened is told, the app only');
    ok(kinds.indexOf('take') < kinds.indexOf('left_off'), 'offerOnHome: take first, then it opens');
    var moved = heard.filter(function (b) { return b.kind === 'moved'; })[0];
    ok(moved && moved.place && moved.place.tv === fakeId && moved.place.family === 'netflix' && typeof moved.to === 'string', 'offerOnHome: the TV that paused it hears moved: ' + kinds);
    var bad = await page.evaluate(function () { return JSON.stringify(Handoff.members().map(function (m) { return m.host; })); });
    ok(bad === '["127.0.0.1"]', 'offerOnHome: the stand-in is a member');
    await page.close();

    // No Google TV: the Other TVs page says so
    var b2 = await open({tv: webId, name: '', key: hex(homeKey), home: 'home1', members: []});
    await b2.page.waitForTimeout(800);
    var text = await b2.page.evaluate(function () { return WellyHooks.otherTvs(); });
    ok(/A home needs one Google TV or Android TV with Welly/.test(text), 'offerOnHome: the note about a home without a Google TV: ' + text);
    await b2.page.close();

    // The browser demo never calls a private address, nor lists one as a member
    var c = await open({tv: webId, name: '', key: hex(homeKey), home: 'home1', members: [{tv: fakeId, name: 'x', host: '192.168.1.9', port: 7084, web: false, seen: 0}]});
    await c.page.waitForTimeout(1200);
    ok(c.requests.filter(function (u) { return /192\.168\./.test(u); }).length === 0, 'offerOnHome: no private address is called in a browser');
    ok((await c.page.evaluate(function () { return Handoff.members().length; })) === 0, 'offerOnHome: and none is kept');
    var found = await c.page.evaluate(function () { return new Promise(function (r) { Handoff.search(function (l) { r(l.length); }); }); });
    ok(found === 0 && c.requests.filter(function (u) { return /:7084/.test(u); }).length === 0, 'offerOnHome: Add a TV scans nothing in a browser');
    // The family table is the Java one
    var java = fs.readFileSync(path.join(root, 'app/src/dev/mahit/tv/Offers.java'), 'utf8'), table = {}, re = /fam\("(\w+)",\s*([^;]*)\);/g, m, ids;
    while ((m = re.exec(java))) { ids = m[2].match(/"([^"]+)"/g).map(function (x) { return x.slice(1, -1); }); table[m[1]] = ids; }
    var web2 = await c.page.evaluate(function () { return Handoff.FAMILY; });
    eq(web2, table, 'offerOnHome: the family table is Offers.java\'s');
    await c.page.close();
    ok(problems.length === 0, 'offerOnHome: no page errors: ' + problems.join('; '));
  } finally {
    await browser.close();
    web.close();
    fake.close();
  }
}


/* fixRound: what the review of the LG/Samsung work found. The non-browser paths run by setting TV.name to 'webos' after load (the
 * fake TVs are on 127.x, which only the ?handoff= stand-in of a preview build lets through). */
async function fixRound() {
  var http = require('http'), child = require('child_process'), chromium = require('playwright').chromium;
  var root = path.join(__dirname, '..'), site = path.join(root, 'out', 'webos');
  var types = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.jpg': 'image/jpeg', '.png': 'image/png', '.svg': 'image/svg+xml', '.ttf': 'font/ttf'};
  child.execFileSync('python3', ['webos/build.py', '--preview', '--config', 'config.example.properties'], {cwd: root, stdio: 'ignore'});
  var web = http.createServer(function (req, res) {
    var file = path.join(site, decodeURIComponent(req.url.split('?')[0]).replace(/^\/+/, '') || 'index.html');
    if (!file.startsWith(site) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404); res.end(); return; }
    res.writeHead(200, {'Content-Type': types[path.extname(file)] || 'application/octet-stream'});
    fs.createReadStream(file).pipe(res);
  });
  var webId = hex(rnd(8)), servers = [];
  /* A fake TV: sealed answers under `key`; `mode` changes what it does: take → 'hang' | 'deny' | 'none'; all → 'refuse' (403). */
  function fakeTv(key, opts) {
    var f = {id: hex(rnd(8)), key: key, heard: [], places: [], members: [], home: 'home1', mode: {}, seen: new H.Seen()};
    f.server = http.createServer(function (req, res) {
      var chunks = [];
      res.setHeader('Access-Control-Allow-Origin', '*');
      req.on('data', function (c) { chunks.push(c); });
      req.on('end', function () {
        var body = Buffer.concat(chunks).toString('utf8');
        if (req.url === '/handoff/hello') { res.end(JSON.stringify({tv: f.id, name: 'Fake', port: f.server.address().port, paired: !!f.paired, pairing: !!f.pairing})); return; }
        if (f.pairing && /^\/handoff\/pair\//.test(req.url)) { f.pair(req.url, body, res); return; }
        if (req.url !== '/handoff/msg') { res.statusCode = 404; res.end(); return; }
        if (f.mode.all === 'refuse') { res.statusCode = 403; res.end(); return; }
        var o = H.open(f.key, body.trim(), Date.now(), f.seen), b = o.body, answer;
        if (o.status !== H.OK || b.from !== webId) { res.statusCode = 403; res.end(); return; }
        f.heard.push(b);
        if (b.kind === 'take' && f.mode.take === 'hang') return;
        if (b.kind === 'take' && f.mode.take === 'slow') { setTimeout(function () { res.end(H.seal(f.key, f.id, Date.now(), {ok: true, place: f.places[0] || null})); }, 2500); return; }
        if (b.kind === 'take' && f.mode.take === 'deny') { res.statusCode = 500; res.end(); return; }
        answer = b.kind === 'places' ? {ok: true, places: f.places, members: f.members, home: f.home, taken: f.taken || []}
          : b.kind === 'take' ? {ok: true, place: f.mode.take === 'none' ? null : f.places[0] || null} : {ok: true};
        res.end(H.seal(f.key, f.id, Date.now(), answer));
      });
    });
    servers.push(f.server);
    return new Promise(function (d) { f.server.listen(0, '127.0.0.1', function () { f.port = f.server.address().port; d(f); }); });
  }
  await new Promise(function (d) { web.listen(0, '127.0.0.1', d); });
  var browser = await chromium.launch({headless: true}), problems = [];
  async function open(state, f1, stub) {
    var page = await browser.newPage({viewport: {width: 1920, height: 1080}});
    page.on('pageerror', function (e) { problems.push(e.message); });
    await page.addInitScript(function (st) {
      if (!sessionStorage.getItem('kept')) { localStorage.clear(); sessionStorage.setItem('kept', '1'); if (st) localStorage.setItem('welly.handoff', JSON.stringify(st)); }
      window.__opened = [];
      window.open = function (u) { window.__opened.push(String(u)); return null; };
    }, state);
    await page.goto('http://127.0.0.1:' + web.address().port + '/index.html?nolock&nodwell&handoff=127.0.0.1:' + f1.port);
    await page.waitForTimeout(600);
    if (stub !== false) await page.evaluate(function () { TV.name = 'webos'; });
    return page;
  }
  function st(key, home, fakes) {
    return {tv: webId, name: '', key: hex(key), home: home || 'home1', cont: true, share: true, lastFind: 0,
      members: fakes.map(function (f) { return {tv: f.id, name: 'Fake', host: '127.0.0.1', port: f.port, web: false, seen: 0}; })};
  }
  function place(f, me, extra) {
    var p = {tv: f.id, tvName: 'Bedroom', profile: me, role: 'manager', pkg: 'com.netflix.ninja', app: 'Netflix', family: 'netflix', title: 'Severance',
      link: '', pos: 600, dur: 3000, playing: true, at: Date.now() - 1000, exact: false};
    for (var k in extra) p[k] = extra[k];
    return p;
  }
  var key = rnd(32), pg;
  try {
    // 1. A cold start asks the known TVs and scans nothing; a scan starts once an ask failed, and at most once an hour
    var a = await fakeTv(key), b = await fakeTv(key);
    pg = await open(st(key, 'home1', [a, b]), a);
    var cold = await pg.evaluate(function () { return new Promise(function (r) { Handoff.refind(function (moved) { r(JSON.parse(localStorage.getItem('welly.handoff')).lastFind || 0); }); }); });
    ok(cold === 0, 'cold start: no scan before anything was asked');
    await pg.evaluate(function () { return new Promise(function (r) { Handoff.ask(function () { r(); }, true); }); });
    ok(a.heard.length >= 1 && b.heard.length >= 1, 'cold start: the known TVs were asked');
    a.mode.all = 'refuse'; b.mode.all = 'refuse';
    // a refusing TV is "no", not silent: still no scan
    await pg.evaluate(function () { return new Promise(function (r) { Handoff.ask(function () { r(); }, true); }); });
    var afterNo = await pg.evaluate(function () { return new Promise(function (r) { Handoff.refind(function () { r(JSON.parse(localStorage.getItem('welly.handoff')).lastFind || 0); }); }); });
    ok(afterNo === 0, 'refused TVs (they rekeyed) are not silent: no scan');
    ok((await pg.evaluate(function () { return Handoff.status(Handoff.members()[0].tv); })) === 'no' && (await pg.evaluate(function () { return Handoff.needsPairing(); })), 'status "no" kept, and the page says it needs pairing');
    var text = await pg.evaluate(function () { return WellyHooks.otherTvs(); });
    ok(/This TV needs to be paired again\./.test(text) && /Add a TV/.test(text), 'Other TVs: paired again, Add a TV offered: ' + text.substring(0, 200));
    await pg.close();
    var dead = await fakeTv(key), dead2 = await fakeTv(key);
    var s2 = st(key, 'home1', [dead, dead2]);
    pg = await open(s2, a);
    await new Promise(function (r) { dead.server.close(r); });
    await new Promise(function (r) { dead2.server.close(r); });
    await pg.evaluate(function () { return new Promise(function (r) { Handoff.ask(function () { r(); }, true); }); });
    var scanned = await pg.evaluate(function () { return new Promise(function (r) { Handoff.refind(function () { r(JSON.parse(localStorage.getItem('welly.handoff')).lastFind || 0); }); }); });
    ok(scanned > 0, 'every TV failed to answer: the net is searched, and the time kept');
    var again = await pg.evaluate(function () { return new Promise(function (r) { Handoff.refind(function () { r(JSON.parse(localStorage.getItem('welly.handoff')).lastFind || 0); }); }); });
    ok(again === scanned, 'and not again within the hour');
    await pg.close();

    // 3. OK always opens the app: hanging, erroring and empty answers
    var modes = ['hang', 'deny', 'none', 'slow'];
    for (var i = 0; i < modes.length; i++) {
      var t = await fakeTv(key), me;
      pg = await open(st(key, 'home1', [t]), t, false);
      me = await pg.evaluate(function () { return Profiles.current().name; });
      t.places = [place(t, me)];
      t.mode.take = modes[i];
      await pg.reload();
      await pg.waitForTimeout(1800);
      var started = Date.now();
      await pg.keyboard.press('Enter');
      await pg.waitForTimeout(modes[i] === 'hang' ? 2300 : modes[i] === 'slow' ? 3200 : 700);
      var info = await pg.evaluate(function () { return {opened: window.__opened.length, toast: document.body.textContent}; });
      ok(info.opened >= 1, 'take ' + modes[i] + ': the app opens anyway');
      ok(!/That TV couldn’t open it/.test(info.toast), 'take ' + modes[i] + ': no error line');
      var told = t.heard.filter(function (b) { return b.kind === 'moved' || b.kind === 'gone'; });
      if (modes[i] === 'none') ok(told.length === 1 && told[0].kind === 'gone' && told[0].taken === true && told[0].tv === t.id && told[0].family === 'netflix', 'take none: the others hear it is gone, taken');
      if (modes[i] === 'slow') ok(told.length === 1 && told[0].kind === 'moved' && told[0].place.tv === t.id, 'take slow: a late answer still says moved');
      await pg.close();
    }

    // 4. LG pause: only on a sign that a TV took this TV's place (`taken`), and with that app in front
    var host = await fakeTv(key), other = await fakeTv(key);
    pg = await open(st(key, 'home1', [host]), host);
    me = await pg.evaluate(function () { return Profiles.current().name; });
    var mineAt = Date.now() - 60000;
    async function pauseCase(places, taken, front) {
      host.places = places;
      host.taken = taken;
      return pg.evaluate(function (a) {
        return new Promise(function (r) {
          var paused = 0;
          TV.foreground = function (d) { d(a.front); };
          TV.pause = function (d) { paused++; d(true); };
          Handoff.mineFor({family: 'netflix', at: a.at, profile: Handoff.profileKey(a.me), seenHeld: false});
          Handoff.watchOnce();
          setTimeout(function () { r(paused); }, 700);
        });
      }, {front: front, me: me, at: mineAt});
    }
    function sign(extra) { var t = {tv: webId, profile: key2(me), family: 'netflix', at: mineAt}; for (var k in extra) t[k] = extra[k]; return t; }
    function key2(n) { return n.replace(/^\s+|\s+$/g, '').toLowerCase().replace(/\s+/g, ' '); }
    ok(await pauseCase([], [], 'netflix') === 0, 'pause: no sign: no pause');
    ok(await pauseCase([place(other, me, {at: Date.now() - 1000, title: ''})], [], 'com.netflix.ninja') === 0,
      'pause: Netflix opened on another TV by the same name is no sign: never paused');
    ok(await pauseCase([], [sign()], 'com.netflix.ninja') === 1, 'pause: taken, and Netflix in front: paused');
    ok(await pauseCase([], [sign({at: mineAt - 3000})], 'com.netflix.ninja') === 1, 'pause: a clock a little behind is still this sitting');
    ok(await pauseCase([], [sign()], 'com.google.android.youtube.tv') === 0, 'pause: another app in front: never paused');
    ok(await pauseCase([], [sign({tv: other.id})], 'com.netflix.ninja') === 0, 'pause: another TV\'s place taken: not this one');
    ok(await pauseCase([], [sign({at: mineAt - 60000})], 'com.netflix.ninja') === 0, 'pause: an earlier sitting taken: not this one');
    ok(await pauseCase([], [sign({family: 'youtube'})], 'com.netflix.ninja') === 0, 'pause: another app taken');
    await pg.close();

    // 11 + 9. Hidden from Continue Watching is never offered (until played again); Not now is gone on the other TVs too
    var hv = await fakeTv(key);
    pg = await open(st(key, 'home1', [hv]), hv);
    var hid = await pg.evaluate(function () {
      var now = Date.now(), p = {tv: 'aaaaaaaaaaaaaaaa', profile: 'x', role: 'manager', family: 'netflix', title: 'Severance', pos: 0, dur: 0, at: now - 1000};
      var keys = Handoff.hiddenKeys([{pkg: 'netflix', title: 'severance', at: now - 500}], [p]);   // hidden after it last played
      var again = Handoff.hiddenKeys([{pkg: 'netflix', title: 'Severance', at: now - 5000}], [p]);   // played again since
      var who = {name: 'X', role: 'manager'}, inst = {netflix: true};
      return {hidden: Handoff.pick([p], who, inst, {}, now, keys) === null, shown: Handoff.pick([p], who, inst, {}, now, again) !== null,
        noHidden: Handoff.pick([p], who, inst, {}, now) !== null};
    });
    ok(hid.hidden, 'hidden: a title hidden since it last played is not offered');
    ok(hid.shown, 'hidden: played again after it was hidden: offered');
    ok(hid.noHidden, 'hidden: none given, as before');
    me = await pg.evaluate(function () { return Profiles.current().name; });
    await pg.evaluate(function (m) { Handoff.dismiss(m, {tv: 'aaaaaaaaaaaaaaaa', profile: Handoff.profileKey(m), family: 'netflix', title: 'Severance', at: Date.now(), playing: false}); }, me);
    await pg.waitForTimeout(500);
    var nn = hv.heard.filter(function (b) { return b.kind === 'gone'; })[0];
    ok(nn && nn.tv === 'aaaaaaaaaaaaaaaa' && nn.title === 'Severance' && nn.taken !== true, 'Not now: the other TVs hear it is gone, not taken');
    await pg.close();

    // 5. A forgotten TV does not come back from another TV's list
    var x = await fakeTv(key), y = await fakeTv(key);
    x.members = [{tv: y.id, name: 'Fake', host: '127.0.0.1', port: y.port, web: false, seen: 0}];
    pg = await open(st(key, 'home1', [x, y]), x);
    await pg.evaluate(function (id) { Handoff.forget(id); }, y.id);
    await pg.evaluate(function () { return new Promise(function (r) { Handoff.ask(function () { r(); }, true); }); });
    var left = await pg.evaluate(function () { return Handoff.members().map(function (m) { return m.tv; }); });
    ok(left.length === 1 && left[0] === x.id, 'forgotten TV does not come back through a members list: ' + left);
    await pg.close();

    // 7. The last person's offer never stays up for the next profile
    var o = await fakeTv(key);
    pg = await open(st(key, 'home1', [o]), o, false);
    me = await pg.evaluate(function () { return Profiles.current().name; });
    o.places = [place(o, me)];
    await pg.reload();
    await pg.waitForTimeout(1800);
    ok(/Continue Severance/.test(await pg.evaluate(function () { return WellyHooks.offer(); })), 'profile: the offer is up');
    o.mode.all = 'refuse';
    var upAfter = await pg.evaluate(function () {
      Profiles.add('Zed', 'member');
      var z = Profiles.all()[Profiles.all().length - 1];
      Profiles.unlock(z);
      WellyHooks.unlocked(z);
      return WellyHooks.offer();
    });
    ok(upAfter === '', 'profile: switching clears the offer at once, before any answer: "' + upAfter + '"');
    await pg.close();

    // 2 + 10. Pairing: this TV joins a host with no home (members told), or one with another home (old home told it left)
    for (var round = 0; round < 2; round++) {
      var member = await fakeTv(key), hostTv = await fakeTv(rnd(32)), newKey = rnd(32), session = null, hs = null;
      hostTv.pairing = true;
      hostTv.paired = round === 1;
      hostTv.pair = function (url, body, res) {
        var j = JSON.parse(body || '{}'), answer;
        res.setHeader('Content-Type', 'application/json');
        if (url === '/handoff/pair/start') { res.end('{"ok":true}'); return; }
        if (url === '/handoff/pair/1') {
          H.spake2(false, 'UDLRUD', j.tv, hostTv.id, function (err, s) {
            hs = s;
            s.receive(H.fromHex(j.X), function (okay) {
              res.end(JSON.stringify({Y: H.hex(s.message()), confirmH: H.hex(s.myConfirm()), tries: 3}));
            });
          });
          return;
        }
        if (!hs.checkConfirm(H.fromHex(j.confirmJ))) { res.statusCode = 403; res.end(); return; }
        session = hs.sessionKey();
        answer = round === 0 ? {joined: true} : {home_key: hex(newKey), home: 'home2', members: []};
        res.end(H.seal(session, hostTv.id, Date.now(), answer));
      };
      pg = await open(st(key, 'home1', [member]), hostTv);
      await pg.evaluate(function () { window.__asked = 0; TV.foreground = function (d) { window.__asked++; d(''); }; });
      var result = await pg.evaluate(function (a) {
        return new Promise(function (r) {
          var pr = new Handoff.Pairing({tv: a.id, name: 'Host', host: a.host, port: a.port});
          pr.begin(function (e1) { if (e1) { r('begin ' + e1); return; }
            pr.start(function (e2) { if (e2) { r('start ' + e2); return; }
              pr.type('UDLRUD', function (e3) { r(e3 || 'done'); }); }); });
        });
      }, {host: '127.0.0.1', port: hostTv.port, id: hostTv.id});
      ok(result === 'done', 'pairing round ' + round + ' finished: ' + result);
      ok((await pg.evaluate(function () { return window.__asked; })) === 1, 'pairing round ' + round + ': LG asks for its permissions now, once');
      await pg.waitForTimeout(600);
      if (round === 0) {
        var told = member.heard.filter(function (m) { return m.kind === 'members'; })[0];
        ok(told && told.home === 'home1', 'joined: the TVs of this home are sent the members');
        var ids = told.members.map(function (m) { return m.tv; });
        ok(ids.indexOf(hostTv.id) >= 0 && told.members.some(function (m) { return m.tv === webId && m.web === true; }), 'joined: the host in the list, this TV as a web member');
      } else {
        var lt = member.heard.filter(function (m) { return m.kind === 'left'; });
        ok(lt.length === 1, 'new home: the old members hear this TV left (under the old key)');
        ok((await pg.evaluate(function () { return JSON.parse(localStorage.getItem('welly.handoff')).home; })) === 'home2', 'and the new home is kept');
      }
      await pg.close();
    }
    ok(problems.length === 0, 'fixRound: no page errors: ' + problems.join('; '));
  } finally {
    await browser.close();
    web.close();
    servers.forEach(function (s) { try { s.close(); } catch (e) {} });
  }
}

sync();
pairing().then(offerOnHome).then(fixRound).then(function () { console.log('web-handoff-test: ' + checks + ' checks passed'); }, function (e) { console.error(e); process.exit(1); });
