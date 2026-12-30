/* The start-up: your logo, the headlight waking up (red accents first), then the car turns into the Car page
   and its options swing in round it. The car is the same photo the Car page uses, bent over a rough depth
   shape and drawn with WebGL, so it turns like a solid thing instead of a card. No 3D model, no other pictures.
   The timeline is a pure function of the time, so ?boot=<seconds> can freeze any moment for a screenshot. */
(function () {
  var LOGO_OUT = 0.95, RED = 0.95, WHITE = 1.3, MOVE = 1.65, SETTLE = 3.0, TURNED = 3.6, OPTIONS = 2.5, END = 3.8;
  var TURN = -0.8;    // where the turn starts, in radians: nose towards you
  // The built-in photo's headlight, as [x, y] fractions of the picture.
  var LAMP = [[0.799, 0.545], [0.844, 0.635], [0.892, 0.646], [0.946, 0.602], [0.952, 0.581], [0.948, 0.539], [0.907, 0.546], [0.83, 0.552]];
  var NX = 40, NY = 14;

  function clamp(x) { return x < 0 ? 0 : x > 1 ? 1 : x; }
  function ramp(t, a, b) { return clamp((t - a) / (b - a)); }
  function smooth(x) { return x * x * (3 - 2 * x); }
  function out(x) { return 1 - Math.pow(1 - x, 3); }
  function mix(a, b, k) { return a + (b - a) * k; }

  /** How far each column of the picture is from you. S1 photo: the front corner is nearest, the tail and the nose fall away. */
  function depth(u, own) {
    if (own) return -0.9 * (u - 0.5) * (u - 0.5);
    var d = u - 0.76, soft = Math.sqrt(d * d + 0.004) - 0.063;
    return -(d < 0 ? 0.5 : 0.95) * soft;
  }
  /** Turns a point of the picture (x, y, z in picture widths) by th round the middle. At th = 0 nothing moves. */
  function project(x, y, z, th) {
    var s = Math.sin(th), c = Math.cos(th), k = 1 / (1 - 0.55 * (-x * s + z * (c - 1)));
    return [(x * c + z * s) * k, y * k];
  }

  var VS = "attribute vec3 p;attribute vec2 uv;uniform vec4 cam;uniform vec2 size;uniform float th;varying vec2 v;" +
    "void main(){float s=sin(th),c=cos(th);float k=1./(1.-.55*(-p.x*s+p.z*(c-1.)));vec2 q=vec2(p.x*c+p.z*s,p.y)*k*cam.z+cam.xy;" +
    "v=uv;gl_Position=vec4(q.x/size.x*2.-1.,1.-q.y/size.y*2.,0.,1.);}";
  // Premultiplied output. Inside the lamp the photo's own red parts glow red and its bright parts glow white.
  var FS = "precision mediump float;varying vec2 v;uniform sampler2D car,lamp;uniform float body,red,white,sheen;" +
    "void main(){vec4 c=texture2D(car,v);float m=texture2D(lamp,v).r*c.a;vec3 b=c.rgb*body;" +
    "float hi=max(c.r,max(c.g,c.b)),lo=max(c.g,c.b);float r=smoothstep(.1,.3,c.r-lo);" +
    "b+=m*red*r*vec3(1.25,.06,.05);b+=m*red*(1.-r)*(1.-white)*vec3(.10,.004,.004);" +
    "b+=m*white*(1.-r)*smoothstep(.38,.95,hi)*vec3(1.05,1.1,1.2);" +
    "float d=(v.x+v.y*.35)-sheen;b+=c.rgb*exp(-d*d*90.)*.55*(1.-body*.6);" +
    "gl_FragColor=vec4(min(b,1.)*c.a,c.a);}";

  function program(gl) {
    var p = gl.createProgram();
    [[gl.VERTEX_SHADER, VS], [gl.FRAGMENT_SHADER, FS]].forEach(function (s) {
      var o = gl.createShader(s[0]); gl.shaderSource(o, s[1]); gl.compileShader(o); gl.attachShader(p, o);
    });
    gl.linkProgram(p);
    return gl.getProgramParameter(p, gl.LINK_STATUS) ? p : null;
  }
  function texture(gl, unit, src, mips) {
    var t = gl.createTexture();
    gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(gl.TEXTURE_2D, t);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, src);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    if (mips) gl.generateMipmap(gl.TEXTURE_2D);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, mips ? gl.LINEAR_MIPMAP_LINEAR : gl.LINEAR);
  }
  /** Where the lamp is: the built-in outline, or a soft spot round the point marked on your own photo. */
  function lampMask(w, h, poly, spot) {
    var c = document.createElement("canvas"); c.width = 512; c.height = Math.max(2, Math.round(512 * h / w));
    var g = c.getContext("2d"); g.fillStyle = "#000"; g.fillRect(0, 0, c.width, c.height);
    if (poly) {
      g.fillStyle = "#fff"; g.shadowColor = "#fff"; g.shadowBlur = 3; g.beginPath();
      poly.forEach(function (p) { g.lineTo(p[0] * c.width, p[1] * c.height); });
      g.fill();
    } else if (spot) {
      var x = spot[0] * c.width, y = spot[1] * c.height, r = 0.05 * c.width, gr = g.createRadialGradient(x, y, 0, x, y, r);
      gr.addColorStop(0, "#fff"); gr.addColorStop(0.25, "#fff"); gr.addColorStop(0.6, "#444"); gr.addColorStop(1, "#000");
      g.fillStyle = gr; g.fillRect(0, 0, c.width, c.height);
    }
    return c;
  }

  /**
   * Plays it. o: { el: the #intro element, logo: HTML, photo: function(cb(url)), own: your own photo?, spot: marked lamp [x%, y%] or null,
   *   W, H: stage size, target: function() -> { x, y, w } of the car on the Car page, options: function(k) places the options (0 hidden, 1 home),
   *   done: function(skipped), fail: function(), freeze: seconds or null }
   * Returns a function that skips to the end.
   */
  window.S1Boot = function (o) {
    var el = o.el, over = false, t0 = 0, last = 0, t = 0, ready = null, W = o.W, H = o.H;
    el.className = "boot";
    el.innerHTML = '<div class="bk"></div><canvas></canvas><div class="halo r"></div><div class="halo w"></div><div class="streak"></div><div class="mark">' + o.logo + "</div>";
    var bk = el.children[0], cv = el.children[1], hr = el.children[2], hw = el.children[3], st = el.children[4], mark = el.children[5];
    el.hidden = false;
    o.options(0);

    function finish(failed, skipped) {
      if (over) return;
      over = true;
      if (ready) { var x = ready.gl.getExtension("WEBGL_lose_context"); if (x) x.loseContext(); }
      el.hidden = true; el.innerHTML = ""; el.className = "";
      o.options(1);
      if (failed) o.fail(); else o.done(!!skipped);
    }

    function setup(img) {
      var attrs = { alpha: true, premultipliedAlpha: true, antialias: false, depth: false }, two = cv.getContext("webgl2", attrs), gl = two || cv.getContext("webgl", attrs);
      if (!gl) return null;
      var p = program(gl);
      if (!p) return null;
      var dpr = Math.min(1.5, cv.getBoundingClientRect().width / W * (window.devicePixelRatio || 1) || 1);
      cv.width = Math.round(W * dpr); cv.height = Math.round(H * dpr);
      gl.viewport(0, 0, cv.width, cv.height);
      gl.useProgram(p);
      var w = img.naturalWidth || img.width, h = img.naturalHeight || img.height, a = h / w, vert = [], idx = [], i, j;
      for (j = 0; j <= NY; j++) for (i = 0; i <= NX; i++) vert.push(i / NX - 0.5, (j / NY - 0.5) * a, depth(i / NX, o.own), i / NX, j / NY);
      for (j = 0; j < NY; j++) for (i = 0; i < NX; i++) { var q = j * (NX + 1) + i; idx.push(q, q + 1, q + NX + 1, q + 1, q + NX + 2, q + NX + 1); }
      gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ARRAY_BUFFER, new Float32Array(vert), gl.STATIC_DRAW);
      gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER, gl.createBuffer()); gl.bufferData(gl.ELEMENT_ARRAY_BUFFER, new Uint16Array(idx), gl.STATIC_DRAW);
      var lp = gl.getAttribLocation(p, "p"), lu = gl.getAttribLocation(p, "uv");
      gl.enableVertexAttribArray(lp); gl.vertexAttribPointer(lp, 3, gl.FLOAT, false, 20, 0);
      gl.enableVertexAttribArray(lu); gl.vertexAttribPointer(lu, 2, gl.FLOAT, false, 20, 12);
      var spot = o.own ? (o.spot ? [o.spot[0] / 100, o.spot[1] / 100] : null) : [0.885, 0.592];
      texture(gl, 0, img, !!two);
      texture(gl, 1, lampMask(w, h, o.own ? null : LAMP, spot), false);
      var u = {};
      ["cam", "size", "th", "car", "lamp", "body", "red", "white", "sheen"].forEach(function (n) { u[n] = gl.getUniformLocation(p, n); });
      gl.uniform1i(u.car, 0); gl.uniform1i(u.lamp, 1); gl.uniform2f(u.size, W, H);
      gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      gl.clearColor(0, 0, 0, 0);
      return { gl: gl, u: u, a: a, n: idx.length, lit: !!spot, spot: spot || [0.5, 0.5] };
    }

    function halo(e, x, y, s, k) { e.style.opacity = clamp(k).toFixed(3); e.style.transform = "translate(" + x.toFixed(1) + "px," + y.toFixed(1) + "px) scale(" + s.toFixed(3) + ")"; }

    function frame(t) {
      // The logo: in, a light across it, then towards you and gone.
      var li = smooth(ramp(t, 0.05, 0.4)), lo = smooth(ramp(t, LOGO_OUT - 0.2, LOGO_OUT + 0.25));
      mark.style.opacity = (li * (1 - lo)).toFixed(3);
      mark.style.transform = "scale(" + (mix(0.94, 1, out(ramp(t, 0.05, 0.7))) + lo * 0.5).toFixed(3) + ")";
      mark.style.setProperty("--sx", mix(130, -30, ramp(t, 0.3, 0.9)).toFixed(1) + "%");
      if (!ready) return;
      var gl = ready.gl, u = ready.u, tg = o.target();
      var k = smooth(ramp(t, MOVE, SETTLE)), th = TURN * (1 - smooth(ramp(t, MOVE + 0.2, TURNED)));
      // From the headlight filling the screen to the car's place on the page. The lamp's own path stays smooth.
      var close = (o.own && !ready.lit ? 1.15 : 2.5) * Math.min(W, H * 1.7), size = Math.exp(mix(Math.log(close * mix(1, 1.06, ramp(t, RED, MOVE))), Math.log(tg.w), k));
      var lx = ready.spot[0] - 0.5, ly = (ready.spot[1] - 0.5) * ready.a, lz = depth(ready.spot[0], o.own), now = project(lx, ly, lz, th);
      var sx = mix(W * 0.5, tg.x + tg.w * ready.spot[0], k), sy = mix(H * 0.5, tg.y + tg.w * ready.a * ready.spot[1], k) + Math.sin(k * Math.PI) * H * 0.05;
      // Red first, then a double flick and the white comes up; both settle to a parked glow, then to the photo as it is.
      var on = ready.lit ? 1 : 0, calm = 1 - smooth(ramp(t, SETTLE, END - 0.05));
      var red = on * smooth(ramp(t, RED, RED + 0.35)) * calm;
      var flick = t < WHITE ? 0 : t < WHITE + 0.07 ? 0.7 : t < WHITE + 0.13 ? 0.15 : smooth(ramp(t, WHITE + 0.13, WHITE + 0.3));
      var white = on * flick * calm, body = mix(0.02, 1, smooth(ramp(t, ready.lit ? WHITE + 0.15 : RED, SETTLE - 0.35)));
      gl.uniform4f(u.cam, sx - now[0] * size, sy - now[1] * size, size, 0);
      gl.uniform1f(u.th, th); gl.uniform1f(u.red, red); gl.uniform1f(u.white, white);
      gl.uniform1f(u.body, t < RED ? 0 : body); gl.uniform1f(u.sheen, mix(1.7, -0.3, ramp(t, RED + 0.1, SETTLE)));
      cv.style.opacity = smooth(ramp(t, RED - 0.05, RED + 0.2)).toFixed(3);
      gl.clear(gl.COLOR_BUFFER_BIT); gl.drawElements(gl.TRIANGLES, ready.n, gl.UNSIGNED_SHORT, 0);
      var hs = size * 0.15 / 200, far = mix(1, 0.75, k);
      halo(hr, sx, sy, hs * 2.6, red * mix(0.55, 0.1, white) * far);
      halo(hw, sx, sy, hs * mix(2.2, 3.4, white), white * 0.6 * far);
      halo(st, sx, sy, hs * mix(1.2, 1.9, white), white * 0.4 * (1 - k));
      // The page comes up behind the car, and its options swing round into place.
      bk.style.opacity = (1 - smooth(ramp(t, OPTIONS - 0.15, OPTIONS + 0.45))).toFixed(3);
      o.options(ramp(t, OPTIONS, END));
    }

    function loop(now) {
      if (over) return;
      if (!t0) t0 = last = now;
      // A slow frame (the app is still starting) stretches the start-up a little instead of skipping part of it.
      t += Math.min(now - last, 80) / 1000; last = now;
      // The picture may still be loading: hold the logo for it, but not for long.
      if (!ready && t > LOGO_OUT - 0.25) { t = LOGO_OUT - 0.25; if (now - t0 > 3200) { finish(true); return; } }
      frame(t);
      if (t >= END || now - t0 > 8000) finish(false); else requestAnimationFrame(loop);
    }

    o.photo(function (url) {
      var img = new Image();
      img.onload = function () {
        if (over) return;
        try { ready = setup(img); } catch (e) { ready = null; }
        if (!ready) { finish(true); return; }
        if (o.freeze !== null) frame(o.freeze);
      };
      img.onerror = function () { finish(true); };
      img.src = url;
    });
    if (o.freeze === null) requestAnimationFrame(loop); else frame(o.freeze);
    return function () { finish(false, true); };
  };
})();
