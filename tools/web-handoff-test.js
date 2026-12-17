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

sync();
pairing().then(function () { console.log('web-handoff-test: ' + checks + ' checks passed'); }, function (e) { console.error(e); process.exit(1); });
