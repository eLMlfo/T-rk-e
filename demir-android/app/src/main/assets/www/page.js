/* ---------- dövüş sayfası (app.js içinden kurulur) ---------- */
// A: ortak araçlar. Ekranları, işlemleri ve raunt motorunu döndürür.
function fightPage(K) {
  const { $, I, S, save, D, saveD, key, toast, open, close, render, top, NAT, pad, player, bars } = K;
  const mt = () => S().prof.mt ||= { n: 0, pace: 1, ses: 1, sus: 0 };
  const week = () => Math.min(11, Math.floor((mt().n || 0) / 3));
  let sel = null, nk = null, cat = 'Hepsi';
  const cw = () => sel ?? week();
  const legDay = () => (S().days[key()]?.wo || []).some(w => /^(B1|LB|L1|L2)$/.test(w.c));
  const noKick = () => nk ?? legDay();
  const say = ids => ids.map(i => TX[i].say).join(', ');
  const short = id => TX[id].n.replace(/ \(.*/, '');
  const PACE = ['Yavaş', 'Normal', 'Hızlı'];
  const mnt = w => w < 4 ? 2 : 3;
  const ft = (id, sub) => `<button class="item" data-a="ft" data-v="${id}"><canvas data-th="${id}"></canvas><span><b>${LK(id).n}</b><span class="mut sm">${sub}</span></span></button>`;
  const ok = ids => !(noKick() && ids.some(i => KICK.has(i))) && !(mt().sus && ids.some(i => TX[i].loud));
  function plan(w) {
    const W = WKS[w], f = W.f.filter(i => ok([i])), c = W.c.filter(ok), m = mnt(w) * 60;
    return [
      { n: 'Isınma', d: 'Gevşek adımla, hafif vur', s: m, L: [['gar'], ['adm'], ['jab'], ['sli'], ['adm', 'jab']], slow: 1.5 },
      { n: 'Haftanın tekniği', d: (f.length ? f : ['jab', 'dir']).map(short).join(', '), s: m, L: (f.length ? f : ['jab', 'dir']).map(i => [i]), tech: 1, slow: 1.1 },
      { n: 'Kombinasyon', d: 'Sesi duy, vur, gardına dön', s: m, L: c.length > 1 ? c : SAFE },
      { n: 'Kombinasyon, tempo', d: 'Aynıları, biraz daha hızlı', s: m, L: (c.length > 1 ? c : SAFE).concat(w > 1 ? WKS[w - 1].c.filter(ok).slice(0, 2) : []), slow: .85 },
      { n: 'Serbest gölge', d: 'Karşında rakip varmış gibi', s: m, free: 1, L: c.length > 1 ? c : SAFE }
    ];
  }
  const REST = 60, total = w => Math.round((5 * mnt(w) * 60 + 4 * REST) / 60);

  /* ---- ekran ---- */
  function view() {
    const w = cw(), W = WKS[w], m = mt(), cur = week(), done = (m.n || 0) - cur * 3, L = FT.filter(t => cat === 'Hepsi' || t.g === cat);
    const f0 = W.f.find(i => ok([i])) || W.f[0];
    return `<div class="hero today"><div class="row"><div class="gr"><p class="mut sm">${w === cur ? `Bu haftadan ${Math.min(3, done)} / 3 antrenman bitti` : 'Seçtiğin hafta'}</p></div><button class="rb ${m.ses ? 'on' : ''}" data-a="fses" aria-label="Ses ${m.ses ? 'açık' : 'kapalı'}" aria-pressed="${!!m.ses}">${m.ses ? I.vol : I.mut}</button></div>
    <div class="map"><canvas data-pl="${f0}" data-fix="1" aria-label="${TX[f0].n} animasyonu"></canvas><div class="ttl"><p class="mut">Muay Thai, ${w + 1}. hafta</p><h1>${W.n}</h1><p>${W.d}</p><p class="fig"><b class="num">5</b> raunt</p><p class="fig"><b class="num">${total(w)}</b> dakika</p></div></div>
    <button class="btn big" data-a="fgo">Rauntlara başla</button>
    <p class="sm" style="margin-top:12px">${W.t}</p></div>
    <section><h2>Ayar</h2><div class="chips">${PACE.map((n, i) => `<button class="chip" data-a="fpace" data-v="${i}" aria-pressed="${i === m.pace}">${n}</button>`).join('')}</div>
    <div class="chips"><button class="chip" data-a="fnk" aria-pressed="${noKick()}">Tekmesiz</button><button class="chip" data-a="fsus" aria-pressed="${!!m.sus}">Sessiz</button></div>${legDay() ? '<p class="mut sm">Bugün bacak çalıştın, tekme ve dizleri kapattım. İstersen aç.</p>' : ''}</section>
    <section><h2>Bu haftanın teknikleri</h2>${W.f.map(i => ft(i, TX[i].g)).join('')}</section>
    <section><h2>Kombinasyonlar</h2>${W.c.map((c, i) => `<button class="box cmb" data-a="fc" data-v="${w}" data-w="${i}">${c.map(x => `<span>${short(x)}</span>`).join('')}</button>`).join('')}</section>
    <section><h2>A4 kâğıdıyla çalış</h2><p class="mut sm">Kâğıdın üst kenarını bantla ipe tuttur, kapı kasasına ya da tavana as. Önü ve arkası bir adım boş olsun. Çıplak elle, yarı güçte.</p>${A4.map(a => ft(a.id, a.d)).join('')}</section>
    <section><h2>12 haftalık yol</h2>${WKS.map((x, i) => `<button class="wkr ${i < cur ? 'ok' : ''} ${i === w ? 'on' : ''}" data-a="fwk" data-v="${i}"><b class="num">${i + 1}</b><span><b>${x.n}</b><br><span class="sm">${x.d}</span></span>${i < cur ? I.ok : ''}</button>`).join('')}<p class="mut sm">Her hafta 3 antrenman yapınca sıradaki açılır. İstediğin haftaya dokunup geri de dönebilirsin.</p></section>
    <section><h2>Bütün teknikler</h2><div class="chips">${['Hepsi', ...new Set(FT.map(t => t.g))].map(g => `<button class="chip" data-a="fcat" data-v="${g}" aria-pressed="${g === cat}">${g}</button>`).join('')}</div><div class="cards">${L.map(t => `<button class="card" data-a="ft" data-v="${t.id}"><canvas data-th="${t.id}"></canvas><b>${t.n}</b><span class="mut sm">${t.th_}</span></button>`).join('')}</div></section>
    <section><h2>Kendini koru</h2><ul><li>Boşa tam güç vurma, dirseğin ve dizin yıpranır. %60-70 hız yeter.</li><li>Kolunu ve dizini vuruş sonunda kilitleme.</li><li>Uzun aradan sonra yüksek tekmeyi haftalara yay.</li><li>Kavga için değil kendin için çalış. Diz ve dirsek çok ağır yaralar.</li><li>Ayda bir iki kez salona gidip hocaya baktır, hatan yerleşmesin.</li></ul></section>`;
  }
  /* ---- hoca videosu: yalnız hareketin olduğu saniyeler, başa sararak ---- */
  const mmss = s => Math.floor(s / 60) + ':' + pad(Math.floor(s % 60));
  const vk = (id, i) => id + i;
  const clip = (id, i) => { const c = VID[id][i], o = mt().vt?.[vk(id, i)]; return { v: c[0], s: o ? o[0] : c[1], e: o ? o[1] : c[2], n: c[3], p: c[4], o: !!o }; };
  const yurl = c => `https://www.youtube.com/watch?v=${c.v}${c.s ? '&t=' + Math.floor(c.s) + 's' : ''}`;
  const when = c => c.s || c.e ? mmss(c.s) + (c.e ? ' – ' + mmss(c.e) : '') : 'kısa klip, baştan sona';
  let Y = null;
  function vidH(id) {
    if (!VID[id]) return '';
    if (!NAT) return `<div><p class="mut sm">YouTube'da açılır. Uygulamada (APK) burada, kendi kendine başa sararak oynar.</p>${VID[id].map((_, i) => { const c = clip(id, i); return `<a class="item vl" href="${yurl(c)}" target="_blank" rel="noopener"><span><b>${c.n}</b><span class="mut sm">${when(c)}</span></span></a>`; }).join('')}</div>`;
    return `<div class="vid" id="vid"><div class="vbox"><div id="yt"></div></div><p class="sm mut" id="vst" role="status"></p>
    <div class="chips">${VID[id].map((c, i) => `<button class="chip" data-a="vc" data-v="${i}" aria-pressed="${!i}">${c[3]}</button>`).join('')}</div>
    <div class="vbt"><button class="chip" data-a="vslow" aria-pressed="false">Yavaş</button><button class="chip" data-a="vsnd" aria-pressed="false">Sesli</button><button class="chip" data-a="vplay">Durdur</button></div>
    <details><summary>Yanlış yer mi dönüyor?</summary><p class="sm mut">Hareketin başladığı anda ilkine, bittiği anda ikincisine bas. Aklında tutar.</p><div class="vbt"><button class="chip" data-a="vin">Buradan başlat</button><button class="chip" data-a="vout">Burada bitir</button><button class="chip" data-a="vall">Tamamını aç</button><button class="chip" data-a="vrst">Sıfırla</button></div></details></div>`;
  }
  const api = () => window.YT?.Player ? Promise.resolve() : (api.p ||= new Promise((ok, no) => {
    window.onYouTubeIframeAPIReady = ok; const s = document.createElement('script'); s.src = 'https://www.youtube.com/iframe_api';
    s.onerror = () => { api.p = null; s.remove(); no(); }; document.head.append(s); setTimeout(() => { if (!window.YT?.Player) { api.p = null; no(); } }, 12000);
  }));
  const vmsg = h => { const e = $('#vst'); if (e) e.innerHTML = h; };
  const vwhen = () => vmsg(`${Y.c.n}, ${when(Y.c)}${Y.c.o ? ' (senin ayarın)' : ''}`);
  const vlink = c => `<a class="lnk" href="${yurl(c)}" target="_blank" rel="noopener">YouTube'da aç</a>`;
  function vstop() { if (!Y) return; clearInterval(Y.iv); try { Y.p?.destroy(); } catch {} Y = null; }
  async function vplay(id, i = 0, bad = 0) {
    const keep = Y && Y.id === id ? { slow: Y.slow, snd: Y.snd } : { slow: 0, snd: 0 }; vstop();
    const box = $('#vid'); if (!box) return;
    const c = clip(id, i), me = Y = { id, i, c, bad, ...keep, t: 0 };
    box.querySelectorAll('[data-a=vc]').forEach((b, k) => b.setAttribute('aria-pressed', k === i));
    const vb = box.querySelector('.vbox'); vb.classList.toggle('dik', !!c.p); vb.innerHTML = '<div id="yt"></div>'; vmsg('Video açılıyor');
    try { await api(); } catch { if (Y === me) vmsg('Video açılamadı, interneti kontrol et. ' + vlink(c)); return; }
    if (Y !== me || !$('#yt')) return;
    let ready = 0;
    me.p = new YT.Player('yt', { width: '100%', height: '100%', videoId: c.v,
      playerVars: { autoplay: 1, mute: me.snd ? 0 : 1, controls: 0, playsinline: 1, rel: 0, fs: 0, iv_load_policy: 3, disablekb: 1, start: Math.floor(c.s), origin: location.origin },
      events: {
        onReady: () => { ready = 1; if (Y !== me) return; if (!me.snd) me.p.mute(); me.p.seekTo(me.c.s, true); me.p.setPlaybackRate(me.slow ? .5 : 1); me.p.playVideo(); vwhen(); },
        onStateChange: e => { if (Y !== me) return; if (e.data === 0) { me.p.seekTo(me.c.s, true); me.p.playVideo(); } if (e.data === 1 || e.data === 2) { const b = $('[data-a=vplay]'); if (b) b.textContent = e.data === 1 ? 'Durdur' : 'Oynat'; } },
        onError: () => { if (Y !== me) return; if (bad + 1 < VID[id].length) vplay(id, (i + 1) % VID[id].length, bad + 1); else vmsg('Bu video uygulama içinde açılmıyor. ' + vlink(clip(id, 0))); }
      } });
    setTimeout(() => { if (Y === me && !ready) vmsg('Video geç açılıyor. ' + vlink(c)); }, 9000);
    me.iv = setInterval(() => {
      if (!$('#vid')) return vstop(); if (!ready || Y !== me) return;
      const t = me.p.getCurrentTime?.() || 0, n = Date.now();
      if (n - me.t > 800 && (me.c.e && t >= me.c.e || t < me.c.s - 1.5)) { me.t = n; me.p.seekTo(me.c.s, true); }
    }, 120);
  }
  function vset(s, e) { const k = vk(Y.id, Y.i), m = mt(); m.vt ||= {}; if (s === null) delete m.vt[k]; else m.vt[k] = [Math.round(s * 10) / 10, Math.round(e * 10) / 10]; save('prof'); Y.c = clip(Y.id, Y.i); vwhen(); }
  const vgo = () => { Y.p.seekTo(Y.c.s, true); Y.p.playVideo(); };
  document.addEventListener('visibilitychange', () => { if (document.hidden) try { Y?.p?.pauseVideo(); } catch {} });
  function lesson(id) {
    const r = $('#les'); if (!r) return; try { NAT?.keepOn(true); } catch {}
    const ls = Lesson(r, id, { snd: mt().ls ?? 1, say: t => { const k = mt().ses, q = mt().pace; mt().ses = 1; mt().pace = 0; speak(t); mt().ses = k; mt().pace = q; }, hush, onSnd: v => { mt().ls = v; save('prof'); } });
    const d = $('#vd'); if (d && NAT) d.ontoggle = () => { if (d.open) { ls.set({ play: false }); hush(); vplay(id); } else vstop(); };
  }
  const O = {
    ft: ({ id }) => { const t = LK(id), a = !!KX[id]; const vh = a ? '' : vidH(id), body = `<section>${a ? `<p class="box">${t.d}</p>` : `<p class="mut">${t.th_}. ${t.g}.</p>`}<h3>Nasıl yapılır</h3><ol>${t.how.map(x => `<li>${x}</li>`).join('')}</ol></section>${a ? `<section><h3>Kâğıt sana ne söylüyor</h3><p>${t.g}</p></section>` : `<section><h3>Açığın nerede</h3><p>${t.gap}</p></section><section><h3>Arkasından ne gelir</h3><p>${t.nx}</p></section>`}`; return top(t.n) + (a ? K.stage(t) + body : `<div id="les"></div>` + body + (vh ? `<section><details class="vd" id="vd"><summary>Gerçek hocadan da izle</summary>${vh}</details></section>` : '')); },
    fc: ({ w, i }) => { const c = WKS[w].c[i]; return top('Kombinasyon') + K.stage({ id: 'combo', n: 'Kombinasyon' }, c) + `<section>${c.map((x, k) => ft(x, `${k + 1}. vuruş`)).join('')}</section>`; },
    rd() {
      const q = R.P[R.i], b = R.ph === 'rest', nx = R.P[R.i + (b ? 1 : 0)];
      return `<i class="${b ? 'rbg' : ''}"></i><div class="wtop"><button class="rb" data-a="fend" aria-label="Bitir">${I.x}</button><div class="segs">${R.P.map((x, k) => `<button disabled class="${k === R.i && !b ? 'on' : ''}"><i id="sg${k}" style="width:${k < R.i || (b && k === R.i) ? 100 : 0}%"></i></button>`).join('')}</div><button class="rb" data-a="fses" aria-label="Sesi aç kapat">${mt().ses ? I.vol : I.mut}</button></div>
      <div class="wst"><canvas data-pl="${b || R.ph === 'pre' ? 'gar' : 'gar'}" data-fix="1"></canvas>${K.tools}</div>
      <div class="wb rdb"><p class="mut">${R.ph === 'pre' ? 'Hazırlan' : b ? `Dinlen. Sırada: ${nx.n}` : `${R.i + 1}. raunt, ${q.n}`}</p><p class="num clk" id="clk"></p><p id="call" class="num" aria-live="off">${R.ph === 'pre' ? q.n : b ? nx.d : q.d}</p></div>
      <div class="wgo two"><button class="btn big b2" data-a="fskip">${b || R.ph === 'pre' ? 'Başla' : 'Raundu geç'}</button><button class="btn big" data-a="fpause" id="pz">${R.stop ? 'Devam et' : 'Durdur'}</button></div>`;
    },
    fsum: ({ m }) => top('Eline sağlık') + `<div class="hero"><div class="two">${[[m.r, 'raunt'], [m.min, 'dakika']].map(([a, b]) => `<div><div class="num" style="font-size:46px">${a}</div><p class="mut sm">${b}</p></div>`).join('')}</div></div><section><h3>Soğuma</h3><ol><li>Kalça açan: çömel, dirseklerle dizlerini dışa it, 30 saniye.</li><li>Arka bacak: tek ayağını öne uzat, eğil, her taraf 30 saniye.</li><li>Omuz: kolunu göğsüne çek, her taraf 20 saniye.</li><li>Bilekler: on daire içe, on daire dışa.</li></ol><p class="mut">${m.r < 3 ? 'Haftaya sayılması için en az 3 raunt gerekir.' : `Toplam ${mt().n} dövüş antrenmanı yaptın.`}</p><button class="btn" data-a="close">Tamam</button></section>`
  };

  /* ---- ses ---- */
  let ac = null;
  const ding = (n = 1, f = 1180) => { if (!mt().ses) return; try { for (let k = 0; k < n; k++) [1, 2.76, 5.4].forEach((h, i) => { const o = ac.createOscillator(), g = ac.createGain(), t = ac.currentTime + k * .32; o.frequency.value = f * h / 2; g.gain.setValueAtTime(.22 / (i + 1), t); g.gain.exponentialRampToValueAtTime(.0008, t + .9 / (i + 1)); o.connect(g).connect(ac.destination); o.start(t); o.stop(t + 1); }); } catch {} };
  function speak(t) {
    if (!mt().ses) return;
    try {
      if (NAT?.speak) return NAT.speak(t, [0.95, 1.1, 1.25][mt().pace]);
      const s = window.speechSynthesis; if (!s) return; s.cancel();
      const u = new SpeechSynthesisUtterance(t); u.lang = 'tr-TR'; const v = s.getVoices().find(v => /^tr/i.test(v.lang)); if (v) u.voice = v; u.rate = [0.95, 1.1, 1.25][mt().pace]; s.speak(u);
    } catch {}
  }
  const hush = () => { try { NAT?.stopSpeak?.(); } catch {} try { window.speechSynthesis?.cancel(); } catch {} };

  /* ---- raunt motoru ---- */
  let R = null, iv = 0;
  function phase(ph, sec) { R.ph = ph; R.left = sec * 1000; R.len = sec * 1000; R.next = 0; R.w10 = 0; R.last = Date.now(); open('rd'); tick(1); }
  function start() {
    try { ac ||= new AudioContext(); ac.resume(); } catch {}
    const w = cw(); R = { w, P: plan(w), i: 0, stop: 0, t0: Date.now(), work: 0, done: 0, k: -1 };
    clearInterval(iv); iv = setInterval(tick, 200); phase('pre', 8); speak('Hazırlan. ' + R.P[0].n);
  }
  function tick(first) {
    if (!R) return;
    const n = Date.now(), dt = Math.min(1500, n - R.last); R.last = n; if (R.stop && !first) return;
    if (!first) { R.left -= dt; if (R.ph === 'work') R.work += dt; }
    const s = Math.max(0, Math.ceil(R.left / 1000)), c = $('#clk'); if (c) c.textContent = Math.floor(s / 60) + ':' + pad(s % 60);
    if (R.ph === 'work') {
      const b = $('#sg' + R.i); if (b) b.style.width = (1 - R.left / R.len) * 100 + '%';
      if (s <= 10 && !R.w10) { R.w10 = 1; speak('Son on saniye'); R.next = R.len - R.left + 4500; }
      else if (R.len - R.left >= R.next && s > 3) call();
    } else if (s <= 3 && s > 0 && R.w10 !== s) { R.w10 = s; ding(1, 760); }
    if (R.left <= 0) advance();
  }
  function advance() {
    if (R.ph === 'pre') { phase('work', R.P[0].s); ding(2); R.next = 1800; }
    else if (R.ph === 'work') {
      R.done++;
      if (R.i >= R.P.length - 1) return finish();
      phase('rest', REST); ding(3); setTimeout(() => R?.ph === 'rest' && speak('Dinlen. Sırada ' + R.P[R.i + 1].n), 1200);
    } else { R.i++; phase('work', R.P[R.i].s); ding(2); R.next = 1800; }
  }
  // sıradaki komut: söyle, yaz, 3B adama yaptır
  function call() {
    const q = R.P[R.i], sp = [1.25, 1, .8][mt().pace] * (q.slow || 1), el = R.len - R.left; let ids, gap;
    if (q.free) {
      const t = CUES[R.k = (R.k + 1 + Math.floor(Math.random() * 3)) % CUES.length]; $('#call').textContent = t; speak(t); R.next = el + 13000;
      const L = q.L[Math.floor(Math.random() * q.L.length)]; K.show(combo(L, 1)); return;
    }
    if (q.tech) ids = q.L[Math.min(q.L.length - 1, Math.floor(el / R.len * q.L.length))];
    else { let k; do k = Math.floor(Math.random() * q.L.length); while (q.L.length > 1 && k === R.k); R.k = k; ids = q.L[k]; }
    $('#call').textContent = ids.map(short).join(', '); speak(say(ids));
    const ex = combo(ids, sp), T = Motion.poseAt(ex.m, 0).T; gap = Math.max(2600, (1.3 + ids.length * 1.05) * 1000 * sp, T * 1000 + 500); R.next = el + gap;
    K.show(ex, TX[ids[0]].yaw > 0 || ids.length > 1 ? undefined : TX[ids[0]].yaw);
  }
  function finish() {
    const m = { w: R.w, r: R.done, min: Math.max(1, Math.round((Date.now() - R.t0) / 60000)) }; stop(); ding(3);
    if (!m.r) { close(); return toast('Raunt bitmedi, kaydedilmedi'); }
    const d = D(key()); d.mt = [...(d.mt || []), m]; saveD(key());
    if (m.r >= 3) { mt().n++; save('prof'); } sel = null; open('fsum', { m }); speak('Eline sağlık');
  }
  function stop() { clearInterval(iv); R = null; hush(); vstop(); }
  const act = {
    ft(v) { vstop(); open('ft', { id: v }); if (!KX[v]) lesson(v); },
    vc(v) { if (Y) vplay(Y.id, +v); },
    vslow(v, w, b) { if (!Y) return; Y.slow = Y.slow ? 0 : 1; b.setAttribute('aria-pressed', !!Y.slow); Y.p?.setPlaybackRate?.(Y.slow ? .5 : 1); },
    vsnd(v, w, b) { if (!Y) return; Y.snd = Y.snd ? 0 : 1; b.setAttribute('aria-pressed', !!Y.snd); if (Y.snd) Y.p?.unMute?.(); else Y.p?.mute?.(); },
    vplay() { if (!Y?.p?.getPlayerState) return; if (Y.p.getPlayerState() === 1) Y.p.pauseVideo(); else Y.p.playVideo(); },
    vin() { if (!Y?.p?.getCurrentTime) return; const t = Y.p.getCurrentTime(); vset(t, Y.c.e > t + .5 ? Y.c.e : 0); toast('Artık buradan başlar'); },
    vout() { if (!Y?.p?.getCurrentTime) return; const t = Y.p.getCurrentTime(); if (t < Y.c.s + .5) return toast('Başlangıca çok yakın'); vset(Y.c.s, t); vgo(); toast('Artık burada bitip başa sarar'); },
    vall() { if (!Y?.p?.seekTo) return; vset(0, 0); toast('Sınırları kaldırdım'); },
    vrst() { if (!Y?.p?.seekTo) return; vset(null); vgo(); toast('İlk haline döndü'); }, fc(w, i) { open('fc', { w: +w, i: +i }); },
    fwk(v) { sel = +v === week() ? null : +v; render(); scrollTo(0, 0); }, fcat(v) { cat = v; render(); },
    fpace(v) { mt().pace = +v; save('prof'); render(); }, fnk() { nk = !noKick(); render(); }, fsus() { mt().sus = mt().sus ? 0 : 1; save('prof'); render(); },
    fses(v, w, b) { mt().ses = mt().ses ? 0 : 1; save('prof'); if (!mt().ses) hush(); else speak('Ses açık'); b.innerHTML = mt().ses ? I.vol : I.mut; b.classList.toggle('on', !R && !!mt().ses); },
    fgo: start, fskip() { if (R.ph === 'work') R.done--, advance(); else advance(); },
    fpause(v, w, b) { R.stop = R.stop ? 0 : 1; R.last = Date.now(); if (R.stop) hush(); b.textContent = R.stop ? 'Devam et' : 'Durdur'; const p = player(); if (p) p.on = !R.stop; },
    fend() { if (R.done > 0) finish(); else { stop(); close(); } }
  };
  return { view, O, act, stop, on: () => !!R };
}
