/* PennyMere landing page: scroll motion and small touches. Works without it, too. */
(function () {
  'use strict';
  var $ = function (s, r) { return (r || document).querySelector(s); };
  var $$ = function (s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); };
  var reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  var clamp = function (v, a, b) { return Math.min(b, Math.max(a, v)); };

  // Reveal on scroll.
  var io = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (e.isIntersecting) { e.target.classList.add('is-in'); io.unobserve(e.target); }
    });
  }, { threshold: 0.18, rootMargin: '0px 0px -40px 0px' });
  $$('.reveal, .card, .ins-mock').forEach(function (el) { io.observe(el); });

  // How it works: swap the phone screen to match the step in view.
  var shots = $$('#howPhone img');
  var steps = $$('.step');
  var stepIo = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (!e.isIntersecting) return;
      steps.forEach(function (s) { s.classList.toggle('is-on', s === e.target); });
      var key = e.target.getAttribute('data-screen');
      shots.forEach(function (img) { img.classList.toggle('is-on', img.getAttribute('data-key') === key); });
    });
  }, { rootMargin: '-45% 0px -45% 0px' });
  steps.forEach(function (s) { stepIo.observe(s); });

  // Highlight the nav link for the section in view.
  var links = $$('.nav-pill a');
  var secIo = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (!e.isIntersecting) return;
      links.forEach(function (a) { a.classList.toggle('is-on', a.getAttribute('href') === '#' + e.target.id); });
    });
  }, { rootMargin: '-50% 0px -50% 0px' });
  links.forEach(function (a) { var s = $(a.getAttribute('href')); if (s) secIo.observe(s); });

  // Scroll-linked motion.
  var nav = $('#nav');
  var hero = $('.hero');
  var phone = $('#heroPhone');
  var glass = $$('.glass');
  var tour = $('#tour');
  var row = $('#tourRow');
  var giant = $('.giant');
  var ticking = false;

  function frame() {
    ticking = false;
    var y = window.scrollY;
    var vh = window.innerHeight;
    nav.classList.toggle('is-solid', y > 30);
    if (reduce) return;

    // Hero phone: starts tilted back and straightens as you scroll, like it is being lifted to you.
    var p = clamp(y / (hero.offsetHeight * 0.55), 0, 1);
    var e = 1 - Math.pow(1 - p, 3);
    phone.style.setProperty('--rx', (38 - 38 * e).toFixed(2) + 'deg');
    phone.style.setProperty('--rz', (-14 + 14 * e).toFixed(2) + 'deg');
    phone.style.setProperty('--ty', (40 - 110 * e).toFixed(1) + 'px');
    glass.forEach(function (g) {
      g.style.setProperty('--fy', (parseFloat(g.getAttribute('data-float')) * p).toFixed(1) + 'px');
    });

    // Tour: the row of phones slides sideways while the section passes.
    var r = tour.getBoundingClientRect();
    if (r.bottom > 0 && r.top < vh) {
      var t = clamp((vh - r.top) / (vh + r.height), 0, 1);
      var travel = Math.max(0, row.scrollWidth - window.innerWidth);
      row.style.setProperty('--tx', (-travel * t).toFixed(1) + 'px');
      giant.style.setProperty('--gx', ((0.5 - t) * 220).toFixed(1) + 'px');
    }
  }
  function onScroll() { if (!ticking) { ticking = true; requestAnimationFrame(frame); } }
  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('resize', onScroll);
  frame();

  // Keep download links on the newest release.
  fetch('https://raw.githubusercontent.com/itripathiharsh/LedgerFlow/main/update-manifest.json', { cache: 'no-store' })
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (m) {
      if (!m || !m.apkUrl || !/^https:\/\/github\.com\//.test(m.apkUrl)) return;
      $$('[data-download]').forEach(function (a) { a.href = m.apkUrl; });
      if (m.versionName && m.apkSizeBytes) {
        $$('[data-meta]').forEach(function (s) { s.textContent = 'v' + m.versionName + ' · ' + (m.apkSizeBytes / 1e6).toFixed(1) + ' MB'; });
      }
    })
    .catch(function () {});
})();
