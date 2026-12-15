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
  var NOTES = [523.25, 587.33, 659.25, 783.99, 880, 1046.5, 1174.66, 1318.51];   // C major pentatonic and up, as Welly's Dock ticks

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

  var intro = gsap.timeline({ defaults: { ease: 'expo.out' } });
  intro
    .from('.loader img', { scale: 0.3, rotate: -25, opacity: 0, duration: 1.1, ease: 'back.out(1.8)' })
    .from(loaderWord.chars, { yPercent: 120, duration: 0.9, stagger: 0.05 }, 0.15)
    .to('.loader-bar i', { scaleX: 1, duration: 1.05, ease: 'power2.inOut' }, 0.1)
    .to('.loader-in', { scale: 0.92, opacity: 0, duration: 0.5, ease: 'power2.in' }, 1.25)
    .to('.loader-cols:not(.glow) i', { yPercent: -100, duration: 0.95, ease: 'expo.inOut', stagger: { each: 0.05, from: 'center' } }, 1.3)
    .to('.loader-cols.glow i', { yPercent: -100, duration: 0.95, ease: 'expo.inOut', stagger: { each: 0.05, from: 'center' } }, 1.48)
    .set('.loader', { display: 'none' })
    .call(function () { if (lenis) lenis.start(); }, null, 1.95)   // scroll is free the moment the curtain is up
    .add('hero', 1.95)
    .to('.aurora i', { opacity: 1, duration: 2, stagger: 0.2, ease: 'power2.out' }, 'hero-=0.4')
    .fromTo('.hero-icon', { scale: 0.2, rotate: -30, opacity: 0 }, { scale: 1, rotate: 0, opacity: 1, duration: 1.2, ease: 'back.out(1.7)' }, 'hero-=0.3')
    .to(heroTitle.chars, { yPercent: 0, rotate: 0, duration: 1.3, stagger: 0.06 }, 'hero-=0.2')
    .to(heroLede.lines, { yPercent: 0, duration: 1.1, stagger: 0.1 }, 'hero+=0.15')
    .fromTo(['.ctas', '.fine'], { y: 24 }, { y: 0, opacity: 1, duration: 1, stagger: 0.1 }, 'hero+=0.35')
    .to('.tv-stage', { y: 0, opacity: 1, duration: 1.6 }, 'hero+=0.2')
    .to('.scroll-hint', { opacity: 0.7, duration: 1 }, 'hero+=1');
  // The TV's screen comes on like an old tube: a dot, a line, a flash, a flicker, then the picture.
  var tube = $('.bezel img');
  gsap.set(tube, { scaleX: 0.015, scaleY: 0.004, filter: 'brightness(6)', transformOrigin: '50% 50%' });
  intro
    .to(tube, { scaleX: 1, duration: 0.22, ease: 'power3.out', onStart: function () { tone(1318.5, 0.25, 0.03, 'triangle'); } }, 'hero+=1.05')
    .to(tube, { scaleY: 1, duration: 0.45, ease: 'expo.out' }, 'hero+=1.27')
    .fromTo(tube, { opacity: 0.35 }, { opacity: 1, duration: 0.05, repeat: 4, yoyo: true, ease: 'none' }, 'hero+=1.3')
    .to(tube, { filter: 'brightness(1)', duration: 0.8, ease: 'power2.out', clearProps: 'filter' }, 'hero+=1.35');
  intro.timeScale(again ? 4 : 1.8);   // first visit: the curtain is up in about a second; again: a blink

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
    .to(['.aurora', '.liquid'], { scale: 1.5, opacity: 0, ease: 'none', duration: 0.6 }, 0)
    .to(tv, { rotateX: 0, ease: 'power2.out', duration: 0.55 }, 0)
    .to(tv, { y: centerY, scale: coverScale, ease: 'power2.inOut', duration: 1 }, 0)
    .to('.stand', { opacity: 0, duration: 0.25 }, 0.45)
    .to(bezel, { '--glare': 1, duration: 0.35, ease: 'none' }, 0.1)
    .to(bezel, { '--glare': 0, duration: 0.4, ease: 'none' }, 0.6)
    .to(bezel, { borderRadius: 0, duration: 0.3 }, 0.7);

  // ---- The hero's liquid: domain-warped noise in WebGL, bent around the pointer -------------------------------------
  var liquid = $('.liquid'), gl = null, glu = {}, mouse = [0.5, 0.6], aim = [0.5, 0.6], pointerSeen = false;
  try { gl = liquid.getContext('webgl', { antialias: false, alpha: false, powerPreference: 'low-power' }); } catch (e) {}
  if (gl) {
    var vs = 'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}';
    var fs = [
      'precision mediump float;uniform vec2 r;uniform float t;uniform vec2 m;uniform float dark;',
      'float h(vec2 p){return fract(sin(dot(p,vec2(127.1,311.7)))*43758.5453);}',
      'float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.-2.*f);',
      ' return mix(mix(h(i),h(i+vec2(1.,0.)),f.x),mix(h(i+vec2(0.,1.)),h(i+1.),f.x),f.y);}',
      'float fbm(vec2 p){float v=0.,a=.5;for(int i=0;i<4;i++){v+=a*n(p);p=p*2.03+vec2(1.7,9.2);a*=.5;}return v;}',
      'void main(){vec2 asp=vec2(r.x/r.y,1.);vec2 p=gl_FragCoord.xy/r*asp*1.7;vec2 mm=m*asp*1.7;',
      ' float d=length(p-mm);p+=(p-mm)*.45*exp(-d*d*2.5);',
      ' vec2 q=vec2(fbm(p+t*.05),fbm(p+vec2(5.2,1.3)-t*.04));',
      ' vec2 w=vec2(fbm(p+3.5*q+vec2(1.7,9.2)+t*.07),fbm(p+3.5*q+vec2(8.3,2.8)-t*.05));',
      ' float f=fbm(p+3.5*w);',
      ' vec3 teal=vec3(.30,.86,.73),blue=vec3(.50,.68,1.),peach=vec3(1.,.76,.58),deep=vec3(.05,.32,.30);',
      ' vec3 c=mix(teal,blue,clamp(f*1.7-.35,0.,1.));c=mix(c,peach,clamp(length(q)*1.1-.55,0.,1.)*.85);',
      ' c=mix(c,deep,clamp(w.y*1.4-.6,0.,1.)*dark*.6);',
      ' float a=smoothstep(.25,.85,f)*mix(.62,.85,dark)+.12*exp(-d*d*4.);',
      ' vec3 bg=mix(vec3(1.),vec3(0.),dark);',
      ' gl_FragColor=vec4(mix(bg,c,a),1.);}'
    ].join('\n');
    var prog = gl.createProgram();
    [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]].forEach(function (src) {
      var sh = gl.createShader(src[0]); gl.shaderSource(sh, src[1]); gl.compileShader(sh); gl.attachShader(prog, sh);
    });
    gl.linkProgram(prog);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) gl = null;
  }
  if (gl) {
    html.classList.add('webgl');
    gl.useProgram(prog);
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
    var loc = gl.getAttribLocation(prog, 'p');
    gl.enableVertexAttribArray(loc); gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0);
    ['r', 't', 'm', 'dark'].forEach(function (u) { glu[u] = gl.getUniformLocation(prog, u); });
    var darkQ = matchMedia('(prefers-color-scheme: dark)');
    var sizeLiquid = function () {   // half resolution: the colour is soft, so nobody can tell, and it's 4x cheaper
      liquid.width = Math.max(1, liquid.offsetWidth * 0.34); liquid.height = Math.max(1, liquid.offsetHeight * 0.34);
      gl.viewport(0, 0, liquid.width, liquid.height);
    };
    sizeLiquid(); addEventListener('resize', sizeLiquid);
    addEventListener('pointermove', function (e) {
      if (!fine) return;
      pointerSeen = true; aim = [e.clientX / innerWidth, 1 - e.clientY / innerHeight];
    }, { passive: true });
    var lastFlow = 0;
    (function flow(now) {
      requestAnimationFrame(flow);
      if (scrollY > innerHeight * 2.6 || now - lastFlow < 32) return;   // only while the hero shows, at 30 fps: it moves slowly
      lastFlow = now;
      var t = now / 1000;
      if (!pointerSeen) aim = [0.5 + 0.28 * Math.cos(t * 0.35), 0.55 + 0.18 * Math.sin(t * 0.5)];
      mouse[0] += (aim[0] - mouse[0]) * 0.05; mouse[1] += (aim[1] - mouse[1]) * 0.05;
      gl.uniform2f(glu.r, liquid.width, liquid.height); gl.uniform1f(glu.t, t);
      gl.uniform2f(glu.m, mouse[0], mouse[1]); gl.uniform1f(glu.dark, darkQ.matches ? 1 : 0);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    })(0);
  }

  // ---- The manifesto: held, lit one word at a time ---------------------------------------------------------------
  var manifesto = SplitText.create('.manifesto-text', { type: 'words', wordsClass: 'w' });
  gsap.set('.manifesto-text', { perspective: 900 });
  var mtl = gsap.timeline({ scrollTrigger: { trigger: '.manifesto', start: 'top top', end: '+=170%', pin: true, scrub: 0.6 } });
  mtl.fromTo(manifesto.words, {
    opacity: 0, z: function () { return gsap.utils.random(-900, -250); }, y: function () { return gsap.utils.random(-140, 140); },
    x: function () { return gsap.utils.random(-160, 160); }, rotateX: function () { return gsap.utils.random(-80, 80); },
    rotateY: function () { return gsap.utils.random(-70, 70); }
  }, { opacity: 1, z: 0, x: 0, y: 0, rotateX: 0, rotateY: 0, ease: 'power3.out', stagger: 0.06, duration: 0.6 });
  // The words that matter land, then hop once.
  mtl.fromTo($$('.manifesto-text em .w'), { y: 0 }, { y: -12, ease: 'power2.out', duration: 0.12, stagger: 0.03, yoyo: true, repeat: 1 }, '>-0.1');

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
  // On the compositor, with no layout: the light is the shot's ::after, moved by the Web Animations API.
  function glint(el) {
    if (!el || !el.animate) return;
    try { el.animate({ transform: ['translateX(-130%)', 'translateX(130%)'] }, { duration: 1150, easing: 'cubic-bezier(.2, .7, .2, 1)', pseudoElement: '::after' }); } catch (e) {}
  }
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
      var shot = $('.shot', p);
      if (i === 0) {
        var first = { trigger: '.reel', start: 'top 70%' };
        riseLines($('h2', p), function () { return first; });
        rise([$('.num', p), $('p', p)], first);
        gsap.from(shot, { scale: 0.8, rotateY: -16, transformPerspective: 1400, opacity: 0, duration: 1.6, ease: 'expo.out', scrollTrigger: first,
          onComplete: function () { glint(shot); } });
        return;
      }
      var side = { trigger: p, containerAnimation: run, start: 'left 65%', toggleActions: 'play none none reverse' };
      ScrollTrigger.create({ trigger: p, containerAnimation: run, start: 'left 25%', onEnter: function () { glint(shot); } });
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
      var s = $('.shot', p);
      gsap.from(s, { y: 80, scale: 0.9, opacity: 0, duration: 1.3, ease: 'expo.out', scrollTrigger: { trigger: s, start: 'top 90%' },
        onComplete: function () { glint(s); } });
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

  // ---- Turn it on: the camera dives through the O ---------------------------------------------------------------
  var diveText = $('.dive-text'), diveO = $('.dive-o');
  var diveOrigin = function () { return (diveO.offsetLeft + diveO.offsetWidth / 2) + 'px ' + (diveO.offsetTop + diveO.offsetHeight * 0.5) + 'px'; };
  var pageBg = getComputedStyle(html).getPropertyValue('--bg').trim() || '#fff';
  gsap.timeline({ scrollTrigger: { trigger: '.dive', start: 'top top', end: '+=190%', pin: true, scrub: 1, invalidateOnRefresh: true } })
    .fromTo(diveText, { scale: 0.55, opacity: 0, rotateX: 50, transformPerspective: 900, transformOrigin: diveOrigin },
      { scale: 1, opacity: 1, rotateX: 0, duration: 0.25, ease: 'power2.out' })
    // Only as far as the O's hole needs to fill the screen: a 110× layer stalled the browser for a second.
    .to(diveText, { scale: function () { return Math.min(60, Math.hypot(innerWidth, innerHeight) / (diveO.offsetWidth * 0.4)); },
      duration: 1, ease: 'power4.in', transformOrigin: diveOrigin }, 0.32)
    .to('.dive', { backgroundColor: pageBg, duration: 0.3, ease: 'none' }, 1.0)
    .to(diveText, { color: pageBg, duration: 0.15, ease: 'none' }, 1.15)
    .set(diveText, { autoAlpha: 0 }, 1.32);

  // ---- Inside the TV: a flight through every screen, each one out of the distance and past the camera ---------------
  var flies = $$('.fly'), tunnelTitle = $('.tunnel-title'), GAP = 1150, flight = { p: 0 }, passed = [];
  // The pictures load only as the dive comes near, so the first visit doesn't pay for them.
  ScrollTrigger.create({ trigger: '.tunnel', start: 'top bottom+=150%', once: true, onEnter: function () {
    flies.forEach(function (f) { var img = $('img', f); img.decoding = 'async'; img.src = img.getAttribute('data-src'); });
  } });
  var lanes = flies.map(function (f, i) {
    return { side: i % 2 ? 1 : -1, spread: gsap.utils.random(0.3, 0.42), lift: (i % 3 - 1) * 0.26 + gsap.utils.random(-0.05, 0.05), tilt: gsap.utils.random(-6, 6) };
  });
  var travel = function () { return (flies.length - 1) * GAP + 2600; };
  function fly() {
    var narrow = innerWidth < 861, w = innerWidth, h = innerHeight, d = flight.p * travel();
    flies.forEach(function (f, i) {
      var l = lanes[i], z = -i * GAP - 1400 + d;
      if (z > 950 || z < -7000) { if (f.style.visibility !== 'hidden') f.style.visibility = 'hidden'; return; }
      f.style.visibility = 'visible';
      var x = l.side * l.spread * w * (narrow ? 0.6 : 1), y = l.lift * h * (narrow ? 1.3 : 1);
      // Out of the fog far away, gone just before it would fill the screen.
      var o = Math.min(1, Math.max(0, (z + 5200) / 2000)) * Math.min(1, Math.max(0, (950 - z) / 450));
      f.style.opacity = o.toFixed(3);
      f.style.transform = 'translate(-50%, -50%) translate3d(' + x.toFixed(1) + 'px,' + y.toFixed(1) + 'px,' + z.toFixed(1) + 'px) rotateY(' +
        (-l.side * 18).toFixed(1) + 'deg) rotateZ(' + l.tilt + 'deg)';
      var past = z > 600;
      if (past && !passed[i]) tone(NOTES[(i * 2) % NOTES.length] / 2, 0.35, 0.025, 'sine');
      passed[i] = past;
    });
    // The words hold in the middle while the screens rush by, then the camera goes through them too.
    var p = flight.p, k = p < 0.15 ? p / 0.15 : 1, out = p > 0.82 ? (p - 0.82) / 0.18 : 0;
    tunnelTitle.style.opacity = (k * (1 - out)).toFixed(3);
    tunnelTitle.style.transform = 'scale(' + (0.75 + 0.25 * k + out * out * 5).toFixed(3) + ')';
  }
  gsap.to(flight, { p: 1, ease: 'none', onUpdate: fly,
    scrollTrigger: { trigger: '.tunnel', start: 'top top', end: '+=330%', pin: true, scrub: 1, invalidateOnRefresh: true, onRefresh: fly } });
  if (fine) {   // the camera looks where the pointer goes
    var lookX = gsap.quickTo('.tunnel-stage', 'rotateY', { duration: 1, ease: 'power3' }), lookY = gsap.quickTo('.tunnel-stage', 'rotateX', { duration: 1, ease: 'power3' });
    var tunnelOn = false;
    ScrollTrigger.create({ trigger: '.tunnel', start: 'top bottom', end: 'bottom top', onToggle: function (s) { tunnelOn = s.isActive; } });
    addEventListener('pointermove', function (e) {
      if (!tunnelOn) return;
      lookX((e.clientX / innerWidth - 0.5) * 14); lookY((0.5 - e.clientY / innerHeight) * 10);
    }, { passive: true });
  }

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

  // ---- By the numbers: each one takes the stage alone, its digits roll, then it settles into the row ----------------
  var statEls = $$('.stat'), statsBox = $('.stats');
  var statTl = gsap.timeline({ scrollTrigger: { trigger: '.stats', start: 'center center', end: '+=' + (statEls.length * 70) + '%', pin: true, scrub: 0.8,
    invalidateOnRefresh: true,
    onEnter: function () { for (var i = 0, at = 0; i < 22; i++) { at += 30 + i * i * 0.9; setTimeout(tone, at, 2093, 0.03, 0.02, 'square'); } } } });
  statEls.forEach(function (st, i) {
    // From the middle of the pinned section to this stat's own place: offsets only, so transforms can't skew them.
    var dx = function () { return statsBox.clientWidth / 2 - st.offsetLeft - st.offsetWidth / 2; };
    var dy = function () { return statsBox.clientHeight / 2 - st.offsetTop - st.offsetHeight / 2; };
    var big = function () { return Math.min(2.4, innerWidth * 0.8 / st.offsetWidth); };
    statTl
      .fromTo(st, { x: dx, y: dy, scale: 0.2, opacity: 0, rotateX: -60, transformPerspective: 900 },
        { x: dx, y: dy, scale: big, opacity: 1, rotateX: 0, duration: 0.5, ease: 'back.out(1.4)', immediateRender: true })
      .call(function () { $$('.odo-reel', st).forEach(function (r) { r._roll && r._roll.restart(); }); }, null, '<0.05')
      .to(st, { x: 0, y: 0, scale: 1, duration: 0.6, ease: 'power3.inOut' }, '+=0.35');
  });

  // ---- The wheel of what Welly does: it turns as you scroll, and clicks as each word comes to the front ------------
  var wheelRing = $('.wheel-ring'), spokes = $$('.wheel-ring li'), step = 360 / spokes.length, lastFront = -1;
  gsap.set(wheelRing, { rotationY: -14 });
  gsap.fromTo(wheelRing, { rotationX: -step * 1.5 }, {
    rotationX: step * (spokes.length - 1) + step * 0.5, ease: 'none',
    scrollTrigger: { trigger: '.wheel', start: 'top top', end: '+=240%', pin: true, scrub: 0.8 },
    onUpdate: function () {   // the tween's, not the trigger's: it follows the smoothed angle
        var front = ((Math.round(gsap.getProperty(wheelRing, 'rotationX') / step) % spokes.length) + spokes.length) % spokes.length;
        if (front === lastFront) return;
        if (lastFront >= 0) { spokes[lastFront].classList.remove('front'); tone(NOTES[front % NOTES.length], 0.12, 0.03, 'square'); }
        spokes[front].classList.add('front'); lastFront = front;
    }
  });

  // ---- The bento, install, promises: they rise in, flipping up from below ----------------------------------------
  $$('.grid-wrap h2.split, .every h2.split, .install h2.split').forEach(function (h) { riseLines(h, function () { return { trigger: h, start: 'top 85%' }; }); });
  // The bento flies together out of a scatter, as you scroll.
  gsap.fromTo('.tile', {
    x: function () { return gsap.utils.random(-0.45, 0.45) * innerWidth; }, y: function () { return gsap.utils.random(160, 520); },
    z: function () { return gsap.utils.random(-900, 250); }, rotationX: function () { return gsap.utils.random(-75, 75); },
    rotationY: function () { return gsap.utils.random(-80, 80); }, rotationZ: function () { return gsap.utils.random(-28, 28); },
    opacity: 0, transformPerspective: 1000
  }, { x: 0, y: 0, z: 0, rotationX: 0, rotationY: 0, rotationZ: 0, opacity: 1, ease: 'power3.out', stagger: 0.07,
    scrollTrigger: { trigger: '.grid', start: 'top bottom', end: 'top 30%', scrub: 1 } });
  var deck = $$('.install .card'), mid = deck[1] || deck[0];
  deck.forEach(function (card, i) {
    gsap.fromTo(card, {
      x: function () { return mid.offsetLeft - card.offsetLeft; }, y: function () { return mid.offsetTop - card.offsetTop + 260; },
      rotateZ: (i - 1) * 16, rotateY: (i - 1) * -30, scale: 0.72, opacity: 0, transformPerspective: 1200, transformOrigin: '50% 120%'
    }, { x: 0, y: 0, rotateZ: 0, rotateY: 0, scale: 1, opacity: 1, ease: 'power3.out',
      scrollTrigger: { trigger: '.cards', start: 'top bottom', end: 'top 35%', scrub: 1, invalidateOnRefresh: true } });
  });
  ScrollTrigger.create({ trigger: '.cards', start: 'top 40%', once: true, onEnter: function () {
    deck.forEach(function (c, i) { setTimeout(function () { glint(c); tone(NOTES[i * 2], 0.25, 0.03, 'triangle'); }, i * 120); });
  } });
  // ---- The side story: the feature list is channel 2. Going in or out changes the channel, with static and the OSD ---
  var channel = document.createElement('div'), osd = document.createElement('div');
  channel.className = 'channel'; channel.setAttribute('aria-hidden', 'true'); channel.innerHTML = '<i></i><b></b>';
  osd.className = 'osd'; osd.setAttribute('aria-hidden', 'true');
  document.body.appendChild(channel); document.body.appendChild(osd);
  (function () {   // one tile of static, made once
    var cv = document.createElement('canvas'), cx2 = cv.getContext('2d'), img;
    cv.width = cv.height = 128; img = cx2.createImageData(128, 128);
    for (var i = 0; i < img.data.length; i += 4) { var v = Math.random() * 255 | 0; img.data[i] = img.data[i + 1] = img.data[i + 2] = v; img.data[i + 3] = 255; }
    cx2.putImageData(img, 0, 0);
    $('i', channel).style.backgroundImage = 'url(' + cv.toDataURL() + ')';
  })();
  var hiss = null;
  function staticSound() {
    if (!soundOn || !audio) return;
    if (!hiss) { hiss = audio.createBuffer(1, audio.sampleRate * 0.4, audio.sampleRate); var d = hiss.getChannelData(0); for (var i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1; }
    var src = audio.createBufferSource(), g = audio.createGain(), t = audio.currentTime;
    src.buffer = hiss; g.gain.setValueAtTime(0.035, t); g.gain.exponentialRampToValueAtTime(0.0001, t + 0.38);
    src.connect(g); g.connect(audio.destination); src.start(t);
  }
  function showOsd(text, secs) {
    if (flip && flip.isActive()) return;
    osd.textContent = text;
    gsap.timeline().fromTo(osd, { autoAlpha: 0, x: -10 }, { autoAlpha: 1, x: 0, duration: 0.2, ease: 'steps(3)' })
      .to(osd, { autoAlpha: 0, duration: 0.3 }, secs);
  }
  var flip = null;
  function changeChannel(label) {
    if (flip) flip.kill();
    staticSound();
    osd.textContent = label;
    var snow = $('i', channel), line = $('b', channel);
    flip = gsap.timeline()
      .set(channel, { visibility: 'visible' })
      .set(line, { scaleX: 1, scaleY: 1, opacity: 0 })
      .to(channel, { opacity: 0.92, duration: 0.06, ease: 'none' })
      .to(snow, { x: function () { return gsap.utils.random(-128, 128); }, y: function () { return gsap.utils.random(-128, 128); },
        duration: 0.035, ease: 'steps(1)', repeat: 9, repeatRefresh: true }, 0)
      .to(line, { opacity: 1, duration: 0.04 }, 0.3)
      .to(line, { scaleX: 0, duration: 0.16, ease: 'power3.in' }, 0.34)
      .to(channel, { opacity: 0, duration: 0.22, ease: 'power2.out' }, 0.38)
      .set(channel, { visibility: 'hidden' })
      .fromTo(osd, { autoAlpha: 0, x: -10 }, { autoAlpha: 1, x: 0, duration: 0.2, ease: 'steps(3)' }, 0.32)
      .to(osd, { autoAlpha: label.indexOf('MAIN') > 0 ? 0 : 0.85, duration: 0.4 }, 2.6);
  }
  ScrollTrigger.create({ trigger: '.every', start: 'top 55%', end: 'bottom 45%',
    onEnter: function () { changeChannel('CH 2  SIDE STORY'); }, onEnterBack: function () { changeChannel('CH 2  SIDE STORY'); },
    onLeave: function () { changeChannel('CH 1  MAIN STORY'); }, onLeaveBack: function () { changeChannel('CH 1  MAIN STORY'); } });

  // ---- Everything it does: six chapters, each one built as you scroll into it ---------------------------------------
  $$('.every-chapter').forEach(function (ch, n) {
    var num = $('.every-num', ch), h = $('h3', ch), intro = $('.every-head p', ch), cards = $$('.every-card', ch);
    var letters = SplitText.create(h, { type: 'chars,words', charsClass: 'ch' }).chars;
    var words = SplitText.create(intro, { type: 'words', wordsClass: 'w' }).words;
    var head = { trigger: ch, start: 'top 85%', end: 'top 30%', scrub: 1 };
    // The TV's label counts the side story's chapters, as a set-top box shows the programme.
    ScrollTrigger.create({ trigger: ch, start: 'top 50%', end: 'bottom 50%', onToggle: function (s) {
      if (s.isActive && osd.textContent.indexOf('SIDE') >= 0) osd.textContent = 'CH 2  SIDE STORY  0' + (n + 1) + '/06';
    } });
    // The number turns up out of the floor and decodes; the name's letters tumble in; the line arrives word by word.
    gsap.fromTo(num, { yPercent: 70, rotateX: -95, scale: 0.6, opacity: 0, transformPerspective: 700, transformOrigin: '50% 100%' },
      { yPercent: 0, rotateX: 0, scale: 1, opacity: 1, ease: 'power3.out', scrollTrigger: head });
    ScrollTrigger.create({ trigger: ch, start: 'top 70%', once: true, onEnter: function () {
      scramble(num, 0.8);
      [0, 2, 4].forEach(function (k, i) { setTimeout(tone, i * 90, NOTES[(k + n) % NOTES.length], 0.4, 0.035); });
    } });
    gsap.fromTo(letters, { yPercent: 130, rotateX: -100, rotateY: function () { return gsap.utils.random(-40, 40); }, opacity: 0,
      transformPerspective: 600, transformOrigin: '50% 100%' },
      { yPercent: 0, rotateX: 0, rotateY: 0, opacity: 1, ease: 'back.out(1.6)', stagger: 0.025, scrollTrigger: head });
    gsap.fromTo(words, { y: 26, opacity: 0 }, { y: 0, opacity: 1, ease: 'power2.out', stagger: 0.04,
      scrollTrigger: { trigger: ch, start: 'top 70%', end: 'top 25%', scrub: 1 } });
    // The bar fills while the chapter passes; its colour glows up behind it and fades as it leaves.
    gsap.fromTo($('.every-bar b', ch), { scaleX: 0 }, { scaleX: 1, ease: 'none',
      scrollTrigger: { trigger: ch, start: 'top 40%', end: 'bottom 60%', scrub: true } });
    gsap.timeline({ scrollTrigger: { trigger: ch, start: 'top bottom', end: 'bottom top', scrub: 1 } })
      .fromTo($('.every-glow', ch), { opacity: 0, scale: 0.5, xPercent: -20, yPercent: 20 },
        { opacity: 1, scale: 1.25, xPercent: 0, yPercent: 0, ease: 'power1.out', duration: 0.5 })
      .to($('.every-glow', ch), { opacity: 0, scale: 1.6, xPercent: 25, yPercent: -10, ease: 'power1.in', duration: 0.5 });
    // Each card flies up out of the depth, turning, from its own side; it lands with a glint and a note.
    cards.forEach(function (card, k) {
      var side = k % 2 ? 1 : -1;
      gsap.fromTo(card, { y: 180, z: -520, x: side * 90, rotateX: -60, rotateY: side * -22, rotateZ: side * 7, opacity: 0, transformOrigin: '50% 100%' },
        { y: 0, z: 0, x: 0, rotateX: 0, rotateY: 0, rotateZ: 0, opacity: 1, ease: 'power3.out',
          scrollTrigger: { trigger: card, start: 'top bottom', end: 'top 62%', scrub: 0.8 } });
      gsap.from($$('.every-i, b, p', card), { y: 22, opacity: 0, ease: 'power2.out', stagger: 0.12,
        scrollTrigger: { trigger: card, start: 'top 90%', end: 'top 60%', scrub: 0.8 } });
      ScrollTrigger.create({ trigger: card, start: 'top 64%', onEnter: function () {
        glint(card);
        tone(NOTES[(k + n * 2) % NOTES.length] * 2, 0.12, 0.02, 'triangle');
      } });
    });
  });
  $$('.reveal').forEach(function (el) {
    gsap.to(el, { opacity: 1, y: 0, duration: 1.2, ease: 'expo.out', scrollTrigger: { trigger: el, start: 'top 90%' } });
  });

  // ---- The promises: "Always reversible." rewinds into place, back to front; "Private by design." drops in ---------
  var promiseH = $$('.promise h3');
  if (promiseH.length === 2) {
    var rewind = SplitText.create(promiseH[0], { type: 'chars', charsClass: 'ch' });
    gsap.from(rewind.chars, { x: 70, rotationY: -120, opacity: 0, transformPerspective: 500, duration: 1, ease: 'expo.out',
      stagger: { each: 0.04, from: 'end' }, scrollTrigger: { trigger: promiseH[0], start: 'top 88%' },
      onStart: function () { [7, 5, 4, 2, 0].forEach(function (k, i) { setTimeout(tone, i * 55, NOTES[k], 0.2, 0.03, 'triangle'); }); } });
    ScrollTrigger.create({ trigger: promiseH[0], start: 'top 88%', once: true, onEnter: function () { showOsd('◀◀ REWIND', 1.6); } });
    $$('.promise .redact').forEach(function (r, i) {
      var bar = document.createElement('i'); bar.className = 'bar'; bar.setAttribute('aria-hidden', 'true'); r.appendChild(bar);
      gsap.fromTo(bar, { scaleX: 1 }, { scaleX: 0, ease: 'power3.inOut',
        scrollTrigger: { trigger: r, start: 'top 82%', end: 'top 55%', scrub: 0.6 } });
    });
    var priv = SplitText.create(promiseH[1], { type: 'chars', charsClass: 'ch', mask: 'chars' });
    gsap.from(priv.chars, { yPercent: -115, duration: 0.9, ease: 'expo.out', stagger: { each: 0.03, from: 'random' },
      scrollTrigger: { trigger: promiseH[1], start: 'top 88%' } });
  }

  // ---- The night sky: a starfield that drifts toward you, warps when you scroll fast, and throws shooting stars ---
  var sky = $('.starfield'), sctx = sky.getContext('2d'), stars = [], meteors = [], skyOn = false, warp = 0, nextMeteor = 0, sw = 0, sh = 0, dpr = 1;
  function seedStar(st, far) { st.x = gsap.utils.random(-1, 1); st.y = gsap.utils.random(-1, 1); st.z = far ? 1 : gsap.utils.random(0.05, 1); st.t = Math.random() * 6.3; return st; }
  function sizeSky() {
    dpr = Math.min(devicePixelRatio || 1, 1.5); sw = sky.offsetWidth; sh = sky.offsetHeight;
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
      reel._roll = gsap.fromTo(reel, { yPercent: 0 }, { yPercent: -((20 + +d) / 30) * 100, duration: 1.8 + k * 0.4, ease: 'expo.out', paused: true });
    });
  });

  // ---- The footer: Welly, enormous, rising letter by letter ------------------------------------------------------
  var mega = SplitText.create('.mega', { type: 'chars', charsClass: 'ch', mask: 'chars' });
  gsap.from(mega.chars, { yPercent: 100, ease: 'power3.out', stagger: 0.06,
    scrollTrigger: { trigger: '.foot', start: 'top 85%', end: 'bottom bottom', scrub: 1 } });

  var megaEl = $('.mega');
  ScrollTrigger.create({ trigger: '.foot', start: 'bottom bottom+=2', onEnter: function () {
    showOsd('GOOD NIGHT', 2.4);
    gsap.timeline()
      .to(megaEl, { scaleY: 0.02, scaleX: 1.08, duration: 0.18, ease: 'power3.in', onStart: function () { tone(1318.5, 0.2, 0.03, 'triangle'); } })
      .to(megaEl, { scaleX: 0.002, duration: 0.2, ease: 'power3.in' })
      .to(megaEl, { opacity: 0, duration: 0.15 })
      .set(megaEl, { scaleX: 0.015, scaleY: 0.004 }, '+=0.5')
      .to(megaEl, { opacity: 1, duration: 0.05 })
      .to(megaEl, { scaleX: 1, duration: 0.22, ease: 'power3.out' })
      .to(megaEl, { scaleY: 1, duration: 0.45, ease: 'expo.out' })
      .fromTo(megaEl, { opacity: 0.35 }, { opacity: 1, duration: 0.05, repeat: 4, yoyo: true, ease: 'none' }, '<');
  } });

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
    warp = Math.abs(k);
  });

  // ---- Sound: off until the visitor turns it on; every note is made here, no files ----------------------------------
  var audio = null, soundOn = false, note = 0;
  function tone(freq, len, vol, type) {
    if (!soundOn || !audio) return;
    var t = audio.currentTime, o = audio.createOscillator(), g = audio.createGain();
    o.type = type || 'sine'; o.frequency.value = freq;
    g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(vol, t + 0.006); g.gain.exponentialRampToValueAtTime(0.0001, t + len);
    o.connect(g); g.connect(audio.destination); o.start(t); o.stop(t + len + 0.05);
  }
  var soundBtn = $('.sound');
  soundBtn.addEventListener('click', function () {
    soundOn = !soundOn;
    soundBtn.setAttribute('aria-pressed', soundOn ? 'true' : 'false');
    if (soundOn) {
      audio = audio || new (window.AudioContext || window.webkitAudioContext)();
      audio.resume();
      [0, 2, 4, 7].forEach(function (k, i) { setTimeout(tone, i * 80, NOTES[k], 0.6, 0.05); });
    }
  });
  document.addEventListener('pointerover', function (e) {
    var hit = e.target.closest('a, button, .tilt, .panel .shot');
    if (!hit || hit === document._lastHit) return;
    document._lastHit = hit;
    tone(NOTES[note++ % NOTES.length] * (hit.closest('.foot') ? 0.5 : 1), 0.18, 0.035);
  });

  // ---- Screenshots left behind the pointer over the hello belts (mouse only) -------------------------------------
  if (fine) {
    var helloSec = $('.hello'), trailSrcs = [], last = { x: -999, y: -999 }, ti = 0;
    $$('.shot img, .tile img').forEach(function (i) { var src = i.getAttribute('src'); if (trailSrcs.indexOf(src) < 0) trailSrcs.push(src); });
    helloSec.addEventListener('pointermove', function (e) {
      var r = helloSec.getBoundingClientRect(), x = e.clientX - r.left, y = e.clientY - r.top;
      if (Math.hypot(x - last.x, y - last.y) < 110) return;
      last = { x: x, y: y };
      var img = new Image(); img.src = trailSrcs[ti++ % trailSrcs.length]; img.className = 'trail'; img.alt = '';
      helloSec.appendChild(img);
      gsap.set(img, { x: x, y: y, xPercent: -50, yPercent: -50, rotation: gsap.utils.random(-14, 14) });
      gsap.timeline({ onComplete: function () { img.remove(); } })
        .from(img, { scale: 0.2, opacity: 0, duration: 0.4, ease: 'back.out(2.2)' })
        .to(img, { scale: 0.7, opacity: 0, y: '+=70', duration: 0.7, ease: 'power2.in' }, 0.55);
      tone(NOTES[ti % NOTES.length] * 2, 0.08, 0.02, 'triangle');
    });
  }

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
    tone(1046.5, 0.3, 0.05, 'triangle'); tone(1568, 0.25, 0.03, 'triangle');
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
      portal.className = 'portal'; portal.innerHTML = '<img src="assets/icon-208.webp" alt="">';
      document.body.appendChild(portal);
      [0, 2, 4, 5, 7].forEach(function (k, i) { setTimeout(tone, i * 70, NOTES[k] * (i > 3 ? 2 : 1), 0.5, 0.05); });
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
      var at = [], seen = -1;
      return function (x, y) {
        if (seen !== scrollY) {   // positions only change with the scroll; measure all at once, then write
          seen = scrollY;
          at = chars.map(function (c) { var r = c.getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; });
        }
        at.forEach(function (p, i) {
          set[i](Math.round(heavy - (heavy - light) * Math.max(0, 1 - Math.hypot(x - p[0], y - p[1]) / reach)));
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
