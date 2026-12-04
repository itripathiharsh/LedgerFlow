/* A small WebGL2 renderer for one phone and a handful of rupee coins.
   World units are CSS pixels at z = 0, so a page element's rectangle places an object directly. */
(function () {
  'use strict';

  var PHONE_W = 1.07, PHONE_H = 2.2922, DEPTH = 0.115, SCREEN_H = 2.2222;
  var FOV_HALF = 14 * Math.PI / 180;

  /* ---------- geometry ---------- */

  function outline(w, h, r, seg) {
    var corners = [[1, 1, 0], [-1, 1, 1], [-1, -1, 2], [1, -1, 3]], points = [];
    corners.forEach(function (c) {
      var cx = c[0] * (w / 2 - r), cy = c[1] * (h / 2 - r);
      for (var i = 0; i <= seg; i++) {
        var a = (c[2] + i / seg) * Math.PI / 2;
        points.push([cx + r * Math.cos(a), cy + r * Math.sin(a), Math.cos(a), Math.sin(a)]);
      }
    });
    return points;
  }

  /* A rounded slab with bevelled edges. Materials: front cap, sides, back cap. */
  function slab(out, o) {
    var K = 4, seg = o.seg || 14, off = o.at || [0, 0, 0], rings = [], k, t;
    function ring(theta, dir) {
      var inset = o.bevel * (1 - Math.sin(theta));
      return {
        pts: outline(o.w - 2 * inset, o.h - 2 * inset, Math.max(o.r - inset, 0.0001), seg),
        z: dir * (o.d / 2 - o.bevel * (1 - Math.cos(theta))),
        s: Math.sin(theta), c: dir * Math.cos(theta)
      };
    }
    for (k = 0; k <= K; k++) rings.push(ring(k / K * Math.PI / 2, 1));
    for (k = K; k >= 0; k--) rings.push(ring(k / K * Math.PI / 2, -1));

    function put(x, y, z, nx, ny, nz, mat) {
      out.push(x + off[0], y + off[1], z + off[2], nx, ny, nz, x / o.w + 0.5, y / o.h + 0.5, mat);
    }
    function side(rg, i) {
      var p = rg.pts[i];
      put(p[0], p[1], rg.z, p[2] * rg.s, p[3] * rg.s, rg.c, o.mats[1]);
    }
    var n = rings[0].pts.length;
    for (k = 0; k < rings.length - 1; k++) {
      for (t = 0; t < n; t++) {
        var u = (t + 1) % n;
        side(rings[k], t); side(rings[k + 1], t); side(rings[k + 1], u);
        side(rings[k], t); side(rings[k + 1], u); side(rings[k], u);
      }
    }
    [[rings[0], 1, o.mats[0]], [rings[rings.length - 1], -1, o.mats[2]]].forEach(function (cap) {
      for (var i = 0; i < n; i++) {
        var a = cap[0].pts[i], b = cap[0].pts[(i + 1) % n];
        put(0, 0, cap[0].z, 0, 0, cap[1], cap[2]);
        put(a[0], a[1], cap[0].z, 0, 0, cap[1], cap[2]);
        put(b[0], b[1], cap[0].z, 0, 0, cap[1], cap[2]);
      }
    });
  }

  function phoneGeometry() {
    var v = [], back = -DEPTH / 2;
    slab(v, { w: PHONE_W, h: PHONE_H, r: 0.172, d: DEPTH, bevel: 0.034, mats: [0, 1, 2] });
    // Side buttons.
    [[0.537, 0.42, 0.26], [-0.537, 0.56, 0.17], [-0.537, 0.33, 0.17]].forEach(function (b) {
      slab(v, { w: 0.032, h: b[2], r: 0.012, d: 0.042, bevel: 0.009, mats: [1, 1, 1], at: [b[0], b[1], 0], seg: 4 });
    });
    // Camera island, two lenses and a flash.
    slab(v, { w: 0.42, h: 0.42, r: 0.13, d: 0.05, bevel: 0.016, mats: [1, 1, 2], at: [0.25, 0.83, back - 0.012] });
    [[0.335, 0.915], [0.165, 0.745]].forEach(function (l) {
      slab(v, { w: 0.146, h: 0.146, r: 0.073, d: 0.034, bevel: 0.012, mats: [1, 1, 4], at: [l[0], l[1], back - 0.04] });
    });
    slab(v, { w: 0.055, h: 0.055, r: 0.0275, d: 0.02, bevel: 0.006, mats: [1, 1, 8], at: [0.17, 0.915, back - 0.036], seg: 8 });
    // The screen.
    var x = 0.5, y = SCREEN_H / 2, z = DEPTH / 2 + 0.0015;
    [[-x, -y, 0, 0], [x, -y, 1, 0], [x, y, 1, 1], [-x, -y, 0, 0], [x, y, 1, 1], [-x, y, 0, 1]].forEach(function (p) {
      v.push(p[0], p[1], z, 0, 0, 1, p[2], p[3], 3);
    });
    return new Float32Array(v);
  }

  function coinGeometry() {
    var v = [];
    slab(v, { w: 1, h: 1, r: 0.5, d: 0.16, bevel: 0.05, mats: [6, 7, 6], seg: 14 });
    return new Float32Array(v);
  }

  /* ---------- matrices (column major) ---------- */

  function multiply(a, b) {
    var o = new Float32Array(16);
    for (var c = 0; c < 4; c++) for (var r = 0; r < 4; r++) {
      o[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
    }
    return o;
  }
  function model(x, y, z, rx, ry, rz, s) {
    var cx = Math.cos(rx), sx = Math.sin(rx), cy = Math.cos(ry), sy = Math.sin(ry), cz = Math.cos(rz), sz = Math.sin(rz);
    var T = [1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, x, y, z, 1];
    var Z = [cz, sz, 0, 0, -sz, cz, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1];
    var X = [1, 0, 0, 0, 0, cx, sx, 0, 0, -sx, cx, 0, 0, 0, 0, 1];
    var Y = [cy, 0, -sy, 0, 0, 1, 0, 0, sy, 0, cy, 0, 0, 0, 0, 1];
    var S = [s, 0, 0, 0, 0, s, 0, 0, 0, 0, s, 0, 0, 0, 0, 1];
    return multiply(multiply(multiply(multiply(T, Z), X), Y), S);
  }
  function perspective(fovy, aspect, near, far) {
    var f = 1 / Math.tan(fovy / 2), nf = 1 / (near - far);
    return new Float32Array([f / aspect, 0, 0, 0, 0, f, 0, 0, 0, 0, (far + near) * nf, -1, 0, 0, 2 * far * near * nf, 0]);
  }

  /* ---------- shaders ---------- */

  var VERT = [
    '#version 300 es',
    'layout(location=0) in vec3 aPos; layout(location=1) in vec3 aNormal;',
    'layout(location=2) in vec2 aUv; layout(location=3) in float aMat;',
    'uniform mat4 uProj; uniform mat4 uModel; uniform vec3 uEye;',
    'out vec3 vWorld; out vec3 vNormal; out vec2 vUv; out vec3 vLocal; flat out float vMat;',
    'void main(){',
    '  vec4 world = uModel * vec4(aPos, 1.0);',
    '  vWorld = world.xyz; vNormal = mat3(uModel) * aNormal; vUv = aUv; vLocal = aPos; vMat = aMat;',
    '  gl_Position = uProj * vec4(world.xyz - uEye, 1.0);',
    '}'
  ].join('\n');

  var FRAG = [
    '#version 300 es',
    'precision highp float;',
    'in vec3 vWorld; in vec3 vNormal; in vec2 vUv; in vec3 vLocal; flat in float vMat;',
    'uniform vec3 uEye; uniform vec3 uTint; uniform sampler2D uTexA; uniform sampler2D uTexB; uniform sampler2D uCoin;',
    'uniform float uMix; uniform float uAlpha;',
    'out vec4 frag;',
    'vec3 env(vec3 r){',
    '  vec3 c = mix(vec3(0.012,0.04,0.03), vec3(0.15,0.34,0.27), smoothstep(-0.5,0.9,r.y));',
    '  c += vec3(0.95,1.0,0.97) * smoothstep(0.17,0.02,abs(r.x-0.62)) * smoothstep(-0.55,0.35,r.y) * 0.8;',
    '  c += vec3(0.7,0.95,0.85) * smoothstep(0.08,0.0,abs(r.x+0.78)) * 0.55;',
    '  c += uTint * pow(max(dot(r, normalize(vec3(-0.75,-0.45,0.35))),0.0), 4.0) * 0.9;',
    '  return c;',
    '}',
    'float box(vec2 p, vec2 c, vec2 h){ vec2 d = abs(p-c)-h; return step(max(d.x,d.y),0.0); }',
    'void main(){',
    '  vec3 N = normalize(vNormal); vec3 V = normalize(uEye - vWorld); vec3 R = reflect(-V, N);',
    '  float ndv = clamp(dot(N,V),0.0,1.0); float fres = pow(1.0-ndv, 4.0);',
    '  vec3 L = normalize(vec3(-0.35,0.7,0.62)); float diff = max(dot(N,L),0.0); float spec = pow(max(dot(R,L),0.0), 40.0);',
    '  int m = int(vMat + 0.5); vec3 col = vec3(0.0); float alpha = 1.0;',
    '  if (m == 0) { col = vec3(0.006,0.01,0.009) + env(R)*(0.05+0.6*fres) + spec*0.2; }',
    '  else if (m == 1) { vec3 base = vec3(0.23,0.37,0.31); col = base*(0.2+0.45*diff) + env(R)*mix(base*1.8, vec3(1.0), fres) + spec*0.7; }',
    '  else if (m == 2) {',
    '    vec3 base = mix(vec3(0.012,0.085,0.062), vec3(0.035,0.23,0.16), smoothstep(-1.2,1.2,vLocal.y + vLocal.x*0.7));',
    '    col = base*(0.55+0.55*diff) + env(R)*(0.06+0.5*fres) + spec*0.18;',
    '    vec2 ic = vec2(54.0 - vLocal.x*172.0, 54.0 - (vLocal.y+0.1)*172.0);',
    '    float ell = max(box(ic, vec2(40.0,54.0), vec2(6.0,24.0)), box(ic, vec2(60.0,72.0), vec2(14.0,6.0)));',
    '    float bar = box(ic, vec2(65.0,36.0), vec2(9.0,6.0));',
    '    if (vLocal.z < 0.0) {',
    '      col = mix(col, vec3(0.78,0.9,0.84)*(0.55+0.45*diff) + env(R)*0.45, ell);',
    '      col = mix(col, vec3(0.43,0.95,0.7)*(0.55+0.45*diff) + env(R)*0.3, bar);',
    '    }',
    '  }',
    '  else if (m == 3) {',
    '    vec2 size = vec2(1.0, 2.2222); vec2 p = (vUv-0.5)*size; float r = 0.138;',
    '    vec2 q = abs(p) - (size*0.5 - r); float d = length(max(q,0.0)) + min(max(q.x,q.y),0.0) - r;',
    '    alpha = 1.0 - smoothstep(-fwidth(d), 0.0, d); if (alpha <= 0.0) discard;',
    '    vec3 a = texture(uTexA, vUv, -0.6).rgb; vec3 b = texture(uTexB, vUv, -0.6).rgb;',
    '    float edge = (1.0 - vUv.y) + (vUv.x-0.5)*0.22; float front = uMix*1.5 - 0.25;',
    '    col = mix(b, a, smoothstep(front-0.012, front+0.012, edge));',
    '    if (uMix > 0.001 && uMix < 0.999) col += vec3(0.3,1.0,0.65) * exp(-abs(edge-front)*55.0) * 0.9;',
    '    col += vec3(smoothstep(0.34, 0.0, abs(R.x*1.4 + R.y*0.55 - 0.62)) * 0.07) + env(R)*fres*0.35;',
    '    col = mix(vec3(0.0), col, smoothstep(0.017, 0.021, length(p - vec2(0.0, 1.056))));',
    '  }',
    '  else if (m == 4) { float rr = length(vUv-0.5); col = vec3(0.004,0.01,0.028) + env(R)*(0.16+0.8*fres) + vec3(0.1,0.22,0.55)*smoothstep(0.34,0.1,rr)*0.55 + pow(spec,2.0); }',
    '  else if (m == 8) { col = vec3(0.98,0.86,0.55)*(0.55+0.45*diff); }',
    '  else if (m == 6) {',
    '    vec2 uv = vec2(vLocal.z < 0.0 ? 1.0 - vUv.x : vUv.x, vUv.y);',
    '    col = texture(uCoin, uv).rgb*(0.52+0.55*diff) + env(R)*vec3(1.0,0.72,0.26)*0.45 + spec*vec3(1.0,0.9,0.55)*0.8;',
    '  }',
    '  else { float a = atan(vLocal.y, vLocal.x); float ridge = 0.72 + 0.28*step(0.0, sin(a*56.0));',
    '    col = vec3(0.9,0.6,0.09)*ridge*(0.4+0.6*diff) + env(R)*vec3(1.0,0.75,0.3)*0.5 + spec*0.5; }',
    '  frag = vec4(col*alpha*uAlpha, alpha*uAlpha);',
    '}'
  ].join('\n');

  function coinArt() {
    var c = document.createElement('canvas');
    c.width = c.height = 256;
    var g = c.getContext('2d');
    var grad = g.createRadialGradient(96, 86, 10, 128, 128, 150);
    grad.addColorStop(0, '#ffe8a3'); grad.addColorStop(0.55, '#f6b52c'); grad.addColorStop(1, '#b87708');
    g.fillStyle = grad; g.fillRect(0, 0, 256, 256);
    g.lineWidth = 9; g.strokeStyle = '#a86a04'; g.beginPath(); g.arc(128, 128, 100, 0, 7); g.stroke();
    g.lineWidth = 3; g.strokeStyle = '#ffe9a8'; g.beginPath(); g.arc(128, 128, 93, 0, 7); g.stroke();
    g.font = '800 142px Fraunces, Georgia, "Nirmala UI", serif';
    g.textAlign = 'center'; g.textBaseline = 'middle';
    g.fillStyle = '#ffeeb8'; g.fillText('₹', 126, 133);
    g.fillStyle = '#8f5700'; g.fillText('₹', 130, 138);
    return c;
  }

  /* ---------- renderer ---------- */

  function create(canvas, names) {
    var gl = canvas.getContext('webgl2', { alpha: true, antialias: true, premultipliedAlpha: true });
    if (!gl) return null;

    function shader(type, source) {
      var s = gl.createShader(type);
      gl.shaderSource(s, source); gl.compileShader(s);
      if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s));
      return s;
    }
    var program = gl.createProgram();
    try {
      gl.attachShader(program, shader(gl.VERTEX_SHADER, VERT));
      gl.attachShader(program, shader(gl.FRAGMENT_SHADER, FRAG));
      gl.linkProgram(program);
      if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(program));
    } catch (e) {
      console.warn('3D phone unavailable:', e.message);
      return null;
    }
    gl.useProgram(program);

    var U = {};
    ['uProj', 'uModel', 'uEye', 'uTint', 'uTexA', 'uTexB', 'uCoin', 'uMix', 'uAlpha'].forEach(function (n) {
      U[n] = gl.getUniformLocation(program, n);
    });

    function mesh(data) {
      var vao = gl.createVertexArray();
      gl.bindVertexArray(vao);
      gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
      gl.bufferData(gl.ARRAY_BUFFER, data, gl.STATIC_DRAW);
      [[3, 0], [3, 12], [2, 24], [1, 32]].forEach(function (a, i) {
        gl.enableVertexAttribArray(i);
        gl.vertexAttribPointer(i, a[0], gl.FLOAT, false, 36, a[1]);
      });
      return { vao: vao, count: data.length / 9 };
    }
    var phone = mesh(phoneGeometry()), coin = mesh(coinGeometry());

    var aniso = gl.getExtension('EXT_texture_filter_anisotropic');
    function texture(source) {
      var t = gl.createTexture();
      gl.bindTexture(gl.TEXTURE_2D, t);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, true);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
      gl.generateMipmap(gl.TEXTURE_2D);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR_MIPMAP_LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
      if (aniso) gl.texParameterf(gl.TEXTURE_2D, aniso.TEXTURE_MAX_ANISOTROPY_EXT, 8);
      return t;
    }
    var textures = {}, coinTexture = texture(coinArt());

    function loadImage(name, src) {
      return new Promise(function (resolve, reject) {
        var img = new Image();
        img.onload = function () {
          try { textures[name] = texture(img); resolve(); } catch (e) { reject(e); }
        };
        img.onerror = reject;
        img.src = src;
      });
    }
    /* Opened from disk, the browser will not let WebGL read image files, so use inlined copies. */
    function sources() {
      if (location.protocol !== 'file:') {
        return Promise.resolve(function (n) { return 'assets/screens/' + n + '.jpg'; });
      }
      return new Promise(function (resolve, reject) {
        var s = document.createElement('script');
        s.src = 'js/screens-inline.js';
        s.onload = function () { resolve(function (n) { return window.LF_SCREENS[n]; }); };
        s.onerror = reject;
        document.head.appendChild(s);
      });
    }
    var ready = sources().then(function (src) {
      return loadImage(names[0], src(names[0])).then(function () {
        names.slice(1).forEach(function (n) { loadImage(n, src(n)).catch(function () {}); });
      });
    });

    var width = 0, height = 0, dist = 1;
    function resize(w, h) {
      var dpr = Math.min(window.devicePixelRatio || 1, 2);
      width = w; height = h;
      canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
      gl.viewport(0, 0, canvas.width, canvas.height);
      dist = (h / 2) / Math.tan(FOV_HALF);
      gl.uniformMatrix4fv(U.uProj, false, perspective(FOV_HALF * 2, w / h, 50, dist + 4000));
      gl.uniform3f(U.uEye, 0, 0, dist);
    }

    gl.uniform1i(U.uTexA, 0); gl.uniform1i(U.uTexB, 1); gl.uniform1i(U.uCoin, 2);
    gl.enable(gl.DEPTH_TEST);
    gl.enable(gl.BLEND);
    gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
    gl.clearColor(0, 0, 0, 0);

    function bind(unit, t) { gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(gl.TEXTURE_2D, t); }

    function render(state) {
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      var tint = state.tint || [1, 0.65, 0.15];
      gl.uniform3f(U.uTint, tint[0], tint[1], tint[2]);
      bind(2, coinTexture);
      var p = state.phone;
      if (p && textures[names[0]]) {
        bind(0, textures[p.from] || textures[names[0]]);
        bind(1, textures[p.to] || textures[names[0]]);
        gl.uniform1f(U.uMix, p.mix);
        gl.uniform1f(U.uAlpha, 1);
        gl.uniformMatrix4fv(U.uModel, false, model(p.x - width / 2, height / 2 - p.y, 0, p.rx, p.ry, p.rz, p.h / PHONE_H));
        gl.bindVertexArray(phone.vao);
        gl.drawArrays(gl.TRIANGLES, 0, phone.count);
      }
      if (state.coins.length) {
        gl.bindVertexArray(coin.vao);
        state.coins.forEach(function (c) {
          gl.uniform1f(U.uAlpha, c.alpha);
          gl.uniformMatrix4fv(U.uModel, false, model(c.x - width / 2, height / 2 - c.y, c.z, c.rx, c.ry, c.rz, c.size));
          gl.drawArrays(gl.TRIANGLES, 0, coin.count);
        });
      }
    }

    return { ready: ready, resize: resize, render: render };
  }

  window.LedgerScene = { create: create };
})();
