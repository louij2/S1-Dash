/* S1 Dash: the car at start-up and in the menu, drawn from a small 3D model of an S1 (8X, three-door).
   Our own model, built from public dimensions (3,975 mm long, 2,469 mm wheelbase, 1,417 mm high,
   18-inch wheels): the body is a loft y = +-HW(x, z) over the side silhouette, with front and rear
   caps, wheels, mirrors and painted-on details (glass, lights, grille, intakes, diffuser, four tailpipes).
   It is projected, shaded in the chosen paint and drawn on a canvas; the live bits (tail lights,
   indicators, DRLs) come back as an SVG overlay in the same units, so CSS can light them.
   Units mm. x: 0 = front bumper tip .. 3975 rear. y: across (+ = the car's left). z: up, 0 = ground.
   Kept to ES2017 for old Android 9 WebViews. */
(function (root) {
  "use strict";
  var L = 3975, XF = 830, XR = 3299, WR = 316, RIM = 229, YW = 755;

  // monotone-ish smooth interpolation through [x, y] pairs (Catmull-Rom on x-sorted points)
  function curve(pts) {
    return function (x) {
      if (x <= pts[0][0]) return pts[0][1];
      var n = pts.length;
      if (x >= pts[n - 1][0]) return pts[n - 1][1];
      var i = 0;
      while (x > pts[i + 1][0]) i++;
      var p0 = pts[Math.max(i - 1, 0)], p1 = pts[i], p2 = pts[i + 1], p3 = pts[Math.min(i + 2, n - 1)];
      var h = p2[0] - p1[0], t = (x - p1[0]) / h;
      var m1 = (p2[1] - p0[1]) / (p2[0] - p0[0]) * h, m2 = (p3[1] - p1[1]) / (p3[0] - p1[0]) * h;
      var t2 = t * t, t3 = t2 * t;
      return (2 * t3 - 3 * t2 + 1) * p1[1] + (t3 - 2 * t2 + t) * m1 + (-2 * t3 + 3 * t2) * p2[1] + (t3 - t2) * m2;
    };
  }
  // top silhouette (centreline), mm
  var zt = curve([[0, 600], [50, 700], [130, 772], [400, 818], [800, 882], [1050, 945], [1160, 975], [1400, 1110], [1650, 1265], [1850, 1368],
    [2000, 1404], [2200, 1417], [2600, 1408], [3000, 1382], [3300, 1350], [3500, 1328], [3640, 1314], [3700, 1300], [3745, 1230], [3800, 1140],
    [3860, 1058], [3905, 995], [3945, 880], [3970, 700], [3975, 600]]);
  var zb0 = curve([[0, 330], [60, 160], [300, 150], [700, 175], [1250, 225], [2900, 225], [3500, 255], [3800, 300], [3975, 360]]);
  // front profile x(z) and rear profile x(z)
  var xf = curve([[150, 45], [250, 12], [400, 0], [520, 4], [620, 26], [700, 62], [772, 135], [900, 200]]);
  var xr = curve([[250, 3930], [360, 3965], [500, 3975], [700, 3972], [880, 3952], [995, 3905], [1140, 3805], [1300, 3700], [1340, 3650], [1420, 3560]]);
  var belt = curve([[1050, 935], [1160, 980], [1300, 1000], [2000, 1012], [3000, 1055], [3350, 1095], [3600, 1125], [3800, 1095]]);
  var RF = 270, RR = 170, ARCH = 368;

  function archTop(x) {
    var c = Math.abs(x - XF) < ARCH ? XF : Math.abs(x - XR) < ARCH ? XR : 0;
    if (!c) return 0;
    return WR + Math.sqrt(ARCH * ARCH - (x - c) * (x - c)) * 1.0;
  }
  function zb(x) { return Math.max(zb0(x), archTop(x)); }

  function topR(x) { return zt(x) - Math.min(belt(x), zt(x)) > 50 ? 110 : 130; }
  // half width at (x, z)
  function HW(x, z) {
    var top = zt(x), bot = zb(x), be = Math.min(belt(x), top), zs = Math.min(880, be - 60);
    var w;
    if (z <= zs) { var q = (zs - z) / Math.max(zs - zb0(x), 1); w = 860 - 22 * q * q - 40 * Math.pow(q, 4); }
    else if (z <= be) { var q2 = (z - zs) / Math.max(be - zs, 1); w = 860 - 62 * Math.pow(q2, 1.4); }
    else { var q3 = Math.min((z - be) / Math.max(top - 95 - be, 1), 1); w = 790 - 170 * q3; }
    // wheel arch flares
    [XF, XR].forEach(function (c) {
      var d = Math.sqrt((x - c) * (x - c) + (z - WR) * (z - WR));
      if (d > ARCH && d < ARCH + 150 && z < 900) { var f = 1 - (d - ARCH) / 150; w += 16 * f * f * (z < 820 ? 1 : (900 - z) / 80); }
    });
    // rounded top (hood, roof)
    var R = topR(x);
    if (z > top - R) { var k = (z - (top - R)) / R; w *= Math.sqrt(Math.max(0, 1 - k * k)); }
    // rounded bottom
    if (z < bot + 40) { var kb = (bot + 40 - z) / 40; w *= Math.sqrt(Math.max(0, 1 - kb * kb * 0.25)); }
    // plan taper: front and rear
    var f0 = xf(z), sF = (x - f0) / RF;
    if (sF < 1) w *= sF <= 0 ? 0 : Math.sqrt(1 - (1 - sF) * (1 - sF));
    var r0 = xr(z), sR = (r0 - x) / RR;
    if (sR < 1) w *= sR <= 0 ? 0 : Math.sqrt(1 - (1 - sR) * (1 - sR));
    return w;
  }

  function frontX(y, z) { var ay = Math.max(Math.abs(y), 1), lo = 0, hi = 900; for (var k = 0; k < 28; k++) { var m = (lo + hi) / 2; if (HW(m, z) < ay) lo = m; else hi = m; } return lo; }
  function rearX(y, z) { var ay = Math.max(Math.abs(y), 1), lo = z < 760 ? 3690 : 3300, hi = 3990; for (var k = 0; k < 28; k++) { var m = (lo + hi) / 2; if (HW(m, z) >= ay) lo = m; else hi = m; } return lo; }
  var CAPF = [190, 700], CAPR = [400, 985];
  function ycF(z) { return 0.8 * HW(xf(z) + RF, z); }
  function ycR(z) { return 0.8 * HW(xr(z) - RR, z); }
  // ---------- vectors ----------
  function sub(a, b) { return [a[0] - b[0], a[1] - b[1], a[2] - b[2]]; }
  function dot(a, b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
  function cross(a, b) { return [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]]; }
  function norm(a) { var l = Math.sqrt(dot(a, a)) || 1; return [a[0] / l, a[1] / l, a[2] / l]; }
  function hex(c) { var n = parseInt(c.slice(1), 16); return [(n >> 16) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255]; }
  function css(c) {
    return "#" + c.map(function (v) { v = Math.round(Math.max(0, Math.min(1, v)) * 255); return ("0" + v.toString(16)).slice(-2); }).join("");
  }

  function columns() {
    var xs = [], i;
    for (i = 0; i <= 26; i++) xs.push(520 * (1 - Math.cos(i / 26 * Math.PI / 2)));
    for (var x = 540; x < 3300; x += 22) xs.push(x);
    for (x = 3300; x < 3700; x += 12) xs.push(x);
    for (i = 0; i <= 30; i++) xs.push(3700 + 275 * Math.sin(i / 30 * Math.PI / 2));
    return xs;
  }
  var ROWS = (function () { // 36 rows up to the top rounding (denser at the bottom), then 30 round the top
    var t = [], i;
    for (i = 0; i < 26; i++) { var u = i / 25; t.push(0.6 * u + 0.4 * (1 - Math.cos(u * Math.PI)) / 2); }
    for (i = 0; i < 10; i++) t.push(0);
    for (i = 0; i < 30; i++) t.push(0);
    return t;
  })();

  var VIEWS = { front: { az: 34, el: 10, dist: 13000 }, rear: { az: 146, el: 10, dist: 13000 }, side: { az: 90, el: 1, dist: 40000 } };

  /** Project and shade. opts: paint "#rrggbb", roof "#rrggbb" or null (= body), view "front" | "rear" | "side", w, h (output units). */
  function render(opts) {
    var v0 = VIEWS[opts.view] || VIEWS.front;
    opts = { paint: opts.paint, roof: opts.roof, w: opts.w, h: opts.h, pad: opts.pad, az: opts.az === undefined ? v0.az : opts.az, el: opts.el === undefined ? v0.el : opts.el, dist: opts.dist || v0.dist };
    var paint = hex(opts.paint), roofP = opts.roof ? hex(opts.roof) : null;
    var az = opts.az * Math.PI / 180, el = opts.el * Math.PI / 180, D = opts.dist || 9000;
    var tgt = [L / 2, 0, 560];
    // camera: az measured from straight ahead of the car (-x) towards +y
    var cam = [tgt[0] - D * Math.cos(el) * Math.cos(az), D * Math.cos(el) * Math.sin(az), tgt[2] + D * Math.sin(el)];
    var fwd = norm(sub(tgt, cam)), right = norm(cross(fwd, [0, 0, 1])), up = cross(right, fwd);
    function proj(p) {
      var d = sub(p, cam), z = dot(d, fwd);
      return [dot(d, right) / z, -dot(d, up) / z, z];
    }
    var light = norm([-0.5 * Math.cos(az) + 0.2, 0.6 * Math.sin(az), 0.8]);
    function shadeCol(base, n, p, gloss) {
      var v = norm(sub(cam, p)), nv = Math.max(dot(n, v), 0);
      var r = sub([2 * nv * n[0], 2 * nv * n[1], 2 * nv * n[2]], v);
      var dif = Math.max(dot(n, light), 0);
      // studio: big soft box overhead, a horizon strip, dark floor
      var rz = r[2], sky = Math.max(0, Math.min(1, (rz + 0.05) / 0.95));
      var env = 0.03 + 0.7 * sky * sky * (3 - 2 * sky) + 0.22 * Math.exp(-Math.pow((rz - 0.06) / 0.16, 2));
      var spec = Math.pow(Math.max(dot(norm(r), light), 0), 60);
      var fres = 0.05 + 0.95 * Math.pow(1 - nv, 5);
      var g = gloss === undefined ? 1 : gloss;
      return base.map(function (c) {
        return c * (0.2 + 0.85 * dif) * (0.7 + 0.3 * nv) + g * (env * (0.08 + 0.6 * fres) + 0.5 * spec);
      });
    }
    var polys = []; // {p: [[sx,sy],...], z, fill, extra}
    function face(pts3, fill, cls, layer) {
      var pr = pts3.map(proj), zs = 0;
      for (var i = 0; i < pr.length; i++) zs += pr[i][2];
      polys.push({ p: pr, z: zs / pr.length, fill: fill, cls: cls, layer: layer || 0 });
    }

    // ---------- body ----------
    var XS = columns(), grid = [];
    for (var i = 0; i < XS.length; i++) {
      var x = XS[i], b = zb(x), t = zt(x), col = [];
      var R = topR(x), zr = t - R;
      for (var j = 0; j < ROWS.length; j++) {
        var zm = Math.min(Math.min(belt(x), t), zr);
        var z = j < 26 ? b + (zm - b) * ROWS[j] : j < 36 ? zm + (zr - zm) * (j - 25) / 10 : zr + R * Math.sin((j - 35) / (ROWS.length - 36) * Math.PI / 2);
        var xx = x;
        if (z > CAPF[0] && z < CAPF[1] && x < 700) xx = Math.max(x, frontX(ycF(z), z));
        if (z > CAPR[0] && z < CAPR[1] && x > 3500) xx = Math.min(x, rearX(ycR(z), z));
        col.push([xx, HW(xx, z), z]);
      }
      grid.push(col);
    }
    var roofCol = roofP || paint.map(function (c) { return c * 0.86; });
    [1, -1].forEach(function (s) {
      for (var i = 0; i < grid.length - 1; i++) {
        for (var j = 0; j < ROWS.length - 1; j++) {
          var a = grid[i][j], b2 = grid[i + 1][j], c = grid[i + 1][j + 1], d = grid[i][j + 1];
          if (a[1] + b2[1] + c[1] + d[1] < 0.5) continue;
          if (Math.abs(a[0] - b2[0]) + Math.abs(d[0] - c[0]) < 0.5) continue;
          var q = [a, b2, c, d].map(function (p) { return [p[0], p[1] * s, p[2]]; });
          if (s < 0) q.reverse();
          var nn = norm(cross(sub(q[2], q[0]), sub(q[3], q[1])));
          nn = [-nn[0], -nn[1], -nn[2]];
          var cen = [(a[0] + c[0]) / 2, (a[1] + c[1]) / 2 * s, (a[2] + c[2]) / 2];
          if (dot(nn, sub(cam, cen)) <= 0) continue;
          // smooth shading: the normal of y = HW(x, z) at the quad centre
          var mx = (a[0] + c[0]) / 2, mz = (a[2] + b2[2] + c[2] + d[2]) / 4, e = 2;
          var hx = (HW(mx + e, mz) - HW(mx - e, mz)) / (2 * e), hz = (HW(mx, mz + e) - HW(mx, mz - e)) / (2 * e);
          var sn = norm([-hx, s, -hz]);
          if (dot(sn, nn) > -0.3) nn = sn;
          var base = paint;
          var be = belt(cen[0]);
          if (cen[2] > Math.min(be, zt(cen[0])) + 1 && cen[0] > 1210 && nn[0] < 0.75 && !(Math.abs(cen[1]) < 470 && cen[2] > 1280) && !(cen[0] < 1900 && Math.abs(cen[1]) < 545)) base = roofCol;
          face(q, css(shadeCol(base, nn, cen)), null, 0);
        }
      }
    });

    // end caps: grids over (y, z) on the front and rear faces
    [[CAPF, ycF, frontX, -1], [CAPR, ycR, rearX, 1]].forEach(function (cp) {
      var NZ = 26, NY = 30, g2 = [];
      for (var a = 0; a <= NZ; a++) {
        var z = cp[0][0] + (cp[0][1] - cp[0][0]) * a / NZ, yc = cp[1](z), row = [];
        for (var b = 0; b <= NY; b++) { var y = yc * (2 * b / NY - 1); row.push([cp[2](y, z), y, z]); }
        g2.push(row);
      }
      for (a = 0; a < NZ; a++) for (var b = 0; b < NY; b++) {
        var q = [g2[a][b], g2[a][b + 1], g2[a + 1][b + 1], g2[a + 1][b]];
        var mz = (q[0][2] + q[3][2]) / 2, my = (q[0][1] + q[1][1]) / 2, mx = cp[2](my, mz);
        var nn = norm(cross(sub(q[2], q[0]), sub(q[3], q[1])));
        if (nn[0] * cp[3] < 0) nn = [-nn[0], -nn[1], -nn[2]];
        var cen = [mx, my, mz];
        if (dot(nn, sub(cam, cen)) <= 0) continue;
        face(q, css(shadeCol(paint, nn, cen)), null, 0);
      }
    });
    // surface point helpers for decals
    function side(x, z, s, lift) { return [x, (HW(x, z) + (lift || 3)) * s, z]; }
    function front(y, z, lift) { return [frontX(y, z) - (lift || 3), y, z]; }
    function rear(y, z, lift) { return [rearX(y, z) + (lift || 3), y, z]; }
    function top(x, y, lift) { // a point on the upper surface (windscreen, roof) above plan point x,y
      var lo = Math.min(belt(x), zt(x) - 160), hi = zt(x), ay = Math.abs(y);
      for (var k = 0; k < 30; k++) { var m = (lo + hi) / 2; if (HW(x, m) > ay) lo = m; else hi = m; }
      return [x - (lift || 3) * 0.5, y, lo + (lift || 3)];
    }
    function dens(pts, step) { // densify a 2D param polyline (closed)
      var o = [];
      for (var i = 0; i < pts.length; i++) {
        var a = pts[i], b = pts[(i + 1) % pts.length], n = Math.max(1, Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / step));
        for (var k = 0; k < n; k++) o.push([a[0] + (b[0] - a[0]) * k / n, a[1] + (b[1] - a[1]) * k / n]);
      }
      return o;
    }
    function decal(pts2, map, fill, cls, layer, open) {
      var p3 = (open ? pts2 : dens(pts2, 25)).map(map);
      var pr = p3.map(proj), zs = 0;
      for (var i = 0; i < pr.length; i++) zs += pr[i][2];
      polys.push({ p: pr, z: zs / pr.length, fill: fill, cls: cls, layer: layer || 1, open: open });
      return p3;
    }
    function vis(p, n) { return dot(n, sub(cam, p)) > 0; }

    var ws = [[1215, -520], [1215, 520], [1290, 600], [1500, 610], [1840, 560], [1880, 0], [1840, -560], [1500, -610], [1290, -600]];
    decal(ws, function (p) { return top(p[0], p[1], 3); }, css(shadeCol([0.05, 0.06, 0.08], norm([-0.55, 0, 0.83]), [1500, 0, 1200], 1.2)), null, 1);
    var glassN = function (s) { return norm([0, s, 0.45]); };
    [1, -1].forEach(function (s) {
      var sideVis = vis([2000, 860 * s, 800], [0, s, 0]);
      if (sideVis) {
        // side glass (DLO): long A1 window tapering to a point at the C-pillar
        var dlo = [[1300, 1016], [1600, 1185], [1890, 1343], [1990, 1364], [2400, 1368], [2800, 1350], [3080, 1300], [3260, 1225], [3370, 1150],
          [3340, 1112], [3000, 1068], [2400, 1046], [1800, 1032], [1360, 1020]];
        var gc = shadeCol([0.05, 0.06, 0.08], glassN(s), [2400, 700 * s, 1200], 1.2);
        decal(dlo, function (p) { return side(p[0], p[1], s, 2); }, css(gc), null, 1);
        // B-pillar line
        decal([[2640, 1045], [2655, 1352], [2680, 1352], [2668, 1045]], function (p) { return side(p[0], p[1], s, 4); }, "#0b0c0e", null, 2);
        // door shut lines
        decal([[2668, 1040], [2672, 900], [2660, 600], [2630, 330], [2618, 300]], function (p) { return side(p[0], p[1], s, 4); }, "none", "line", 2, true);
        decal([[1190, 985], [1180, 800], [1172, 640]], function (p) { return side(p[0], p[1], s, 4); }, "none", "line", 2, true);
        // door handle
        decal([[2420, 935], [2560, 940], [2560, 960], [2420, 955]], function (p) { return side(p[0], p[1], s, 6); }, css(paint.map(function (c) { return c * 0.5; })), null, 2);
        // sill: S1 wide sill, a darker band with a crease
        decal([[1210, 300], [2930, 300], [2930, 250], [1210, 250]], function (p) { return side(p[0], p[1], s, 4); }, "rgba(0,0,0,.35)", null, 2);
        // shoulder line (highlight over a shadow) and the lower line rising to the rear wheel
        decal([[440, 768], [800, 818], [1200, 866], [2600, 888], [3600, 896], [3880, 905]], function (p) { return side(p[0], p[1], s, 4); }, "none", "hi", 2, true);
        decal([[440, 760], [800, 810], [1200, 858], [2600, 880], [3600, 888], [3880, 897]], function (p) { return side(p[0], p[1], s, 4); }, "none", "line", 2, true);
        decal([[1240, 470], [2000, 505], [2880, 590]], function (p) { return side(p[0], p[1], s, 4); }, "none", "line", 2, true);
        decal([[1240, 478], [2000, 513], [2880, 598]], function (p) { return side(p[0], p[1], s, 4); }, "none", "hi", 2, true);
        // side indicator in the front wing
        decal([[1000, 830], [1060, 835], [1060, 848], [1000, 843]], function (p) { return side(p[0], p[1], s, 5); }, "#2a2216", "ind", 2);
      }
      // ---------- front ----------
      var frontVis = Math.cos(az) > 0.05;
      if (frontVis && s > 0) {
        // single-frame grille: platinum grey frame, dark mesh, horizontal double bars
        var grAll = [[-210, 702], [210, 702], [312, 628], [300, 362], [236, 302], [-236, 302], [-300, 362], [-312, 628]];
        decal(grAll, function (p) { return front(p[0], p[1], 4); }, "#9a9ea2", null, 2);
        var inner = [[-200, 688], [200, 688], [298, 620], [287, 368], [228, 316], [-228, 316], [-287, 368], [-298, 620]];
        decal(inner, function (p) { return front(p[0], p[1], 6); }, "#0c0d0f", null, 3);
        function gw(z) { return z > 620 ? 298 - (z - 620) * 1.25 : z < 368 ? 287 - (368 - z) * 1.13 : 298 - (620 - z) * 0.044; }
        for (var zz = 345; zz < 670; zz += 40) {
          [0, 13].forEach(function (o) {
            var z0 = zz + o, w0 = gw(z0) - 3, w1 = gw(z0 + 6) - 3;
            decal([[-w0, z0], [w0, z0], [w1, z0 + 6], [-w1, z0 + 6]], function (p) { return front(p[0], p[1], 8); }, "#80858a", null, 4);
          });
        }
        // S1 badge on the grille, top left (own drawing: red block)
        decal([[-268, 640], [-190, 640], [-182, 672], [-260, 672]], function (p) { return front(p[0], p[1], 10); }, "#d8172b", null, 5);
        // lower lip / splitter
        decal([[-660, 172], [660, 172], [720, 212], [-720, 212]], function (p) { return front(p[0], p[1], 4); }, "#111214", null, 2);
      }
      if (frontVis) {
        // lower intakes: dark mesh with a platinum blade and an outer fin
        var it = [[365, 545], [700, 585], [770, 470], [745, 300], [620, 245], [380, 295]].map(function (p) { return [p[0] * s, p[1]]; });
        decal(it, function (p) { return front(p[0], p[1], 4); }, "#0d0e10", null, 2);
        decal([[385, 425], [762, 448], [765, 470], [385, 446]].map(function (p) { return [p[0] * s, p[1]]; }), function (p) { return front(p[0], p[1], 7); }, "#8c9095", null, 3);
      }
      if (frontVis || sideVis) {
        // headlight: wraps from the front onto the wing
        var hl = [[340, 708], [560, 742], [720, 772], [805, 778]];
        var hlSide = [[300, 765], [420, 760], [480, 740], [440, 712], [330, 680]];
        var hlLow = [[780, 650], [600, 622], [400, 625], [345, 660]];
        var pts = [];
        hl.forEach(function (p) { pts.push(front(p[0] * s, p[1], 5)); });
        hlSide.forEach(function (p) { pts.push(side(p[0], p[1], s, 5)); });
        hlLow.forEach(function (p) { pts.push(front(p[0] * s, p[1], 5)); });
        polys.push({ p: pts.map(proj), z: 0, fill: "#1e2329", layer: 3 });
        // reflector bowls
        var inn = [[400, 690], [700, 748], [770, 730], [600, 652], [420, 648]].map(function (p) { return front(p[0] * s, p[1], 7); });
        polys.push({ p: inn.map(proj), z: 0, fill: "#5d646c", layer: 4 });
        var bowl = [];
        for (var k = 0; k < 16; k++) bowl.push(front((640 + 55 * Math.cos(k / 16 * 6.283)) * s, 702 + 38 * Math.sin(k / 16 * 6.283), 8));
        polys.push({ p: bowl.map(proj), z: 0, fill: "#2a2f35", layer: 4 });
        // DRL strip along the lower edge (LED wing)
        var drl = [[400, 636], [600, 636], [760, 662], [805, 700]].map(function (p) { return front(p[0] * s, p[1], 9); });
        drl.push(side(330, 708, s, 9), side(455, 740, s, 9));
        polys.push({ p: drl.map(proj), z: 0, fill: "none", cls: "drl", layer: 5, open: true });
        // front indicator: a strip in the headlight top
        var ind = [[520, 726], [700, 758], [700, 748], [520, 716]].map(function (p) { return front(p[0] * s, p[1], 9); });
        polys.push({ p: ind.map(proj), z: 0, fill: "transparent", cls: "ind", layer: 5 });
      }
      // ---------- rear ----------
      var rearVis = Math.cos(az) < -0.05;
      if (rearVis || sideVis) {
        var tl = [[400, 1068], [790, 1082]].map(function (p) { return rear(p[0] * s, p[1], 5); });
        tl.push(side(xr(1075) - 95, 1078, s, 5), side(xr(1010) - 125, 1020, s, 5), side(xr(960) - 50, 955, s, 5));
        [[840, 925], [440, 950]].forEach(function (p) { tl.push(rear(p[0] * s, p[1], 5)); });
        polys.push({ p: tl.map(proj), z: 0, fill: "#6d0a12", cls: "tl", layer: 3 });
        // LED light guide in the tail light
        var lg = [[440, 1028], [790, 1040]].map(function (p) { return rear(p[0] * s, p[1], 8); });
        lg.push(side(xr(1035) - 90, 1040, s, 8));
        polys.push({ p: lg.map(proj), z: 0, fill: "none", cls: "tlg", layer: 6, open: true });
      }
      if (rearVis) {
        if (s > 0) {
          // rear window under the roof spoiler
          var rw = [[-500, 1288], [500, 1288], [570, 1098], [-570, 1098]];
          decal(rw, function (p) { return rear(p[0], p[1], 3); }, css(shadeCol([0.05, 0.06, 0.08], norm([0.6, 0, 0.8]), [3800, 0, 1200], 1.2)), null, 2);
          // diffuser
          decal([[-700, 385], [700, 385], [760, 505], [-760, 505]], function (p) { return rear(p[0], p[1], 4); }, "#121315", null, 2);
          // diffuser fins and reflectors
          [-250, -120, 0, 120, 250].forEach(function (y) { decal([[y - 8, 390], [y + 8, 390], [y + 8, 495], [y - 8, 495]], function (p) { return rear(p[0], p[1], 6); }, "#2b2d30", null, 3); });
          [-1, 1].forEach(function (k) { decal([[k * 690, 545], [k * 810, 550], [k * 810, 570], [k * 690, 565]], function (p) { return rear(p[0], p[1], 5); }, "#4a0a0f", null, 3); });
          // roof spoiler shadow over the rear window
          decal([[-520, 1300], [520, 1300], [500, 1288], [-500, 1288]], function (p) { return rear(p[0], p[1], 5); }, "rgba(0,0,0,.6)", null, 3);
          // four tailpipes, two each side
          [-640, -515, 515, 640].forEach(function (y) {
            var c = [];
            for (var k = 0; k < 20; k++) c.push([y + 52 * Math.cos(k / 20 * 6.283), 438 + 38 * Math.sin(k / 20 * 6.283)]);
            decal(c, function (p) { return rear(p[0], p[1], 14); }, "#c9ccd0", null, 3, true);
            var c2 = c.map(function (p) { return [y + (p[0] - y) * 0.78, 438 + (p[1] - 438) * 0.72]; });
            decal(c2, function (p) { return rear(p[0], p[1], 16); }, "#050505", null, 4, true);
          });
        }
      }
    });

    // ---------- wheels ----------
    var wheelPolys = [];
    [XF, XR].forEach(function (wx) {
      [1, -1].forEach(function (s) {
        var faceVis = vis([wx, YW * s, WR], [0, s, 0]);
        var pw = [];
        function wp(r, a, y) { return [wx + r * Math.cos(a), y * s, WR + r * Math.sin(a)]; }
        var N = 40, yo = YW + 105, yi = YW - 110;
        // tread
        for (var k = 0; k < N; k++) {
          var a0 = k / N * 6.2832, a1 = (k + 1) / N * 6.2832;
          var q = [wp(WR, a0, yo), wp(WR, a1, yo), wp(WR, a1, yi), wp(WR, a0, yi)];
          var cen = wp(WR, (a0 + a1) / 2, (yo + yi) / 2), nn = [Math.cos((a0 + a1) / 2), 0, Math.sin((a0 + a1) / 2)];
          if (dot(nn, sub(cam, cen)) <= 0) continue;
          var pr = q.map(proj);
          pw.push({ p: pr, z: pr.reduce(function (t, v) { return t + v[2]; }, 0) / 4, fill: css(shadeCol([0.06, 0.06, 0.065], nn, cen, 0.15)) });
        }
        pw.sort(function (a, b) { return b.z - a.z; });
        var out = pw.slice();
        if (faceVis) {
          var circ = function (r, y) { var c = []; for (var k = 0; k < N; k++) c.push(proj(wp(r, k / N * 6.2832, y))); return c; };
          out.push({ p: circ(WR, yo), fill: "#151617" });
          out.push({ p: circ(RIM + 6, yo + 6), fill: "#2a2c2f" });
          out.push({ p: circ(RIM, yo - 30), fill: "#08090a" });
          // brake disc and black caliper
          out.push({ p: circ(170, yo - 60), fill: "#5b5f63" });
          var cal = [];
          for (k = 0; k <= 10; k++) { var aa = (wx === XF ? 2.6 : 0.6) + k / 10 * 0.9; cal.push(proj(wp(178, aa, yo - 45))); }
          for (k = 10; k >= 0; k--) { aa = (wx === XF ? 2.6 : 0.6) + k / 10 * 0.9; cal.push(proj(wp(118, aa, yo - 45))); }
          out.push({ p: cal, fill: "#151618" });
          // five wide arms (S1 18-inch 5-arm look)
          for (var sp = 0; sp < 5; sp++) {
            var ac = sp * 1.2566 - 1.5708, arm = [];
            [[50, -0.42], [RIM - 6, -0.26], [RIM - 6, 0.26], [50, 0.42]].forEach(function (r) { arm.push(proj(wp(r[0], ac + r[1], yo - 2 - (1 - r[0] / RIM) * 16))); });
            var shade = 0.66 + 0.26 * Math.max(0, Math.sin(ac + 0.8));
            out.push({ p: arm, fill: css([shade, shade + 0.01, shade + 0.03]) });
            var ridge = [[54, -0.04], [RIM - 8, -0.02], [RIM - 8, 0.02], [54, 0.04]].map(function (r) { return proj(wp(r[0], ac + r[1], yo - 1 - (1 - r[0] / RIM) * 16)); });
            out.push({ p: ridge, fill: "rgba(255,255,255,.35)" });
          }
          out.push({ p: circ(RIM, yo), fill: "none", stroke: "#b9bdc2" });
          out.push({ p: circ(58, yo - 18), fill: "#a3a7ac" });
          out.push({ p: circ(28, yo - 14), fill: "#2b2d30" });
        }
        var zc = proj([wx, YW * s, WR])[2];
        wheelPolys.push({ z: zc, list: out, s: s });
      });
    });

    // ---------- mirrors (aluminium-look caps) ----------
    var mirrors = [];
    [1, -1].forEach(function (s) {
      if (Math.sin(az) * s < -0.15) return;
      var c0 = [1390, 930 * s, 1040], rx = 62, ry = 118, rz = 66, mp = [];
      for (var a = 0; a < 10; a++) for (var b = 0; b < 16; b++) {
        var th0 = a / 10 * Math.PI, th1 = (a + 1) / 10 * Math.PI, ph0 = b / 16 * 6.2832, ph1 = (b + 1) / 16 * 6.2832;
        var P = function (th, ph) { return [c0[0] + rx * Math.sin(th) * Math.cos(ph) * (Math.cos(ph) > 0 ? 1.25 : 0.8), c0[1] + ry * Math.sin(th) * Math.sin(ph) * (Math.sin(ph) * s < 0 ? 0.6 : 1), c0[2] + rz * Math.cos(th)]; };
        var q = [P(th0, ph0), P(th0, ph1), P(th1, ph1), P(th1, ph0)];
        var nn = norm([Math.sin((th0 + th1) / 2) * Math.cos((ph0 + ph1) / 2), Math.sin((th0 + th1) / 2) * Math.sin((ph0 + ph1) / 2), Math.cos((th0 + th1) / 2)]);
        var cen = P((th0 + th1) / 2, (ph0 + ph1) / 2);
        if (dot(nn, sub(cam, cen)) <= 0) continue;
        var silver = nn[0] > -0.1; // the cap faces forward: aluminium look
        var pr = q.map(proj);
        mp.push({ p: pr, z: pr.reduce(function (t, v) { return t + v[2]; }, 0) / 4, fill: css(shadeCol(silver ? [0.72, 0.74, 0.76] : paint, nn, cen)) });
      }
      mp.sort(function (a, b) { return b.z - a.z; });
      mirrors.push({ z: proj(c0)[2], list: mp });
    });

    // ---------- compose ----------
    var body = polys.filter(function (p) { return p.layer === 0; }).sort(function (a, b) { return b.z - a.z; });
    var decals = polys.filter(function (p) { return p.layer > 0; }).sort(function (a, b) { return a.layer - b.layer; });
    var all = [];
    // far wheels, near wheels (behind the body), body, decals, mirrors
    wheelPolys.sort(function (a, b) { return b.z - a.z; }).forEach(function (w) { all = all.concat(w.list); });
    all = all.concat(body, decals);
    mirrors.sort(function (a, b) { return b.z - a.z; }).forEach(function (m) { all = all.concat(m.list); });

    // fit to the view box
    var W = opts.w || 400, H = opts.h || 200, minx = 1e9, maxx = -1e9, miny = 1e9, maxy = -1e9;
    body.forEach(function (p) { p.p.forEach(function (q) { minx = Math.min(minx, q[0]); maxx = Math.max(maxx, q[0]); miny = Math.min(miny, q[1]); maxy = Math.max(maxy, q[1]); }); });
    wheelPolys.forEach(function (w) { w.list.forEach(function (p) { p.p.forEach(function (q) { maxy = Math.max(maxy, q[1]); }); }); });
    var pad = opts.pad || 0.06, sc = Math.min(W * (1 - 2 * pad) / (maxx - minx), H * (1 - 2 * pad) / (maxy - miny));
    var ox = W / 2 - (minx + maxx) / 2 * sc, oy = H / 2 - (miny + maxy) / 2 * sc;
    function X(q) { return [q[0] * sc + ox, q[1] * sc + oy]; }
    var sh = [];
    for (var k = 0; k < 48; k++) { var a = k / 48 * 6.2832; sh.push(X(proj([L / 2 + 2250 * Math.cos(a), 1100 * Math.sin(a), 0]))); }
    var items = all.map(function (p) { return { p: p.p.map(X), fill: p.fill, cls: p.cls, open: p.open, stroke: p.stroke, body: p.layer === 0 }; });
    return { w: W, h: H, shadow: sh, items: items };
  }
  /** Draw a render() result on a canvas at k device pixels per unit. Live bits (class tl/ind) are left for the overlay. */
  function draw(r, cv, k) {
    cv.width = Math.round(r.w * k); cv.height = Math.round(r.h * k);
    var g = cv.getContext("2d");
    g.setTransform(k, 0, 0, k, 0, 0);
    g.lineJoin = "round";
    function path(pts, close) { g.beginPath(); g.moveTo(pts[0][0], pts[0][1]); for (var i = 1; i < pts.length; i++) g.lineTo(pts[i][0], pts[i][1]); if (close) g.closePath(); }
    // soft ground shadow: the projected ellipse, stacked a few times, shrinking
    var sc0 = r.shadow.reduce(function (a, q) { return [a[0] + q[0] / r.shadow.length, a[1] + q[1] / r.shadow.length]; }, [0, 0]);
    for (var i = 0; i < 8; i++) {
      var f = 1.12 - i * 0.05;
      path(r.shadow.map(function (q) { return [sc0[0] + (q[0] - sc0[0]) * f, sc0[1] + (q[1] - sc0[1]) * f]; }), true);
      g.fillStyle = "rgba(0,0,0,.11)"; g.fill();
    }
    r.items.forEach(function (p) {
      if (p.cls === "tl" || p.cls === "ind" || p.cls === "drl") return;
      if (p.open) {
        path(p.p, false);
        if (p.cls === "line") { g.strokeStyle = "rgba(0,0,0,.5)"; g.lineWidth = 0.8; g.stroke(); }
        else if (p.cls === "hi") { g.strokeStyle = "rgba(255,255,255,.16)"; g.lineWidth = 1; g.stroke(); }
        else if (p.cls === "tlg") { g.save(); g.shadowColor = "#ff3040"; g.shadowBlur = 3 * k; g.strokeStyle = "#ff5a66"; g.lineWidth = 1.4; g.lineCap = "round"; g.stroke(); g.restore(); }
        else { g.fillStyle = p.fill; g.fill(); }
        return;
      }
      var pts = p.p;
      if (p.body) { // grow by about half a device pixel to hide the seams between quads
        var e = 0.5 / k;
        var cx = 0, cy = 0; pts.forEach(function (q) { cx += q[0]; cy += q[1]; }); cx /= pts.length; cy /= pts.length;
        pts = pts.map(function (q) { return [q[0] + (q[0] > cx ? e : -e), q[1] + (q[1] > cy ? e : -e)]; });
      }
      path(pts, true);
      if (p.stroke) { g.strokeStyle = p.stroke; g.lineWidth = 1; g.stroke(); return; }
      if (p.fill === "none" || p.fill === "transparent") return;
      g.fillStyle = p.fill; g.fill();
    });
  }
  /** The live bits as SVG in the same units: tail lights (.tl), indicators (.ind), DRLs (.drl), handbrake (.park). */
  function overlay(r) {
    var s = "";
    function pts(p) { return p.p.map(function (q) { return q[0].toFixed(1) + "," + q[1].toFixed(1); }).join(" "); }
    r.items.forEach(function (p) {
      if (p.cls === "tl" || p.cls === "ind") s += '<polygon class="' + p.cls + '" points="' + pts(p) + '" fill="' + p.fill + '"/>';
      if (p.cls === "drl") s += '<polyline class="drl" points="' + pts(p) + '" fill="none" stroke="#f4fbff" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>';
    });
    return '<svg viewBox="0 0 ' + r.w + " " + r.h + '" class="car-live">' + s +
      '<text class="park" x="' + r.w / 2 + '" y="16" text-anchor="middle" fill="#ff4a4a" font-size="15" font-weight="600">(P)</text></svg>';
  }
  // Bump when the drawing changes: cached pictures are keyed on it.
  root.S1Car = { version: 1, render: render, draw: draw, overlay: overlay };
})(window);
