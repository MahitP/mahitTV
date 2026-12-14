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
  gsap.set('.loader', { clipPath: 'inset(0% 0% 0% 0%)' });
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
    .to('.loader', { clipPath: 'inset(0% 0% 100% 0%)', duration: 1.1, ease: 'expo.inOut' }, 1.3)
    .set('.loader', { display: 'none' })
    .add('hero', 1.75)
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
  gsap.timeline({
    scrollTrigger: { trigger: '.hero', start: 'top top', end: '+=170%', pin: true, scrub: 1, invalidateOnRefresh: true }
  })
    .to('.hero-copy', { yPercent: -35, scale: 0.9, opacity: 0, filter: 'blur(14px)', ease: 'power1.in', duration: 0.38 }, 0)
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
  gsap.to(manifesto.words, {
    opacity: 1, ease: 'none', stagger: 0.1,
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
      gsap.fromTo(shot, { rotateY: -24, scale: 0.82, transformPerspective: 1400 }, { rotateY: 0, scale: 1, ease: 'none',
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
    .to('.stars', { opacity: 0.9, duration: 0.4 }, 0.55)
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

  // ---- The footer: Welly, enormous, rising letter by letter ------------------------------------------------------
  var mega = SplitText.create('.mega', { type: 'chars', charsClass: 'ch', mask: 'chars' });
  gsap.from(mega.chars, { yPercent: 100, ease: 'power3.out', stagger: 0.06,
    scrollTrigger: { trigger: '.foot', start: 'top 85%', end: 'bottom bottom', scrub: 1 } });

  // ---- All the way through: the reading line and the nav that steps aside ----------------------------------------
  gsap.to('.progress', { scaleX: 1, ease: 'none', scrollTrigger: { start: 0, end: 'max', scrub: 0.3 } });
  var nav = $('.nav');
  ScrollTrigger.create({
    start: 0, end: 'max',
    onUpdate: function (self) { nav.classList.toggle('away', self.scroll() > 120 && self.direction === 1); }
  });

  // ---- The pointer (mouse and trackpad only): a trailing ring, magnetic buttons, tilting cards, a living aurora --
  if (fine) {
    var ring = $('.cursor');
    var cx = gsap.quickTo(ring, 'x', { duration: 0.45, ease: 'power3' }), cy = gsap.quickTo(ring, 'y', { duration: 0.45, ease: 'power3' });
    var ax = gsap.quickTo('.aurora', 'x', { duration: 2, ease: 'power2' }), ay = gsap.quickTo('.aurora', 'y', { duration: 2, ease: 'power2' });
    var sx = gsap.quickTo(stage, 'rotateY', { duration: 1.2, ease: 'power2' });
    gsap.set(stage, { transformPerspective: 1600 });
    addEventListener('pointermove', function (e) {
      cx(e.clientX); cy(e.clientY);
      var nx = e.clientX / innerWidth - 0.5, ny = e.clientY / innerHeight - 0.5;
      ax(nx * 80); ay(ny * 60);
      if (scrollY < innerHeight) sx(nx * 7);
    }, { passive: true });
    document.addEventListener('pointerover', function (e) { ring.classList.toggle('on', !!e.target.closest('a, button, .tilt')); });
    addEventListener('pointerdown', function () { ring.classList.add('down'); });
    addEventListener('pointerup', function () { ring.classList.remove('down'); });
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
