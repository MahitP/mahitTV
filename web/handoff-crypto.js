/*
 * Continue on any TV, the web's crypto (LG and Samsung): the same sealed boxes and SPAKE2 pairing as Seal.java and
 * Spake2.java, byte for byte (tools/web-handoff-test.js pins the Java vectors). Pure ES5, no DOM; bytes are plain arrays
 * of 0..255. Randomness only from crypto.getRandomValues: where it is missing, sealing and pairing refuse (never
 * Math.random). The 2048-bit powers run in slices (setTimeout) with a callback, so the screen doesn't freeze.
 * shortcut: no constant-time modular powers, as on Google TV (a one-off LAN pairing with 3 tries); GHASH is bitwise, fine
 * for boxes of at most 64 KB.
 */
var HandoffCrypto = (function () {
  'use strict';

  var MASK = 0xFFFFFF, RADIX = 16777216; // 24-bit limbs: a product plus carries stays under 2^53
  var SEAL_OK = 0, SEAL_BAD = 1, SEAL_CLOCK = 2, SEAL_REPLAY = 3;
  var SKEW_MS = 120000, MEMORY_MS = 300000, MEMORY_MAX = 2000;
  var P_HEX =
    'FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD129024E088A67CC74020BBEA63B139B22514A08798E3404DD' +
    'EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED' +
    'EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE45B3DC2007CB8A163BF0598DA48361C55D39A69163FA8FD24CF5F' +
    '83655D23DCA3AD961C62F356208552BB9ED529077096966D670C354E4ABC9804F1746C08CA18217C32905E462E36CE3B' +
    'E39E772C180E86039B2783A2EC07A28FB5C55DF06F4C52C9DE2BCBF6955817183995497CEA956AE515D2261898FA0510' +
    '15728E5A8AACAA68FFFFFFFFFFFFFFFF';

  /* ---------- bytes ---------- */

  function utf8(s) {
    var out = [], i, c, d;
    s = String(s);
    for (i = 0; i < s.length; i++) {
      c = s.charCodeAt(i);
      if (c >= 0xD800 && c < 0xDC00 && i + 1 < s.length && (d = s.charCodeAt(i + 1)) >= 0xDC00 && d < 0xE000) {
        c = 0x10000 + ((c - 0xD800) << 10) + (d - 0xDC00);
        i++;
      } else if (c >= 0xD800 && c < 0xE000) c = 63; // a lone half of an emoji is "?", as Java's getBytes writes it
      if (c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xC0 | c >> 6, 0x80 | c & 63);
      else if (c < 0x10000) out.push(0xE0 | c >> 12, 0x80 | c >> 6 & 63, 0x80 | c & 63);
      else out.push(0xF0 | c >> 18, 0x80 | c >> 12 & 63, 0x80 | c >> 6 & 63, 0x80 | c & 63);
    }
    return out;
  }

  /** Null when the bytes are not well-formed UTF-8. */
  function fromUtf8(b) {
    var s = '', i = 0, c, n, k, min;
    while (i < b.length) {
      c = b[i++];
      if (c < 0x80) { s += String.fromCharCode(c); continue; }
      if (c >= 0xC2 && c < 0xE0) { n = 1; c &= 0x1F; min = 0x80; }
      else if (c >= 0xE0 && c < 0xF0) { n = 2; c &= 0x0F; min = 0x800; }
      else if (c >= 0xF0 && c < 0xF5) { n = 3; c &= 0x07; min = 0x10000; }
      else return null;
      if (i + n > b.length) return null;
      for (k = 0; k < n; k++) {
        if ((b[i] & 0xC0) !== 0x80) return null;
        c = c << 6 | b[i++] & 63;
      }
      if (c < min || c > 0x10FFFF || c >= 0xD800 && c < 0xE000) return null;
      if (c >= 0x10000) { c -= 0x10000; s += String.fromCharCode(0xD800 + (c >> 10), 0xDC00 + (c & 1023)); }
      else s += String.fromCharCode(c);
    }
    return s;
  }

  function toHex(b) {
    var s = '', i;
    for (i = 0; i < b.length; i++) s += (b[i] < 16 ? '0' : '') + b[i].toString(16);
    return s;
  }

  function nibble(c) { // ASCII only
    return c >= 48 && c <= 57 ? c - 48 : c >= 97 && c <= 102 ? c - 87 : c >= 65 && c <= 70 ? c - 55 : -1;
  }

  /** Null when it is not an even run of hex digits. */
  function fromHex(s) {
    var b = [], i, hi, lo;
    if (typeof s !== 'string' || s.length % 2 !== 0) return null;
    for (i = 0; i < s.length; i += 2) {
      hi = nibble(s.charCodeAt(i));
      lo = nibble(s.charCodeAt(i + 1));
      if (hi < 0 || lo < 0) return null;
      b.push(hi * 16 + lo);
    }
    return b;
  }

  function concat() {
    var out = [], i;
    for (i = 0; i < arguments.length; i++) out = out.concat(arguments[i]);
    return out;
  }

  /** Same length and no early exit; the length itself is not secret. */
  function ctEq(a, b) {
    var d = 0, i;
    if (!a || !b || a.length !== b.length) return false;
    for (i = 0; i < a.length; i++) d |= a[i] ^ b[i];
    return d === 0;
  }

  function random(n) {
    var c = typeof crypto !== 'undefined' && crypto && crypto.getRandomValues ? crypto
      : typeof window !== 'undefined' && window ? (window.crypto && window.crypto.getRandomValues ? window.crypto : window.msCrypto) : null;
    var a, out = [], i;
    if (!c || !c.getRandomValues) throw new Error('no secure random');
    a = new Uint8Array(n);
    c.getRandomValues(a);
    for (i = 0; i < n; i++) out.push(a[i]);
    return out;
  }

  /* ---------- SHA-256, HMAC ---------- */

  var K256 = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2];

  function sha256(bytes) {
    var h = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
    var len = bytes.length, m = bytes.slice(), w = [], i, j, bits, a, b, c, d, e, f, g, hh, s0, s1, t1, t2, out = [];
    m.push(0x80);
    while (m.length % 64 !== 56) m.push(0);
    bits = len * 8; // under 2^53: the high word is the quotient
    m.push(Math.floor(bits / 4294967296) >>> 24 & 255, Math.floor(bits / 4294967296) >>> 16 & 255, Math.floor(bits / 4294967296) >>> 8 & 255, Math.floor(bits / 4294967296) & 255,
      bits >>> 24 & 255, bits >>> 16 & 255, bits >>> 8 & 255, bits & 255);
    function rr(x, n) { return x >>> n | x << 32 - n; }
    for (i = 0; i < m.length; i += 64) {
      for (j = 0; j < 16; j++) w[j] = (m[i + j * 4] << 24 | m[i + j * 4 + 1] << 16 | m[i + j * 4 + 2] << 8 | m[i + j * 4 + 3]) | 0;
      for (j = 16; j < 64; j++) {
        s0 = rr(w[j - 15], 7) ^ rr(w[j - 15], 18) ^ w[j - 15] >>> 3;
        s1 = rr(w[j - 2], 17) ^ rr(w[j - 2], 19) ^ w[j - 2] >>> 10;
        w[j] = w[j - 16] + s0 + w[j - 7] + s1 | 0;
      }
      a = h[0]; b = h[1]; c = h[2]; d = h[3]; e = h[4]; f = h[5]; g = h[6]; hh = h[7];
      for (j = 0; j < 64; j++) {
        t1 = hh + (rr(e, 6) ^ rr(e, 11) ^ rr(e, 25)) + (e & f ^ ~e & g) + K256[j] + w[j] | 0;
        t2 = (rr(a, 2) ^ rr(a, 13) ^ rr(a, 22)) + (a & b ^ a & c ^ b & c) | 0;
        hh = g; g = f; f = e; e = d + t1 | 0; d = c; c = b; b = a; a = t1 + t2 | 0;
      }
      h[0] = h[0] + a | 0; h[1] = h[1] + b | 0; h[2] = h[2] + c | 0; h[3] = h[3] + d | 0;
      h[4] = h[4] + e | 0; h[5] = h[5] + f | 0; h[6] = h[6] + g | 0; h[7] = h[7] + hh | 0;
    }
    for (i = 0; i < 8; i++) out.push(h[i] >>> 24 & 255, h[i] >>> 16 & 255, h[i] >>> 8 & 255, h[i] & 255);
    return out;
  }

  function hmac(key, bytes) {
    var k = key.length > 64 ? sha256(key) : key.slice(), ipad = [], opad = [], i;
    while (k.length < 64) k.push(0);
    for (i = 0; i < 64; i++) { ipad.push(k[i] ^ 0x36); opad.push(k[i] ^ 0x5c); }
    return sha256(opad.concat(sha256(ipad.concat(bytes))));
  }

  /* ---------- AES-256-GCM ---------- */

  var SBOX = null;

  function initAes() {
    var p = 1, q = 1, x;
    if (SBOX) return;
    SBOX = [];
    function rotl(v, n) { return (v << n | v >> 8 - n) & 255; }
    do {
      p = (p ^ p << 1 ^ (p & 0x80 ? 0x11B : 0)) & 255; // times 3
      q = (q ^ q << 1) & 255; q = (q ^ q << 2) & 255; q = (q ^ q << 4) & 255; // divided by 3
      if (q & 0x80) q ^= 0x09;
      x = q ^ rotl(q, 1) ^ rotl(q, 2) ^ rotl(q, 3) ^ rotl(q, 4);
      SBOX[p] = (x ^ 0x63) & 255;
    } while (p !== 1);
    SBOX[0] = 0x63;
  }

  function xt(x) { return (x << 1 ^ (x & 0x80 ? 0x11B : 0)) & 255; }

  function expandKey(key) {
    var w = key.slice(), t, rcon = 1, k;
    initAes();
    while (w.length < 240) {
      t = w.slice(w.length - 4);
      if (w.length % 32 === 0) {
        t = [SBOX[t[1]] ^ rcon, SBOX[t[2]], SBOX[t[3]], SBOX[t[0]]];
        rcon = xt(rcon);
      } else if (w.length % 32 === 16) {
        t = [SBOX[t[0]], SBOX[t[1]], SBOX[t[2]], SBOX[t[3]]];
      }
      for (k = 0; k < 4; k++) w.push(w[w.length - 32] ^ t[k]);
    }
    return w;
  }

  var SHIFT = [0, 5, 10, 15, 4, 9, 14, 3, 8, 13, 2, 7, 12, 1, 6, 11];

  function encryptBlock(rk, inp) {
    var s = [], n = [], i, r, c, a0, a1, a2, a3, t;
    for (i = 0; i < 16; i++) s[i] = inp[i] ^ rk[i];
    for (r = 1; r < 14; r++) {
      for (i = 0; i < 16; i++) n[i] = SBOX[s[SHIFT[i]]];
      for (c = 0; c < 16; c += 4) {
        a0 = n[c]; a1 = n[c + 1]; a2 = n[c + 2]; a3 = n[c + 3];
        t = a0 ^ a1 ^ a2 ^ a3;
        s[c] = a0 ^ t ^ xt(a0 ^ a1) ^ rk[r * 16 + c];
        s[c + 1] = a1 ^ t ^ xt(a1 ^ a2) ^ rk[r * 16 + c + 1];
        s[c + 2] = a2 ^ t ^ xt(a2 ^ a3) ^ rk[r * 16 + c + 2];
        s[c + 3] = a3 ^ t ^ xt(a3 ^ a0) ^ rk[r * 16 + c + 3];
      }
    }
    for (i = 0; i < 16; i++) n[i] = SBOX[s[SHIFT[i]]] ^ rk[224 + i];
    return n;
  }

  function words(b, at) {
    return [(b[at] << 24 | b[at + 1] << 16 | b[at + 2] << 8 | b[at + 3]) | 0, (b[at + 4] << 24 | b[at + 5] << 16 | b[at + 6] << 8 | b[at + 7]) | 0,
      (b[at + 8] << 24 | b[at + 9] << 16 | b[at + 10] << 8 | b[at + 11]) | 0, (b[at + 12] << 24 | b[at + 13] << 16 | b[at + 14] << 8 | b[at + 15]) | 0];
  }

  function gmul(x, h) {
    var z0 = 0, z1 = 0, z2 = 0, z3 = 0, v0 = h[0], v1 = h[1], v2 = h[2], v3 = h[3], i, lsb;
    for (i = 0; i < 128; i++) {
      if (x[i >> 5] >>> 31 - (i & 31) & 1) { z0 ^= v0; z1 ^= v1; z2 ^= v2; z3 ^= v3; }
      lsb = v3 & 1;
      v3 = v3 >>> 1 | v2 << 31; v2 = v2 >>> 1 | v1 << 31; v1 = v1 >>> 1 | v0 << 31; v0 = v0 >>> 1;
      if (lsb) v0 ^= 0xE1000000;
    }
    return [z0, z1, z2, z3];
  }

  function ghash(h, aad, ct) {
    var y = [0, 0, 0, 0], i, blk, j, parts = [aad, ct], p, lens;
    for (p = 0; p < 2; p++) {
      for (i = 0; i < parts[p].length; i += 16) {
        blk = parts[p].slice(i, i + 16);
        while (blk.length < 16) blk.push(0);
        blk = words(blk, 0);
        for (j = 0; j < 4; j++) y[j] ^= blk[j];
        y = gmul(y, h);
      }
    }
    lens = [Math.floor(aad.length * 8 / 4294967296) | 0, aad.length * 8 | 0, Math.floor(ct.length * 8 / 4294967296) | 0, ct.length * 8 | 0];
    for (j = 0; j < 4; j++) y[j] ^= lens[j];
    y = gmul(y, h);
    return [y[0] >>> 24 & 255, y[0] >>> 16 & 255, y[0] >>> 8 & 255, y[0] & 255, y[1] >>> 24 & 255, y[1] >>> 16 & 255, y[1] >>> 8 & 255, y[1] & 255,
      y[2] >>> 24 & 255, y[2] >>> 16 & 255, y[2] >>> 8 & 255, y[2] & 255, y[3] >>> 24 & 255, y[3] >>> 16 & 255, y[3] >>> 8 & 255, y[3] & 255];
  }

  function counterBlock(nonce, n) {
    return nonce.concat([n >>> 24 & 255, n >>> 16 & 255, n >>> 8 & 255, n & 255]);
  }

  function ctr(rk, nonce, data) {
    var out = [], i, j, ks;
    for (i = 0; i < data.length; i += 16) {
      ks = encryptBlock(rk, counterBlock(nonce, 2 + i / 16));
      for (j = 0; j < 16 && i + j < data.length; j++) out.push(data[i + j] ^ ks[j]);
    }
    return out;
  }

  function checkKeyNonce(key, nonce) {
    if (!key || key.length !== 32) throw new Error('key must be 32 bytes');
    if (!nonce || nonce.length !== 12) throw new Error('nonce must be 12 bytes');
  }

  function tagOf(rk, nonce, aad, ct) {
    var h = words(encryptBlock(rk, [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]), 0), g = ghash(h, aad, ct), e = encryptBlock(rk, counterBlock(nonce, 1)), i, t = [];
    for (i = 0; i < 16; i++) t.push(g[i] ^ e[i]);
    return t;
  }

  /** ciphertext followed by the 16-byte tag. */
  function aesGcmSeal(key, nonce, plain, aad) {
    var rk, ct;
    checkKeyNonce(key, nonce);
    rk = expandKey(key);
    ct = ctr(rk, nonce, plain);
    return ct.concat(tagOf(rk, nonce, aad || [], ct));
  }

  /** Null on a bad tag. */
  function aesGcmOpen(key, nonce, box, aad) {
    var rk, ct;
    checkKeyNonce(key, nonce);
    if (!box || box.length < 16) return null;
    rk = expandKey(key);
    ct = box.slice(0, box.length - 16);
    if (!ctEq(tagOf(rk, nonce, aad || [], ct), box.slice(box.length - 16))) return null;
    return ctr(rk, nonce, ct);
  }

  /* ---------- big numbers: Montgomery, 24-bit limbs ---------- */

  function toLimbs(bytes, n) {
    var l = [], i, o, idx, s, v;
    for (i = 0; i < n; i++) l.push(0);
    for (i = 0; i < bytes.length; i++) {
      o = (bytes.length - 1 - i) * 8;
      idx = o / 24 | 0;
      s = o % 24;
      v = bytes[i] << s;
      if (idx < n) l[idx] |= v & MASK;
      else if (bytes[i]) throw new Error('number too big');
      if (v >>> 24) { if (idx + 1 < n) l[idx + 1] |= v >>> 24; else throw new Error('number too big'); }
    }
    return l;
  }

  function fromLimbs(l, byteLen) {
    var out = [], i, o, idx, s;
    for (i = 0; i < byteLen; i++) {
      o = (byteLen - 1 - i) * 8;
      idx = o / 24 | 0;
      s = o % 24;
      out.push(((l[idx] || 0) >>> s | (l[idx + 1] || 0) << 24 - s) & 255);
    }
    return out;
  }

  function geq(a, b, n) { // a (n limbs, maybe with a limb n above) >= b (n limbs)
    var i;
    if (a[n]) return true;
    for (i = n - 1; i >= 0; i--) if (a[i] !== b[i]) return a[i] > b[i];
    return true;
  }

  function subIn(a, b, n) {
    var borrow = 0, i, v;
    for (i = 0; i < n; i++) {
      v = a[i] - b[i] - borrow;
      if (v < 0) { v += RADIX; borrow = 1; } else borrow = 0;
      a[i] = v;
    }
    a[n] = 0;
  }

  var ctxCache = [];

  /** Montgomery context for an odd modulus given as big-endian bytes. */
  function context(mod) {
    var key = toHex(mod), n, m, inv, m0, i, x, c, v, j, ctx;
    for (i = 0; i < ctxCache.length; i++) if (ctxCache[i].key === key) return ctxCache[i];
    if (!(mod[mod.length - 1] & 1)) throw new Error('modulus must be odd');
    n = Math.ceil(mod.length * 8 / 24);
    m = toLimbs(mod, n);
    m0 = m[0];
    inv = 1;
    for (i = 0; i < 5; i++) inv = inv * ((2 - (m0 * inv & MASK)) & MASK) & MASK;
    ctx = {key: key, n: n, m: m, m0inv: RADIX - inv & MASK, byteLen: mod.length, t: [], r2: null};
    for (i = 0; i < n + 2; i++) ctx.t.push(0);
    // R mod m, then R^2 mod m, by doubling
    x = [1];
    for (i = 1; i <= n; i++) x.push(0);
    for (j = 0; j < 2 * 24 * n; j++) {
      c = 0;
      for (i = 0; i < n; i++) { v = x[i] * 2 + c; x[i] = v & MASK; c = v >>> 24; }
      x[n] = c;
      if (geq(x, m, n)) subIn(x, m, n);
    }
    ctx.r2 = x.slice(0, n);
    if (ctxCache.length > 3) ctxCache.shift();
    ctxCache.push(ctx);
    return ctx;
  }

  /** out = a * b / R mod m (a, b below R); out must not be a or b. */
  function montMul(ctx, a, b, out) {
    var n = ctx.n, m = ctx.m, t = ctx.t, i, j, ai, s, lo, carry, q;
    for (i = 0; i < n + 2; i++) t[i] = 0;
    for (i = 0; i < n; i++) {
      ai = a[i];
      carry = 0;
      for (j = 0; j < n; j++) {
        s = t[j] + ai * b[j] + carry;
        lo = s & MASK;
        t[j] = lo;
        carry = (s - lo) / RADIX;
      }
      s = t[n] + carry;
      lo = s & MASK;
      t[n] = lo;
      t[n + 1] = (s - lo) / RADIX;
      q = t[0] * ctx.m0inv & MASK;
      s = t[0] + q * m[0];
      carry = (s - (s & MASK)) / RADIX;
      for (j = 1; j < n; j++) {
        s = t[j] + q * m[j] + carry;
        lo = s & MASK;
        t[j - 1] = lo;
        carry = (s - lo) / RADIX;
      }
      s = t[n] + carry;
      lo = s & MASK;
      t[n - 1] = lo;
      t[n] = t[n + 1] + (s - lo) / RADIX;
    }
    if (geq(t, m, n)) subIn(t, m, n);
    for (i = 0; i < n; i++) out[i] = t[i];
    return out;
  }

  function newLimbs(n) {
    var l = [], i;
    for (i = 0; i < n; i++) l.push(0);
    return l;
  }

  /** A power done a window at a time: step() until it returns true, then result() (bytes, as long as the modulus). */
  function powJob(base, exp, mod) {
    var ctx = context(mod), n = ctx.n, one = newLimbs(n), tbl = [], nibs = [], at = 0, i, acc, tmp = newLimbs(n), sw, bM;
    one[0] = 1;
    bM = montMul(ctx, toLimbs(base, n), ctx.r2, newLimbs(n));
    tbl[0] = montMul(ctx, one, ctx.r2, newLimbs(n));
    tbl[1] = bM;
    for (i = 2; i < 16; i++) tbl[i] = montMul(ctx, tbl[i - 1], bM, newLimbs(n));
    for (i = 0; i < exp.length; i++) nibs.push(exp[i] >> 4, exp[i] & 15);
    while (nibs.length && nibs[0] === 0) nibs.shift();
    acc = tbl[0].slice();
    return {
      step: function () {
        var nb, k;
        if (at >= nibs.length) return true;
        nb = nibs[at++];
        if (at === 1) acc = tbl[nb].slice();
        else {
          for (k = 0; k < 4; k++) { montMul(ctx, acc, acc, tmp); sw = acc; acc = tmp; tmp = sw; }
          if (nb) { montMul(ctx, acc, tbl[nb], tmp); sw = acc; acc = tmp; tmp = sw; }
        }
        return at >= nibs.length;
      },
      result: function () { return fromLimbs(montMul(ctx, acc, one, newLimbs(n)), ctx.byteLen); }
    };
  }

  /** Runs a job in slices of about 20 ms; done(err, result) comes from a timer, never from inside the caller. */
  function run(job, done) {
    function slice() {
      var t = Date.now(), res;
      try {
        while (!job.step()) {
          if (Date.now() - t > 20) { setTimeout(slice, 0); return; }
        }
        res = job.result();
      } catch (e) { done(e); return; }
      done(null, res);
    }
    setTimeout(slice, 0);
  }

  function bigModPow(base, exp, mod) {
    var job = powJob(base, exp, mod);
    while (!job.step()) { /* all of it now */ }
    return job.result();
  }

  function bigModPowAsync(base, exp, mod, done) {
    var job;
    try { job = powJob(base, exp, mod); } catch (e) { setTimeout(function () { done(e); }, 0); return; }
    run(job, done);
  }

  function mulMod(a, b, mod) {
    var ctx = context(mod), n = ctx.n;
    return fromLimbs(montMul(ctx, montMul(ctx, toLimbs(a, n), toLimbs(b, n), newLimbs(n)), ctx.r2, newLimbs(n)), ctx.byteLen);
  }

  /* ---------- Seal (the box of Seal.java) ---------- */

  var AAD = utf8('welly-handoff-1');

  /** Nonces seen lately: a copy of a box is refused. */
  function Seen() {
    var order = [], ids = {};
    this.fresh = function (nonce, now) {
      var id = toHex(nonce);
      while (order.length && now - order[0].t > MEMORY_MS) delete ids[order.shift().id];
      if (ids[id]) return false;
      if (order.length >= MEMORY_MAX) delete ids[order.shift().id];
      order.push({id: id, t: now});
      ids[id] = true;
      return true;
    };
    this.size = function () { return order.length; };
  }

  /** body is a plain object; "from" and "at" are added. Returns lowercase hex. The nonce is for vectors only. */
  function seal(key, from, now, body, nonce) {
    var plain = {}, k, box;
    if (!key || key.length !== 32) throw new Error('key must be 32 bytes');
    nonce = nonce || random(12);
    for (k in body) if (Object.prototype.hasOwnProperty.call(body, k)) plain[k] = body[k];
    plain.from = from;
    plain.at = now;
    box = aesGcmSeal(key, nonce, utf8(JSON.stringify(plain)), AAD);
    return toHex([1].concat(nonce, box));
  }

  function opened(status, body) { return {status: status, body: body || null}; }

  function open(key, hex, now, seen) {
    var box = fromHex(hex), nonce, plain, text, body, at;
    if (!key || key.length !== 32 || !box || box.length < 13 + 16 || box[0] !== 1) return opened(SEAL_BAD);
    nonce = box.slice(1, 13);
    plain = aesGcmOpen(key, nonce, box.slice(13), AAD);
    if (!plain) return opened(SEAL_BAD);
    text = fromUtf8(plain);
    try { body = text === null ? null : JSON.parse(text); } catch (e) { body = null; }
    if (!body || typeof body !== 'object' || body instanceof Array) return opened(SEAL_BAD);
    if (!('at' in body) || !('from' in body)) return opened(SEAL_BAD);
    at = Number(body.at);
    if (isNaN(at)) at = 0;
    if (Math.abs(now - at) > SKEW_MS) return opened(SEAL_CLOCK);
    if (!seen.fresh(nonce, now)) return opened(SEAL_REPLAY);
    return opened(SEAL_OK, body);
  }

  /* ---------- SPAKE2 over RFC 3526 group 14 ---------- */

  var P = fromHex(P_HEX);
  var Q = (function () { // (p - 1) / 2 = p >> 1, since p is odd
    var out = [], i, carry = 0;
    for (i = 0; i < P.length; i++) { out.push(carry << 7 | P[i] >> 1); carry = P[i] & 1; }
    return out;
  })();
  var G = (function () { var g = []; while (g.length < 255) g.push(0); g.push(2); return g; })();
  var blinds = null;

  function fixed(bytes) {
    var b = bytes.slice();
    while (b.length < 256) b.unshift(0);
    return b;
  }

  function minimal(bytes) {
    var i = 0;
    while (i < bytes.length - 1 && bytes[i] === 0) i++;
    return bytes.slice(i);
  }

  function lp(b) { return [b.length >>> 24 & 255, b.length >>> 16 & 255, b.length >>> 8 & 255, b.length & 255].concat(b); }

  /** H2G(s) = (SHA-256(s|0) | ... | SHA-256(s|7)) squared mod p. */
  function h2g(s) {
    var all = [], i, x;
    for (i = 0; i < 8; i++) all = all.concat(sha256(utf8(s).concat([i])));
    x = all;
    return mulMod(x, x, P);
  }

  function blind(joiner) {
    if (!blinds) blinds = {M: h2g('welly M'), N: h2g('welly N')};
    return joiner ? blinds.M : blinds.N;
  }

  function wOf(code) { return sha256(utf8('welly-pair-1').concat(utf8(code))); } // 256 bits: already below q

  function isOne(b) {
    var i;
    for (i = 0; i < b.length - 1; i++) if (b[i]) return false;
    return b[b.length - 1] === 1;
  }

  /** a - b for equal-length big-endian bytes, a >= b. */
  function sub(a, b) {
    var out = [], borrow = 0, i, v;
    for (i = a.length - 1; i >= 0; i--) {
      v = a[i] - b[i] - borrow;
      if (v < 0) { v += 256; borrow = 1; } else borrow = 0;
      out.unshift(v);
    }
    return out;
  }

  function cmp(a, b) { // equal length
    var i;
    for (i = 0; i < a.length; i++) if (a[i] !== b[i]) return a[i] > b[i] ? 1 : -1;
    return 0;
  }

  function randomSecret() {
    var x;
    do { x = random(256); } while (cmp(x, Q) >= 0 || !x.some(function (v) { return v !== 0; })); // 0 < x < q
    return x;
  }

  function later(fn) { setTimeout(fn, 0); }

  /**
   * The joiner or the host. done(err, s) once its own message exists; then s.message(), s.receive(theirs, cb(ok)),
   * s.myConfirm(), s.checkConfirm(theirs), s.sessionKey() as in Spake2.java. fixedSecret (bytes) is for vectors only.
   */
  function spake2(joiner, code, idJ, idH, done, fixedSecret) {
    var w = wOf(code), wMin = minimal(w), secret, tt = null, received = false, mine, st = {};
    try { secret = fixedSecret ? fixed(fixedSecret) : randomSecret(); } catch (e) { later(function () { done(e); }); return; }

    function need() {
      if (!tt) throw new Error('no exchange yet');
      return tt;
    }
    function confirm(ofJoiner) { return hmac(hmac(need(), utf8(ofJoiner ? 'confirm J' : 'confirm H')), utf8('ok')); }

    st.message = function () { return mine.slice(); };
    st.myConfirm = function () { return confirm(joiner); };
    st.checkConfirm = function (theirs) { return !!theirs && ctEq(confirm(!joiner), theirs); };
    st.sessionKey = function () { return hmac(need(), utf8('session')); };
    st.receive = function (theirs, cb) {
      var v, bad = function () { later(function () { cb(false); }); };
      if (received) throw new Error('one exchange per object');
      received = true;
      if (!theirs || theirs.length === 0 || theirs.length > 256) { bad(); return; }
      v = fixed(theirs);
      if (isOne(v) || !v.some(function (b) { return b !== 0; }) || cmp(v, sub(P, fixed([1]))) >= 0) { bad(); return; }
      bigModPowAsync(v, Q, P, function (err, vq) { // v^q = 1: v is in the group
        if (err || !isOne(vq)) { cb(false); return; }
        // N^(q-w) is N^-w, as N has order q
        bigModPowAsync(blind(!joiner), w.some(function (b) { return b; }) ? sub(fixed(Q), fixed(w)) : fixed(Q), P, function (err2, inv) {
          var unblinded;
          if (err2) { cb(false); return; }
          unblinded = mulMod(v, inv, P);
          if (isOne(unblinded)) { cb(false); return; }
          bigModPowAsync(unblinded, secret, P, function (err3, k) {
            var x, y;
            if (err3) { cb(false); return; }
            x = joiner ? mine : v;
            y = joiner ? v : mine;
            tt = sha256(concat(lp(utf8(idJ)), lp(utf8(idH)), lp(x), lp(y), lp(fixed(k)), lp(wMin)));
            cb(true);
          });
        });
      });
    };

    // mine = g^x * blind^w
    bigModPowAsync(G, secret, P, function (err, gx) {
      if (err) { done(err); return; }
      bigModPowAsync(blind(joiner), w, P, function (err2, bw) {
        if (err2) { done(err2); return; }
        mine = mulMod(gx, bw, P);
        done(null, st);
      });
    });
  }

  /** For tests: a message whose blinding is g's (g = 1 gives the identity after unblinding). */
  function blinded(fromJoiner, code, g, cb) {
    bigModPowAsync(blind(fromJoiner), wOf(code), P, function (err, bw) { cb(err, err ? null : mulMod(fixed(g), bw, P)); });
  }

  function newCode() {
    var b = random(6), s = '', i;
    for (i = 0; i < 6; i++) s += 'UDLR'.charAt(b[i] & 3);
    return s;
  }

  function arrows(udlr) {
    var s = '', i, c;
    for (i = 0; i < udlr.length; i++) { c = udlr.charAt(i); s += c === 'U' ? '↑' : c === 'D' ? '↓' : c === 'L' ? '←' : '→'; }
    return s;
  }

  return {
    OK: SEAL_OK, BAD: SEAL_BAD, CLOCK: SEAL_CLOCK, REPLAY: SEAL_REPLAY,
    utf8: utf8, fromUtf8: fromUtf8, hex: toHex, fromHex: fromHex, random: random, ctEq: ctEq,
    sha256: sha256, hmac: hmac, aesGcmSeal: aesGcmSeal, aesGcmOpen: aesGcmOpen,
    bigModPow: bigModPow, bigModPowAsync: bigModPowAsync,
    Seen: Seen, seal: seal, open: open,
    P: P, Q: Q, spake2: spake2, blinded: blinded, newCode: newCode, arrows: arrows
  };
})();
