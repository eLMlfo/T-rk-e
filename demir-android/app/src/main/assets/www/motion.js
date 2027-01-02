// 3B vücut: iskelet + ters kinematik, WebGL ile çizilir. Yüz +z yönüne bakar, y yukarı.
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
  const ARM = .272, FORE = .262, THIGH = .434, SHIN = .44;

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
  function frames(m) { if (m.seq) { const T = seqAt(m, 0).T, h = (MV[m.seq[0]].hit || MV[m.seq[0]].T * .25) * (m.sp || 1); return [0, h, T * .2, T * .4, T * .55].map(x => seqAt(m, x).P); } return m.map(f => ({ ...m[0], ...f })); }
  /* ---------- dövüş dizileri (moves.js) ---------- */
  const mixR = (A, Z, q) => { const o = {}; for (const k in Z) { const a = A[k], z = Z[k]; o[k] = k === 'arm' ? z.map((n, i) => { const p = a[i], m = f => p[f] && n[f] ? p[f].map((v, j) => lerp(v, n[f][j], q)) : n[f] || p[f]; return { w: lerp(p.w, n.w, q), ew: lerp(p.ew, n.ew, q), x: n.w > 0 && p.w > 0 ? m('x') : n.w > 0 ? n.x : p.x, ex: n.ew > 0 && p.ew > 0 ? m('ex') : n.ew > 0 ? n.ex : p.ex, eh: m('eh'), q: m('q') }; }) : typeof z === 'number' && typeof a === 'number' ? lerp(a, z, q) : Array.isArray(z) && a ? z.map((v, i) => lerp(a[i], v, q)) : z; } return o; };
  function seqAt(ex, time) {
    const sp = ex.sp || 1, L = ex.seq.map(id => ({ m: MV[id], n: (typeof TX !== 'undefined' && TX[id]?.n) || '' })), XF = .2; let T = 0;
    L.forEach((s, i) => { s.t0 = T; T += i < L.length - 1 ? s.m.T * .8 : s.m.T; });
    const E = T + (ex.rest ?? .5), t = (time / sp) % E;
    let pw = 0; if (ex.x?.paper) { if (ex.x.sway) pw = -.9 * Math.cos(2 * Math.PI * (t - L[0].m.hit) / E); else L.forEach(s => { const k = t - s.t0 - s.m.hit; if (k > 0) pw += .75 * Math.exp(-2.4 * k) * Math.cos(7 * k); }); }
    let i = L.length - 1; while (i && t < L[i].t0) i--; const s = L[i], u = t - s.t0; let P = rig(s.m.A, Math.min(u, s.m.T));
    if (i && u < XF) { const q = u / XF; P = mixR(rig(L[i - 1].m.A, L[i - 1].m.T * .8 + u), P, q * q * (3 - 2 * q)); }
    return { P: { ...P, ...(ex.x || {}), pw }, label: u > s.m.T ? 'Gard' : ex.seq.length > 1 ? s.n : '', T: E * sp };
  }
  function poseAt(m, time) {
    if (m.seq) return seqAt(m, time);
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



  /* ---------- iskelet: eklem yerleri + kemik matrisleri ---------- */
  const X1 = [1, 0, 0], jj = BODY.j, BI = Object.fromEntries(BODY.bones.map((b, i) => [b, i])), NB = BODY.bones.length;
  const scl = (a, k) => a.map(v => v * k), RAD = Math.PI / 180;
  const HIP0 = mid(jj['upperleg01.L'], [-jj['upperleg01.L'][0], jj['upperleg01.L'][1], jj['upperleg01.L'][2]]);
  const mir = (p, s) => [p[0] * s, p[1], p[2]];
  const rotV = (v, k, a) => { const c = Math.cos(a), s = Math.sin(a), q = cross(k, v), d = dot(k, v) * (1 - c); return v.map((x, i) => x * c + q[i] * s + k[i] * d); };
  // kemik matrisi: duruş çerçevesi (r0,d0,n0) -> sahne çerçevesi (r1,d1,n1), d boyunca k kadar uzat
  const fr = (d, n) => { d = norm(d); n = perp(n, d); return [d, n, cross(d, n)]; };
  function mat(r0, d0, n0, r1, d1, n1, k = 1) {
    const A = fr(d0, n0), B = fr(d1, n1), m = [];
    for (let i = 0; i < 3; i++) { const row = [0, 1, 2].map(j => B[0][i] * k * A[0][j] + B[1][i] * A[1][j] + B[2][i] * A[2][j]); m.push(...row, r1[i] - dot(row, r0)); }
    return m;
  }
  const app = (m, p) => [0, 4, 8].map(i => m[i] * p[0] + m[i + 1] * p[1] + m[i + 2] * p[2] + m[i + 3]);
  const dirM = (m, p) => [0, 4, 8].map(i => m[i] * p[0] + m[i + 1] * p[1] + m[i + 2] * p[2]);
  const ss = (a, b, x) => { x = Math.max(0, Math.min(1, (x - a) / (b - a))); return x * x * (3 - 2 * x); };

  function build(P, eq) {
    const BM = new Array(NB), pts = [], G = [], cylG = [];
    const axs = (a, w = 0, l = 0) => {                     // a: öne eğilme, w: dönüş, l: yana yatma
      const c = Math.cos(w), q = Math.sin(w), t = p => [p[0] * c + p[2] * q, p[1], -p[0] * q + p[2] * c], k = Math.cos(l);
      return [t([Math.sin(l), Math.cos(a) * k, Math.sin(a) * k]), t([0, -Math.sin(a), Math.cos(a)])];
    };
    const yw = (P.yw || 0) * RAD, yc = yw + (P.tw || 0) * RAD, rl = (P.rl || 0) * RAD, rc = (P.rc ?? P.rl ?? 0) * RAD;
    const a = P.a * RAD, a2 = (P.a + (P.c || 0)) * RAD, C = P.C, vc = i => [C[i * 3], C[i * 3 + 1], C[i * 3 + 2]], ax2 = i => { const d = norm(vc(i)); return [d, perp(vc(i + 1), d)]; }, O = C ? vc(0) : [P.px || 0, P.p[0], P.p[1]], [u, f] = C ? ax2(1) : axs(a, yw, rl), [v, g] = C ? ax2(3) : axs(a2, yc, rc);
    const mixA = t => C ? [norm(add(scl(u, 1 - t), v, t)), norm(add(scl(f, 1 - t), g, t))] : axs(a + (a2 - a) * t, yw + (yc - yw) * t, rl + (rc - rl) * t);
    const Y = [0, 1, 0], Z = [0, 0, 1];
    BM[0] = mat(HIP0, Y, Z, add(O, u, -.03), u, f);
    let par = BM[0];
    const chain = (name, j, t) => { const [d, n] = mixA(t); return par = BM[BI[name]] = mat(j, Y, Z, app(par, j), d, n); };
    chain('sp1', jj.spine04, .35); chain('sp2', jj.spine03, .7); const CH = chain('chest', jj.spine02, 1);
    // boyun ve baş: eğilirken biraz ileri bak
    const look = (P.hd ?? (P.a > 40 && P.a < 100 ? -28 : 0)) * RAD;
    { const [d, n] = C ? [norm(add(v, ax2(5)[0], 1)), norm(add(g, ax2(5)[1], 1))] : P.yw === undefined ? axs(a2 + look * .5) : axs(a2 * .6, (yc + (P.hy || 0) * RAD) / 2, rc * .6); par = BM[BI.neck] = mat(jj.neck01, Y, Z, app(CH, jj.neck01), d, n); }
    { const [d, n] = C ? ax2(5) : P.yw === undefined ? axs(a2 + look) : axs(P.ha !== undefined ? P.ha * RAD : a2 * .3 + .12, (P.hy || 0) * RAD, rc * .3); BM[BI.head] = mat(jj.head, Y, Z, app(par, jj.head), d, n); pts.push([app(BM[BI.head], add(jj.head, [0, .08, .02])), .12]); }
    pts.push([app(CH, [0, .5, 0]), .15], [O, .13]);
    const M0 = add(O, u, .2);
    const lp = cross(u, f), lc = cross(v, g), B = (x, up, fw) => up <= .2 ? add(add(add(O, lp, x), u, up), f, fw) : add(add(add(M0, lc, x), v, up - .2), g, fw);
    const hands = [], fores = [], wr = [];
    for (const s of [1, -1]) {
      const sd = s > 0 ? 'L' : 'R', c6 = s > 0 ? 7 : 13, CK = { u: 0, w: 1, t: 2, k: 3, td: 4, kp: 5 }, get = k => { if (C && k in CK) return vc(c6 + CK[k]); const q = s < 0 && P[k + 2] ? P[k + 2] : P[k]; return q && [q[0] * s, q[1], q[2]]; };
      const Jn = k => mir(jj[k + '.L'], s);
      // omuz kuşağı: kol yukarı kalkınca kürek de yükselir
      const c0 = Jn('clavicle'), s0 = Jn('upperarm01'), cW = app(CH, c0), er = P.rig && P[s < 0 ? 'e2' : 'e'], ep = er ? add(add(scl(lc, er[0] * s), v, er[1]), g, er[2]) : get('ep') || [s * .2, -.2, -1];
      const b = get('b'), h = get('h'), H0 = get('H'), useH = H0 && !(s < 0 && P.h2);
      let Sh = app(CH, s0), tgt = null, ad; const rg = P.rig && P.arm[s > 0 ? 0 : 1];
      if (P.u || C) ad = norm(get('u')); else { tgt = useH ? H0 : h ? add(Sh, h) : B(...b); if (rg && rg.w > 0) tgt = add(scl(tgt, 1 - rg.w), rg.x, rg.w); ad = norm(sub(rg && rg.ew > 0 ? add(scl(tgt, 1 - rg.ew), rg.ex, rg.ew) : tgt, Sh)); }
      const le = len(sub(s0, c0)), el = ss(-.2, 1, dot(ad, v)) * .5 + (P.sh || 0) / le * 1.3, pr = Math.max(-.25, Math.min(.35, dot(ad, g) * .3 - (P.ret || 0)));
      const rot1 = q => rotV(rotV(q, g, el * s), v, -pr * s), chD = q => dirM(CH, q);
      const cv = rot1(chD(sub(s0, c0))); Sh = add(cW, cv);
      BM[BI['clav' + sd]] = mat(c0, sub(s0, c0), Z, cW, cv, rot1(g));
      // kol
      let E, W;
      const ov = P.ov && P.ov[s > 0 ? 0 : 1];
      if (C && ov && ov.w > .001) {                         // kayıttaki kolu hedefe doğru çek (gard, dirsek)
        const e1 = add(Sh, norm(get('u')), ARM), w1 = add(e1, norm(get('w')), FORE), t2 = B(ov.b[0] * s, ov.b[1], ov.b[2]);
        const pl0 = sub(e1, mid(Sh, w1)), pl1 = add(add(scl(lc, ov.e[0] * s), v, ov.e[1]), g, ov.e[2]);
        [E, W] = ik(Sh, add(scl(w1, 1 - ov.w), t2, ov.w), ARM, FORE, add(scl(norm(pl0), 1 - ov.w), norm(pl1), ov.w));
      } else if (P.u || C) { E = add(Sh, norm(get('u')), ARM); W = add(E, norm(get('w')), FORE); } else { [E, W] = ik(Sh, tgt, ARM, FORE, ep); if (rg && rg.ew > 0) { const q = rg.ew, e1 = norm(sub(rg.ex, Sh)), E1 = add(Sh, e1, ARM), hb = B(rg.eh[0] * s, rg.eh[1], rg.eh[2]), f1 = norm(sub(hb, E1)), f0 = norm(sub(W, E)); E = add(Sh, slerp(norm(sub(E, Sh)), e1, q), ARM); W = add(E, slerp(f0, f1, q), FORE); } }
      const e0 = Jn('lowerarm01'), w0 = Jn('wrist'), ua = norm(sub(E, Sh)); let fa = norm(sub(W, E));
      if (P.rig && -dot(ua, fa) > .83) { const z = sub(fa, scl(ua, dot(fa, ua))), zn = len(z) > .03 ? norm(z) : perp(scl(ep, -1), ua); fa = add(scl(ua, -.83), zn, .5578); W = add(E, fa, FORE); } // dirsek 34°'den fazla kapanmaz
      const bd = sub(fa, scl(ua, dot(fa, ua)));
      const poleF = perp(P.rig ? scl(ep, -1) : C ? g : P.u ? (P.bf || Z) : scl(ep, -1), ua), k = ss(.12, .4, len(bd));
      const fl = k > .99 ? norm(bd) : norm(add(scl(poleF, 1 - k), len(bd) > .01 ? norm(bd) : poleF, k));
      const d0 = norm(sub(e0, s0)), f0d = norm(sub(w0, e0)), fl0 = perp(f0d, d0);
      const kA = ARM / len(sub(e0, s0)), kF = FORE / len(sub(w0, e0));
      // üst kol: omza yakın yarısı daha az burulur
      const full = fr(ua, fl), t0 = (() => { const q0 = cv.map((_, i) => i); const dr = rot1(chD(d0)), nr = rot1(chD(fl0)), ax = cross(dr, ua), sn = len(ax), an = Math.atan2(sn, dot(dr, ua)); return sn < 1e-4 ? nr : rotV(nr, norm(ax), an); })();
      const nm = norm(add(scl(perp(t0, ua), .45), full[1], .55 + .001));
      BM[BI['ua1' + sd]] = mat(s0, d0, fl0, Sh, ua, nm, kA);
      BM[BI['ua2' + sd]] = mat(s0, d0, fl0, Sh, ua, fl, kA);
      BM[BI['elb' + sd]] = mat(e0, add(d0, f0d), cross(d0, fl0), E, len(add(ua, fa)) > .15 ? add(ua, fa) : fl, cross(ua, fl));
      // el: barın yönüne göre tutuş. t: baş parmak yönü
      const nF = perp(ua, fa), fxF = len(bd) > .2 ? norm(scl(perp(ua, fa), -1)) : perp(fl, fa);
      let th, hd = fa;
      const flat = !C && P.flat && (s > 0 || !P.h2);
      if (flat) { hd = norm(mir(P.flat, s)); th = scl(norm(cross(hd, Y)), s); hd = perp(hd, th); }
      else if (eq === 'bb' || (eq !== 'bw' && !P.one && (P.ax || 'x') === 'x')) th = [P.grip === 'sup' ? s : -s, 0, 0];
      else if (P.one) th = P.oneUp ? norm(add(Z, Y, .0)) : perp(norm(add(scl(v, .6), g)), fa);
      else if (P.ax === 'p') th = norm(cross(fa, X1));
      else if (eq !== 'bw') { const z = [0, 0, 1]; th = dot(z, add(scl(v, .5), g)) >= 0 ? z : scl(z, -1); }
      else if (P.rig) { // öne bakan elde baş parmak yukarı; kol açıldıkça avuç aşağı döner (kesintisiz)
        const ax = cross(g, fa), sn = len(ax), t1 = sn < 1e-4 ? v : rotV(v, norm(ax), Math.atan2(sn, dot(g, fa))), q = ss(.6, .1, len(bd)) * ss(.2, .8, dot(fa, g)) * (dot(ua, fa) > 0 ? 1 : 0);
        th = rotV(perp(t1, fa), fa, -s * q * 1.45); if (rg && rg.q) th = perp(norm(add(add(scl(lc, rg.q[0] * s), v, rg.q[1]), g, rg.q[2])), fa);
      } else if (C) { // kol açıldıkça avuç aşağı döner
        const nt = perp(len(bd) > .2 ? bd : add(v, g, -.3), fa), pr = perp(scl(lc, -s), fa), q = ss(.55, .12, len(bd)) * ss(.2, .7, dot(fa, g));
        th = norm(add(scl(nt, 1 - q), pr, q)); if (rg && rg.q) th = perp(norm(add(add(scl(lc, rg.q[0] * s), v, rg.q[1]), g, rg.q[2])), fa);
      } else th = norm(get('thumb') || perp(norm(add(v, g)), fa));
      if (!flat) hd = len(sub(fa, scl(th, dot(fa, th)))) > .15 ? perp(fa, th) : fa;
      // bilek en çok ~40° kırılsın
      if (dot(hd, fa) < .75 && !flat) hd = norm(add(fa, hd, .9));
      const mid0 = Jn('finger3-1'), h0 = norm(sub(mid0, w0)), th0 = perp(sub(Jn('finger2-1'), Jn('finger5-1')), h0);
      BM[BI['hand' + sd]] = mat(w0, h0, th0, W, hd, th);
      // ön kol burulması: dirsekte hinge, bilekte el
      const thF = perp(th, fa), t0F = perp(th0, f0d), nE0 = perp(d0, f0d), nE = P.rig ? (dot(ua, fa) < 0 ? perp(ua, fa) : perp(add(scl(perp(fl, fa), -ss(.45, .2, len(bd))), len(bd) > .15 ? perp(ua, fa) : [0, 0, 0], ss(.2, .45, len(bd))), fa)) : len(bd) > .2 ? perp(ua, fa) : scl(perp(fl, fa), -1);
      const ang = (x, y, ax) => Math.atan2(dot(cross(x, y), ax), dot(x, y));
      const r0 = ang(nE0, t0F, f0d), r1 = ang(nE, thF, fa); let tw = r1 - r0; while (tw > Math.PI) tw -= 2 * Math.PI; while (tw < -Math.PI) tw += 2 * Math.PI;
      const tws = q => rotV(nE, fa, q * tw);
      BM[BI['la1' + sd]] = mat(e0, f0d, nE0, E, fa, tws(.3), kF);
      BM[BI['la2' + sd]] = mat(e0, f0d, nE0, E, fa, tws(.8), kF);
      const pn = scl(cross(hd, th), s);
      hands.push(add(add(W, hd, .088), pn, .032)); fores.push(hd); wr.push(W);
      if (P.glove) {
        const at = (x, y) => add(add(W, hd, x), pn, y);
        G.push({ A: at(-.055, 0), B: at(.17, .014), rad: .062, m: 'glo', pr: [[0, 0, -1, 0], [0, .044, -.6, .8], [.03, .047, 0, 1], [.062, .043, 0, 1], [.085, .05, -.5, .85], [.12, .062, -.2, 1], [.155, .065, .1, 1], [.185, .058, .5, .85], [.21, .04, .8, .6], [.224, .018, 1, .25], [.226, 0, 1, 0]] });
        const q = add(at(.045, .03), th, .038); G.push({ A: q, B: add(add(q, hd, .07), pn, .012), rad: .022, m: 'glo', pr: [[0, 0, -1, 0], [.004, .014, -.7, .7], [.016, .022, -.2, 1], [.05, .023, .1, 1], [.066, .016, .6, .8], [.073, 0, 1, 0]] });
        cylG.push([at(-.05, 0), at(-.008, .002)]);
      }
      pts.push([Sh, .1], [E, .06], [W, .05], [add(W, hd, .15), .05]);
      // bacak
      const hp0 = Jn('upperleg01'), k0 = Jn('lowerleg01'), a0 = Jn('foot'), Hp = app(BM[0], hp0), kp = get('kp') || [s * .12, 0, 1], fk = C || (P.t && !(s < 0 && P.t2 === null)) || (s < 0 && P.t2);
      let K, A;
      if (fk) { K = add(Hp, norm(get('t')), THIGH); A = add(K, norm(get('k')), SHIN); } else [K, A] = ik(Hp, get('f'), THIGH, SHIN, kp);
      const t = norm(sub(K, Hp)), sn = norm(sub(A, K)), bk = sub(sn, scl(t, dot(sn, t))), q = ss(.08, .3, len(bk));
      const pf = perp(fk ? (get('kp') || f) : kp, t), ff = q > .99 ? scl(norm(bk), -1) : norm(add(scl(pf, 1 - q), len(bk) > .01 ? norm(bk) : pf, len(bk) > .01 ? -q : q));
      const td0 = norm(sub(k0, hp0)), sd0 = norm(sub(a0, k0));
      BM[BI['th1' + sd]] = mat(hp0, td0, Z, Hp, t, norm(add(ff, perp(f, t), .35)), THIGH / len(sub(k0, hp0)));
      BM[BI['th2' + sd]] = mat(hp0, td0, Z, Hp, t, ff, THIGH / len(sub(k0, hp0)));
      const mk = add(t, sn), kb = (1 - dot(t, sn)) / 2;
      BM[BI['kne' + sd]] = mat(k0, add(td0, sd0), cross(td0, Z), add(K, ff, .012 * kb), len(mk) > .15 ? mk : scl(ff, -1), cross(t, ff));
      const td = norm(get('td') || [s * .15, 0, 1]), sf = norm(cross(cross(t, ff), sn)), kS = SHIN / len(sub(a0, k0));
      BM[BI['sh1' + sd]] = mat(k0, sd0, Z, K, sn, sf, kS);
      const tdp = len(sub(td, scl(sn, dot(td, sn)))) > .2 ? perp(td, sn) : sf;
      BM[BI['sh2' + sd]] = mat(k0, sd0, Z, K, sn, norm(add(sf, tdp, .6)), kS);
      const toe0 = Jn('toe1-1'), tc0 = [a0[0], toe0[1] + .012, toe0[2]], fd0 = [0, 0, 1];
      const upF = perp(P.rig ? norm(add(scl(Y, P.fl[s > 0 ? 0 : 1]), sn, P.fl[s > 0 ? 0 : 1] - 1)) : Math.abs(td[1]) < .3 && (!P.lift || ((C || P.yw !== undefined) && A[1] < .17)) ? Y : scl(sn, -1), td);
      const FM = BM[BI['foot' + sd]] = mat(a0, fd0, Y, A, td, upF);
      BM[BI['ank' + sd]] = mat(a0, sub(sd0, Y), cross(Y, Z), A, sub(sn, upF), cross(upF, td));
      const bl = app(FM, tc0), flo = bl[1] < .07 && td[1] < -.2 ? norm([td[0], 0, td[2]]) : td;
      BM[BI['toe' + sd]] = mat(tc0, fd0, Y, bl, flo, flo === td ? upF : Y);
      pts.push([Hp, .12], [K, .07], [A, .06], [add(bl, td, .07), .04]);
    }
    cylG.forEach(([A, B]) => G.push({ A, B, rad: .05, m: 'rub', bev: .004 }));
    if (P.paper) { const [x, y, z] = P.paper, w = P.pw || 0; G.push({ box: 1, c: [x, y, z + Math.sin(w) * .14], h: [.105, .148, .0025], r: .002, m: 'pap', ax: [1, 0, 0], ay: [0, Math.cos(w), -Math.sin(w)], az: [0, Math.sin(w), Math.cos(w)] }); G.push({ A: [x, y + .14, z], B: [x, y + .5, z], rad: .003, m: 'pap' }); pts.push([[x, y + .16, z], .1]); }
    // ---- ekipman: [tür, A, B, yarıçap, renk]
    const cyl = (A, B, rad, m, bev) => { G.push({ A, B, rad, m, bev }); };
    if (eq === 'bb') {
      const c = mid(hands[0], hands[1]), at = x => add(c, X1, x);
      cyl(at(-.76), at(.76), .0135, 'steel');
      for (const s of [1, -1]) { cyl(at(s * .47), at(s * .5), .022, 'steel'); cyl(at(s * .5), at(s * .545), .155, 'rub', .012); cyl(at(s * .548), at(s * .585), .115, 'yel', .01); cyl(at(s * .59), at(s * .625), .026, 'steel'); }
    } else if (eq === 'db2' || eq === 'db1') {
      const one = (c, ax) => { const at = x => add(c, ax, x); cyl(at(-.18), at(.18), .015, 'steel'); for (const s of [1, -1]) { cyl(at(s * .075), at(s * .11), .083, 'rub', .01); cyl(at(s * .112), at(s * .138), .062, 'yel', .008); cyl(at(s * .14), at(s * .16), .022, 'steel'); } };
      if (P.one) { const d = P.oneUp || norm(add(fores[0], fores[1])), c = mid(hands[0], hands[1]); one(P.oneUp ? add(c, [0, -.085, 0]) : add(c, d, .05), d); }
      else hands.forEach((h, i) => { if (eq === 'db1' && i === 0) return; one(h, P.ax === 'p' ? norm(cross(fores[i], X1)) : P.ax === 'z' ? [0, 0, 1] : X1); });
    }
    G.forEach(q => { if (q.box) return; const d = norm(sub(q.B, q.A)); pts.push([q.A, q.rad * Math.sqrt(1 - Math.max(...d.map(Math.abs)) ** 2 * .9)], [q.B, q.rad]); });
    return { BM, G, pts, hands };
  }

  /* ---------- çizim ---------- */
  const dec = (s, T) => { const b = atob(s), u = new Uint8Array(b.length); for (let i = 0; i < b.length; i++) u[i] = b.charCodeAt(i); return new T(u.buffer); };
  let gl = null, cvG, PB, PE, PS, PF, bufs, heat, heatKey = '', fistKey = -1, geo, sh, raw;
  const VS = `attribute vec3 p,n;attribute vec4 bi,bw;attribute vec2 ht;attribute float cv,mt;attribute vec2 fb;uniform vec4 B[${NB * 3}];uniform mat4 V;uniform vec3 c;uniform float s;varying vec3 N,W,R;varying vec2 H;varying float C,T;varying vec2 FB;
  void main(){FB=fb;vec3 q=p*s*32767.+c;vec4 r0=vec4(0.),r1=r0,r2=r0;
  for(int i=0;i<4;i++){float w=i==0?bw.x:i==1?bw.y:i==2?bw.z:bw.w;int k=int((i==0?bi.x:i==1?bi.y:i==2?bi.z:bi.w)+.5)*3;r0+=w*B[k];r1+=w*B[k+1];r2+=w*B[k+2];}
  vec4 h=vec4(q,1.);W=vec3(dot(r0,h),dot(r1,h),dot(r2,h));N=vec3(dot(r0.xyz,n),dot(r1.xyz,n),dot(r2.xyz,n));R=q;H=ht;C=cv;T=mt;gl_Position=V*vec4(W,1.);}`;
  const LIT = `uniform vec3 eye;vec3 lit(vec3 col,vec3 N,vec3 W,float ao,float gl,float pw){vec3 E=normalize(eye-W);vec3 r=normalize(cross(E,vec3(0.,1.,0.)));vec3 u=cross(r,E);
  vec3 L=normalize(E*.55+u*.75-r*.55),L2=normalize(E*.35+u*.1+r*.9);float d=max(dot(N,L),0.),d2=max(dot(N,L2),0.),h=.5+.5*N.y;
  vec3 a=mix(vec3(.19,.20,.27),vec3(.50,.51,.56),h)*ao;float s=pow(max(dot(N,normalize(L+E)),0.),pw)*gl;float f=pow(1.-max(dot(N,E),0.),3.5);
  return col*(a+vec3(.84,.81,.77)*d*mix(.55,1.,ao)+vec3(.20,.27,.46)*d2*ao)+s*ao+f*vec3(.28,.40,.72)*.55*ao;}`;
  const FS = `precision highp float;
  #define EX ${jj['eye.L'][0].toFixed(4)}
  #define EY ${jj['eye.L'][1].toFixed(4)}
varying vec3 N,W,R;varying vec2 H;varying float C,T;varying vec2 FB;uniform float fine;uniform vec3 sho,bel;uniform vec4 hp;uniform float hot,xr,dim;${LIT}
  float hs(vec3 p){return fract(sin(dot(floor(p),vec3(12.9,78.2,37.7)))*43758.5);}
  void main(){vec3 n=normalize(N);float cv=C;float ao=clamp(1.-max(cv,0.)*.85,.3,1.);float rd=clamp(-cv,0.,1.);
  float uu=FB.x*.35;float st=(sin(uu*900.+sin(uu*260.)*1.6)*.6+sin(uu*1730.)*.4)*FB.y*fine;
  vec3 skin=vec3(.60,.59,.61)*(1.+rd*.3)*(1.+st*.07);
  float a=smoothstep(.42,.58,H.x)*hot,b=smoothstep(.42,.58,H.y)*hot;
  vec3 col=mix(skin,vec3(.86,.46,.37)*(.95+rd*.3+st*.12),b*.85);col=mix(col,vec3(.84,.13,.08)*(.95+rd*.45+st*.16),a);
  if(xr<0.)discard;float g=.16,pw=26.;
  float y=R.y,x=abs(R.x);
  float leg=step(y,.118)*step(-.045+.02*smoothstep(.06,.16,x),y)*step(x,.26);
  float waist=step(y,.205+.012*smoothstep(0.,.12,x))*step(.11,y)*step(x,.25);
  if(T<.5&&(leg>.5||waist>.5)&&x<.3){float band=step(.185,y);col=mix(mix(mix(sho,mix(sho,vec3(.5,.22,.2),.6),b*.7),vec3(.62,.09,.07),a*.85),bel,band);ao=clamp(1.-max(cv,0.)*.5,.5,1.);g=.05;pw=12.;}
  float hn=hs(R*700.)*.004;float line=mix(.775,.889,smoothstep(-.005,.085,R.z))-.022*smoothstep(.045,.068,x)*smoothstep(.02,.07,R.z);float hair=smoothstep(-.002,.007,R.y-line-hn);
  if(T<.5&&hair>.0){col=mix(col,vec3(.11,.095,.09)*(.75+.5*hs(R*vec3(900.,120.,900.))),hair);g=.10;}
  if(T<.5&&R.z>.08){float bx=x-.012;float bl=EY+.0165+bx*.16-step(.03,bx)*(bx-.03)*.5;float br=smoothstep(.0045,.002,abs(R.y-bl))*step(0.,bx)*step(bx,.045);col=mix(col,vec3(.13,.11,.10),br*.75);}
  if(T>2.5){col=vec3(.9);float e=length(vec2(x-EX,R.y-EY));if(R.z>.06&&e<.0062)col=vec3(.16,.11,.08);g=.6;pw=80.;ao=.8;}
  float hk=hp.w*exp(-dot(R-hp.xyz,R-hp.xyz)*90.);col=mix(col,vec3(1.,.16,.05),clamp(hk,0.,1.));vec3 o=lit(col,n,W,ao,g,pw)*dim+vec3(1.,.25,.06)*hk*.55;
  float fr=pow(1.-abs(dot(n,normalize(eye-W))),2.2);vec3 xc=vec3(.20,.55,1.)*(.10+fr*1.25)+vec3(1.,.3,.1)*hk*.5;float al=mix(1.,clamp(.10+fr*.95+hk*.35,0.,1.),xr);
  vec3 oo=mix(pow(o,vec3(.92)),xc,xr);gl_FragColor=vec4(oo*al,al);}`;
  const VE = `attribute vec3 p,n,k;uniform mat4 V;varying vec3 N,W,K;void main(){N=n;W=p;K=k;gl_Position=V*vec4(p,1.);}`;
  const FE = `precision highp float;varying vec3 N,W,K;${LIT}void main(){gl_FragColor=vec4(lit(K,normalize(N),W,1.,.38,42.),1.);}`;
  // gölge: yukarıdan bakan küçük doku, yumuşatılarak zemine basılır
  const FK = `precision mediump float;void main(){gl_FragColor=vec4(1.);}`;
  const VF = `attribute vec2 p;uniform mat4 V;uniform vec4 m,a;varying vec2 U,Q;void main(){vec2 w=mix(m.xy,m.zw,p);Q=p;U=(w-a.xy)/a.zw*.5+.5;gl_Position=V*vec4(w.x,0.,w.y,1.);}`;
  const FF = `precision highp float;uniform sampler2D t;uniform float mode;varying vec2 U,Q;void main(){if(mode>1.5){float d=length(Q-.5)*2.;vec2 w=abs(fract(Q*12.)-.5);float ln=smoothstep(.47,.495,max(w.x,w.y))*.35,rg=smoothstep(.012,.0,abs(d-.52))*.5;float k=(1.-smoothstep(.35,1.,d));gl_FragColor=vec4(vec3(.16,.34,.75)*(ln+rg+.16)*k,(.22+ln*.3)*k);return;}float s=0.;for(int i=-3;i<=3;i++)for(int j=-3;j<=3;j++)s+=texture2D(t,U+vec2(float(i),float(j))*.0085).r;s/=49.;vec2 e=min(Q,1.-Q);float ed=smoothstep(0.,.10,min(e.x,e.y));gl_FragColor=mode>.5?vec4(vec3(.62,.74,1.)*.15,.15):vec4(vec3(.02,.05,.2)*s*.62*ed,s*.62*ed);}`;
  const prog = (v, f, at) => { const p = gl.createProgram(); [[v, 35633], [f, 35632]].forEach(([s, t]) => { const q = gl.createShader(t); gl.shaderSource(q, s); gl.compileShader(q); if (!gl.getShaderParameter(q, 35713)) console.error(gl.getShaderInfoLog(q)); gl.attachShader(p, q); }); at.forEach((a, i) => gl.bindAttribLocation(p, i, a)); gl.linkProgram(p); p.u = new Proxy({}, { get: (c, k) => c[k] === undefined ? c[k] = gl.getUniformLocation(p, k) : c[k] }); return p; };
  const buf = (d, t = 34962, u = 35044) => { const b = gl.createBuffer(); gl.bindBuffer(t, b); gl.bufferData(t, d, u); return b; };
  function init() {
    cvG = document.createElement('canvas'); cvG.width = cvG.height = 64;
    gl = cvG.getContext('webgl', { antialias: true, alpha: true, premultipliedAlpha: true, preserveDrawingBuffer: true }); if (!gl) return false;
    cvG.addEventListener('webglcontextlost', e => { e.preventDefault(); gl = null; heatKey = ''; fistKey = -1; });
    const A = ['p', 'n', 'bi', 'bw', 'ht', 'cv', 'fb', 'mt'];
    PB = prog(VS, FS, A); PS = prog(VS, FK, A); PE = prog(VE, FE, ['p', 'n', 'k']); PS.e = prog(VE, FK, ['p', 'n', 'k']); PF = prog(VF, FF, ['p']);
    raw ||= { pos: dec(BODY.pos, Int16Array), nor: dec(BODY.nor, Int8Array), fi: dec(BODY.fi, Uint16Array), fp: dec(BODY.fp, Int16Array), fn: dec(BODY.fn, Int8Array), mm: dec(BODY.mm, Uint8Array), bi: dec(BODY.bi, Uint8Array), bw: dec(BODY.bw, Uint8Array), cav: dec(BODY.cav, Int8Array), mat: dec(BODY.mat, Uint8Array), tri: dec(BODY.tri, Uint16Array) };
    const pad = (a, T, k) => { const n = a.length / 3, o = new T(n * 4); for (let i = 0; i < n; i++) { o[i * 4] = a[i * 3]; o[i * 4 + 1] = a[i * 3 + 1]; o[i * 4 + 2] = a[i * 3 + 2]; } return o; };
    raw.P = pad(raw.pos, Int16Array); raw.N = pad(raw.nor, Int8Array); raw.P2 = raw.P.slice(); raw.N2 = raw.N.slice();
    raw.fi.forEach((v, i) => { for (let k = 0; k < 3; k++) { raw.P2[v * 4 + k] = raw.fp[i * 3 + k]; raw.N2[v * 4 + k] = raw.fn[i * 3 + k]; } });
    heat = new Uint8Array(BODY.n * 4);
    const fu = dec(BODY.fu, Int16Array), fa = dec(BODY.fa, Uint8Array), fb0 = new Int16Array(BODY.n * 2); for (let i = 0; i < BODY.n; i++) { fb0[i * 2] = fu[i]; fb0[i * 2 + 1] = fa[i] * 128; }
    const cm = new Int8Array(BODY.n * 4); for (let i = 0; i < BODY.n; i++) { cm[i * 4] = raw.cav[i]; cm[i * 4 + 1] = raw.mat[i]; }
    bufs = { p: [buf(raw.P), buf(raw.P2)], n: [buf(raw.N), buf(raw.N2)], bi: buf(raw.bi), bw: buf(raw.bw), ht: buf(heat, 34962, 35048), cm: buf(cm), fb: buf(fb0), i: buf(raw.tri, 34963), e: gl.createBuffer(), q: buf(new Float32Array([0, 0, 1, 0, 0, 1, 1, 1])) };
    const tx = gl.createTexture(); gl.bindTexture(3553, tx); gl.texImage2D(3553, 0, 6408, 256, 256, 0, 6408, 5121, null); [[10240, 9729], [10241, 9729], [10242, 33071], [10243, 33071]].forEach(([a, b]) => gl.texParameteri(3553, a, b));
    const fb = gl.createFramebuffer(); gl.bindFramebuffer(36160, fb); gl.framebufferTexture2D(36160, 36064, 3553, tx, 0); gl.bindFramebuffer(36160, null); sh = { tx, fb };
    return true;
  }
  const COL = { red: [.78, .07, .07], bone: [.93, .90, .80],  steel: [.72, .75, .80], rub: [.085, .09, .11], yel: [.95, .66, .06], pad: [.13, .14, .18], frame: [.80, .14, .10], glo: [.95, .66, .06], pap: [1, 1, 1] };
  // silindir ve yuvarlak köşeli kutu, köşe başına konum+normal+renk
  const SEG = 28;
  function mesh(G) {
    const o = []; const v = (p, n, c) => o.push(p[0], p[1], p[2], n[0], n[1], n[2], c[0], c[1], c[2]);
    for (const g of G) {
      const c = COL[g.m];
      if (g.box) { box(g, c, v); continue; }
      const ax = norm(sub(g.B, g.A)), L = len(sub(g.B, g.A)), e1 = norm(cross(ax, Math.abs(ax[1]) > .9 ? X1 : [0, 1, 0])), e2 = cross(ax, e1), b = g.bev || 0, n = g.rad > .05 ? SEG : 14;
      const pr = g.pr ? g.pr : b ? [[0, 0, -1, 0], [0, g.rad * .30, -1, 0], [b * .7, g.rad * .36, -1, 0], [b * .7, g.rad * .78, -1, 0], [0, g.rad * .84, -1, 0], [0, g.rad - b, -.9, .4], [b, g.rad, -.3, 1], [L - b, g.rad, .3, 1], [L, g.rad - b, .9, .4], [L, g.rad * .84, 1, 0], [L - b * .7, g.rad * .78, 1, 0], [L - b * .7, g.rad * .36, 1, 0], [L, g.rad * .3, 1, 0], [L, 0, 1, 0]] : [[0, 0, -1, 0], [0, g.rad, -1, 0], [0, g.rad, 0, 1], [L, g.rad, 0, 1], [L, g.rad, 1, 0], [L, 0, 1, 0]];
      const at = (q, i) => { const t = i / n * Math.PI * 2, r = add(scl(e1, Math.cos(t)), e2, Math.sin(t)); return [add(add(g.A, ax, q[0]), r, q[1]), norm(add(scl(ax, q[2]), r, q[3]))]; };
      for (let k = 0; k < pr.length - 1; k++) for (let i = 0; i < n; i++) { const a = at(pr[k], i), d = at(pr[k], i + 1), e = at(pr[k + 1], i), f = at(pr[k + 1], i + 1);[a, e, d, d, e, f].forEach(w => v(w[0], w[1], c)); }
    }
    return new Float32Array(o);
  }
  // kutu: merkez, eksenler (ax,ay,az birim), yarı boylar, yuvarlatma
  function box(g, c, v) {
    const [hx, hy, hz] = g.h, r = Math.min(g.r || .01, hx, hy, hz), N = 5, F = [[0, 1, 2], [1, 2, 0], [2, 0, 1]], h = [hx, hy, hz];
    for (const [i, j, k] of F) for (const s of [1, -1]) {
      const pt = (a, b) => { const q = [0, 0, 0]; q[i] = a; q[j] = b; q[k] = s * h[k]; const inn = q.map((x, t) => Math.max(-h[t] + r, Math.min(h[t] - r, x))); const d = sub(q, inn), n = norm(d); const p = add(inn, n, r); const w = x => [0, 1, 2].map(t => g.ax[t] * x[0] + g.ay[t] * x[1] + g.az[t] * x[2]); return [add(g.c, w(p)), w(n)]; };
      const gr = H => [-H, -H + r * .3, -H + r, H - r, H - r * .3, H], A = gr(h[i]), B = gr(h[j]);
      for (let a = 0; a < N; a++) for (let b = 0; b < N; b++) { const q = [pt(A[a], B[b]), pt(A[a + 1], B[b]), pt(A[a], B[b + 1]), pt(A[a + 1], B[b + 1])];[q[0], q[1], q[2], q[2], q[1], q[3]].forEach(w => v(w[0], w[1], c)); }
    }
  }
  // ayarlı sehpa: açı 0 düz, 90 dik. Oturak merkezi z=0.18, sırt oradan -z yönüne uzanır
  function bench(b) {
    const a = b.a * RAD, y = b.y ?? .44, G = [], L = .78, yw = (b.yaw || 0) * RAD, cy = Math.cos(yw), sy = Math.sin(yw);
    const T = p => [p[0] * cy + p[2] * sy + (b.x || 0), p[1], -p[0] * sy + p[2] * cy + (b.z || 0)], D = p => [p[0] * cy + p[2] * sy, p[1], -p[0] * sy + p[2] * cy];
    const bx = (c, h, t, m, r) => { const cs = Math.cos(t), sn = Math.sin(t); G.push({ box: 1, c: T(c), h, r, m, ax: D([1, 0, 0]), ay: D([0, cs, sn]), az: D([0, -sn, cs]) }); };
    const tube = (A, B, r = .022, m = 'frame') => G.push({ A: T(A), B: T(B), rad: r, m });
    const piv = [0, y - .035, 0], d = [0, Math.sin(a), -Math.cos(a)], nrm = [0, Math.cos(a), Math.sin(a)];
    bx([0, y - .035, .19], [.145, .035, .165], 0, 'pad', .025); bx(add(piv, d, L / 2 + .012), [.135, .035, L / 2], a, 'pad', .025);
    const yb = .03; tube([0, yb, .36], [0, yb, -.62]); tube([-.21, yb, .36], [.21, yb, .36]); tube([-.25, yb, -.62], [.25, yb, -.62]);
    tube([0, yb, .30], [0, y - .07, .22]); tube([0, yb, -.05], [0, y - .07, .05]); tube([0, yb, -.36], add(add(piv, d, .44), nrm, -.045), .018, 'steel');
    return G;
  }
  const mul = (a, b) => { const o = new Float32Array(16); for (let c = 0; c < 4; c++) for (let r = 0; r < 4; r++) { let s = 0; for (let k = 0; k < 4; k++) s += a[k * 4 + r] * b[c * 4 + k]; o[c * 4 + r] = s; } return o; };
  const DIST = 5.2, PIT = .17;
  function view(yaw, pit) { const c = Math.cos(yaw), s = Math.sin(yaw), cp = Math.cos(pit), sp = Math.sin(pit); return { r: [c, 0, -s], u: [-s * sp, cp, -c * sp], f: [s * cp, sp, c * cp] }; }
  function bounds(m, ex, V) {
    const F = frames(m), cen = [0, ex.bench ? .55 : m[0] && Math.abs(m[0].a) > 60 ? .35 : .85, 0]; let b = [9, 9, -9, -9];
    F.forEach((f, i) => (f.C ? [f] : [f, blend(f, F[(i + 1) % F.length], .5)]).forEach(P => { const { pts } = build(P, ex.eq); const L = ex.bench ? pts.concat(BPTS(ex)) : pts; L.forEach(([p, r]) => { const q = sub(p, cen), k = DIST / (DIST - dot(q, V.f)), x = dot(q, V.r) * k, y = dot(q, V.u) * k; b = [Math.min(b[0], x - r), Math.min(b[1], y - r), Math.max(b[2], x + r), Math.max(b[3], y + r)]; }); }));
    return { b, cen };
  }
  const BPTS = ex => bench(ex.bench).flatMap(q => q.box ? [[q.c, .1], [add(q.c, q.az, q.h[2]), .06], [add(q.c, q.az, -q.h[2]), .06]] : [[q.A, .03], [q.B, .03]]);
  const fist = (ex, P) => ex.eq !== 'bw' || P.fist ? 1 : 0;
  function attr(pg, k) {
    const on = (i, b, n, t, nm, st = 0, of = 0) => { gl.bindBuffer(34962, b); gl.enableVertexAttribArray(i); gl.vertexAttribPointer(i, n, t, nm, st, of); };
    on(0, bufs.p[k], 3, 5122, true, 8); on(1, bufs.n[k], 3, 5120, true, 4); on(2, bufs.bi, 4, 5121, false); on(3, bufs.bw, 4, 5121, true); on(4, bufs.ht, 2, 5121, true, 4); on(5, bufs.cm, 1, 5120, true, 4); on(6, bufs.fb, 2, 5122, true); on(7, bufs.cm, 1, 5120, false, 4, 1);
  }
  const offA = () => { for (let i = 3; i < 8; i++) gl.disableVertexAttribArray(i); };
  function eqAttr() { offA(); gl.bindBuffer(34962, bufs.e); for (let i = 0; i < 3; i++) { gl.enableVertexAttribArray(i); gl.vertexAttribPointer(i, 3, 5126, false, 36, i * 12); } }
  const look = (pg, o = {}) => { gl.uniform3fv(pg.u.sho, o.sho || [.10, .11, .15]); gl.uniform3fv(pg.u.bel, o.bel || [.20, .22, .28]); gl.uniform4fv(pg.u.hp, o.hp || [0, 0, 0, 0]); gl.uniform1f(pg.u.hot, o.hot ?? 1); gl.uniform1f(pg.u.xr, o.xr || 0); gl.uniform1f(pg.u.dim, o.dim ?? 1); };
  function draw(ctx, w, h, ex, P, yaw, cache) {
    if ((!gl || gl.isContextLost()) && !init()) return;
    const W = Math.round(w), Hh = Math.round(h);
    if (cvG.width < W || cvG.height < Hh) { cvG.width = Math.max(cvG.width, W); cvG.height = Math.max(cvG.height, Hh); }
    const V = view(yaw, PIT), ck = ex.id + yaw.toFixed(2) + W + Hh;
    if (cache.k !== ck) { cache.k = ck; cache.b = cache.fix ? { b: cache.fix, cen: [0, 0, 0] } : bounds(ex.m, ex, V); }
    const { b, cen } = cache.b, sc = Math.min(W * .93 / (b[2] - b[0]), Hh * .9 / (b[3] - b[1]), Hh * .8), ox = (b[0] + b[2]) / 2, oy = (b[1] + b[3]) / 2;
    // kas renkleri
    const hk = ex.p + '|' + ex.s; if (hk !== heatKey) { heatKey = hk; const pi = ex.p.map(m => BODY.mus.indexOf(m)), si = ex.s.map(m => BODY.mus.indexOf(m)); for (let i = 0; i < BODY.n; i++) { let a = 0, d = 0; for (const k of pi) a = Math.max(a, raw.mm[i * 12 + k]); for (const k of si) d = Math.max(d, raw.mm[i * 12 + k]); heat[i * 4] = a; heat[i * 4 + 1] = d; } gl.bindBuffer(34962, bufs.ht); gl.bufferData(34962, heat, 35048); }
    const { BM, G } = build(P, ex.eq), B32 = new Float32Array(NB * 12); BM.forEach((m, i) => B32.set(m, i * 12));
    const em = mesh(ex.bench ? G.concat(bench(ex.bench)) : G), en = em.length / 9; gl.bindBuffer(34962, bufs.e); gl.bufferData(34962, em, 35048);
    const fk = fist(ex, P);
    // kamera
    const eye = add(cen, V.f, DIST), fx = 2 * sc / W * DIST, fy = 2 * sc / Hh * DIST, zn = 1, zf = 12, A = (zf + zn) / (zn - zf), Bz = 2 * zf * zn / (zn - zf);
    const VM = new Float32Array([V.r[0], V.u[0], V.f[0], 0, V.r[1], V.u[1], V.f[1], 0, V.r[2], V.u[2], V.f[2], 0, -dot(V.r, eye), -dot(V.u, eye), -dot(V.f, eye), 1]);
    const PM = new Float32Array([fx, 0, 0, 0, 0, fy, 0, 0, 2 * sc / W * ox, 2 * sc / Hh * oy, A, -1, 0, 0, Bz, 0]);
    const MV = mul(PM, VM);
    const body = (pg, m) => { gl.useProgram(pg); gl.uniform4fv(pg.u['B[0]'], B32); gl.uniformMatrix4fv(pg.u.V, false, m); gl.uniform3fv(pg.u.c, BODY.c); gl.uniform1f(pg.u.s, BODY.s); if (pg === PB) { gl.uniform3fv(pg.u.eye, eye); gl.uniform1f(pg.u.fine, ss(260, 620, sc)); look(pg); } attr(pg, fk); gl.bindBuffer(34963, bufs.i); gl.drawElements(4, raw.tri.length, 5123, 0); };
    const eqp = (pg, m) => { if (!en) return; gl.useProgram(pg); gl.uniformMatrix4fv(pg.u.V, false, m); if (pg === PE) gl.uniform3fv(pg.u.eye, eye); eqAttr(); gl.drawArrays(4, 0, en); };
    // gölge dokusu
    const R = 1.35, sx = .22, sz = -.1, SM = new Float32Array([1 / R, 0, 0, 0, sx / R, sz / R, 0, 0, 0, 1 / R, 0, 0, 0, 0, 0, 1]);
    gl.disable(2929); gl.disable(3042); gl.disable(2884); gl.bindFramebuffer(36160, sh.fb); gl.viewport(0, 0, 256, 256); gl.clearColor(0, 0, 0, 0); gl.clear(16384); body(PS, SM); eqp(PS.e, SM); gl.bindFramebuffer(36160, null);
    gl.viewport(0, 0, W, Hh); gl.enable(3089); gl.scissor(0, 0, cvG.width, cvG.height); gl.clearColor(0, 0, 0, 0); gl.clear(16640);
    // zemin
    gl.useProgram(PF); offA(); gl.disableVertexAttribArray(1); gl.disableVertexAttribArray(2); gl.bindBuffer(34962, bufs.q); gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, 5126, false, 0, 0); gl.uniformMatrix4fv(PF.u.V, false, MV); gl.uniform4f(PF.u.a, 0, 0, R, R); gl.enable(3042); gl.blendFunc(1, 771);
    const lie = (ex.m[0] && Math.abs(ex.m[0].a) > 60) || ex.bench; gl.uniform1f(PF.u.mode, 1); gl.uniform4f(PF.u.m, -.42, lie ? -1 : -.7, .42, lie ? 1 : .7); gl.drawArrays(5, 0, 4);
    gl.uniform1f(PF.u.mode, 0); gl.uniform4f(PF.u.m, -R, -R, R, R); gl.drawArrays(5, 0, 4); gl.disable(3042);
    gl.enable(2929); body(PB, MV); eqp(PE, MV);
    ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, W, Hh); ctx.drawImage(cvG, 0, cvG.height - Hh, W, Hh, 0, 0, W, Hh);
  }


  /* ---------- sahne: rakipli, kameralı, röntgenli anlatım ---------- */
  const BALL = [jj['toe1-1.L'][2] - jj['foot.L'][2], jj['toe1-1.L'][1] + .012 - jj['foot.L'][1]];
  // anahtar kareler arasında yumuşak ama taşmayan eğri (monoton kübik)
  function curve(K, t) {
    const n = K.length; if (t <= K[0][0]) return K[0][1]; if (t >= K[n - 1][0]) return K[n - 1][1];
    let i = 0; while (t > K[i + 1][0]) i++;
    const x0 = K[i][0], h = K[i + 1][0] - x0, s = (t - x0) / h, arr = Array.isArray(K[i][1]), N = arr ? K[i][1].length : 1, g = (k, c) => arr ? K[k][1][c] : K[k][1], o = [];
    for (let c = 0; c < N; c++) {
      const sl = k => (g(k + 1, c) - g(k, c)) / (K[k + 1][0] - K[k][0]), d = sl(i);
      const tg = k => { if (k === 0 || k === n - 1) return 0; const a = sl(k - 1), b = sl(k); if (a * b <= 0) return 0; const h0 = K[k][0] - K[k - 1][0], h1 = K[k + 1][0] - K[k][0], w1 = 2 * h1 + h0, w2 = h1 + 2 * h0; return (w1 + w2) / (w1 / a + w2 / b); };
      const a = tg(i), b = tg(i + 1), s2 = s * s, s3 = s2 * s;
      o.push(g(i, c) * (2 * s3 - 3 * s2 + 1) + a * h * (s3 - 2 * s2 + s) + g(i + 1, c) * (3 * s2 - 2 * s3) + b * h * (s3 - s2)); void d;
    }
    return arr ? o : o[0];
  }
  // ayak: topuğun değil ayak ucunun yeri verilir; yaw derece (+ sola), heel: topuk kalkış açısı
  function foot(x, z, yaw, heel = 0, y = FLO) {
    const a = yaw * RAD, h = heel * RAD, td = [Math.sin(a) * Math.cos(h), -Math.sin(h), Math.cos(a) * Math.cos(h)], up = perp([0, 1, 0], td);
    return { f: add(add([x, y, z], td, -BALL[0]), up, -BALL[1]), td };
  }
  let FLO = .03;
  // kanallar: p [x,y,z] kalça, yw/tw/hy dönüş, a/c eğilme, rl/rc yana yatma, L/R ayak [x,z,yaw,topuk] ya da havada A/D/K, el b/b2 + dirsek e/e2
  function rig(M, t) {
    const v = k => M[k] && curve(M[k], t), q = v('p'), P = { rig: 1, fist: 1, glove: 1, lift: 1, a: v('a') || 0, c: v('c') || 0, px: q[0], p: [q[1], q[2]], yw: v('yw') || 0, tw: v('tw') || 0, hy: v('hy') || 0, ha: v('ha') ?? 8, rl: v('rl') || 0, rc: v('rc') ?? (v('rl') || 0), sh: v('sh') || 0, fl: [1, 1] };
    P.b = v('b'); P.b2 = v('b2'); P.e = v('e') || [.5, -1, -.2]; P.e2 = v('e2') || [.5, -1, -.2];
    const set = (side, s, suf) => {
      const F = v(side), air = v(side + 'w') || 0, kn = v(side + 'k'); let f, td, kp;
      const g = F && foot(F[0], F[1], F[2], F[3], FLO + (F[4] || 0)); if (g) { f = g.f; td = g.td; kp = [Math.sin(F[2] * RAD), 0, Math.cos(F[2] * RAD)]; }
      if (air > 0) { const A = v(side + 'A'), D = v(side + 'D'); f = g ? add(scl(f, 1 - air), A, air) : A; td = g ? norm(add(scl(td, 1 - air), norm(D), air)) : norm(D); }
      if (kn) kp = kn;
      const m = p => [p[0] * s, p[1], p[2]]; P['f' + suf] = m(f); P['td' + suf] = m(td); P['kp' + suf] = m(norm(kp)); P.fl[s > 0 ? 0 : 1] = 1 - air;
    };
    set('L', 1, ''); set('R', -1, '2'); P.arm = ['', '2'].map(z => ({ w: v('W' + z) || 0, x: v('X' + z), ew: v('V' + z) || 0, ex: v('Y' + z), eh: v('H' + z) || [.05, .5, .18], q: v('Q' + z) })); return P;
  }
  // kökü döndürüp taşı (rakip karşıya geçsin)
  function place(B, yaw, pos) {
    const c = Math.cos(yaw), s = Math.sin(yaw), T = p => [p[0] * c + p[2] * s + pos[0], p[1] + pos[1], -p[0] * s + p[2] * c + pos[2]];
    B.BM = B.BM.map(m => { const o = new Array(12); for (let k = 0; k < 4; k++) { o[k] = m[k] * c + m[8 + k] * s; o[4 + k] = m[4 + k]; o[8 + k] = -m[k] * s + m[8 + k] * c; } o[3] += pos[0]; o[7] += pos[1]; o[11] += pos[2]; return o; });
    B.G = B.G.map(g => ({ ...g, A: T(g.A), B: T(g.B) })); return B;
  }
  /* iskelet: eklem noktalarından çizilen sade kemikler, [kemik, noktalar, yarıçaplar] */
  let SK = null;
  function skel() {
    const J = (n, s) => mir(jj[n + '.L'], s), o = [], T = (b, p, r) => o.push([BI[b], p, r]);
    for (const s of [1, -1]) {
      const S = s > 0 ? 'L' : 'R', hp = J('upperleg01', s), k = J('lowerleg01', s), a = J('foot', s), L = (p, q, t) => add(scl(p, 1 - t), q, t);
      T('th2' + S, [add(hp, [s * -.022, .004, 0]), add(hp, [s * .03, -.012, 0]), L(hp, k, .14), L(hp, k, .5), L(hp, k, .88), L(hp, k, .97)], [.021, .017, .016, .0125, .018, .029]);
      T('sh1' + S, [L(k, a, .035), L(k, a, .1), L(k, a, .5), L(k, a, .92), L(k, a, .99)], [.029, .019, .0135, .012, .019]);
      T('sh1' + S, [add(L(k, a, .07), [s * .03, 0, -.016]), add(L(k, a, .5), [s * .026, 0, -.014]), add(a, [s * .026, .01, -.006])], [.0085, .006, .0085]);
      T('sh1' + S, [add(k, [0, .022, .036]), add(k, [0, -.008, .040])], [.016, .013]);
      T('foot' + S, [add(a, [0, -.015, -.055]), add(a, [0, -.01, .0]), add(a, [0, -.008, .06])], [.022, .024, .014]);
      const to = J('toe1-1', s); for (let i = 0; i < 5; i++) T('foot' + S, [add(a, [s * (-.016 + i * .011), -.012, .05]), [to[0] + s * (-.0 + i * .017), to[1] + .012, to[2] - i * .011]], [.008, .008]);
      for (let i = 0; i < 5; i++) T('toe' + S, [[to[0] + s * i * .017, to[1] + .012, to[2] - i * .011], [to[0] + s * i * .019, to[1] + .006, to[2] + .052 - i * .013]], [.0075, .006]);
      const c0 = J('clavicle', s), u0 = J('upperarm01', s), e = J('lowerarm01', s), w = J('wrist', s);
      T('clav' + S, [c0, L(c0, u0, .5).map((v, i) => i === 2 ? v + .018 : v), add(u0, [0, .022, 0])], [.011, .008, .01]);
      T('clav' + S, [add(u0, [0, .012, -.02]), [s * .10, .55, -.065], [s * .085, .50, -.07], [s * .10, .43, -.068]], [.014, .024, .02, .006]);
      T('ua2' + S, [add(u0, [0, 0, 0]), L(u0, e, .14), L(u0, e, .5), L(u0, e, .92), e], [.024, .015, .0115, .015, .02]);
      T('la1' + S, [e, L(e, w, .5), L(e, w, 1)], [.014, .009, .008]); T('la2' + S, [add(e, [s * .014, -.01, .01]), add(L(e, w, .5), [s * .016, -.006, .008]), add(w, [s * .012, -.004, .006])], [.009, .0075, .011]);
      const m = J('finger3-1', s); T('hand' + S, [w, m, add(m, norm(sub(m, w)), .05)], [.02, .022, .018]);
      // leğen kanadı
      T('pelvis', [[s * .03, .19, -.065], [s * .085, .235, -.05], [s * .125, .225, -.0], [s * .12, .185, .035], [s * .10, .14, .012], [s * .045, .085, .04], [s * .008, .09, .05]], [.022, .016, .014, .013, .026, .012, .013]);
      T('pelvis', [[s * .10, .125, -.01], [s * .065, .06, -.03], [s * .045, .085, .03]], [.018, .014, .009]);
      // kaburgalar
      for (let i = 0; i < 10; i++) { const y = .575 - i * .028, W = [.062, .088, .105, .117, .124, .128, .128, .124, .115, .10][i], fz = i < 7 ? .098 - i * .002 : .085 - (i - 7) * .025, pts = [], n = 7; for (let q = 0; q <= n; q++) { const an = -Math.PI / 2 * 1.0 + q / n * (i < 7 ? 2.95 : 2.6 - (i - 7) * .2); pts.push([s * (.012 + W * Math.cos(an) * (q === n && i < 7 ? 1 : 1)), y - .055 * (q / n) * (1.1 - i * .03) + (i < 7 && q > 5 ? .012 * (q - 5) : 0), (fz - .075) / 2 + Math.sin(an) * (fz + .075) / 2]); } o.push([BI[i < 7 ? 'chest' : 'sp2'], pts, pts.map(() => .0062)]); }
    }
    T('chest', [[0, .565, .088], [0, .50, .102], [0, .42, .104]], [.014, .016, .01]);
    for (const [b, y0, y1, n, r] of [['pelvis', .125, .215, 3, .024], ['sp1', .235, .285, 2, .022], ['sp2', .31, .36, 2, .021], ['chest', .385, .655, 9, .018], ['neck', .675, .76, 4, .015]]) for (let i = 0; i < n; i++) { const y = lerp(y0, y1, n > 1 ? i / (n - 1) : 0), z = y < .2 ? -.045 : y < .5 ? -.05 - (y - .2) * .06 : y < .66 ? -.068 + (y - .5) * .36 : .0 + (y - .66) * .25; T(b, [[0, y - .009, z], [0, y + .009, z]], [r, r]); T(b, [[0, y, z - r], [0, y - .012, z - r - .024]], [.006, .004]); }
    // kafatası
    T('head', [[0, .795, .0], [0, .815, .0], [0, .85, .012], [0, .885, .02], [0, .91, .022], [0, .922, .022]], [.03, .058, .074, .066, .04, .006]);
    for (const s of [1, -1]) { T('head', [[s * .046, .83, .03], [s * .05, .80, .035], [s * .046, .762, .05], [s * .018, .742, .105], [0, .742, .112]], [.012, .012, .01, .012, .013]); T('head', [[s * .05, .815, .04], [s * .045, .80, .085], [s * .02, .788, .105]], [.009, .012, .014]); T('head', [[s * .012, .84, .098], [s * .045, .845, .085], [s * .052, .82, .07]], [.009, .009, .008]); }
    T('head', [[0, .85, .09], [0, .825, .11]], [.01, .006]);
    return o;
  }
  function bones(BM, hot) {
    SK ||= skel(); const o = [], n = 7, cs = [...Array(n + 1)].map((_, i) => [Math.cos(i / n * 6.2832), Math.sin(i / n * 6.2832)]);
    SK.forEach(([b, p0, r]) => {
      const p = p0.map(x => app(BM[b], x)), c = hot && hot[b] ? hot[b] : COL.bone, R = []; let e1 = null;
      p.forEach((q, i) => { const d = norm(sub(p[Math.min(i + 1, p.length - 1)], p[Math.max(i - 1, 0)])); e1 = e1 ? perp(e1, d) : perp(Math.abs(d[1]) > .9 ? X1 : [0, 1, 0], d); const e2 = cross(d, e1); R.push(cs.map(([x, y]) => { const k = add(scl(e1, x), e2, y); return [add(q, k, r[i]), k]; })); if (i === 0 || i === p.length - 1) { const s = i ? 1 : -1, ring = cs.map(([x, y]) => { const k = add(scl(e1, x), e2, y); return [add(add(q, d, s * r[i] * .7), k, r[i] * .55), norm(add(k, d, s))]; }), tip = cs.map(() => [add(q, d, s * r[i]), scl(d, s)]); if (i) R.push(ring, tip); else R.unshift(tip, ring); } });
      for (let i = 0; i < R.length - 1; i++) for (let k = 0; k < n; k++) for (const w of [R[i][k], R[i + 1][k], R[i][k + 1], R[i][k + 1], R[i + 1][k], R[i + 1][k + 1]]) o.push(w[0][0], w[0][1], w[0][2], w[1][0], w[1][1], w[1][2], c[0], c[1], c[2]);
    });
    return new Float32Array(o);
  }
  // kamera: {t: hedef, yaw, pit, d: uzaklık, fov}
  function Scene(ctx, W, Hh, men, cam, fx = {}) {
    if ((!gl || gl.isContextLost()) && !init()) return null;
    if (cvG.width < W || cvG.height < Hh) { cvG.width = Math.max(cvG.width, W); cvG.height = Math.max(cvG.height, Hh); }
    const V = view(cam.yaw, cam.pit), eye = add(cam.t, V.f, cam.d), ff = 1 / Math.tan((cam.fov || 32) * RAD / 2), asp = W / Hh, zn = .2, zf = 20;
    const VM = new Float32Array([V.r[0], V.u[0], V.f[0], 0, V.r[1], V.u[1], V.f[1], 0, V.r[2], V.u[2], V.f[2], 0, -dot(V.r, eye), -dot(V.u, eye), -dot(V.f, eye), 1]);
    const PM = new Float32Array([ff / Math.min(1, asp) * (asp > 1 ? 1 / asp : 1), 0, 0, 0, 0, ff / Math.min(1, asp) * (asp > 1 ? 1 : asp), 0, 0, 0, 0, (zf + zn) / (zn - zf), -1, 0, 0, 2 * zf * zn / (zn - zf), 0]), MV = mul(PM, VM);
    const hk = fx.key || ''; if (hk !== heatKey) { heatKey = hk; const pi = (fx.p || []).map(m => BODY.mus.indexOf(m)), si = (fx.s || []).map(m => BODY.mus.indexOf(m)); for (let i = 0; i < BODY.n; i++) { let a = 0, d = 0; for (const k of pi) a = Math.max(a, raw.mm[i * 12 + k]); for (const k of si) d = Math.max(d, raw.mm[i * 12 + k]); heat[i * 4] = a; heat[i * 4 + 1] = d; } gl.bindBuffer(34962, bufs.ht); gl.bufferData(34962, heat, 35048); }
    men.forEach(m => { m.B32 = new Float32Array(NB * 12); m.B.BM.forEach((q, i) => m.B32.set(q, i * 12)); m.e = mesh(m.B.G.map(g => g.m === 'glo' && m.glo ? { ...g, m: m.glo } : g)); });
    const body = (pg, M, m) => { gl.useProgram(pg); gl.uniform4fv(pg.u['B[0]'], m.B32); gl.uniformMatrix4fv(pg.u.V, false, M); gl.uniform3fv(pg.u.c, BODY.c); gl.uniform1f(pg.u.s, BODY.s); if (pg === PB) { gl.uniform3fv(pg.u.eye, eye); gl.uniform1f(pg.u.fine, 1); look(pg, m); } attr(pg, 1); gl.bindBuffer(34963, bufs.i); gl.drawElements(4, raw.tri.length, 5123, 0); };
    const tri = (pg, M, d) => { gl.bindBuffer(34962, bufs.e); gl.bufferData(34962, d, 35048); gl.useProgram(pg); gl.uniformMatrix4fv(pg.u.V, false, M); if (pg === PE) gl.uniform3fv(pg.u.eye, eye); eqAttr(); gl.drawArrays(4, 0, d.length / 9); };
    const R = 1.9, cx = fx.sc ? fx.sc[0] : 0, cz = fx.sc ? fx.sc[1] : .5, sx = .22, sz = -.1, SM = new Float32Array([1 / R, 0, 0, 0, sx / R, sz / R, 0, 0, 0, 1 / R, 0, 0, -cx / R, -cz / R, 0, 1]);
    gl.disable(2929); gl.disable(3042); gl.disable(2884); gl.bindFramebuffer(36160, sh.fb); gl.viewport(0, 0, 256, 256); gl.clearColor(0, 0, 0, 0); gl.clear(16384); men.forEach(m => { body(PS, SM, m); tri(PS.e, SM, m.e); }); gl.bindFramebuffer(36160, null);
    gl.viewport(0, 0, W, Hh); gl.enable(3089); gl.scissor(0, 0, W, Hh); gl.clearColor(0, 0, 0, 0); gl.clear(16640);
    gl.useProgram(PF); offA(); gl.disableVertexAttribArray(1); gl.disableVertexAttribArray(2); gl.bindBuffer(34962, bufs.q); gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, 5126, false, 0, 0); gl.uniformMatrix4fv(PF.u.V, false, MV); gl.uniform4f(PF.u.a, cx, cz, R, R); gl.enable(3042); gl.blendFunc(1, 771);
    gl.uniform1f(PF.u.mode, 2); gl.uniform4f(PF.u.m, cx - R * 1.6, cz - R * 1.6, cx + R * 1.6, cz + R * 1.6); gl.drawArrays(5, 0, 4);
    gl.uniform1f(PF.u.mode, 0); gl.uniform4f(PF.u.m, cx - R, cz - R, cx + R, cz + R); gl.drawArrays(5, 0, 4); gl.disable(3042); gl.enable(2929); gl.depthFunc(515);
    const so = men.filter(m => !(m.xr > .01)), xs = men.filter(m => m.xr > .01);
    so.forEach(m => { body(PB, MV, m); tri(PE, MV, m.e); });
    xs.forEach(m => {
      tri(PE, MV, bones(m.B.BM, m.hotB)); tri(PE, MV, m.e);
      gl.colorMask(false, false, false, false); body(PB, MV, m); gl.colorMask(true, true, true, true);
      gl.enable(3042); gl.blendFunc(1, 771); body(PB, MV, m); gl.disable(3042);
    });
    ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, W, Hh); ctx.drawImage(cvG, 0, cvG.height - Hh, W, Hh, 0, 0, W, Hh);
    return p => { const q = [0, 1, 2, 3].map(r => MV[r] * p[0] + MV[4 + r] * p[1] + MV[8 + r] * p[2] + MV[12 + r]); return [(q[0] / q[3] * .5 + .5) * W, (.5 - q[1] / q[3] * .5) * Hh, q[3]]; };
  }
  class Player {
    constructor(cv, ex, o = {}) {
      this.cv = cv; this.ex = ex; this.yaw = o.yaw ?? ex.yaw ?? .9; this.speed = 1; this.t = 0; this.cache = o.fix ? { fix: o.fix } : {}; this.spin = o.spin || 0; this.on = !matchMedia('(prefers-reduced-motion:reduce)').matches; this.cb = o.onLabel;
      let px = null; this.held = () => px !== null;
      cv.addEventListener('pointerdown', e => { px = e.clientX; try { cv.setPointerCapture(e.pointerId); } catch {} });
      cv.addEventListener('pointermove', e => { if (px === null) return; this.touched = 1; this.yaw -= (e.clientX - px) * .011; px = e.clientX; if (!this.on) this.paint(); });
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
    draw(cv.getContext('2d'), cv.width, cv.height, ex, P, yaw, cache);
  }
  const thumb = (cv, ex) => still(cv, ex, frames(ex.m)[ex.th ?? 1], ex.yaw ?? .9);
  return { Scene, rig, place, build, foot, app, jj, BI, Player, thumb, still, frames, poseAt };
})();
