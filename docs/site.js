// Welly's page: things rise in as they come on screen, and the hero's TV settles as you scroll (damped, so it glides).
// Nothing moves under Reduce Motion, and where scripts can't run everything is simply shown.
(function () {
  var still = window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (still || !('IntersectionObserver' in window)) return;   // index.html's head added the js class on the same test

  var seen = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) { if (e.isIntersecting) { e.target.classList.add('in'); seen.unobserve(e.target); } });
  }, { rootMargin: '0px 0px -10% 0px' });
  document.querySelectorAll('.reveal').forEach(function (el) { seen.observe(el); });

  // The TV starts tipped back a little and comes upright over the first screenful of scroll.
  var tv = document.querySelector('[data-settle]');
  if (!tv) return;
  var shown = 0, frame = 0;
  function target() { return Math.min(1, window.scrollY / (window.innerHeight * 0.6)); }
  function draw() {
    shown += (target() - shown) * 0.12;
    if (Math.abs(target() - shown) < 0.001) shown = target();
    var s = 0.92 + 0.08 * shown;
    tv.style.transform = 'perspective(1600px) rotateX(' + (14 * (1 - shown)).toFixed(2) + 'deg) scale(' + s.toFixed(4) + ')';
    frame = shown === target() ? 0 : requestAnimationFrame(draw);
  }
  window.addEventListener('scroll', function () { if (!frame) frame = requestAnimationFrame(draw); }, { passive: true });
  draw();
})();
