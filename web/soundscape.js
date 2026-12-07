/*
 * Control Center's Sounds (Soundscape.java on Android): rain, a fireplace, ocean waves or brown noise, synthesized with
 * Web Audio as it plays (no files, no network). After couch-tv's soundscape.js (MIT, ekagra-codes, #81): the same
 * recipes, a looped pink-noise buffer through filters. OK on the card steps Off → Rain → Fireplace → Ocean Waves →
 * Brown Noise → Off.
 */
var Soundscape = (function () {
  'use strict';

  var TYPES = ['off', 'rain', 'fire', 'waves', 'brown'];
  var VOLUME = 0.5;
  var ac = null, master = null, noise = null, nodes = [], timer = 0, current = 'off';

  function context() {
    if (ac) return ac;
    var A = window.AudioContext || window.webkitAudioContext;
    if (!A) return null;
    try { ac = new A(); } catch (e) { return null; }
    master = ac.createGain();
    master.gain.value = 0;
    master.connect(ac.destination);
    return ac;
  }

  /** 4 s of stereo pink noise (Paul Kellet's refined filter), made once and looped. */
  function noiseBuffer() {
    if (noise) return noise;
    var rate = ac.sampleRate || 44100, len = rate * 4;
    noise = ac.createBuffer(2, len, rate);
    for (var ch = 0; ch < 2; ch++) {
      var d = noise.getChannelData(ch), b0 = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, b5 = 0, b6 = 0;
      for (var i = 0; i < len; i++) {
        var white = Math.random() * 2 - 1;
        b0 = 0.99886 * b0 + white * 0.0555179;
        b1 = 0.99332 * b1 + white * 0.0750759;
        b2 = 0.96900 * b2 + white * 0.1538520;
        b3 = 0.86650 * b3 + white * 0.3104856;
        b4 = 0.55000 * b4 + white * 0.5329522;
        b5 = -0.7616 * b5 - white * 0.0168980;
        d[i] = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.11;
        b6 = white * 0.115926;
      }
    }
    return noise;
  }

  function filter(type, freq, q) {
    var f = ac.createBiquadFilter();
    f.type = type;
    f.frequency.value = freq;
    if (q) f.Q.value = q;
    nodes.push(f);
    return f;
  }

  function gain(v) {
    var g = ac.createGain();
    g.gain.value = v;
    nodes.push(g);
    return g;
  }

  function source() {
    var s = ac.createBufferSource();
    s.buffer = noiseBuffer();
    s.loop = true;
    nodes.push(s);
    return s;
  }

  function clear() {
    clearTimeout(timer);
    timer = 0;
    for (var i = 0; i < nodes.length; i++) {
      try { if (nodes[i].stop) nodes[i].stop(); } catch (e) {}
      try { nodes[i].disconnect(); } catch (e2) {}
    }
    nodes = [];
  }

  function crackle(bed) {
    if (current !== 'fire') return;
    timer = setTimeout(function () {
      if (current !== 'fire') return;
      try {
        var s = ac.createBufferSource(), f = ac.createBiquadFilter(), g = ac.createGain(), now = ac.currentTime;
        s.buffer = noiseBuffer();
        f.type = 'bandpass';
        f.frequency.value = 1800 + Math.random() * 2200;
        f.Q.value = 3.5;
        var pop = 0.4 + Math.random() * 0.55;
        g.gain.setValueAtTime(pop, now);
        g.gain.exponentialRampToValueAtTime(0.001, now + 0.02 + Math.random() * 0.03);
        s.connect(f);
        f.connect(g);
        g.connect(master);
        s.start(now, Math.random() * 3.5);
        s.stop(now + 0.06);
      } catch (e) {}
      crackle(bed);
    }, 120 + Math.random() * 380);
  }

  function gusts(g) {
    if (current !== 'rain') return;
    timer = setTimeout(function () {
      if (current !== 'rain') return;
      g.gain.setTargetAtTime(0.75 + Math.random() * 0.35, ac.currentTime, 1.2);
      gusts(g);
    }, 2500);
  }

  /** Plays `type` ('off' fades out), from a key press (browsers wake audio only on one). */
  function play(type) {
    if (TYPES.indexOf(type) < 0) type = 'off';
    if (!context()) return;
    if (ac.resume && ac.state === 'suspended') {
      var p = ac.resume();
      if (p && p.then) p.then(null, function () {});
    }
    var now = ac.currentTime;
    master.gain.cancelScheduledValues(now);
    master.gain.setValueAtTime(master.gain.value, now);
    clear();
    current = type;
    if (type === 'off') {
      master.gain.linearRampToValueAtTime(0, now + 0.6);
      return;
    }
    master.gain.linearRampToValueAtTime(0, now + 0.05);
    master.gain.linearRampToValueAtTime(VOLUME, now + 1.5);
    var src = source();
    if (type === 'rain') {
      var g = gain(0.85), lp = filter('lowpass', 2400), bp = filter('bandpass', 1100, 1);
      src.connect(lp);
      lp.connect(bp);
      bp.connect(g);
      g.connect(master);
      gusts(g);
    } else if (type === 'waves') {
      // The swell: a 12.5 s sine moves the cutoff ±250 Hz and the level.
      var wf = filter('lowpass', 350), wg = gain(0.6), lfo = ac.createOscillator(), depth = gain(250), amp = gain(0.35);
      nodes.push(lfo);
      lfo.frequency.value = 0.08;
      lfo.connect(depth);
      depth.connect(wf.frequency);
      lfo.connect(amp);
      amp.connect(wg.gain);
      src.connect(wf);
      wf.connect(wg);
      wg.connect(master);
      lfo.start();
    } else if (type === 'fire') {
      var bed = gain(0.7), fl = filter('lowpass', 320);
      src.connect(fl);
      fl.connect(bed);
      bed.connect(master);
      crackle(bed);
    } else {
      var bl = filter('lowpass', 400);
      src.connect(bl);
      bl.connect(master);
    }
    src.start();
  }

  function name(type) {
    return type === 'rain' ? tr('Rain') : type === 'fire' ? tr('Fireplace') : type === 'waves' ? tr('Ocean Waves')
      : type === 'brown' ? tr('Brown Noise') : tr('state|Off');
  }

  return {
    play: play,
    name: name,
    current: function () { return current; },
    next: function () { return TYPES[(TYPES.indexOf(current) + 1) % TYPES.length]; }
  };
})();
