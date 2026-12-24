// 3B manken: iskelet + ters kinematik, canvas 2D ile çizilir. Yüz +z yönüne bakar, y yukarı.
const Motion = (() => {
  const add = (a, b, k = 1) => [a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k];
  const sub = (a, b) => add(a, b, -1);
  const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
  const len = a => Math.hypot(...a);
  const norm = a => { const l = len(a) || 1; return a.map(v => v / l); };
  const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
  const mid = (a, b) => a.map((v, i) => (v + b[i]) / 2);
  const perp = (v, d) => norm(sub(v, d.map(x => x * dot(v, d))));
  const lerp = (a, b, t) => a + (b - a) * t;
  const slerp = (a, b, t) => {
    a = norm(a); b = norm(b);
    const w = Math.acos(Math.max(-1, Math.min(1, dot(a, b))));
    if (w < .01) return b;
    const s = Math.sin(w), p = Math.sin((1 - t) * w) / s, q = Math.sin(t * w) / s;
    return a.map((v, i) => v * p + b[i] * q);
  };
  const DIR = /^(u|w|t|k|td|kp|ep)2?$/;
  const ARM = .29, FORE = .26, THIGH = .43, SHIN = .42;

  function blend(A, B, t) {
    const o = {};
    for (const k in B) {
      const a = A[k], b = B[k];
      o[k] = typeof b === 'number' ? lerp(a, b, t)
        : Array.isArray(b) && typeof b[0] === 'number' && a ? (DIR.test(k) ? slerp(a, b, t) : b.map((v, i) => lerp(a[i], v, t))) : b;
    }
    return o;
  }
  // kareler: ilk kare taban, sonrakiler onu miras alır. d = o kareye varış süresi (sn), l = etiketi
  function frames(m) { return m.map(f => ({ ...m[0], ...f })); }
  function poseAt(m, time) {
    const F = frames(m), n = F.length, D = F.map(f => f.d || 1.4), H = F.map(f => f.hold ?? .25);
    const T = D.reduce((a, b) => a + b, 0) + H.reduce((a, b) => a + b, 0);
    let x = time % T;
    for (let i = 0; i < n; i++) {
      const to = (i + 1) % n;
      if (x < D[to]) { const e = x / D[to], s = e * e * (3 - 2 * e); return { P: blend(F[i], F[to], s), label: F[to].l, T }; }
      x -= D[to];
      if (x < H[to]) return { P: F[to], label: F[to].l, T };
      x -= H[to];
    }
    return { P: F[0], label: F[0].l, T };
  }
  function ik(A, T, l1, l2, pole) {
    const d = sub(T, A), L = Math.min(Math.max(len(d), .06), l1 + l2 - .003), n = norm(d);
    const a = (l1 * l1 - l2 * l2 + L * L) / (2 * L), h = Math.sqrt(Math.max(0, l1 * l1 - a * a));
    return [add(add(A, n, a), perp(pole, n), h), add(A, n, L)];
  }

  function build(P, eq) {
    const S = [];                      // [A,B,ra,rb,muscle]
    const cap = (A, B, ra, rb, m, z = 0) => S.push({ A, B, ra, rb, m, z });
    const r = Math.PI / 180, a = P.a * r, a2 = (P.a + (P.c || 0)) * r;
    const O = [0, P.p[0], P.p[1]];
    const u = [0, Math.cos(a), Math.sin(a)], f = [0, -Math.sin(a), Math.cos(a)];
    const v = [0, Math.cos(a2), Math.sin(a2)], g = [0, -Math.sin(a2), Math.cos(a2)];
    const M = add(O, u, .2);
    const B = (x, up, fw) => up <= .2 ? add(add([x, O[1], O[2]], u, up), f, fw) : add(add([x, M[1], M[2]], v, up - .2), g, fw);
    const hands = [], fores = [];
    for (const s of [1, -1]) {
      const get = k => { const q = s < 0 && P[k + 2] ? P[k + 2] : P[k]; return q && [q[0] * s, q[1], q[2]]; };
      // gövde
      cap(B(s * .085, .4, -.005), B(s * .05, .1, 0), .1, .085, 'skin', .06);
      cap(B(s * .035, .37, .062), B(s * .115, .39, .05), .073, .064, 'gogus');
      cap(B(s * .125, .34, -.035), B(s * .06, .13, -.03), .082, .06, 'sirt');
      cap(B(s * .03, .54, -.02), B(s * .15, .475 + (P.sh || 0), -.015), .05, .05, 'trapez');
      for (const y of [.1, .17, .24]) cap(B(s * .026, y, .066), B(s * .046, y + .012, .066), .034, .032, 'karin');
      cap(B(s * .088, .1, .02), B(s * .1, .24, .03), .042, .046, 'yan');
      cap(B(s * .055, .045, 0), B(s * .06, -.04, 0), .098, .1, 'short', .02);
      cap(B(s * .065, -.03, -.05), B(s * .07, -.05, -.045), .078, .08, 'kalca');
      // kol
      const Sh = B(s * .195, .46 + (P.sh || 0), 0), ep = get('ep') || [s * .2, -.2, -1];
      let E, W;
      if (P.u) { E = add(Sh, norm(get('u')), ARM); W = add(E, norm(get('w')), FORE); }
      else {
        const b = get('b'), h = get('h'), H = get('H');
        [E, W] = ik(Sh, (!(s < 0 && P.h2) && H) || (h ? add(Sh, h) : B(...b)), ARM, FORE, ep);
      }
      const ua = norm(sub(E, Sh)), fa = norm(sub(W, E));
      let fr = sub(fa, ua.map(x => x * dot(fa, ua)));
      fr = len(fr) > .25 ? norm(fr) : perp(P.u ? (P.bf || [0, 0, 1]) : ep.map(x => -x), ua);
      cap(Sh, add(Sh, ua, .07), .084, .066, 'omuz', -.02);
      cap(Sh, E, .05, .042, 'skin', .02);
      cap(add(add(Sh, ua, .08), fr, .016), add(add(Sh, ua, .22), fr, .014), .045, .036, 'biceps');
      cap(add(add(Sh, ua, .07), fr, -.017), add(add(Sh, ua, .21), fr, -.016), .046, .036, 'triceps');
      cap(E, W, .046, .03, 'onkol');
      const hand = add(W, fa, .06);
      cap(W, hand, .028, .032, 'skin', -.02);
      hands.push(hand); fores.push(fa);
      // bacak
      const Hp = B(s * .095, -.03, 0), kp = get('kp') || [s * .12, 0, 1];
      let K, A;
      const fk = P.t || (s < 0 && P.t2);
      if (fk) { K = add(Hp, norm(get('t')), THIGH); A = add(K, norm(get('k')), SHIN); }
      else [K, A] = ik(Hp, get('f'), THIGH, SHIN, kp);
      const td = sub(K, Hp), t = norm(td), sd = norm(sub(A, K));
      let kf = sub(t.map(x => x), sd.map(x => x * dot(t, sd)));
      kf = len(kf) > .25 ? norm(kf) : perp(fk ? f : kp, sd);
      let tf = perp(fk ? f : kp, t); const bend = sub(sd, t.map(x => x * dot(sd, t))); if (len(bend) > .25) tf = norm(bend).map(x => -x);
      cap(Hp, add(Hp, t, .19), .104, .094, 'short', -.03);
      cap(Hp, K, .078, .052, 'skin', .03);
      cap(add(add(Hp, t, .13), tf, .026), add(add(Hp, t, .37), tf, .012), .073, .05, 'onbacak');
      cap(add(add(Hp, t, .13), tf, -.026), add(add(Hp, t, .36), tf, -.014), .067, .045, 'arkabacak');
      cap(K, A, .05, .036, 'skin', .02);
      cap(add(add(K, sd, .07), kf, -.02), add(add(K, sd, .22), kf, -.014), .055, .038, 'baldir');
      const td2 = norm(get('td') || [s * .15, 0, 1]);
      const heel = add(A, td2, -.035), ball = add(A, td2, .15);
      const dn = P.lift ? 0 : -.04;
      cap([heel[0], heel[1] + dn, heel[2]], [ball[0], ball[1] + dn, ball[2]], .042, .034, 'shoe');
    }
    cap(B(0, .5, -.005), B(0, .59, .01), .06, .054, 'skin');
    cap(B(0, .67, .012), B(0, .7, .01), .078, .09, 'skin');
    cap(B(0, .7, -.018), B(0, .735, -.012), .088, .08, 'hair', .015);
    // ekipman
    const G = [], X = [1, 0, 0];
    const cyl = (A, B, rad, m) => G.push({ A, B, rad, m });
    if (eq === 'bb') {
      const c = mid(hands[0], hands[1]);
      cyl(add(c, X, -.74), add(c, X, .74), .013, 'steel');
      for (const s of [1, -1]) { cyl(add(c, X, s * .53), add(c, X, s * .565), .15, 'plateA'); cyl(add(c, X, s * .57), add(c, X, s * .6), .11, 'plateB'); cyl(add(c, X, s * .605), add(c, X, s * .63), .028, 'steel'); }
    } else if (eq === 'db2' || eq === 'db1') {
      const one = (c, ax) => {
        cyl(add(c, ax, -.17), add(c, ax, .17), .014, 'steel');
        for (const s of [1, -1]) { cyl(add(c, ax, s * .07), add(c, ax, s * .1), .078, 'plateA'); cyl(add(c, ax, s * .105), add(c, ax, s * .13), .06, 'plateB'); }
      };
      if (P.one) { const d = norm(add(fores[0], fores[1])); one(add(mid(hands[0], hands[1]), P.oneUp ? [0, -.02, 0] : d, P.oneUp ? 1 : .06), P.oneUp || d); }
      else hands.forEach((h, i) => {
        if (eq === 'db1' && i === 0) return;
        const ax = P.ax === 'p' ? norm(cross(fores[i], X)) : P.ax === 'z' ? [0, 0, 1] : X;
        one(h, ax);
      });
    }
    return { S, G };
  }

  const C = {
    skin: ['#fbf7ee', '#b9c2e2'], short: ['#26356f', '#101a44'], shoe: ['#ffd23c', '#d99a10'], hair: ['#2a3566', '#101a44'], kalca: ['#26356f', '#101a44'],
    p1: ['#ff6a4d', '#c4210f'], p2: ['#ffc0a6', '#dc7d63'],
    steel: ['#f2f4fa', '#9aa5c4'], plateA: ['#ffd23c', '#c98a06'], plateB: ['#fbf7ee', '#aab3d0']
  };
  function hull(pts) {
    pts = pts.slice().sort((a, b) => a[0] - b[0] || a[1] - b[1]);
    const h = (ps) => { const o = []; for (const p of ps) { while (o.length > 1) { const a = o[o.length - 2], b = o[o.length - 1]; if ((b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) <= 0) o.pop(); else break; } o.push(p); } o.pop(); return o; };
    return h(pts).concat(h(pts.reverse()));
  }
  function cam(yaw, pitch) {
    const c = Math.cos(yaw), s = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
    return p => { const x = p[0] * c - p[2] * s, z = p[0] * s + p[2] * c; return [x, p[1] * cp - z * sp, p[1] * sp + z * cp]; }; // z büyükse yakın
  }
  function bounds(m, eq, pr) {
    let b = [9, 9, -9, -9];
    const put = (p, r) => { const q = pr(p); b = [Math.min(b[0], q[0] - r), Math.min(b[1], q[1] - r), Math.max(b[2], q[0] + r), Math.max(b[3], q[1] + r)]; };
    const F = frames(m);
    F.forEach((f, i) => [f, blend(f, F[(i + 1) % F.length], .5)].forEach(P => {
      const { S, G } = build(P, eq);
      S.forEach(s => { put(s.A, s.ra); put(s.B, s.rb); });
      G.forEach(g => { put(g.A, g.rad); put(g.B, g.rad); });
    }));
    return b;
  }
  function draw(ctx, w, h, ex, P, yaw, cache) {
    const pr = cam(yaw, .17), key = ex.id + yaw.toFixed(2) + w + h;
    if (cache.k !== key) { cache.k = key; cache.b = bounds(ex.m, ex.eq, pr); }
    if (cache.fix) cache.b = cache.fix;
    const b = cache.b, sc = Math.min(w * .9 / (b[2] - b[0]), h * .86 / (b[3] - b[1]), h * .75);
    const ox = w / 2 - (b[0] + b[2]) / 2 * sc, oy = h * .5 + (b[1] + b[3]) / 2 * sc;
    const scr = p => { const q = pr(p); return [ox + q[0] * sc, oy - q[1] * sc, q[2]]; };
    ctx.clearRect(0, 0, w, h);
    const { S, G } = build(P, ex.eq);
    // minder
    const lie = Math.abs(ex.m[0].a) > 60;
    const z0 = lie ? -.95 : -.75, z1 = lie ? .95 : .75, x0 = .5;
    const poly = (pts, c) => { ctx.beginPath(); pts.forEach((p, i) => ctx[i ? 'lineTo' : 'moveTo'](p[0], p[1])); ctx.closePath(); ctx.fillStyle = c; ctx.fill(); };
    poly([[-x0, 0, z0], [x0, 0, z0], [x0, 0, z1], [-x0, 0, z1]].map(scr), 'rgba(255,255,255,.13)');
    const capsule = (a, c, ra, rb) => {
      const d = Math.hypot(c[0] - a[0], c[1] - a[1]), an = Math.atan2(c[1] - a[1], c[0] - a[0]);
      ctx.beginPath();
      if (d <= Math.abs(ra - rb) + .01) { const k = ra > rb ? a : c; ctx.arc(k[0], k[1], Math.max(ra, rb), 0, 7); return; }
      const t = Math.acos((ra - rb) / d);
      ctx.arc(a[0], a[1], ra, an + t, an - t + Math.PI * 2); ctx.arc(c[0], c[1], rb, an - t, an + t); ctx.closePath();
    };
    // gölge
    const L = [.25, 0, -.12], fl = p => scr([p[0] + p[1] * L[0], .002, p[2] + p[1] * L[2]]);
    ctx.fillStyle = cache.shadow || 'rgba(8,24,92,.5)';
    ctx.save(); ctx.beginPath();
    const sub1 = (a, c, ra, rb) => { const d = Math.hypot(c[0] - a[0], c[1] - a[1]), an = Math.atan2(c[1] - a[1], c[0] - a[0]); if (d <= Math.abs(ra - rb) + .01) { const k = ra > rb ? a : c, R = Math.max(ra, rb); ctx.moveTo(k[0] + R, k[1]); ctx.arc(k[0], k[1], R, 0, Math.PI * 2); return; } const t = Math.acos((ra - rb) / d); ctx.moveTo(a[0] + Math.cos(an + t) * ra, a[1] + Math.sin(an + t) * ra); ctx.arc(a[0], a[1], ra, an + t, an - t + Math.PI * 2); ctx.arc(c[0], c[1], rb, an - t, an + t); ctx.closePath(); };
    S.forEach(s => { if (s.m !== 'hair') sub1(fl(s.A), fl(s.B), s.ra * sc * .8, s.rb * sc * .8); });
    G.forEach(g => sub1(fl(g.A), fl(g.B), g.rad * sc * .5, g.rad * sc * .5));
    ctx.fill(); ctx.restore();
    const list = [];
    S.forEach(s => {
      const a = scr(s.A), c = scr(s.B);
      const col = ex.p.includes(s.m) ? C.p1 : ex.s.includes(s.m) ? C.p2 : C[s.m] || C.skin;
      list.push({ z: (a[2] + c[2]) / 2 + (s.ra + s.rb) / 2 - s.z * 1.2, f() {
        const ra = s.ra * sc, rb = s.rb * sc, mx = (a[0] + c[0]) / 2, my = (a[1] + c[1]) / 2, R = Math.max(ra, rb);
        const an = Math.atan2(c[1] - a[1], c[0] - a[0]) + Math.PI / 2; let nx = Math.cos(an), ny = Math.sin(an);
        if (nx * -.5 + ny * -.85 < 0) { nx = -nx; ny = -ny; }
        if (Math.hypot(c[0] - a[0], c[1] - a[1]) < R * .6) { nx = -.5; ny = -.85; }
        const gr = ctx.createLinearGradient(mx + nx * R, my + ny * R, mx - nx * R, my - ny * R);
        gr.addColorStop(0, col[0]); gr.addColorStop(.45, col[0]); gr.addColorStop(1, col[1]);
        capsule(a, c, ra, rb); ctx.fillStyle = gr; ctx.fill();
        ctx.strokeStyle = 'rgba(16,26,68,.16)'; ctx.lineWidth = 1; ctx.stroke();
      } });
    });
    G.forEach(g => {
      const ax = norm(sub(g.B, g.A)), e1 = norm(cross(ax, Math.abs(ax[1]) > .9 ? [1, 0, 0] : [0, 1, 0])), e2 = cross(ax, e1);
      const ring = c => Array.from({ length: 22 }, (_, i) => { const t = i / 22 * Math.PI * 2; return scr(add(add(c, e1, Math.cos(t) * g.rad), e2, Math.sin(t) * g.rad)); });
      const col = C[g.m];
      // uzun barı parçalara böl ki gövdenin önünde/arkasında doğru dursun
      const n = g.m === 'steel' && len(sub(g.B, g.A)) > .5 ? 8 : 1;
      for (let i = 0; i < n; i++) {
        const A = add(g.A, sub(g.B, g.A), i / n), B = add(g.A, sub(g.B, g.A), (i + 1) / n);
        const za = scr(A)[2], zb = scr(B)[2];
        list.push({ z: (za + zb) / 2 + (g.rad > .05 ? .02 : .035), f() {
          const ra = ring(A), rb = ring(B);
          poly(hull(ra.concat(rb).map(p => [p[0], p[1]])), g.rad > .05 ? col[1] : col[0]);
          if (g.rad > .05) poly(za > zb ? ra : rb, col[0]);
        } });
      }
    });
    list.sort((a, b) => a.z - b.z).forEach(o => o.f());
  }

  class Player {
    constructor(cv, ex, o = {}) {
      this.cv = cv; this.ex = ex; this.yaw = o.yaw ?? ex.yaw ?? .9; this.speed = 1; this.t = 0; this.cache = o.fix ? { fix: o.fix } : {}; this.spin = o.spin || 0; this.on = !matchMedia('(prefers-reduced-motion:reduce)').matches; this.cb = o.onLabel;
      let px = null; this.held = () => px !== null;
      cv.addEventListener('pointerdown', e => { px = e.clientX; try { cv.setPointerCapture(e.pointerId); } catch {} });
      cv.addEventListener('pointermove', e => { if (px === null) return; this.yaw -= (e.clientX - px) * .011; px = e.clientX; if (!this.on) this.paint(); });
      const up = () => px = null; cv.addEventListener('pointerup', up); cv.addEventListener('pointercancel', up);
      this.last = performance.now(); this.loop = this.loop.bind(this); this.paint(); this.raf = requestAnimationFrame(this.loop);
    }
    loop(n) {
      if (!this.cv.isConnected) return;
      const dt = Math.min(.1, (n - this.last) / 1000); this.last = n;
      if (this.on) { this.t += dt * this.speed; if (this.spin && !this.held()) this.yaw += dt * this.spin; this.paint(); }
      this.raf = requestAnimationFrame(this.loop);
    }
    paint() {
      const { P, label } = poseAt(this.ex.m, this.t); still(this.cv, this.ex, P, this.yaw, this.cache);
      if (label !== this.lab) { this.lab = label; this.cb?.(label || ''); }
    }
    stop() { cancelAnimationFrame(this.raf); }
  }
  function still(cv, ex, P, yaw, cache = {}) {
    const w = cv.clientWidth, h = cv.clientHeight, d = Math.min(2, devicePixelRatio || 1);
    if (!w || !h) return;
    if (cv.width !== Math.round(w * d) || cv.height !== Math.round(h * d)) { cv.width = Math.round(w * d); cv.height = Math.round(h * d); }
    const c = cv.getContext('2d'); c.setTransform(d, 0, 0, d, 0, 0); draw(c, w, h, ex, P, yaw, cache);
  }
  const thumb = (cv, ex) => still(cv, ex, frames(ex.m)[ex.th ?? 1], ex.yaw ?? .9);
  return { Player, thumb, still, frames, poseAt };
})();
