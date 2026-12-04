(function () {
  'use strict';

  var $ = function (s, root) { return (root || document).querySelector(s); };
  var $$ = function (s, root) { return Array.prototype.slice.call((root || document).querySelectorAll(s)); };
  var clamp = function (v, lo, hi) { return v < lo ? lo : v > hi ? hi : v; };
  var lerp = function (a, b, t) { return a + (b - a) * t; };
  var ease = function (t) { return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2; };
  var damp = function (now, goal, rate, dt) { return now + (goal - now) * (1 - Math.exp(-rate * dt)); };
  var TAU = Math.PI * 2;
  var root = document.documentElement;
  var finePointer = window.matchMedia('(hover: hover) and (pointer: fine)').matches;
  var rupees = function (n, paise) {
    return (n < 0 ? '-₹' : '₹') + Math.abs(n).toLocaleString('en-US', { minimumFractionDigits: paise ? 2 : 0, maximumFractionDigits: paise ? 2 : 0 });
  };

  /* ---------- motion preference ---------- */
  var stored = null;
  try { stored = localStorage.getItem('lf-motion'); } catch (e) { /* storage blocked */ }
  var still = stored ? stored === 'off' : window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  var motionToggle = $('#motionToggle');
  function applyMotion() {
    root.classList.toggle('still', still);
    motionToggle.textContent = 'Animations: ' + (still ? 'off' : 'on');
    motionToggle.setAttribute('aria-pressed', String(!still));
  }
  var offer = $('#motionOffer');
  function chooseMotion(off) {
    still = off;
    offer.hidden = true;
    try { localStorage.setItem('lf-motion', off ? 'off' : 'on'); } catch (e) { /* storage blocked */ }
    applyMotion();
  }
  motionToggle.addEventListener('click', function () { chooseMotion(!still); });
  $('#motionYes').addEventListener('click', function () { chooseMotion(false); });
  $('#motionNo').addEventListener('click', function () { chooseMotion(true); });
  offer.hidden = !(still && !stored);
  applyMotion();

  /* ---------- headline letters ---------- */
  var letterIndex = 0;
  $$('[data-letters]').forEach(function (line) {
    var text = line.textContent;
    line.textContent = '';
    Array.from(text).forEach(function (ch) {
      var span = document.createElement('span');
      span.className = 'letter';
      span.style.setProperty('--i', letterIndex++);
      span.textContent = ch;
      line.appendChild(span);
    });
  });

  /* ---------- reveal on arrival ---------- */
  var seen = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) {
      if (e.isIntersecting) { e.target.classList.add('in'); seen.unobserve(e.target); }
    });
  }, { threshold: 0.08, rootMargin: '0px 0px -40px 0px' });
  $$('.reveal').forEach(function (el) { seen.observe(el); });

  /* ---------- pointer ---------- */
  var pointer = { x: -999, y: -999, nx: 0, ny: 0 };
  var tilt = { x: 0, y: 0 };
  window.addEventListener('pointermove', function (e) {
    pointer.x = e.clientX; pointer.y = e.clientY;
    pointer.nx = e.clientX / window.innerWidth * 2 - 1;
    pointer.ny = e.clientY / window.innerHeight * 2 - 1;
  }, { passive: true });

  /* ---------- hero flow lines ---------- */
  var hero = $('#top'), flow = $('#flow'), flowCtx = flow.getContext('2d');
  function sizeFlow() { flow.width = flow.clientWidth; flow.height = flow.clientHeight; }
  function drawFlow(time) {
    var w = flow.width, h = flow.height, box = flow.getBoundingClientRect();
    var mx = pointer.x - box.left, my = pointer.y - box.top;
    flowCtx.clearRect(0, 0, w, h);
    var grad = flowCtx.createLinearGradient(0, 0, w, 0);
    grad.addColorStop(0, 'rgba(255,177,31,0.02)');
    grad.addColorStop(0.45, 'rgba(110,242,180,0.28)');
    grad.addColorStop(1, 'rgba(255,177,31,0.34)');
    flowCtx.strokeStyle = grad;
    flowCtx.lineWidth = 1;
    for (var i = 0; i < 22; i++) {
      var base = h * (0.16 + i * 0.027);
      flowCtx.beginPath();
      for (var x = 0; x <= w + 14; x += 14) {
        var y = base + Math.sin(x * 0.0042 + time * 0.55 + i * 0.31) * (24 + i * 2.1)
          + Math.sin(x * 0.0108 - time * 0.34 + i * 0.12) * 13;
        var dx = x - mx, dy = y - my, near = Math.exp(-(dx * dx + dy * dy) / 16000);
        y += (dy < 0 ? -1 : 1) * near * 34;
        if (x === 0) flowCtx.moveTo(x, y); else flowCtx.lineTo(x, y);
      }
      flowCtx.stroke();
    }
  }

  /* ---------- ticker ---------- */
  var track = $('#ticker'), tickerShift = 0, tickerWidth = 0;
  track.innerHTML += track.innerHTML;

  /* ---------- the day ---------- */
  var day = $('#day'), sticky = $('.day-sticky'), steps = $$('.step'), rail = $$('.rail button');
  var clock = $('#clock'), ampm = $('#ampm'), clockBox = $('.clock'), sun = $('#sun');
  var dayImage = $('#dayImage'), heroSlot = $('[data-slot="hero"]'), daySlot = $('[data-slot="day"]');
  var SKIES = ['#0e4433', '#11634c', '#1d5240', '#58321f', '#272258', '#090b20'];
  var SUNS = ['#ffd27a', '#fff2b0', '#ffd27a', '#ff8445', '#cdd6ff', '#eef2ff'];
  var NIGHT = [0, 0, 0, 0, 0.55, 1];
  var YAW = [-0.3, -0.2, 0.28, 0.32, -0.26, -0.12];
  var dayIndex = -1;

  /* The capture card floats above the 3D canvas, so it lives outside the section's stacking order. */
  var capture = $('#capture'), captureText = $('span', capture), captureButtons = $('div', capture);
  var captureLine = captureText.textContent;
  document.body.appendChild(capture);
  capture.style.position = 'fixed';
  var bursts = [];
  $('#captureYes').addEventListener('click', function () {
    captureText.textContent = 'Likh diya ✓ Dining & Coffee mein.';
    var box = captureButtons.getBoundingClientRect();
    captureButtons.hidden = true;
    for (var i = 0; i < 16; i++) {
      bursts.push({ x: box.left + 70, y: box.top + 10, vx: (Math.random() - 0.5) * 520, vy: -260 - Math.random() * 380, spin: Math.random() * 6, age: 0, size: 18 + Math.random() * 20 });
    }
  });
  $('#captureNo').addEventListener('click', function () {
    captureText.textContent = 'Theek hai. App mein category aap chunte ho.';
    captureButtons.hidden = true;
  });

  function setDay(i) {
    if (i === dayIndex) return;
    dayIndex = i;
    steps.forEach(function (s, n) { s.classList.toggle('is-on', n === i); });
    rail.forEach(function (b, n) {
      b.classList.toggle('is-on', n === i);
      if (n === i) b.setAttribute('aria-current', 'step'); else b.removeAttribute('aria-current');
    });
    var s = steps[i];
    clock.textContent = s.dataset.clock;
    ampm.textContent = s.dataset.ampm;
    clockBox.classList.remove('tick'); void clockBox.offsetWidth; clockBox.classList.add('tick');
    day.style.setProperty('--sky', SKIES[i]);
    sticky.style.setProperty('--sun', SUNS[i]);
    sticky.style.setProperty('--night', NIGHT[i]);
    dayImage.src = 'assets/screens/' + s.dataset.screen + '.jpg';
    captureText.textContent = captureLine;
    captureButtons.hidden = false;
  }
  rail.forEach(function (button, i) {
    button.addEventListener('click', function () {
      var top = day.getBoundingClientRect().top + window.scrollY;
      var run = day.offsetHeight - sticky.offsetHeight;
      window.scrollTo({ top: top + run * (i + 0.5) / steps.length, behavior: still ? 'auto' : 'smooth' });
    });
  });
  setDay(0);

  /* ---------- drag to spin the phone ---------- */
  var drag = { on: false, x: 0, y: 0, yaw: 0, pitch: 0 };
  [heroSlot, daySlot].forEach(function (slot) {
    slot.addEventListener('pointerdown', function (e) {
      drag.on = true; drag.x = e.clientX; drag.y = e.clientY;
      slot.setPointerCapture(e.pointerId);
    });
    slot.addEventListener('pointermove', function (e) {
      if (!drag.on) return;
      drag.yaw += (e.clientX - drag.x) * 0.012;
      drag.pitch = clamp(drag.pitch + (e.clientY - drag.y) * 0.006, -0.6, 0.6);
      drag.x = e.clientX; drag.y = e.clientY;
    });
    ['pointerup', 'pointercancel', 'lostpointercapture'].forEach(function (name) {
      slot.addEventListener(name, function () { drag.on = false; });
    });
  });

  /* ---------- 3D scene ---------- */
  var canvas = $('#gl'), scene = null, sceneReady = false, sceneDrawn = false;
  var screenNames = ['home', 'records', 'split', 'upi', 'dates', 'forecast'];
  if (window.LedgerScene) scene = window.LedgerScene.create(canvas, screenNames);
  if (scene) {
    scene.ready.then(function () { sceneReady = true; root.classList.add('has-gl'); sizeScene(); })
      .catch(function (e) { console.warn('3D phone unavailable', e); });
    canvas.addEventListener('webglcontextlost', function () { sceneReady = false; root.classList.remove('has-gl'); });
  }
  function sizeScene() { if (scene) scene.resize(root.clientWidth, window.innerHeight); }

  var yawNow = -0.42, shown = 'home', fade = { from: 'home', to: 'home', mix: 1 };

  function phonePose(time, dt) {
    var vh = window.innerHeight, y = window.scrollY;
    var dayBox = day.getBoundingClientRect();
    var dayTop = dayBox.top + y;
    var run = Math.max(1, day.offsetHeight - sticky.offsetHeight);
    var slot = daySlot.getBoundingClientRect();
    var goalYaw, px, py, h, pitch, roll, want;

    if (y < dayTop) {
      // Travelling from the hero down to the day: one full turn on the way.
      var e = ease(clamp(y / dayTop, 0, 1));
      var from = heroSlot.getBoundingClientRect();
      var stickyBox = sticky.getBoundingClientRect();
      px = lerp(from.left + from.width / 2, slot.left + slot.width / 2, e);
      py = lerp(from.top + from.height / 2, slot.top - stickyBox.top + slot.height / 2, e);
      h = lerp(from.height, slot.height, e);
      goalYaw = lerp(-0.42, YAW[0] + TAU, e);
      pitch = lerp(0.07, 0.03, e);
      roll = lerp(0.075, -0.02, e);
      want = 'home';
      setDay(0);
    } else {
      var i = clamp(Math.floor((y - dayTop) / run * steps.length), 0, steps.length - 1);
      setDay(i);
      px = slot.left + slot.width / 2; py = slot.top + slot.height / 2; h = slot.height;
      goalYaw = YAW[i] + (i + 1) * TAU;
      pitch = 0.03; roll = -0.02;
    }

    if (still) yawNow = goalYaw;
    else {
      // A jump across several steps should not whirl the phone round and round.
      if (Math.abs(goalYaw - yawNow) > TAU * 1.5) yawNow = goalYaw - Math.sign(goalYaw - yawNow) * TAU;
      yawNow = damp(yawNow, goalYaw, 6.5, dt);
    }
    // The screen changes while the phone's back is turned.
    if (y >= dayTop) want = steps[clamp(Math.round(yawNow / TAU) - 1, 0, steps.length - 1)].dataset.screen;

    if (still) {
      if (want !== shown) { fade = { from: shown, to: want, mix: 0 }; shown = want; }
      fade.mix = Math.min(1, fade.mix + dt * 4);
    } else { shown = want; fade = { from: want, to: want, mix: 1 }; }

    if (!drag.on) {
      drag.yaw = damp(drag.yaw, Math.round(drag.yaw / TAU) * TAU, 4, dt);
      drag.pitch = damp(drag.pitch, 0, 5, dt);
    }

    if (py + h / 2 < -30 || py - h / 2 > vh + 30) return null;
    var float = still ? 0 : Math.sin(time * 1.15);
    return {
      x: px, y: py + float * 7, h: h,
      rx: pitch + (still ? 0 : tilt.y * 0.13) + drag.pitch,
      ry: yawNow + (still ? 0 : tilt.x * 0.24) + drag.yaw,
      rz: roll + float * 0.008,
      from: fade.from, to: fade.to, mix: fade.mix
    };
  }

  /* Coins circle the phone at the top of the page and scatter as you leave. */
  var COINS = [];
  for (var c = 0; c < 15; c++) {
    var passes = c % 3 === 0;
    COINS.push({
      passes: passes, angle: c * 2.399, radius: 0.3 + (c % 5) * 0.056,
      height: (c % 2 ? 1 : -1) * (passes ? 0.47 + (c % 4) * 0.025 : 0.08 + (c * 7 % 10) / 28),
      size: 0.038 + (c % 4) * 0.012, speed: 0.15 + (c % 3) * 0.06, spin: 0.7 + (c % 5) * 0.28
    });
  }
  function heroCoins(time, out) {
    var vh = window.innerHeight, leave = clamp(window.scrollY / (vh * 0.7), 0, 1);
    if (leave >= 1) return;
    var box = heroSlot.getBoundingClientRect();
    var cx = box.left + box.width / 2, cy = box.top + box.height / 2, h = box.height;
    var count = root.clientWidth < 600 ? 9 : COINS.length;
    for (var i = 0; i < count; i++) {
      var k = COINS[i], a = k.angle + time * k.speed, spread = 1 + leave * 1.9;
      var x = cx + Math.cos(a) * h * k.radius * spread;
      var y = cy + k.height * h * spread + Math.sin(time * 0.9 + k.angle) * 12 - leave * leave * 260;
      var dx = x - pointer.x, dy = y - pointer.y, d = Math.sqrt(dx * dx + dy * dy) || 1;
      if (d < 150) { x += dx / d * (150 - d) * 0.45; y += dy / d * (150 - d) * 0.45; }
      var depth = k.passes ? Math.sin(a) * h * 0.24 : -h * (0.22 + 0.1 * Math.sin(a));
      out.push({ x: x, y: y, z: depth, size: h * k.size, rx: Math.sin(time * 0.6 + i) * 0.5, ry: time * k.spin + i, rz: (i % 3 - 1) * 0.35, alpha: 1 - leave });
    }
  }

  /* At the end the coins come to rest as a tidy bar chart. */
  var coinSlot = $('#coinSlot'), STACKS = [2, 4, 3, 6, 8];
  function bounce(t) {
    if (t < 0.64) return Math.pow(t / 0.64, 2);
    var u = (t - 0.82) / 0.18;
    return 1 - (1 - u * u) * 0.07;
  }
  function stackCoins(out) {
    var box = coinSlot.getBoundingClientRect(), vh = window.innerHeight;
    if (!box.width || box.top > vh || box.bottom < 0) return;
    var d = Math.min(box.width / 6.4, 62), n = 0;
    STACKS.forEach(function (count, column) {
      for (var j = 0; j < count; j++, n++) {
        var q = still ? 1 : clamp((performance.now() / 1000 - stackClock - n * 0.055) / 0.6, 0, 1);
        if (q <= 0) continue;
        var rest = box.bottom - d * 0.28 - j * d * 0.185;
        out.push({ x: box.left + (column + 0.5) * box.width / STACKS.length, y: rest - (1 - bounce(q)) * 260, z: 0, size: d, rx: -1.18, ry: 0, rz: (1 - q) * (column - 2) * 0.5, alpha: Math.min(1, q * 3) });
      }
    });
  }
  var stackClock = 0;
  function watchStack() {
    var box = coinSlot.getBoundingClientRect(), vh = window.innerHeight;
    if (box.top > vh) stackClock = 0;
    else if (!stackClock && box.top < vh * 0.86) stackClock = performance.now() / 1000;
  }

  function burstCoins(dt, out) {
    bursts = bursts.filter(function (b) {
      b.age += dt; b.vy += 900 * dt; b.x += b.vx * dt; b.y += b.vy * dt;
      out.push({ x: b.x, y: b.y, z: 200, size: b.size, rx: b.age * b.spin, ry: b.age * 7, rz: b.spin, alpha: clamp(1.5 - b.age, 0, 1) });
      return b.age < 1.5;
    });
  }

  /* ---------- nudges ---------- */
  var LINES = {
    hinglish: {
      due: [['Bas ek din, boss', '{name} kal due. Aaj kar do, kal chai ke saath chill ☕ {amount}'], ['Kal {name} ka din hai ⏰', "{amount} ready rakho. 'Bhool gaya' wala dialogue ab purana ho gaya."], ['Psst… kal {name}', 'Late fee aapka intezaar kar rahi hai. Usse disappoint karo 😎 {amount}']],
      card: [['Credit card yaad kar raha hai 💳', "{name}: {amount} {when} tak. 'Minimum due' wale jaal se bacho."], ['Swipe kiya tha na? 😏', 'Ab {name} ke {amount} chukane ka time: {when}. Interest mehnga dost hai.']],
      budget: [['{category} budget {percent}% ho gaya 🫣', 'Bas {left} bacha hai. Online order ko thoda rest do.'], ['Yellow card 🟨', '{category}: {percent}% use. Mahina abhi baaki hai mere dost. Bacha: {left}']],
      caught: [['{amount} gaya {name} pe 💸', '{category} mein daal doon? Ek tap, kaam khatam.'], ['Pakda gaya kharcha 🕵️', '{name}: {amount}. Mera andaza: {category}. Sahi hai?']],
      week: [['Hafta report: shabaash 👏', '{amount} kharch, pichhle hafte se {percent}% kam. Wallet ne hug bheja hai.'], ['Control mein ho aap 😎', 'Is hafte {amount}, {percent}% ki bachat. Top: {category}.']],
      owed: [['Udhaar wapsi alert 💌', '{name} se {amount} lena hai ({when}). Pyaar se yaad dila do.'], ['Aapka paisa ghar aana chahta hai 🏠', '{name} ke paas {amount}. Due: {when}.']]
    },
    english: {
      due: [['One day left, boss', '{name} is due tomorrow. Do it today, sip coffee tomorrow ☕ {amount}'], ['Tomorrow is {name} day ⏰', "Keep {amount} ready. 'I forgot' has been retired."]],
      card: [['Your card remembers 💳', "{name}: {amount} due {when}. 'Minimum due' is a trap."], ['Remember that swipe? 😏', '{name} wants {amount} {when}. Interest is an expensive friend.']],
      budget: [['{category} budget at {percent}% 🫣', '{left} left. Let the delivery app rest a little.'], ['Yellow card 🟨', '{category}: {percent}% used and the month is not over. Left: {left}']],
      caught: [['{amount} went to {name} 💸', 'File it under {category}? One tap and done.'], ['Caught one 🕵️', '{name}: {amount}. My guess is {category}. Right?']],
      week: [['Weekly report: take a bow 👏', '{amount} spent, {percent}% less than last week. Your wallet sends a hug.']],
      owed: [['Your money wants to come home 🏠', '{name} owes you {amount}, due {when}. Nudge them kindly.']]
    },
    hindi: {
      due: [['कल {name} का दिन है ⏰', "{amount} तैयार रखिए। 'भूल गया' वाला बहाना अब पुराना है।"]],
      card: [['क्रेडिट कार्ड याद कर रहा है 💳', "{name}: {amount} {when} तक। 'मिनिमम ड्यू' के जाल से बचिए।"]],
      budget: [['{category} बजट {percent}% 🫣', 'बस {left} बचा है। ऑनलाइन ऑर्डर को आराम दीजिए।']],
      caught: [['{amount} गए {name} को 💸', '{category} में डाल दूँ? एक टैप और काम ख़त्म।']],
      week: [['हफ़्ते की रिपोर्ट: शाबाश 👏', '{amount} ख़र्च, पिछले हफ़्ते से {percent}% कम।']],
      owed: [['उधार वापसी 💌', '{name} से {amount} लेना है ({when})। प्यार से याद दिलाइए।']]
    },
    plain: {
      due: [['{name} due tomorrow', '{amount}']],
      card: [['Card payment due {when}', '{name}: {amount}']],
      budget: [['{category} budget {percent}% used', '{left} left']],
      caught: [['Payment of {amount}', '{name}. Suggested: {category}']],
      week: [['Weekly summary', 'Spent {amount}, {percent}% less than last week']],
      owed: [['Repayment expected {when}', '{name} owes you {amount}']]
    }
  };
  var VALUES = {
    due: { name: 'Rent', amount: '₹18,000' },
    card: { name: 'Travel Card', amount: '₹12,480', days: 2 },
    budget: { category: 'Dining', percent: 82, left: '₹990' },
    caught: { name: 'Dosa corner', amount: '₹180', category: 'Dining & Coffee' },
    week: { amount: '₹6,240', percent: 14, category: 'Groceries' },
    owed: { name: 'Priya', amount: '₹2,400', days: 6 }
  };
  var WHEN = {
    hinglish: function (d) { return d + ' din mein'; }, english: function (d) { return 'in ' + d + ' days'; },
    hindi: function (d) { return d + ' दिन में'; }, plain: function (d) { return 'in ' + d + ' days'; }
  };
  var stack = $('#stack'), voice = 'hinglish', rotation = {}, touched = 0;

  function words(moment, variant) {
    var list = LINES[voice][moment], pair = list[variant % list.length], v = VALUES[moment];
    return pair.map(function (t) {
      return t.replace(/\{(\w+)\}/g, function (_, k) { return k === 'when' ? WHEN[voice](v.days) : String(v[k]); });
    });
  }
  function fill(note) {
    var text = words(note.dataset.moment, Number(note.dataset.variant));
    $('b', note).textContent = text[0];
    $('p', note).textContent = text[1];
    note.lang = voice === 'hindi' ? 'hi' : 'en';
  }
  function push(moment) {
    var note = document.createElement('article');
    note.className = 'note';
    note.dataset.moment = moment;
    rotation[moment] = rotation[moment] === undefined ? 0 : rotation[moment] + 1;
    note.dataset.variant = rotation[moment];
    note.innerHTML = '<header><i>L</i>LedgerFlow<time>now</time></header><b></b><p></p>';
    if (moment === 'caught') {
      var actions = document.createElement('div');
      actions.className = 'actions';
      actions.innerHTML = '<span>✓ Dining &amp; Coffee</span><span>Change</span>';
      note.appendChild(actions);
    }
    fill(note);
    swipeable(note);
    $$('time', stack).forEach(function (t) { t.textContent = 'earlier'; });
    stack.insertBefore(note, stack.firstChild);
    // Keep only what fits on the lock screen.
    while (stack.children.length > 1 && (stack.children.length > 4 || stack.offsetHeight > $('#lock').clientHeight - 190)) {
      stack.removeChild(stack.lastChild);
    }
  }
  function swipeable(note) {
    var startX = null, dx = 0;
    note.addEventListener('pointerdown', function (e) { startX = e.clientX; dx = 0; touched = Date.now(); note.setPointerCapture(e.pointerId); });
    note.addEventListener('pointermove', function (e) {
      if (startX === null) return;
      dx = e.clientX - startX;
      note.style.transform = 'translateX(' + dx + 'px) rotate(' + dx / 28 + 'deg)';
    });
    function end() {
      if (startX === null) return;
      startX = null;
      if (Math.abs(dx) > 90) {
        note.style.transform = '';
        note.style.setProperty('--away', (dx > 0 ? 130 : -130) + '%');
        note.style.setProperty('--turn', (dx > 0 ? 10 : -10) + 'deg');
        note.classList.add('gone');
        setTimeout(function () { note.remove(); }, still ? 0 : 340);
      } else note.style.transform = '';
    }
    note.addEventListener('pointerup', end);
    note.addEventListener('pointercancel', end);
  }
  $$('#voices button').forEach(function (button) {
    button.addEventListener('click', function () {
      voice = button.dataset.voice; touched = Date.now();
      $$('#voices button').forEach(function (b) { b.setAttribute('aria-pressed', String(b === button)); });
      $$('.note', stack).forEach(function (n) {
        fill(n);
        n.style.animation = 'none'; void n.offsetWidth; n.style.animation = '';
      });
    });
  });
  $$('#moments button').forEach(function (button) {
    button.addEventListener('click', function () { touched = Date.now(); push(button.dataset.moment); });
  });
  ['week', 'caught', 'due'].forEach(push);
  var ORDER = ['card', 'budget', 'owed', 'week', 'caught', 'due'], turn = 0, lockSeen = false;
  new IntersectionObserver(function (e) { lockSeen = e[0].isIntersecting; }, { threshold: 0.5 }).observe($('#lock'));
  setInterval(function () {
    if (lockSeen && !still && !document.hidden && Date.now() - touched > 9000) push(ORDER[turn++ % ORDER.length]);
  }, 3400);

  var lock = $('#lock');
  if (finePointer) {
    $('.nudges').addEventListener('pointermove', function (e) {
      if (still) return;
      var b = lock.getBoundingClientRect();
      lock.style.setProperty('--ry', clamp((e.clientX - b.left - b.width / 2) / 40, -16, 16) + 'deg');
      lock.style.setProperty('--rx', clamp((b.top + b.height / 2 - e.clientY) / 70, -8, 8) + 'deg');
    });
  }

  /* ---------- forecast toy ---------- */
  var DAYS = 13; // 18 to 30 November
  var spend = $('#spend'), chart = $('#fcChart'), extras = {}, line = null, goal = null, hover = null;
  function forecast(daily) {
    var events = { 4: [{ amount: -1480, name: 'Electricity' }] };
    if (extras.trip) (events[7] = events[7] || []).push({ amount: -6000, name: 'Goa tickets' });
    if (extras.bike) (events[9] = events[9] || []).push({ amount: -2340, name: 'Insurance' });
    var points = [], mid = 11520, low = 11520, high = 11520;
    for (var i = 0; i < DAYS; i++) {
      if (i) { mid -= daily; low -= daily * 1.2; high -= daily * 0.8; }
      (events[i] || []).forEach(function (e) { mid += e.amount; low += e.amount; high += e.amount; });
      points.push({ mid: mid, low: low, high: high, events: events[i] || [] });
    }
    return points;
  }
  function dateText(i) { return (18 + i) + ' Nov'; }
  function readForecast() {
    var daily = Number(spend.value);
    goal = forecast(daily);
    if (!line) line = goal.map(function (p) { return { mid: p.mid, low: p.low, high: p.high, events: p.events }; });
    var end = goal[DAYS - 1], zero = -1, lowest = 0;
    goal.forEach(function (p, i) {
      if (zero < 0 && p.mid < 0) zero = i;
      if (p.mid < goal[lowest].mid) lowest = i;
      line[i].events = p.events;
    });
    var tone = end.mid < 0 || zero >= 0 ? 'bad' : (end.mid < daily * 30 / 4 || end.low < 0 ? 'watch' : 'good');
    var look = {
      good: ['😎', 'Month end sorted lag raha hai'], watch: ['😬', 'Month end thoda tight hai'],
      bad: ['🚨', 'Month se pehle paisa khatam ho sakta hai']
    }[tone];
    var box = $('.fc'), emoji = $('#fcEmoji');
    if (box.dataset.tone !== tone) { emoji.classList.remove('pop'); void emoji.offsetWidth; emoji.classList.add('pop'); }
    box.dataset.tone = tone;
    emoji.textContent = look[0];
    $('#fcHeadline').textContent = look[1];
    $('#fcFigure').textContent = rupees(Math.round(end.mid));
    $('#fcLow').textContent = dateText(lowest) + ' · ' + rupees(Math.round(goal[lowest].mid));
    $('#fcZero').textContent = zero < 0 ? 'Not before the 30th' : dateText(zero);
    $('#spendOut').textContent = rupees(daily);
    spend.style.setProperty('--fill', ((daily - spend.min) / (spend.max - spend.min) * 100) + '%');
    if (still) line = goal.map(function (p) { return Object.assign({}, p); });
    drawChart();
  }
  function drawChart() {
    var w = chart.clientWidth, h = chart.clientHeight;
    if (!w || !line) return;
    var left = 46, right = 14, top = 36, bottom = 26;
    var min = Math.min(0, Math.min.apply(null, line.map(function (p) { return p.low; })));
    var max = Math.max.apply(null, line.map(function (p) { return p.high; }));
    var step = [2000, 5000, 10000, 20000].filter(function (s) { return (max - min) / s <= 4.5; })[0] || 20000;
    min = Math.floor(min / step) * step; max = Math.ceil(max / step) * step;
    var X = function (i) { return left + i / (DAYS - 1) * (w - left - right); };
    var Y = function (v) { return top + (max - v) / (max - min) * (h - top - bottom); };
    var out = '';
    for (var v = min; v <= max; v += step) {
      out += '<line x1="' + left + '" x2="' + (w - right) + '" y1="' + Y(v) + '" y2="' + Y(v) + '" stroke="' + (v === 0 ? '#ff7a63' : 'rgba(255,255,255,.09)') + '"' + (v === 0 ? ' stroke-dasharray="5 5" stroke-width="1.5"' : '') + '/>';
      out += '<text x="' + (left - 8) + '" y="' + (Y(v) + 4) + '" text-anchor="end">' + (v ? v / 1000 + 'k' : '0') + '</text>';
    }
    [0, 4, 8, 12].forEach(function (i) {
      out += '<text x="' + X(i) + '" y="' + (h - 6) + '" text-anchor="' + (i === 0 ? 'start' : i === 12 ? 'end' : 'middle') + '">' + dateText(i) + '</text>';
    });
    var upper = line.map(function (p, i) { return X(i) + ',' + Y(p.high); });
    var lower = line.map(function (p, i) { return X(i) + ',' + Y(p.low); }).reverse();
    var middle = line.map(function (p, i) { return (i ? 'L' : 'M') + X(i) + ' ' + Y(p.mid); }).join('');
    var zeroY = clamp(Y(0), 0, h);
    out += '<defs><clipPath id="above"><rect x="0" y="0" width="' + w + '" height="' + zeroY + '"/></clipPath><clipPath id="below"><rect x="0" y="' + zeroY + '" width="' + w + '" height="' + (h - zeroY) + '"/></clipPath></defs>';
    out += '<polygon points="' + upper.concat(lower).join(' ') + '" fill="rgba(110,242,180,.15)"/>';
    out += '<path d="' + middle + '" fill="none" stroke="#6ef2b4" stroke-width="3" stroke-linejoin="round" stroke-linecap="round" clip-path="url(#above)"/>';
    out += '<path d="' + middle + '" fill="none" stroke="#ff7a63" stroke-width="3" stroke-linejoin="round" stroke-linecap="round" clip-path="url(#below)"/>';
    line.forEach(function (p, i) {
      if (!p.events.length) return;
      out += '<circle cx="' + X(i) + '" cy="' + Y(p.mid) + '" r="5" fill="#ffb11f" stroke="#051b13" stroke-width="2"/>';
      if (w > 480) out += '<text x="' + X(i) + '" y="' + (Y(p.mid) + 24) + '" text-anchor="middle">' + p.events[0].name + '</text>';
    });
    var last = line[DAYS - 1];
    out += '<circle cx="' + X(DAYS - 1) + '" cy="' + Y(last.mid) + '" r="7" fill="' + (last.mid < 0 ? '#ff7a63' : '#6ef2b4') + '" stroke="#051b13" stroke-width="3"/>';
    out += '<text x="' + (w - right) + '" y="14" text-anchor="end" style="fill:#ffb11f">Salary lands 1 Dec →</text>';
    if (hover !== null) out += '<line x1="' + X(hover) + '" x2="' + X(hover) + '" y1="' + top + '" y2="' + (h - bottom) + '" stroke="rgba(255,255,255,.5)"/><circle cx="' + X(hover) + '" cy="' + Y(line[hover].mid) + '" r="5" fill="#fff"/>';
    chart.innerHTML = '<svg viewBox="0 0 ' + w + ' ' + h + '" role="img" aria-label="Expected money in hand from 18 to 30 November">' + out + '</svg>';
    if (hover !== null) {
      var tip = document.createElement('div');
      tip.className = 'fc-tip';
      tip.textContent = dateText(hover) + ' · ' + rupees(Math.round(goal[hover].mid));
      tip.style.left = clamp(X(hover), 70, w - 70) + 'px';
      chart.appendChild(tip);
    }
  }
  function overChart(e) {
    var b = chart.getBoundingClientRect();
    hover = clamp(Math.round((e.clientX - b.left - 46) / (b.width - 60) * (DAYS - 1)), 0, DAYS - 1);
    drawChart();
  }
  chart.addEventListener('pointermove', overChart);
  chart.addEventListener('pointerdown', overChart);
  chart.addEventListener('pointerleave', function () { hover = null; drawChart(); });
  spend.addEventListener('input', readForecast);
  $$('[data-extra]').forEach(function (b) {
    b.addEventListener('click', function () {
      var on = b.getAttribute('aria-pressed') !== 'true';
      b.setAttribute('aria-pressed', String(on));
      extras[b.dataset.extra] = on;
      readForecast();
    });
  });
  function easeChart(dt) {
    if (!goal) return;
    var moving = false;
    line.forEach(function (p, i) {
      ['mid', 'low', 'high'].forEach(function (k) {
        if (Math.abs(p[k] - goal[i][k]) > 1) { p[k] = damp(p[k], goal[i][k], 11, dt); moving = true; }
        else p[k] = goal[i][k];
      });
    });
    if (moving) drawChart();
  }
  readForecast();

  /* ---------- split ---------- */
  var bill = $('#bill'), me = $('#me'), pie = $('#pie'), shareText = $('#shareText'), asked = null;
  var SLICES = ['#ffb11f', '#6ef2b4', '#ffe0a8', '#ff9a73', '#c9ee6e', '#a8dcff'];
  function equalShares(total, people) {
    var each = Math.floor(total / people), spare = total % people, out = [];
    for (var i = 0; i < people; i++) out.push(each + (i < spare ? 1 : 0));
    return out;
  }
  function split(spin) {
    var total = Math.round(clamp(Number(bill.value) || 0, 0, 1000000) * 100);
    var friends = $$('#friends button[aria-pressed="true"]').map(function (b) { return b.dataset.name; });
    var people = (me.checked ? ['Aap'] : []).concat(friends);
    pie.innerHTML = '';
    if (!total || !friends.length) {
      pie.innerHTML = '<text x="0" y="4" style="fill:#ffe9c9;font-size:12px">' + (total ? 'Ek dost to chuno' : 'Bill amount likho') + '</text>';
      shareText.textContent = total ? 'Add a friend to split with.' : 'Enter the bill amount.';
      return;
    }
    var shares = equalShares(total, people.length), angle = -Math.PI / 2;
    if (friends.indexOf(asked) < 0) asked = friends[0];
    var body = '';
    people.forEach(function (name, i) {
      var next = angle + TAU / people.length, mid = (angle + next) / 2, r = 100;
      var colour = SLICES[i % SLICES.length], money = rupees(shares[i] / 100, true);
      var shape = people.length === 1 ? '<circle r="' + r + '" fill="' + colour + '"/>'
        : '<path d="M0 0L' + r * Math.cos(angle) + ' ' + r * Math.sin(angle) + 'A' + r + ' ' + r + ' 0 0 1 ' + r * Math.cos(next) + ' ' + r * Math.sin(next) + 'Z" fill="' + colour + '" stroke="#5a140b" stroke-width="2.5"/>';
      var lx = people.length === 1 ? 0 : 63 * Math.cos(mid), ly = people.length === 1 ? 0 : 63 * Math.sin(mid);
      body += '<g data-name="' + name + '" style="cursor:pointer">' + shape + '<text x="' + lx + '" y="' + (ly - 2) + '">' + name + '</text><text class="amt" x="' + lx + '" y="' + (ly + 11) + '">' + money + '</text></g>';
      angle = next;
    });
    pie.innerHTML = body;
    if (spin) { pie.classList.remove('spin'); void pie.getBoundingClientRect(); pie.classList.add('spin'); }
    var owes = shares[people.indexOf(asked)];
    shareText.textContent = 'Hi ' + asked + ', ' + rupees(owes / 100, true) + ' is pending from our split 🙂 UPI ID: yourname@bank — or scan the QR. Sent with LedgerFlow.';
  }
  bill.addEventListener('input', function () { split(false); });
  me.addEventListener('change', function () { split(true); });
  $$('[data-bill]').forEach(function (b) { b.addEventListener('click', function () { bill.value = b.dataset.bill; split(true); }); });
  $$('#friends button').forEach(function (b) {
    b.addEventListener('click', function () {
      var on = b.getAttribute('aria-pressed') !== 'true';
      b.setAttribute('aria-pressed', String(on));
      if (on) asked = b.dataset.name;
      split(true);
    });
  });
  pie.addEventListener('click', function (e) {
    var g = e.target.closest('g');
    if (g && g.dataset.name !== 'Aap') { asked = g.dataset.name; split(false); }
  });
  split(false);
  var plate = $('#plate');
  if (finePointer) {
    $('#split').addEventListener('pointermove', function (e) {
      if (still) return;
      var b = plate.getBoundingClientRect();
      plate.style.setProperty('--ty', clamp((e.clientX - b.left - b.width / 2) / 32, -18, 18) + 'deg');
      plate.style.setProperty('--tx', clamp(24 - (e.clientY - b.top - b.height / 2) / 28, 6, 40) + 'deg');
    });
  }

  /* ---------- screen ring ---------- */
  var stage = $('#ringStage'), ring = $('#ring'), cards = $$('figure', ring), caption = $('#ringCaption');
  var SPAN = 360 / cards.length, radius = 0, angleNow = 0, angleGoal = 0, spinDrag = null, idle = 0, front = -1, ringSeen = false, speed = 0;
  function sizeRing() {
    var w = ring.offsetWidth;
    radius = Math.round(w / 2 / Math.tan(Math.PI / cards.length) + w * 0.1);
    cards.forEach(function (card, i) { card.style.transform = 'rotateY(' + i * SPAN + 'deg) translateZ(' + radius + 'px)'; });
  }
  function turnTo(i) { angleGoal = Math.round(angleGoal / SPAN) * SPAN; angleGoal = -i * SPAN + Math.round((angleGoal + i * SPAN) / 360) * 360; idle = 0; }
  function stepRing(d) { angleGoal = (Math.round(angleGoal / SPAN) - d) * SPAN; idle = 0; }
  $('#ringPrev').addEventListener('click', function () { stepRing(-1); });
  $('#ringNext').addEventListener('click', function () { stepRing(1); });
  stage.addEventListener('keydown', function (e) {
    if (e.key === 'ArrowLeft') { stepRing(-1); e.preventDefault(); }
    if (e.key === 'ArrowRight') { stepRing(1); e.preventDefault(); }
  });
  stage.addEventListener('pointerdown', function (e) {
    spinDrag = { x: e.clientX, start: e.clientX, moved: 0, card: e.target.closest('figure') };
    speed = 0; stage.setPointerCapture(e.pointerId);
  });
  stage.addEventListener('pointermove', function (e) {
    if (!spinDrag) return;
    var d = (e.clientX - spinDrag.x) * 0.26;
    spinDrag.x = e.clientX; spinDrag.moved += Math.abs(d);
    angleGoal += d; angleNow = angleGoal; speed = d; idle = 0;
  });
  function release() {
    if (!spinDrag) return;
    if (spinDrag.moved < 2 && spinDrag.card) turnTo(cards.indexOf(spinDrag.card));
    else angleGoal = Math.round((angleGoal + speed * 9) / SPAN) * SPAN;
    spinDrag = null;
  }
  stage.addEventListener('pointerup', release);
  stage.addEventListener('pointercancel', release);
  new IntersectionObserver(function (e) { ringSeen = e[0].isIntersecting; }).observe(stage);
  function spinRing(dt) {
    if (!ringSeen) return;
    idle += dt;
    if (!spinDrag && !still && idle > 3.2) { stepRing(1); }
    if (!spinDrag) angleNow = still ? angleGoal : damp(angleNow, angleGoal, 6, dt);
    ring.style.transform = 'translateZ(' + -radius + 'px) rotateY(' + angleNow + 'deg)';
    cards.forEach(function (card, i) {
      var off = Math.abs(((i * SPAN + angleNow) % 360 + 540) % 360 - 180);
      card.style.filter = 'brightness(' + clamp(1 - off / 150, 0.35, 1).toFixed(2) + ')';
    });
    var now = ((Math.round(-angleNow / SPAN) % cards.length) + cards.length) % cards.length;
    if (now !== front) { front = now; caption.textContent = cards[now].dataset.caption; }
  }

  /* ---------- screen preview beside the ledger ---------- */
  var peek = $('#peek'), peekImage = $('img', peek);
  if (finePointer) {
    $$('[data-preview]').forEach(function (row) {
      row.addEventListener('pointerenter', function () { peekImage.src = 'assets/screens/' + row.dataset.preview + '.jpg'; peek.classList.add('on'); });
      row.addEventListener('pointermove', function (e) {
        var x = e.clientX - 230 > 10 ? e.clientX - 230 : e.clientX + 40;
        peek.style.transform = 'translate(' + x + 'px,' + clamp(e.clientY - 200, 80, window.innerHeight - 420) + 'px) rotate(-4deg)';
      });
      row.addEventListener('pointerleave', function () { peek.classList.remove('on'); });
    });
  }

  /* ---------- small touches ---------- */
  if (finePointer) {
    $$('.magnetic').forEach(function (b) {
      b.addEventListener('pointermove', function (e) {
        if (still) return;
        var r = b.getBoundingClientRect();
        b.style.transform = 'translate(' + (e.clientX - r.left - r.width / 2) * 0.16 + 'px,' + (e.clientY - r.top - r.height / 2) * 0.3 + 'px)';
      });
      b.addEventListener('pointerleave', function () { b.style.transform = ''; });
    });
    var foot = $('.foot'), mark = $('.wordmark');
    foot.addEventListener('pointermove', function (e) {
      var r = mark.getBoundingClientRect();
      mark.style.setProperty('--mx', (e.clientX - r.left) + 'px');
      mark.style.setProperty('--my', (e.clientY - r.top) + 'px');
    });
  }

  var copy = $('#copySha');
  copy.addEventListener('click', function () {
    var code = $('#sha');
    function select() {
      var range = document.createRange(); range.selectNodeContents(code);
      var s = window.getSelection(); s.removeAllRanges(); s.addRange(range);
      copy.textContent = 'Selected';
    }
    if (navigator.clipboard) navigator.clipboard.writeText(code.textContent).then(function () { copy.textContent = 'Copied'; }, select);
    else select();
    setTimeout(function () { copy.textContent = 'Copy'; }, 2200);
  });

  /* A newer release updates the buttons by itself, from the same file the app's updater reads. */
  var REPO = 'https://github.com/itripathiharsh/LedgerFlow/releases/download/';
  if (window.fetch) {
    fetch('https://raw.githubusercontent.com/itripathiharsh/LedgerFlow/main/update-manifest.json', { cache: 'no-store' })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (m) {
        if (!m || !(m.versionCode > 23) || String(m.apkUrl).indexOf(REPO) !== 0 || !/^[0-9a-f]{64}$/.test(m.sha256) || !/^\d+\.\d+\.\d+$/.test(m.versionName)) return;
        $$('[data-download]').forEach(function (a) { a.href = m.apkUrl; });
        $$('[data-meta]').forEach(function (s) { s.textContent = 'v' + m.versionName + ' · ' + (m.apkSizeBytes / 1e6).toFixed(1) + ' MB'; });
        $('#sha').textContent = m.sha256;
      })
      .catch(function () { /* offline: the built-in release details stay */ });
  }

  /* ---------- navigation ---------- */
  var nav = $('#nav'), progress = $('.progress'), links = $$('nav a', nav);
  var sections = links.map(function (a) { return $(a.getAttribute('href')); });
  function updateNav() {
    var y = window.scrollY, max = root.scrollHeight - window.innerHeight;
    nav.classList.toggle('is-solid', y > 24);
    progress.style.transform = 'scaleX(' + (max > 0 ? y / max : 0) + ')';
    var here = null, middle = window.innerHeight * 0.45;
    sections.forEach(function (s, i) { if (s.getBoundingClientRect().top < middle) here = i; });
    if (here !== null && $('#download').getBoundingClientRect().top < middle) here = null;
    links.forEach(function (a, i) { a.classList.toggle('is-here', i === here); });
  }

  /* ---------- one loop for everything that moves ---------- */
  var last = performance.now(), clockTime = 0, lastY = window.scrollY, velocity = 0, chips = $$('.chip');
  function frame(now) {
    var dt = Math.min(0.05, (now - last) / 1000);
    last = now;
    if (!still) clockTime += dt;
    var y = window.scrollY, vh = window.innerHeight;
    velocity = damp(velocity, Math.abs(y - lastY) / Math.max(dt, 0.001), 8, dt);
    lastY = y;
    tilt.x = damp(tilt.x, pointer.x < 0 ? 0 : pointer.nx, 4, dt);
    tilt.y = damp(tilt.y, pointer.x < 0 ? 0 : pointer.ny, 4, dt);
    updateNav();

    if (y < hero.offsetHeight) {
      if (!still) {
        drawFlow(clockTime);
        chips.forEach(function (chip) {
          var depth = Number(chip.dataset.depth);
          chip.style.setProperty('--px', (-tilt.x * depth).toFixed(1) + 'px');
          chip.style.setProperty('--py', (-tilt.y * depth * 0.6 - y * depth / 260).toFixed(1) + 'px');
        });
      }
    }
    if (!still) {
      tickerWidth = tickerWidth || track.scrollWidth / 2;
      tickerShift = (tickerShift + (46 + Math.min(velocity, 2200) * 0.22) * dt) % tickerWidth;
      track.style.transform = 'translateX(' + -tickerShift + 'px)';
    }

    // The day's text follows the scroll even where 3D is unavailable.
    var dayBox = day.getBoundingClientRect();
    var run = Math.max(1, day.offsetHeight - sticky.offsetHeight);
    var along = clamp(-dayBox.top / run, 0, 1);
    if (dayBox.top < vh && dayBox.bottom > 0) {
      var arc = Math.sin(Math.PI * (along * 0.86 + 0.07));
      sun.style.transform = 'translate(' + root.clientWidth * (0.52 + along * 0.44) + 'px,' + sticky.offsetHeight * (0.86 - arc * 0.7) + 'px)';
    }

    var pose = null;
    if (sceneReady) pose = phonePose(clockTime, dt);
    else if (dayBox.top <= 0) setDay(clamp(Math.floor(along * steps.length), 0, steps.length - 1));

    var showCapture = dayIndex === 1 && dayBox.top < vh * 0.15 && dayBox.bottom > vh * 0.85;
    if (showCapture) {
      var s = daySlot.getBoundingClientRect();
      capture.style.left = s.left + s.width / 2 + 'px';
      if (root.clientWidth <= 980) { capture.style.top = s.top + s.height * 0.09 + 'px'; capture.style.bottom = 'auto'; }
      else { capture.style.bottom = Math.max(14, vh - s.bottom + s.height * 0.06) + 'px'; capture.style.top = 'auto'; }
    }
    capture.hidden = !showCapture;

    if (sceneReady) {
      var coins = [];
      heroCoins(clockTime, coins);
      watchStack();
      if (stackClock || still) stackCoins(coins);
      burstCoins(dt, coins);
      if (pose || coins.length || sceneDrawn) {
        scene.render({ phone: pose, coins: coins });
        sceneDrawn = !!(pose || coins.length);
      }
    }
    easeChart(dt);
    spinRing(dt);
    requestAnimationFrame(frame);
  }

  var resizeTimer;
  function layout() { sizeFlow(); sizeScene(); sizeRing(); tickerWidth = 0; drawChart(); if (still) drawFlow(2); }
  window.addEventListener('resize', function () { clearTimeout(resizeTimer); resizeTimer = setTimeout(layout, 80); });
  layout();
  if (document.fonts) document.fonts.ready.then(layout);
  requestAnimationFrame(frame);
})();
