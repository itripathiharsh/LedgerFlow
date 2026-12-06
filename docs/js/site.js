/* PennyMere landing page: 3D phones, scroll motion and small touches. The page reads fine without it. */
(function () {
  'use strict';
  var $ = function (s, r) { return (r || document).querySelector(s); };
  var $$ = function (s, r) { return Array.prototype.slice.call((r || document).querySelectorAll(s)); };
  var clamp = function (v, a, b) { return Math.min(b, Math.max(a, v)); };
  var lerp = function (a, b, t) { return a + (b - a) * t; };
  var easeOut = function (t) { return 1 - Math.pow(1 - t, 3); };
  var fine = window.matchMedia('(hover: hover) and (pointer: fine)').matches;

  /* ---------- Headings: split into words that rise in ---------- */
  function splitWords(el) {
    var i = 0;
    (function walk(node) {
      Array.prototype.slice.call(node.childNodes).forEach(function (child) {
        if (child.nodeType === 3) {
          var parts = child.textContent.split(/(\s+)/);
          var frag = document.createDocumentFragment();
          parts.forEach(function (p) {
            if (!p) return;
            if (/^\s+$/.test(p)) { frag.appendChild(document.createTextNode(' ')); return; }
            var w = document.createElement('span'); w.className = 'w';
            var inner = document.createElement('span'); inner.textContent = p; inner.style.setProperty('--i', i++);
            w.appendChild(inner); frag.appendChild(w);
          });
          child.parentNode.replaceChild(frag, child);
        } else if (child.nodeType === 1 && child.tagName !== 'BR') {
          walk(child);
        }
      });
    })(el);
    el.classList.add('split');
  }
  $$('h1, h2').forEach(function (h) { if (!h.classList.contains('reveal')) h.classList.add('reveal'); splitWords(h); });

  /* ---------- Stagger index for groups ---------- */
  function stagger(sel) { $$(sel).forEach(function (el, i) { el.style.setProperty('--k', i); }); }
  stagger('.bento > .card'); stagger('.priv-grid > .priv'); stagger('.faq-list > details'); stagger('.contact-grid > .contact-card');

  // Copy the support address, for people without a mail app set up.
  $$('[data-copy]').forEach(function (b) {
    b.addEventListener('click', function () {
      var text = b.getAttribute('data-copy');
      var done = function () { b.textContent = 'Copied'; b.classList.add('done'); setTimeout(function () { b.textContent = 'Copy'; b.classList.remove('done'); }, 1800); };
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(text).then(done, function () {});
      else { var t = document.createElement('textarea'); t.value = text; document.body.appendChild(t); t.select(); try { document.execCommand('copy'); done(); } catch (e) {} t.remove(); }
    });
  });
  $$('.vs ul').forEach(function (ul) { $$('li', ul).forEach(function (li, i) { li.style.setProperty('--k', i); }); });
  $$('.checks').forEach(function (ul) { $$('li', ul).forEach(function (li, i) { li.style.setProperty('--k', i); }); });
  $$('.mock').forEach(function (m) { Array.prototype.slice.call(m.children).forEach(function (c, i) { c.style.setProperty('--k', i); }); });

  /* ---------- Reveal on scroll, plus count-ups ---------- */
  var io = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (!e.isIntersecting) return;
      e.target.classList.add('is-in');
      $$('[data-count]', e.target).forEach(countUp);
      io.unobserve(e.target);
    });
  }, { threshold: 0.15, rootMargin: '0px 0px -40px 0px' });
  $$('.reveal, .card, .ins-mock, .vs-card, .checks').forEach(function (el) { io.observe(el); });

  function countUp(el) {
    if (el._counted) return; el._counted = true;
    var to = parseInt(el.getAttribute('data-count'), 10);
    var pre = el.getAttribute('data-prefix') || '';
    var t0 = performance.now(), dur = 1600;
    (function step(now) {
      var t = clamp((now - t0) / dur, 0, 1);
      el.textContent = pre + Math.round(to * easeOut(t)).toLocaleString('en-IN');
      if (t < 1) requestAnimationFrame(step);
    })(t0);
  }

  /* ---------- Realistic 3D phone ---------- */
  function buildDevice(phone) {
    var screen = $('.phone-screen', phone);
    if (!screen) return null;
    var device = document.createElement('div'); device.className = 'device';
    var layers = 10;
    for (var i = 0; i <= layers; i++) {
      var l = document.createElement('i'); l.className = 'd-layer';
      l.style.setProperty('--z', 'calc(var(--d) * ' + (i / layers - 0.5).toFixed(3) + ')');
      device.appendChild(l);
    }
    var back = document.createElement('div'); back.className = 'd-back';
    back.innerHTML = '<div class="d-cam"><i></i><i></i><i></i></div><img class="d-logo" src="assets/logo.png" alt="">';
    var front = document.createElement('div'); front.className = 'd-front';
    var bezel = document.createElement('div'); bezel.className = 'd-bezel';
    bezel.appendChild(screen);
    bezel.insertAdjacentHTML('beforeend', '<i class="d-island"></i><i class="d-glare"></i>');
    front.appendChild(bezel);
    front.insertAdjacentHTML('beforeend', '<i class="d-btn l1"></i><i class="d-btn l2"></i><i class="d-btn l3"></i><i class="d-btn r1"></i>');
    device.appendChild(back); device.appendChild(front);
    phone.appendChild(device);
    return device;
  }
  function pose(device, rx, ry, rz, y, s) {
    device.style.transform = 'translateY(' + y.toFixed(1) + 'px) rotateX(' + rx.toFixed(2) + 'deg) rotateY(' + ry.toFixed(2) + 'deg) rotateZ(' + rz.toFixed(2) + 'deg) scale(' + (s || 1) + ')';
    // Light slides across the glass as the phone turns.
    device.style.setProperty('--glare', (60 - ry * 1.6 + rx * 0.6).toFixed(1) + '%');
  }

  var heroPhone = $('#heroPhone');
  var heroDevice = heroPhone && buildDevice(heroPhone);
  var howPhone = $('#howPhone');
  var howDevice = howPhone && buildDevice(howPhone);
  var tourPhones = $$('.tour-row .phone').map(function (p) { return { el: p, dev: buildDevice(p) }; });

  /* ---------- Pointer ---------- */
  var mouse = { x: 0, y: 0, sx: 0, sy: 0 };
  window.addEventListener('pointermove', function (e) {
    mouse.x = e.clientX / window.innerWidth * 2 - 1;
    mouse.y = e.clientY / window.innerHeight * 2 - 1;
  }, { passive: true });

  /* ---------- How it works: steps swap the screen with a spin ---------- */
  var shots = $$('#howPhone img');
  var steps = $$('.step');
  var howState = { ry: -16, target: -16, spin: 0, spinFrom: 0, spinAt: -1, pending: null };
  var stepAngles = { home: -16, records: 14, forecast: -10, upi: 18 };
  function showShot(key) { shots.forEach(function (img) { img.classList.toggle('is-on', img.getAttribute('data-key') === key); }); }
  var current = 'home';
  var stepIo = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (!e.isIntersecting) return;
      steps.forEach(function (s) { s.classList.toggle('is-on', s === e.target); });
      var key = e.target.getAttribute('data-screen');
      if (key === current) return;
      current = key;
      howState.target = stepAngles[key] || 0;
      howState.spinAt = performance.now(); howState.pending = key;
    });
  }, { rootMargin: '-45% 0px -45% 0px' });
  steps.forEach(function (s) { stepIo.observe(s); });

  /* ---------- Nav ---------- */
  var nav = $('#nav');
  var links = $$('.nav-pill a');
  var pill = $('.nav-pill');
  var glow = document.createElement('i'); glow.className = 'pill-glow'; pill && pill.appendChild(glow);
  function moveGlow(a) {
    if (!a) { glow.style.opacity = 0; return; }
    glow.style.opacity = 1; glow.style.width = a.offsetWidth + 'px'; glow.style.transform = 'translateX(' + a.offsetLeft + 'px)';
  }
  var activeLink = null;
  links.forEach(function (a) {
    a.addEventListener('mouseenter', function () { moveGlow(a); });
  });
  pill && pill.addEventListener('mouseleave', function () { moveGlow(activeLink); });
  var secIo = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (!e.isIntersecting) return;
      activeLink = null;
      links.forEach(function (a) { var on = a.getAttribute('href') === '#' + e.target.id; a.classList.toggle('is-on', on); if (on) activeLink = a; });
      moveGlow(activeLink);
    });
  }, { rootMargin: '-50% 0px -50% 0px' });
  links.forEach(function (a) { var s = $(a.getAttribute('href')); if (s) secIo.observe(s); });

  /* ---------- Card tilt with a spotlight, and magnetic buttons ---------- */
  if (fine) {
    $$('.card, .install').forEach(function (c) {
      c.addEventListener('pointermove', function (e) {
        var r = c.getBoundingClientRect();
        var x = (e.clientX - r.left) / r.width, y = (e.clientY - r.top) / r.height;
        c.style.setProperty('--ty', ((x - 0.5) * 8).toFixed(2) + 'deg');
        c.style.setProperty('--tx', ((0.5 - y) * 8).toFixed(2) + 'deg');
        c.style.setProperty('--sx', (x * 100).toFixed(1) + '%');
        c.style.setProperty('--sy', (y * 100).toFixed(1) + '%');
      });
      c.addEventListener('pointerleave', function () { c.style.setProperty('--tx', '0deg'); c.style.setProperty('--ty', '0deg'); });
    });
    $$('.btn-primary, .nav-cta, .btn-white').forEach(function (b) {
      b.addEventListener('pointermove', function (e) {
        var r = b.getBoundingClientRect();
        b.style.translate = ((e.clientX - r.left - r.width / 2) * 0.18).toFixed(1) + 'px ' + ((e.clientY - r.top - r.height / 2) * 0.3).toFixed(1) + 'px';
      });
      b.addEventListener('pointerleave', function () { b.style.translate = ''; });
    });
  }

  /* ---------- Voice card: listens, types what was said, adds the item, repeats ---------- */
  var voice = $('.st-voice');
  if (voice) {
    var said = $('[data-type]', voice);
    var full = said.getAttribute('data-type');
    var n = -12;
    setInterval(function () {
      if (!voice.closest('.card').classList.contains('is-in')) return;
      n++;
      if (n === 0) voice.classList.add('listening');
      if (n >= 0 && n <= full.length) said.textContent = '"' + full.slice(0, n) + (n === full.length ? '"' : '');
      if (n === full.length + 4) { voice.classList.remove('listening'); voice.classList.add('added'); }
      if (n === full.length + 40) { voice.classList.remove('added'); said.textContent = ''; n = -12; }
    }, 85);
  }

  /* ---------- Main loop: everything scroll- or time-driven ---------- */
  var hero = $('.hero');
  var glass = $$('.glass');
  var clouds = $$('.hero .cloud');
  var tour = $('#tour');
  var row = $('#tourRow');
  var giant = $('.giant');
  var start = performance.now();
  var heroScroll = 0;
  var lastY = window.scrollY;

  function frame(now) {
    var y = window.scrollY;
    var vh = window.innerHeight;
    var t = (now - start) / 1000;
    mouse.sx = lerp(mouse.sx, mouse.x, 0.06);
    mouse.sy = lerp(mouse.sy, mouse.y, 0.06);

    // Nav: solid after scrolling, hides going down, back going up, progress line.
    nav.classList.toggle('is-solid', y > 30);
    if (Math.abs(y - lastY) > 6) { nav.classList.toggle('is-hidden', y > lastY && y > 500); lastY = y; }
    var max = document.documentElement.scrollHeight - vh;
    nav.style.setProperty('--progress', max > 0 ? (y / max).toFixed(4) : 0);

    // Hero phone: spins in on load, floats and turns gently, follows the mouse, and lifts upright as you scroll.
    if (heroDevice && y < hero.offsetHeight + 200) {
      heroScroll = lerp(heroScroll, clamp(y / (hero.offsetHeight * 0.55), 0, 1), 0.12);
      var e = easeOut(heroScroll);
      var intro = easeOut(clamp((now - start - 250) / 1900, 0, 1));
      var idleY = Math.sin(t * 0.8) * 9 * (1 - e * 0.6);
      var idleX = Math.sin(t * 0.6 + 1) * 3;
      var rx = lerp(34, 0, e) + idleX - mouse.sy * 8;
      var ry = (1 - intro) * -360 + idleY + mouse.sx * 16 * (1 - e * 0.5);
      var rz = lerp(-12, 0, e) + Math.sin(t * 0.5) * 1.5;
      var lift = lerp(40, -10, e) + Math.sin(t * 1.1) * 8;
      pose(heroDevice, rx, ry, rz, lift, lerp(0.86, 1, intro));
      heroPhone.style.setProperty('--shadow-s', (1 - Math.sin(t * 1.1) * 0.08).toFixed(3));
      glass.forEach(function (g, i) {
        g.style.setProperty('--fy', (parseFloat(g.getAttribute('data-float')) * heroScroll * 1.6).toFixed(1) + 'px');
        g.style.setProperty('--mx', (mouse.sx * (i % 2 ? 14 : -14)).toFixed(1) + 'px');
      });
      clouds.forEach(function (c, i) { c.style.setProperty('--cy', (y * (0.15 + i * 0.08)).toFixed(1) + 'px'); });
    }

    // How it works phone: leans per step, spins a full turn when the screen changes.
    if (howDevice) {
      var hr = howPhone.getBoundingClientRect();
      if (hr.bottom > -200 && hr.top < vh + 200) {
        howState.ry = lerp(howState.ry, howState.target, 0.06);
        var spin = 0;
        if (howState.spinAt > 0) {
          var sp = clamp((now - howState.spinAt) / 900, 0, 1);
          spin = easeOut(sp) * 360;
          if (sp > 0.42 && howState.pending) { showShot(howState.pending); howState.pending = null; }
          if (sp >= 1) { howState.spinAt = -1; spin = 0; }
        }
        pose(howDevice, 6 + Math.sin(t * 0.7) * 3 - mouse.sy * 4, howState.ry + spin + mouse.sx * 8, Math.sin(t * 0.5) * 1.2, Math.sin(t * 1.2) * 8, 1);
      }
    }

    // Tour: phones slide sideways and turn like a carousel as they pass the centre.
    var r = tour.getBoundingClientRect();
    if (r.bottom > 0 && r.top < vh) {
      var p = clamp((vh - r.top) / (vh + r.height), 0, 1);
      var travel = Math.max(0, row.scrollWidth - window.innerWidth);
      row.style.setProperty('--tx', (-travel * p).toFixed(1) + 'px');
      giant.style.setProperty('--gx', ((0.5 - p) * 260).toFixed(1) + 'px');
      var cx = window.innerWidth / 2;
      tourPhones.forEach(function (o, i) {
        if (!o.dev) return;
        var pr = o.el.getBoundingClientRect();
        var d = clamp((pr.left + pr.width / 2 - cx) / cx, -1.4, 1.4);
        pose(o.dev, 8 + Math.sin(t * 0.9 + i) * 3, -d * 38, d * 4, Math.sin(t * 1.1 + i * 0.8) * 10 + Math.abs(d) * 30, 1 - Math.abs(d) * 0.1);
      });
    }

    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

})();
