// Welly's page in motion, with GSAP (ScrollTrigger, SplitText) and Lenis, all in assets/vendor (no third-party requests).
// The intro lifts like a curtain, the hero holds while the TV comes upright and fills the screen, the manifesto lights
// word by word, the features run sideways, the sun sets on "Dark by night", hello runs in 29 languages, and the rest
// rises in. Under Reduce Motion, or if a script doesn't load, none of it runs and the page is simply there (site.css).
(function () {
  'use strict';
  var html = document.documentElement;
  if (!html.classList.contains('js') || !window.gsap || !window.ScrollTrigger || !window.SplitText) return;

  var gsap = window.gsap, ScrollTrigger = window.ScrollTrigger, SplitText = window.SplitText;
  gsap.registerPlugin(ScrollTrigger, SplitText);
  html.classList.add('motion');
  ScrollTrigger.config({ ignoreMobileResize: true });

  var $ = function (s, root) { return (root || document).querySelector(s); };
  var $$ = function (s, root) { return Array.prototype.slice.call((root || document).querySelectorAll(s)); };
  var fine = matchMedia('(hover: hover) and (pointer: fine)').matches;

  // Smooth scrolling for wheels and trackpads (touch keeps the phone's own), driven by GSAP's clock so pins never lag.
  var lenis = window.Lenis ? new window.Lenis({ lerp: 0.085, anchors: { offset: -56 } }) : null;
  if (lenis) {
    lenis.on('scroll', ScrollTrigger.update);
    gsap.ticker.add(function (t) { lenis.raf(t * 1000); });
    gsap.ticker.lagSmoothing(0);
  }

  // ---- The intro ------------------------------------------------------------------------------------------------
  var heroTitle = SplitText.create('.hero-title', { type: 'chars', charsClass: 'ch', mask: 'chars' });
  var heroLede = SplitText.create('.lede', { type: 'lines', linesClass: 'split-line', mask: 'lines' });
  var loaderWord = SplitText.create('.loader-word', { type: 'chars', charsClass: 'ch' });

  var again = false;
  try { again = !!sessionStorage.getItem('welly-intro'); sessionStorage.setItem('welly-intro', '1'); } catch (e) {}

  if (lenis) lenis.stop();
  gsap.set(heroTitle.chars, { yPercent: 118, rotate: 10 });
  gsap.set(heroLede.lines, { yPercent: 105 });
  gsap.set(['.hero-icon', '.ctas', '.fine', '.scroll-hint'], { opacity: 0 });
  gsap.set('.tv-stage', { y: 260, opacity: 0 });
  gsap.set('.aurora i', { opacity: 0 });

  var intro = gsap.timeline({ defaults: { ease: 'expo.out' }, onComplete: function () { if (lenis) lenis.start(); } });
  intro
    .from('.loader img', { scale: 0.3, rotate: -25, opacity: 0, duration: 1.1, ease: 'back.out(1.8)' })
    .from(loaderWord.chars, { yPercent: 120, duration: 0.9, stagger: 0.05 }, 0.15)
    .to('.loader-bar i', { scaleX: 1, duration: 1.05, ease: 'power2.inOut' }, 0.1)
    .to('.loader-in', { scale: 0.92, opacity: 0, duration: 0.5, ease: 'power2.in' }, 1.25)
    .to('.loader-cols:not(.glow) i', { yPercent: -100, duration: 0.95, ease: 'expo.inOut', stagger: { each: 0.05, from: 'center' } }, 1.3)
    .to('.loader-cols.glow i', { yPercent: -100, duration: 0.95, ease: 'expo.inOut', stagger: { each: 0.05, from: 'center' } }, 1.48)
    .set('.loader', { display: 'none' })
    .add('hero', 1.95)
    .to('.aurora i', { opacity: 1, duration: 2, stagger: 0.2, ease: 'power2.out' }, 'hero-=0.4')
    .fromTo('.hero-icon', { scale: 0.2, rotate: -30, opacity: 0 }, { scale: 1, rotate: 0, opacity: 1, duration: 1.2, ease: 'back.out(1.7)' }, 'hero-=0.3')
    .to(heroTitle.chars, { yPercent: 0, rotate: 0, duration: 1.3, stagger: 0.06 }, 'hero-=0.2')
    .to(heroLede.lines, { yPercent: 0, duration: 1.1, stagger: 0.1 }, 'hero+=0.15')
    .fromTo(['.ctas', '.fine'], { y: 24 }, { y: 0, opacity: 1, duration: 1, stagger: 0.1 }, 'hero+=0.35')
    .to('.tv-stage', { y: 0, opacity: 1, duration: 1.6 }, 'hero+=0.2')
    .to('.scroll-hint', { opacity: 0.7, duration: 1 }, 'hero+=1');
  if (again) intro.timeScale(2.4);

  // ---- The hero: held while the TV comes upright, rises and fills the screen ------------------------------------
  var stage = $('.tv-stage'), tv = $('.tv'), bezel = $('.bezel'), screen = $('.bezel img');
  function coverScale() {
    var w = screen.offsetWidth, h = screen.offsetHeight;
    // Landscape: the picture fills the window. Portrait: it fills the width, so the whole home screen still reads.
    return innerWidth > innerHeight ? Math.max(innerWidth / w, innerHeight / h) * 1.03 : (innerWidth / w) * 1.02;
  }
  function centerY() {
    var s = coverScale(), tvH = tv.offsetHeight, bezH = bezel.offsetHeight;
    // Scaled about the TV's middle, the screen's middle sits (tvH - bezH) / 2 * s above it: land that on the window's.
    return innerHeight / 2 - (stage.offsetTop + tvH / 2) + (tvH / 2 - bezH / 2) * s;
  }
  gsap.set(tv, { rotateX: 34, transformOrigin: '50% 50%' });
  var heroBits = heroTitle.masks && heroTitle.masks.length ? heroTitle.masks : heroTitle.chars;
  gsap.set(heroBits, { transformPerspective: 700 });
  gsap.timeline({
    scrollTrigger: { trigger: '.hero', start: 'top top', end: '+=170%', pin: true, scrub: 1, invalidateOnRefresh: true }
  })
    .fromTo(['.hero-icon', '.lede', '.ctas', '.fine'], { y: 0, opacity: 1, filter: 'blur(0px)' },
      { y: -90, opacity: 0, filter: 'blur(12px)', ease: 'power1.in', duration: 0.3, stagger: 0.03, immediateRender: false }, 0)
    .to(heroBits, {
      x: function (i) { return (i - (heroBits.length - 1) / 2) * innerWidth * 0.09 + gsap.utils.random(-120, 120); },
      y: function () { return gsap.utils.random(-innerHeight * 0.5, -innerHeight * 0.1); },
      z: function () { return gsap.utils.random(150, 650); },
      rotationX: function () { return gsap.utils.random(-200, 200); },
      rotationY: function () { return gsap.utils.random(-160, 160); },
      rotationZ: function () { return gsap.utils.random(-70, 70); },
      opacity: 0, ease: 'power2.in', duration: 0.45, stagger: { each: 0.015, from: 'center' }
    }, 0.02)
    .fromTo('.scroll-hint', { opacity: 0.7 }, { opacity: 0, duration: 0.08, immediateRender: false }, 0)
    .to('.aurora', { scale: 1.5, opacity: 0, ease: 'none', duration: 0.6 }, 0)
    .to(tv, { rotateX: 0, ease: 'power2.out', duration: 0.55 }, 0)
    .to(tv, { y: centerY, scale: coverScale, ease: 'power2.inOut', duration: 1 }, 0)
    .to('.stand', { opacity: 0, duration: 0.25 }, 0.45)
    .to(bezel, { '--glare': 1, duration: 0.35, ease: 'none' }, 0.1)
    .to(bezel, { '--glare': 0, duration: 0.4, ease: 'none' }, 0.6)
    .to(bezel, { borderRadius: 0, duration: 0.3 }, 0.7);

  // ---- The manifesto: held, lit one word at a time ---------------------------------------------------------------
  var manifesto = SplitText.create('.manifesto-text', { type: 'words', wordsClass: 'w' });
  gsap.fromTo(manifesto.words, { opacity: 0.14, y: 18, filter: 'blur(6px)' }, {
    opacity: 1, y: 0, filter: 'blur(0px)', ease: 'none', stagger: 0.1,
    scrollTrigger: { trigger: '.manifesto', start: 'top top', end: '+=140%', pin: true, scrub: 0.6 }
  });

  // A heading's lines rise out of their masks; `scroll` adds the reel's sideways run when it's inside it.
  function riseLines(el, trigger) {
    SplitText.create(el, {
      type: 'lines', linesClass: 'split-line', mask: 'lines', autoSplit: true,
      onSplit: function (self) {
        return gsap.from(self.lines, { yPercent: 108, duration: 1.2, ease: 'expo.out', stagger: 0.09, scrollTrigger: trigger(el) });
      }
    });
  }
  function rise(targets, trigger, extra) {
    return gsap.from(targets, Object.assign({ y: 50, opacity: 0, duration: 1.1, ease: 'expo.out', stagger: 0.08, scrollTrigger: trigger }, extra));
  }

  // ---- The features: a sideways reel on wide screens, a stack that rises in on narrow ones ------------------------
  var mm = gsap.matchMedia();
  mm.add('(min-width: 861px)', function () {
    var track = $('.reel-track'), panels = $$('.panel'), bar = $('.reel-bar i'), count = $('.reel-count b');
    var dist = function () { return track.scrollWidth - innerWidth; };
    var run = gsap.to(track, {
      x: function () { return -dist(); }, ease: 'none',
      scrollTrigger: {
        trigger: '.reel', start: 'top top', end: function () { return '+=' + dist(); }, pin: true, scrub: 1, invalidateOnRefresh: true,
        onEnter: function () { scramble($('.eyebrow'), 0.9); },
        onUpdate: function (self) {
          gsap.set(bar, { scaleX: self.progress });
          count.textContent = '0' + (Math.round(self.progress * (panels.length - 1)) + 1);
        }
      }
    });
    panels.forEach(function (p, i) {
      var shot = $('.shot', p), img = $('.shot img', p);
      // Inside the frame, the picture drifts against the run: a window onto a moving scene.
      gsap.fromTo(img, { xPercent: -7 }, { xPercent: 7, ease: 'none',
        scrollTrigger: { trigger: p, containerAnimation: run, start: 'left right', end: 'right left', scrub: true } });
      if (i === 0) {
        var first = { trigger: '.reel', start: 'top 70%' };
        riseLines($('h2', p), function () { return first; });
        rise([$('.num', p), $('p', p)], first);
        gsap.from(shot, { scale: 0.8, rotateY: -16, transformPerspective: 1400, opacity: 0, duration: 1.6, ease: 'expo.out', scrollTrigger: first });
        return;
      }
      var side = { trigger: p, containerAnimation: run, start: 'left 65%', toggleActions: 'play none none reverse' };
      riseLines($('h2', p), function () { return side; });
      rise($('p', p), side, { delay: 0.15 });
      gsap.from($('.num', p), { xPercent: 80, opacity: 0, ease: 'none',
        scrollTrigger: { trigger: p, containerAnimation: run, start: 'left right', end: 'left 35%', scrub: true } });
      gsap.fromTo(shot, { rotateY: -24, scale: 0.82, transformPerspective: 1400, clipPath: 'inset(16% 34% 16% 0% round 18px)' },
        { rotateY: 0, scale: 1, clipPath: 'inset(0% 0% 0% 0% round 18px)', ease: 'none',
        scrollTrigger: { trigger: p, containerAnimation: run, start: 'left right', end: 'left 20%', scrub: true } });
    });
  });
  mm.add('(max-width: 860px)', function () {
    $$('.panel').forEach(function (p) {
      var at = { trigger: p, start: 'top 78%' };
      riseLines($('h2', p), function () { return at; });
      rise([$('.num', p), $('p', p)], at);
      gsap.from($('.shot', p), { y: 80, scale: 0.9, opacity: 0, duration: 1.3, ease: 'expo.out', scrollTrigger: { trigger: $('.shot', p), start: 'top 90%' } });
    });
  });

  // ---- Light by day, dark by night: the sun sets as the scene holds ----------------------------------------------
  var nightTitle = SplitText.create('.night-title', { type: 'chars,words', charsClass: 'ch' });
  var ink = getComputedStyle(html).getPropertyValue('--ink').trim() || '#1d1d1f';
  gsap.from(nightTitle.chars, {
    yPercent: 60, opacity: 0, rotateX: -80, transformOrigin: '50% 100%', stagger: 0.02, ease: 'power2.out',
    scrollTrigger: { trigger: '.night-scene', start: 'top 75%', end: 'top 10%', scrub: 1 }
  });
  gsap.timeline({ scrollTrigger: { trigger: '.night-scene', start: 'top top', end: '+=130%', pin: true, scrub: 1 } })
    .fromTo('.sun', { yPercent: -20 }, { yPercent: 260, scale: 1.3, ease: 'power1.in', duration: 1 }, 0)
    .to('.sky', { opacity: 0, ease: 'power1.inOut', duration: 0.8 }, 0.15)
    .to(['.stars', '.starfield'], { opacity: 0.9, duration: 0.4 }, 0.55)
    .fromTo('.night-title', { color: ink }, { color: '#f5f5f7', ease: 'none', duration: 0.6 }, 0.1)
    .from('.night .copy p', { y: 30, opacity: 0, duration: 0.3 }, 0.55);
  var pair = $$('.pair .shot');
  gsap.fromTo(pair[0], { xPercent: -45, rotateY: 40, opacity: 0 }, { xPercent: 0, rotateY: 0, opacity: 1, ease: 'power2.out',
    scrollTrigger: { trigger: '.pair', start: 'top 95%', end: 'top 35%', scrub: 1 } });
  gsap.fromTo(pair[1], { xPercent: 45, rotateY: -40, opacity: 0 }, { xPercent: 0, rotateY: 0, opacity: 1, ease: 'power2.out',
    scrollTrigger: { trigger: '.pair', start: 'top 95%', end: 'top 35%', scrub: 1 } });

  // ---- Hello: two belts that run forever, faster and leaning while you scroll ------------------------------------
  var belts = $$('.hello .row').map(function (row, i) {
    row.appendChild($('.belt', row).cloneNode(true));
    var b = $$('.belt', row);
    return i % 2 ? gsap.fromTo(b, { xPercent: -100 }, { xPercent: 0, duration: 40, ease: 'none', repeat: -1 })
                 : gsap.to(b, { xPercent: -100, duration: 34, ease: 'none', repeat: -1 });
  });
  var lean = gsap.quickTo('.hello .row', 'skewX', { duration: 0.5, ease: 'power3' });
  ScrollTrigger.create({
    trigger: '.hello', start: 'top bottom', end: 'bottom top',
    onUpdate: function (self) {
      var v = self.getVelocity(), boost = 1 + Math.min(Math.abs(v) / 250, 7);
      belts.forEach(function (t) { gsap.to(t, { timeScale: boost, duration: 0.2, overwrite: true }); gsap.to(t, { timeScale: 1, duration: 1.2, delay: 0.25 }); });
      lean(gsap.utils.clamp(-14, 14, -v / 120));
      clearTimeout(self.rest); self.rest = setTimeout(function () { lean(0); }, 120);
    }
  });
  rise('.hello-line', { trigger: '.hello-line', start: 'top 90%' });

  // ---- The bento, install, promises: they rise in, flipping up from below ----------------------------------------
  $$('.grid-wrap h2.split, .install h2.split').forEach(function (h) { riseLines(h, function () { return { trigger: h, start: 'top 85%' }; }); });
  function flipIn(selector) {
    gsap.set(selector, { opacity: 0, y: 110, rotateX: -32, transformOrigin: '50% 0%' });
    ScrollTrigger.batch(selector, {
      start: 'top 92%', once: true,
      onEnter: function (els) { gsap.to(els, { opacity: 1, y: 0, rotateX: 0, duration: 1.4, ease: 'expo.out', stagger: 0.1 }); }
    });
  }
  flipIn('.tile');
  flipIn('.install .card');
  $$('.reveal').forEach(function (el) {
    gsap.to(el, { opacity: 1, y: 0, duration: 1.2, ease: 'expo.out', scrollTrigger: { trigger: el, start: 'top 90%' } });
  });

  // ---- The night sky: a starfield that drifts toward you, warps when you scroll fast, and throws shooting stars ---
  var sky = $('.starfield'), sctx = sky.getContext('2d'), stars = [], meteors = [], skyOn = false, warp = 0, nextMeteor = 0, sw = 0, sh = 0, dpr = 1;
  function seedStar(st, far) { st.x = gsap.utils.random(-1, 1); st.y = gsap.utils.random(-1, 1); st.z = far ? 1 : gsap.utils.random(0.05, 1); st.t = Math.random() * 6.3; return st; }
  function sizeSky() {
    dpr = Math.min(devicePixelRatio || 1, 2); sw = sky.offsetWidth; sh = sky.offsetHeight;
    sky.width = sw * dpr; sky.height = sh * dpr;
    if (!stars.length) for (var i = 0; i < 320; i++) stars.push(seedStar({}, false));
  }
  function drawSky(time) {
    if (!skyOn) return;
    sctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    sctx.clearRect(0, 0, sw, sh);
    var cx = sw / 2, cy = sh / 2, speed = 0.0007 + warp * 0.03;
    stars.forEach(function (st) {
      var oz = st.z; st.z -= speed;
      if (st.z <= 0.02) { seedStar(st, true); return; }
      var px = cx + (st.x / st.z) * cx, py = cy + (st.y / st.z) * cy;
      if (px < 0 || px > sw || py < 0 || py > sh) { seedStar(st, true); return; }
      var a = (1 - st.z) * (0.55 + 0.45 * Math.sin(time * 0.002 + st.t)), r = (1 - st.z) * 2.2;
      if (warp > 0.04) {   // a streak from where it was
        sctx.strokeStyle = 'rgba(220,255,245,' + a + ')'; sctx.lineWidth = r;
        sctx.beginPath(); sctx.moveTo(cx + (st.x / oz) * cx, cy + (st.y / oz) * cy); sctx.lineTo(px, py); sctx.stroke();
      } else {
        sctx.fillStyle = 'rgba(255,255,255,' + a + ')'; sctx.beginPath(); sctx.arc(px, py, r, 0, 6.283); sctx.fill();
      }
    });
    if (time > nextMeteor) {
      meteors.push({ x: Math.random() * sw * 0.8, y: Math.random() * sh * 0.4, vx: 9 + Math.random() * 6, vy: 4 + Math.random() * 3, life: 1 });
      nextMeteor = time + 900 + Math.random() * 2200;
    }
    meteors = meteors.filter(function (m) {
      m.x += m.vx; m.y += m.vy; m.life -= 0.016;
      var g = sctx.createLinearGradient(m.x, m.y, m.x - m.vx * 14, m.y - m.vy * 14);
      g.addColorStop(0, 'rgba(255,255,255,' + m.life + ')'); g.addColorStop(1, 'rgba(94,224,194,0)');
      sctx.strokeStyle = g; sctx.lineWidth = 2; sctx.beginPath(); sctx.moveTo(m.x, m.y); sctx.lineTo(m.x - m.vx * 14, m.y - m.vy * 14); sctx.stroke();
      return m.life > 0;
    });
    requestAnimationFrame(drawSky);
  }
  sizeSky();
  addEventListener('resize', sizeSky);
  ScrollTrigger.create({ trigger: '.night', start: 'top bottom', end: 'bottom top',
    onToggle: function (self) { skyOn = self.isActive; if (skyOn) requestAnimationFrame(drawSky); } });

  // ---- By the numbers: each digit spins like an odometer and lands -----------------------------------------------
  $$('.odo').forEach(function (odo, n) {
    var to = odo.getAttribute('data-to');
    odo.setAttribute('aria-label', to);
    odo.textContent = '';
    to.split('').forEach(function (d, k) {
      var col = document.createElement('span'), reel = document.createElement('span');
      col.className = 'odo-col'; reel.className = 'odo-reel'; col.setAttribute('aria-hidden', 'true');
      for (var i = 0; i < 30; i++) { var g = document.createElement('i'); g.textContent = i % 10; reel.appendChild(g); }
      col.appendChild(reel); odo.appendChild(col);
      gsap.fromTo(reel, { yPercent: 0 }, { yPercent: -((20 + +d) / 30) * 100, duration: 2.4 + k * 0.4, ease: 'expo.out', delay: n * 0.12,
        scrollTrigger: { trigger: '.stats', start: 'top 80%', toggleActions: 'play none none reset' } });
    });
  });
  rise('.stat p', { trigger: '.stats', start: 'top 80%' }, { delay: 0.5 });

  // ---- The footer: Welly, enormous, rising letter by letter ------------------------------------------------------
  var mega = SplitText.create('.mega', { type: 'chars', charsClass: 'ch', mask: 'chars' });
  gsap.from(mega.chars, { yPercent: 100, ease: 'power3.out', stagger: 0.06,
    scrollTrigger: { trigger: '.foot', start: 'top 85%', end: 'bottom bottom', scrub: 1 } });

  // ---- All the way through: the reading line and the nav that steps aside ----------------------------------------
  gsap.to('.progress', { scaleX: 1, ease: 'none', scrollTrigger: { start: 0, end: 'max', scrub: 0.3 } });
  var nav = $('.nav');
  ScrollTrigger.create({
    start: 0, end: 'max',
    onUpdate: function (self) { nav.classList.toggle('away', self.scroll() > 120 && self.direction === 1); vel = self.getVelocity(); }
  });
  var vel = 0, felt = 0, leaning = ['.grid', '.cards', '.pair', '.stats', '.promise'], lastSkew = 0;
  gsap.ticker.add(function () {
    felt += (vel - felt) * 0.12; vel *= 0.88;
    var k = gsap.utils.clamp(-1, 1, felt / 3500), skew = Math.round(k * -60) / 10;
    if (skew !== lastSkew) { gsap.set(leaning, { skewY: skew }); lastSkew = skew; }
    html.style.setProperty('--split', (Math.abs(k) * 7).toFixed(1));
    html.classList.toggle('fast', Math.abs(k) > 0.1);
    warp = Math.abs(k);
  });

  // ---- Text that decodes itself, letters first scrambled ------------------------------------------------------
  var GLYPHS = 'ABCDEFGHJKLMNPQRSTUVWXYZ0123456789#%&*+=/?';
  function scramble(el, secs) {
    if (!el) return;
    var final = el.getAttribute('data-text') || el.textContent;
    el.setAttribute('data-text', final);
    if (el.tagName === 'A' && !el.hasAttribute('aria-label')) el.setAttribute('aria-label', final);
    var start = performance.now();
    cancelAnimationFrame(el._scramble);
    (function tick(now) {
      var p = Math.min(1, (now - start) / (secs * 1000)), n = Math.floor(p * final.length), out = final.slice(0, n);
      for (var i = n; i < final.length; i++) out += /\s|›/.test(final[i]) ? final[i] : GLYPHS[Math.floor(Math.random() * GLYPHS.length)];
      el.textContent = out;
      if (p < 1) el._scramble = requestAnimationFrame(tick);
    })(start);
  }
  $$('.scramble').forEach(function (el) { el.addEventListener('pointerenter', function () { scramble(el, 0.45); }); });

  // Sparks fly where a button is pressed.
  document.addEventListener('pointerdown', function (e) {
    if (!e.target.closest('.button, .pill, .card, .magnetic')) return;
    for (var i = 0; i < 16; i++) {
      var sp = document.createElement('i'), a = (i / 16) * 6.283 + Math.random() * 0.4, d = 50 + Math.random() * 90;
      sp.className = 'spark'; sp.style.left = e.clientX + 'px'; sp.style.top = e.clientY + 'px';
      document.body.appendChild(sp);
      gsap.to(sp, { x: Math.cos(a) * d, y: Math.sin(a) * d, scale: 0, duration: 0.7 + Math.random() * 0.4, ease: 'power3.out',
        onComplete: sp.remove.bind(sp) });
    }
  });

  // The demo opens through a portal that grows from where you clicked (a plain click; new tabs and windows go as usual).
  $$('a[href="demo/"]').forEach(function (a) {
    a.addEventListener('click', function (e) {
      if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button) return;
      e.preventDefault();
      var r = a.getBoundingClientRect(), x = e.clientX || r.left + r.width / 2, y = e.clientY || r.top + r.height / 2;
      var portal = document.createElement('div');
      portal.className = 'portal'; portal.innerHTML = '<img src="assets/icon-512.png" alt="">';
      document.body.appendChild(portal);
      gsap.timeline({ onComplete: function () { location.href = a.href; } })
        .fromTo(portal, { clipPath: 'circle(0% at ' + x + 'px ' + y + 'px)' }, { clipPath: 'circle(150% at ' + x + 'px ' + y + 'px)', duration: 0.9, ease: 'expo.inOut' })
        .fromTo($('img', portal), { scale: 0, rotate: -40 }, { scale: 1, rotate: 0, duration: 0.6, ease: 'back.out(2)' }, 0.35)
        .to($('img', portal), { scale: 14, opacity: 0, duration: 0.5, ease: 'expo.in' }, 0.95);
    });
  });
  addEventListener('pageshow', function (e) { if (e.persisted) $$('.portal').forEach(function (p) { p.remove(); }); });

  // ---- The pointer (mouse and trackpad only): a trailing ring, magnetic buttons, tilting cards, a living aurora --
  if (fine) {
    var ring = $('.cursor');
    var cx = gsap.quickTo(ring, 'x', { duration: 0.45, ease: 'power3' }), cy = gsap.quickTo(ring, 'y', { duration: 0.45, ease: 'power3' });
    var ax = gsap.quickTo('.aurora', 'x', { duration: 2, ease: 'power2' }), ay = gsap.quickTo('.aurora', 'y', { duration: 2, ease: 'power2' });
    var sx = gsap.quickTo(stage, 'rotateY', { duration: 1.2, ease: 'power2' });
    gsap.set(stage, { transformPerspective: 1600 });
    var dot = $('span', ring), label = $('b', ring), px = 0, py = 0;
    var stretch = gsap.quickTo(dot, 'scaleX', { duration: 0.3, ease: 'power3' }), squash = gsap.quickTo(dot, 'scaleY', { duration: 0.3, ease: 'power3' });
    var hero = { on: true }, foot = { on: false };
    ScrollTrigger.create({ trigger: '.hero', start: 'top top', end: 'bottom 40%', onToggle: function (s) { hero.on = s.isActive; } });
    ScrollTrigger.create({ trigger: '.foot', start: 'top bottom', end: 'bottom top', onToggle: function (s) { foot.on = s.isActive; } });
    // Letters near the pointer go thin, as if it pressed them; they fill out again as it leaves (variable font weight).
    function weightField(chars, heavy, light, reach) {
      var set = chars.map(function (c) { return gsap.quickTo(c, 'fontWeight', { duration: 0.5, ease: 'power2' }); });
      return function (x, y) {
        chars.forEach(function (c, i) {
          var r = c.getBoundingClientRect(), d = Math.hypot(x - r.left - r.width / 2, y - r.top - r.height / 2);
          set[i](Math.round(heavy - (heavy - light) * Math.max(0, 1 - d / reach)));
        });
      };
    }
    var heroWeight = weightField(heroTitle.chars, 800, 200, 260), footWeight = weightField(mega.chars, 800, 150, 420);
    addEventListener('pointermove', function (e) {
      cx(e.clientX); cy(e.clientY);
      var dx = e.clientX - px, dy = e.clientY - py, sp = Math.min(Math.hypot(dx, dy) / 40, 0.9);
      px = e.clientX; py = e.clientY;
      gsap.set(dot, { rotation: Math.atan2(dy, dx) * 57.3 });
      stretch(1 + sp); squash(1 - sp * 0.4);
      clearTimeout(dot._rest); dot._rest = setTimeout(function () { stretch(1); squash(1); }, 60);
      if (hero.on && scrollY < innerHeight * 0.3) heroWeight(e.clientX, e.clientY);
      if (foot.on) footWeight(e.clientX, e.clientY);
      var nx = e.clientX / innerWidth - 0.5, ny = e.clientY / innerHeight - 0.5;
      ax(nx * 80); ay(ny * 60);
      if (scrollY < innerHeight) sx(nx * 7);
    }, { passive: true });
    document.addEventListener('pointerover', function (e) {
      var named = e.target.closest('[data-cursor]');
      if (named) label.textContent = named.getAttribute('data-cursor');
      ring.classList.toggle('label', !!named);
      ring.classList.toggle('on', !named && !!e.target.closest('a, button, .tilt'));
    });
    document.addEventListener('mouseleave', function () { gsap.to(ring, { opacity: 0, duration: 0.3 }); });
    document.addEventListener('mouseenter', function () { gsap.to(ring, { opacity: 1, duration: 0.3 }); });

    $$('.magnetic').forEach(function (el) {
      var mx = gsap.quickTo(el, 'x', { duration: 0.5, ease: 'power3' }), my = gsap.quickTo(el, 'y', { duration: 0.5, ease: 'power3' });
      el.addEventListener('pointermove', function (e) {
        var r = el.getBoundingClientRect();
        mx((e.clientX - r.left - r.width / 2) * 0.35); my((e.clientY - r.top - r.height / 2) * 0.45);
      });
      el.addEventListener('pointerleave', function () { gsap.to(el, { x: 0, y: 0, duration: 1, ease: 'elastic.out(1, 0.35)' }); });
    });

    $$('.tilt').forEach(function (el) {
      var rx = gsap.quickTo(el, 'rotateX', { duration: 0.6, ease: 'power3' }), ry = gsap.quickTo(el, 'rotateY', { duration: 0.6, ease: 'power3' });
      gsap.set(el, { transformPerspective: 900 });
      el.addEventListener('pointermove', function (e) {
        var r = el.getBoundingClientRect(), px = (e.clientX - r.left) / r.width, py = (e.clientY - r.top) / r.height;
        rx((0.5 - py) * 10); ry((px - 0.5) * 12);
        el.style.setProperty('--mx', px * 100 + '%'); el.style.setProperty('--my', py * 100 + '%');
      });
      el.addEventListener('pointerleave', function () { rx(0); ry(0); });
    });
  }

  // Lines split before the web font arrived would break in odd places: measure again once it's in.
  if (document.fonts && document.fonts.ready) document.fonts.ready.then(function () { ScrollTrigger.refresh(); });
  addEventListener('load', function () { ScrollTrigger.refresh(); });
})();
