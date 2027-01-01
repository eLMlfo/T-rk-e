{
const $ = s => document.querySelector(s);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
const nf = (x, d = 2) => (+(+x).toFixed(d)).toLocaleString('tr-TR', { maximumFractionDigits: d });
const num = v => { const x = parseFloat(String(v).replace(',', '.')); return isFinite(x) && x >= 0 ? x : 0; };
const pad = n => String(n).padStart(2, '0');
const key = (d = new Date()) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const day0 = k => { const [y, m, d] = k.split('-').map(Number); return new Date(y, m - 1, d); };
const shift = (k, n) => { const d = day0(k); d.setDate(d.getDate() + n); return key(d); };
const fmt = k => k === key() ? 'Bugün' : k === shift(key(), -1) ? 'Dün' : day0(k).toLocaleDateString('tr-TR', { day: 'numeric', month: 'long', weekday: 'short' });
const copy = o => JSON.parse(JSON.stringify(o));
const ic = p => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${p}</svg>`;
const I = { b: ic('<path d="M3 12h18M6 7v10M9 5v14M15 5v14M18 7v10"/>'), h: ic('<circle cx="12" cy="4.5" r="2"/><path d="M4 9h16M12 9v6M12 15l-4 6M12 15l4 6"/>'), y: ic('<path d="M7 3v7a2 2 0 0 0 4 0V3M9 12v9M17 21V3c-3 1-4 5-4 9h4"/>'), g: ic('<path d="M4 20V10M10 20V4M16 20v-7M21 20H3"/>'), ok: ic('<path d="M5 13l5 5L20 7"/>'), x: ic('<path d="M6 6l12 12M18 6L6 18"/>'), f: ic('<path d="M7 20v-5c-2-1-3-3-3-5.500C4 6 6.500 4 10 4h3c3.500 0 5 2 5 5v2c0 2-.8 3-2 4v5zM7 17h9M9 11h4.500a2 2 0 0 0 0-4"/>'), vol: ic('<path d="M4 9v6h4l5 4V5L8 9zM17 9a4 4 0 0 1 0 6"/>'), mut: ic('<path d="M4 9v6h4l5 4V5L8 9zM17 10l4 4M21 10l-4 4"/>'), up: ic('<path d="M20 11a8 8 0 1 0-2 6M20 5v6h-6"/>'), li: ic('<path d="M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01"/>'), q: ic('<circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8h.01"/>'), rot: ic('<path d="M3 12c0-2.500 4-4.500 9-4.500s9 2 9 4.500-4 4.500-9 4.500M14 13l-3 3.500 3 3.500"/>'), set: ic('<path d="M4 7h10M18 7h2M4 17h2M10 17h10"/><circle cx="16" cy="7" r="2"/><circle cx="8" cy="17" r="2"/>') };

/* ---------- kayıt: telefonda + hesapta ---------- */
const DEF = { t: 0, sex: 'e', age: 0, cm: 0, kg: 0, goal: 'kas', act: 1.55, lv: 'tec', cyc: 0, days: 5, bar: 7, db: 1.5, pl: { 1.25: 4, 2.5: 4, 5: 4 }, last: '', own: [] };
const NAT = window.Android?.installUpdate ? window.Android : null, APK = 'https://github.com/eLMlfo/T-rk-e/releases/download/demir-apk/DemirDefteri.apk';
let S = { prof: copy(DEF), days: {} }, act = null;
const LS = 'demir1';
const lsGet = k => { try { return JSON.parse(localStorage.getItem(k)); } catch { return null; } };
const lsSet = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch {} };
const l0 = lsGet(LS); if (l0?.prof) S = { prof: { ...copy(DEF), ...l0.prof }, days: l0.days || {} };
act = lsGet(LS + 'a'); if (act && (!Array.isArray(act.e) || act.e.some(x => !X[x.id]))) act = null;
let col = null; const busy = {}, again = {};
const local = id => id === 'prof' ? S.prof : S.days[id.slice(2)];
async function push(id) {
  if (!col) return;
  if (busy[id]) { again[id] = 1; return; }
  busy[id] = 1;
  try { await col.doc(id).set(copy(local(id))); } catch (e) { console.warn('kayıt', e); }
  busy[id] = 0; if (again[id]) { again[id] = 0; push(id); }
}
const tm = {};
function save(id) {
  const o = local(id); o.t = Date.now(); lsSet(LS, S);
  clearTimeout(tm[id]); tm[id] = setTimeout(() => push(id), 600);
}
const D = k => S.days[k] ||= { t: 0, food: [], water: 0, kg: 0, wo: [] };
const saveD = k => save('d-' + k);
const saveA = () => lsSet(LS + 'a', act);
async function sync() {
  if (!window.claude?.use) return;
  try {
    const [db, user] = await Promise.all([claude.use('db'), claude.use('user')]);
    const uid = await user?.id?.(); if (!db || !uid) return;
    const c = db.collection('data/users/' + uid); let first = true;
    c.onSnapshot(s => {
      const seen = {}; let ch = false;
      s.docs.forEach(d => {
        const r = copy(d.data()), id = d.id; seen[id] = r.t || 0;
        const cur = local(id);
        if (!cur || (r.t || 0) > (cur.t || 0)) { if (id === 'prof') S.prof = { ...copy(DEF), ...r }; else if (/^d-\d{4}-\d\d-\d\d$/.test(id)) S.days[id.slice(2)] = r; else return; ch = true; }
      });
      if (first && !s.metadata?.fromCache) {
        first = false; col = c;
        ['prof', ...Object.keys(S.days).map(k => 'd-' + k)].forEach(id => { const o = local(id); if (o.t && o.t > (seen[id] ?? 0)) push(id); });
      }
      if (ch) { lsSet(LS, S); if (S.prof.t && ov?.v === 'setup' && ov.first) closeOv(); if (!ov && !/INPUT|SELECT/.test(document.activeElement?.tagName)) render(); }
    }, e => console.warn(e));
  } catch (e) { console.warn(e); }
}

/* ---------- hesaplar ---------- */
const lastKg = () => { const k = Object.keys(S.days).filter(k => S.days[k].kg).sort().pop(); return k ? S.days[k].kg : S.prof.kg; };
function target() {
  const p = S.prof, kg = lastKg() || 75;
  const bmr = 10 * kg + 6.25 * p.cm - 5 * p.age + (p.sex === 'e' ? 5 : -161), tdee = bmr * p.act;
  const k = Math.round(Math.max(p.goal === 'kas' ? tdee + 250 : p.goal === 'yag' ? tdee * .85 : tdee, bmr) / 10) * 10;
  const pr = Math.round(kg * (p.goal === 'yag' ? 2 : 1.8)), f = Math.round(k * .27 / 9);
  return { k, p: pr, f, c: Math.max(0, Math.round((k - pr * 4 - f * 9) / 4)), w: Math.max(8, Math.min(14, Math.round(kg * 35 / 250))), tdee: Math.round(tdee) };
}
const sum = L => L.reduce((a, x) => { 'kpcf'.split('').forEach(q => a[q] += x[q] * x.q); return a; }, { k: 0, p: 0, c: 0, f: 0 });
// plakalarla kurulabilen ağırlıklar: her uca aynı dizilim
function loads(eq) {
  if (eq === 'bw') return [];
  const need = eq === 'db2' ? 4 : 2, base = eq === 'bb' ? S.prof.bar : S.prof.db;
  let M = new Map([[0, []]]);
  Object.entries(S.prof.pl).map(([w, n]) => [+w, Math.floor(n / need)]).sort((a, b) => b[0] - a[0]).forEach(([w, n]) => {
    const N = new Map(M);
    for (const [k, v] of M) for (let i = 1; i <= n; i++) { const q = +(k + w * i).toFixed(2), l = [...v, ...Array(i).fill(w)]; if (!N.has(q) || N.get(q).length > l.length) N.set(q, l); }
    M = N;
  });
  return [...M].map(([k, l]) => ({ kg: +(base + 2 * k).toFixed(2), l })).sort((a, b) => a.kg - b.kg);
}
function plates(e, kg) {
  if (e.eq === 'bw') return '';
  const L = loads(e.eq), what = e.eq === 'bb' ? 'Halterin' : e.eq === 'db2' ? 'Her dambılın' : 'Dambılın';
  if (!kg) return `Takabildiğin en fazla: ${nf(L.at(-1).kg)} kg`;
  const m = L.find(x => Math.abs(x.kg - kg) < .02);
  if (m) return m.l.length ? `${what} her ucuna: ${m.l.map(x => nf(x)).join(' + ')} kg` : 'Plakasız, boş ' + (e.eq === 'bb' ? 'bar' : 'sap');
  const n = L.reduce((a, b) => Math.abs(b.kg - kg) < Math.abs(a.kg - kg) ? b : a);
  return `Bu ağırlık plakalarınla olmuyor, en yakını ${nf(n.kg)} kg`;
}
const wdays = () => Object.keys(S.days).filter(k => S.days[k].wo?.length).sort();
function lastOf(id) { for (const k of wdays().reverse()) for (const w of [...S.days[k].wo].reverse()) { const e = w.e.find(x => x.id === id && x.s.length); if (e) return { k, s: e.s }; } return null; }
function advise(id, lo, hi) {
  const e = X[id], l = lastOf(id);
  if (!l) return { kg: 0, r: 0, t: e.time ? `İlk sefer: ${lo} saniyeyi hedefle.` : e.eq === 'bw' ? 'İlk sefer: formun bozulmadan yapabildiğin kadar.' : tec() ? 'İlk sefer: hafif başla, doğru ağırlığı bulana kadar setten sete artır.' : `İlk sefer: hafif başla. ${hi} tekrar sonunda 2-3 tekrar daha yapabilecek gibi olmalısın.` };
  const kg = Math.max(...l.s.map(s => s.kg)), top = l.s.every(s => s.r >= hi), low = l.s.some(s => s.r < lo), u = e.time ? ' sn' : '';
  const was = `Geçen sefer: ${l.s.map(s => (s.kg ? nf(s.kg) + '×' : '') + s.r).join(', ')}${u}. `;
  if (e.eq === 'bw') return { kg: 0, r: l.s[0].r, t: was + (top ? 'Çok iyi, daha yavaş inerek zorlaştır.' : 'Bu sefer birini geçmeye çalış.') };
  if (top) { const n = loads(e.eq).find(x => x.kg > kg + .02); return n ? { kg: n.kg, r: lo, up: 1, t: was + `Hepsini tamamladın: ${nf(n.kg)} kg'a çık.` } : { kg, r: hi, t: was + 'Plakaların bitti: inişi 4 saniyeye çıkar.' }; }
  return { kg, r: l.s[0].r, t: was + (low ? 'Aynı ağırlıkta kal, formu oturt.' : 'Aynı ağırlıkta bir tekrar fazla dene.') };
}
const seq = () => S.prof.lv === 'yeni' ? PLAN[Math.min(4, S.prof.days)] : PLANT[S.prof.days] || PLANT[5];
const tec = () => S.prof.lv !== 'yeni';
const week = () => Math.floor((S.prof.cyc || 0) / seq().length) % 6;
const rir = id => { const w = WEEK[week()][1]; return X[id].eq === 'bb' ? Math.max(1, w) : w; };
const e1 = s => s.kg * (1 + s.r / 30);
const best = id => { let b = 0; for (const d of Object.values(S.days)) for (const w of d.wo || []) for (const x of w.e) if (x.id === id) for (const q of x.s) b = Math.max(b, e1(q)); return b; };
const muscles = c => [...new Set(WO[c].e.flatMap(([id]) => X[id].p))];
const VOL = [['gogus', 'Göğüs'], ['sirt', 'Sırt'], ['trapez', 'Trapez'], ['omuz', 'Omuz'], ['biceps', 'Biceps'], ['triceps', 'Triceps'], ['onbacak', 'Ön bacak'], ['arkabacak', 'Arka bacak'], ['kalca', 'Kalça'], ['baldir', 'Baldır'], ['karin', 'Karın']];
function volume(L) { const v = {}; L.forEach(([id, n]) => { X[id].p.forEach(m => v[m] = (v[m] || 0) + n); X[id].s.forEach(m => v[m] = (v[m] || 0) + n / 2); }); return v; }
const volH = v => VOL.map(([m, n]) => `<div class="vb"><span>${n}</span><div class="bar"><i style="width:${Math.min(100, (v[m] || 0) / 24 * 100)}%"></i></div><b>${nf(v[m] || 0, 0)}</b></div>`).join('');
const nextW = () => { const q = seq(), i = q.indexOf(S.prof.last); return q[(i + 1) % q.length]; };
const mins = w => Math.round(w.e.reduce((a, [id, n]) => a + n * (X[id].rest + 45 * (X[id].side || /lun|spl|dcu/.test(id) ? 1.6 : 1)), 0) / 60 + 5);

/* ---------- ekranlar ---------- */
let tab = 'bugun', ov = null, player = null, fday = key(), grp = 'Hepsi', pick = null, gex = null, q = '';
const TABS = [['bugun', 'Bugün', I.b], ['hareketler', 'Hareketler', I.h], ['dovus', 'Dövüş', I.f], ['beslenme', 'Beslenme', I.y], ['gelisim', 'Gelişim', I.g]];
const unit = e => e.time ? 'sn' : 'tekrar';
const rng = (e, a, b) => `${a}-${b} ${unit(e)}`;
const itemH = (id, sub, extra = '', a = 'ex') => `<button class="item" data-a="${a}" data-v="${id}"><canvas data-th="${id}"></canvas><span><b>${X[id].n}</b><span class="mut sm">${sub}</span></span>${extra}</button>`;
const nsets = n => tec() && week() === 5 ? Math.ceil(n / 2) : n;
const exList = w => w.e.map(([id, n, a, b, tq, ss]) => itemH(id, `${nsets(n)} set, ${rng(X[id], a, b)}${tq || ss ? `<br><span class="tag">${ss ? 'Süperset, ' + (ss === 1 ? 'alttakiyle' : 'üsttekiyle') : TEQ[tq][0]}</span>` : ''}`)).join('');
const V = {
  bugun() {
    const Q = seq(), n0 = nextW(), c = pick && Q.includes(pick) ? pick : n0, w = WO[c], d = wdays(), t = key(), mon = shift(t, -((day0(t).getDay() + 6) % 7)), wi = week();
    const wk = [...'PSÇPCCP'].map((n, i) => { const k = shift(mon, i); return `<span class="${d.includes(k) ? 'd' : ''} ${k === t ? 't' : ''}">${n}</span>`; }).join('');
    const sets = w.e.reduce((a, e) => a + nsets(e[1]), 0);
    return `<div class="hero today"><div class="row"><div class="gr"><p class="mut sm">${tec() ? `${wi + 1}. hafta / 6, ${WEEK[wi][0].toLocaleLowerCase('tr')}` : 'Başlangıç programı'}</p></div><button class="rb" data-a="upd" aria-label="Güncelle">${I.up}</button><button class="rb" data-a="setup" aria-label="Ayarlar">${I.set}</button></div>
    <div id="updb"></div>
    <div class="map"><canvas data-map="${c}" aria-label="Bugün çalışacak kaslar"></canvas><div class="ttl"><p class="mut">${act ? 'Yarım kalan' : c === n0 ? 'Sıradaki' : 'Seçtiğin'}</p><h1>${act ? WO[act.c].n : w.n}</h1><p>${w.d}</p><p class="fig"><b class="num">${w.e.length}</b> hareket</p><p class="fig"><b class="num">${sets}</b> set</p><p class="fig"><b class="num">${mins(w)}</b> dakika</p></div></div>
    <button class="btn big" data-a="${act ? 'resume' : 'start'}" data-v="${c}">${act ? 'Kaldığın yerden devam et' : 'Antrenmana başla'}</button>${act ? '<button class="lnk" data-a="drop">Yarım kalanı sil</button>' : ''}
    <div class="wk">${wk}</div></div>
    <section><div class="row"><h2 class="gr">Programın</h2><button class="chip" data-a="prog">Tüm program</button></div><div class="days">${Q.map((k, i) => `<button class="day" data-a="pick" data-v="${k}" aria-pressed="${k === c}"><span class="sm">${i + 1}. gün</span><b>${WO[k].n}</b><span class="sm">${WO[k].e.length} hareket</span></button>`).join('')}</div></section>
    <section><h2>Hareketler</h2>${exList(w)}</section>`;
  },
  hareketler() {
    const G = ['Hepsi', 'Sehpalı', ...new Set(EX.map(e => e.g))], L = EX.filter(e => grp === 'Hepsi' || (grp === 'Sehpalı' ? e.bench : e.g === grp)).sort((a, b) => !!b.bench - !!a.bench);
    return `<div class="hero"><h1>Hareketler</h1><p class="mut" style="margin-top:4px">${EX.length} hareket, ${EX.filter(e => e.bench).length} tanesi sehpalı</p></div>
    <section><div class="chips">${G.map(g => `<button class="chip" data-a="grp" data-v="${g}" aria-pressed="${g === grp}">${g}</button>`).join('')}</div>
    <div class="cards">${L.map(e => `<button class="card" data-a="ex" data-v="${e.id}"><canvas data-th="${e.id}"></canvas><b>${e.n}</b><span class="mut sm">${EQ[e.eq]}, ${MUS[e.p[0]]}</span></button>`).join('')}</div></section>`;
  },
  dovus: () => FP.view(),
  beslenme() {
    const T = target(), d = S.days[fday] || { food: [], water: 0 }, s = sum(d.food), left = T.k - s.k;
    const m = (n, v, t) => `<div><div class="row sm" style="justify-content:space-between"><span>${n}</span><b>${nf(v, 0)} / ${t} g</b></div><div class="bar"><i style="width:${Math.min(100, v / t * 100)}%"></i></div></div>`;
    return `<div class="hero"><div class="row"><button class="sq" style="background:#0f3195" data-a="fd" data-v="-1" aria-label="Önceki gün">‹</button><p class="gr" style="text-align:center;font-weight:600">${fmt(fday)}</p><button class="sq" style="background:#0f3195;${fday >= key() ? 'opacity:.35' : ''}" data-a="fd" data-v="1" aria-label="Sonraki gün">›</button></div>
    <div style="text-align:center;margin:14px 0 16px"><div class="num" style="font-size:76px">${nf(Math.abs(left), 0)}</div><p>${left >= 0 ? 'kcal daha yiyebilirsin' : 'kcal hedefin üstünde'}</p><p class="mut sm">${nf(s.k, 0)} yendi, hedef ${nf(T.k, 0)}</p></div>
    <div style="display:grid;gap:10px">${m('Protein', s.p, T.p)}${m('Karbonhidrat', s.c, T.c)}${m('Yağ', s.f, T.f)}</div></div>
    <section><button class="btn" data-a="add">Yemek ekle</button>
    ${d.food.length ? `<h2>Yediklerin</h2>${d.food.map((f, i) => `<div class="food"><span><b style="font-weight:600">${esc(f.n)}</b><br><span class="mut sm">${nf(f.q, 1)} × ${esc(f.u)}, ${nf(f.k * f.q, 0)} kcal, ${nf(f.p * f.q, 0)} g protein</span></span><button class="sq" data-a="fq" data-v="${i}" data-w="-0.5" aria-label="Azalt">−</button><button class="sq" data-a="fq" data-v="${i}" data-w="0.5" aria-label="Artır">+</button></div>`).join('')}` : `<p class="mut">Henüz bir şey eklemedin. Listeden seç ya da aşağıdaki örnek günlerden birini ekle.</p>`}</section>
    <section><div class="row"><h2 class="gr">Su</h2><span>${d.water || 0} / ${T.w} bardak</span></div><div class="cups">${Array.from({ length: T.w }, (_, i) => `<i class="${i < d.water ? 'f' : ''}"></i>`).join('')}</div>
    <div class="two"><button class="btn b2" data-a="wat" data-v="-1">Geri al</button><button class="btn b2" data-a="wat" data-v="1">Bir bardak içtim</button></div><p class="mut sm">Bir bardak 250 ml. Sıcakta motorda çalışıyorsan daha fazlası gerekir.</p></section>
    <section><h2>Örnek günler</h2><p class="mut sm">Porsiyonlar senin hedefine göre ayarlanır. Dokununca öğünleri görürsün.</p>
    ${MENU.map((x, i) => { const r = menu(i), z = sum(r.flatMap(a => a[1])); return `<button class="box" style="text-align:left" data-a="menu" data-v="${i}"><h3>${x.n}</h3><p class="sm mut">${x.d}</p><p class="sm">${nf(z.k, 0)} kcal, ${nf(z.p, 0)} g protein</p></button>`; }).join('')}</section>
    <section><h2>Kas yapan beslenme</h2><ul><li>Her öğünde bir avuç dolusu protein olsun: yumurta, tavuk, balık, yoğurt, bakliyat.</li><li>Proteini güne 3-5 öğüne böl.</li><li>Antrenmandan 1-3 saat önce karbonhidrat ye: pilav, makarna, yulaf, muz.</li><li>Tartı iki hafta hiç oynamıyorsa ve hedefin kasla kilo almaksa günlük 150-200 kcal ekle.</li><li>Protein tozu şart değil. Yemekle tamamlıyorsan gerek yok.</li></ul><p class="mut sm">Değerler yaklaşıktır, paketli üründe etikete bak. Hedefler Mifflin-St Jeor formülü ve kilo başına ${S.prof.goal === 'yag' ? 2 : '1,8'} g proteinle hesaplanır. Böbrek, şeker, kalp gibi bir rahatsızlığın varsa önce doktoruna danış.</p></section>`;
  },
  gelisim() {
    const ks = Object.keys(S.days).filter(k => S.days[k].kg).sort(), W = wdays(), t = key();
    const used = EX.filter(e => W.some(k => S.days[k].wo.some(w => w.e.some(x => x.id === e.id && x.s.length))));
    if (!gex || !used.some(e => e.id === gex)) gex = used[0]?.id;
    let H = '';
    if (gex) { const e = X[gex], P = []; W.forEach(k => S.days[k].wo.forEach(w => w.e.forEach(x => { if (x.id === gex && x.s.length) P.push([k, e.eq === 'bw' ? Math.max(...x.s.map(s => s.r)) : Math.max(...x.s.map(s => s.kg))]); })));
      H = `<select id="gex-o" aria-label="Hareket seç">${used.map(u => `<option value="${u.id}" ${u.id === gex ? 'selected' : ''}>${u.n}</option>`).join('')}</select>${chart(P, e.eq === 'bw' ? unit(e) : 'kg')}`; }
    const v7 = volume(W.filter(k => k > shift(t, -7)).flatMap(k => S.days[k].wo.flatMap(w => w.e.filter(x => X[x.id]).map(x => [x.id, x.s.length]))));
    const vol = W.filter(k => k > shift(t, -7)).reduce((a, k) => a + S.days[k].wo.reduce((b, w) => b + w.e.reduce((c, x) => c + x.s.length, 0), 0), 0);
    return `<div class="hero"><h1>Gelişim</h1><div class="two" style="margin-top:14px;grid-template-columns:repeat(3,minmax(0,1fr))">${[[W.reduce((a, k) => a + S.days[k].wo.length, 0), 'antrenman'], [vol, 'set, son 7 gün'], [lastKg() ? nf(lastKg(), 1) : '–', 'kg']].map(([a, b]) => `<div><div class="num" style="font-size:46px">${a}</div><p class="mut sm">${b}</p></div>`).join('')}</div></div>
    <section><h2>Kilo</h2><form class="row" data-f="kg"><input id="kg-in" class="gr" inputmode="decimal" placeholder="Bugünkü kilon" aria-label="Bugünkü kilon"><button class="btn" style="width:auto">Kaydet</button></form>${ks.length ? chart(ks.map(k => [k, S.days[k].kg]), 'kg') : ''}<p class="mut sm">Haftada 2-3 kez, sabah aç karnına tartıl. Kas için ayda 0,5-1 kg artış iyi tempodur.</p></section>
    <section><h2>Kaldırdığın ağırlık</h2>${H || '<p class="mut">İlk antrenmanını bitirince hareket hareket gelişimin burada çizilir.</p>'}</section>
    <section><h2>Son 7 günde kas başına set</h2><div class="box">${volH(v7)}</div><p class="mut sm">Büyütmek istediğin kas için haftada 10-20 set iyi aralıktır. Yardımcı çalışan kas yarım set sayılır.</p></section>
    <section><h2>Geçmiş</h2>${W.length ? W.slice().reverse().slice(0, 30).map(k => S.days[k].wo.map((w, i) => `<button class="box" style="text-align:left" data-a="hist" data-v="${k}" data-w="${i}"><h3>${WO[w.c]?.n || 'Antrenman'}</h3><p class="sm mut">${fmt(k)}, ${w.min} dk, ${w.e.reduce((a, x) => a + x.s.length, 0)} set${w.pr ? `, ${w.pr} rekor` : ''}</p></button>`).join('')).join('') : '<p class="mut">Henüz kayıt yok.</p>'}</section>`;
  }
};
function chart(P, u) {
  P = P.slice(-30); const v = P.map(p => p[1]), lo = Math.min(...v), hi = Math.max(...v), r = hi - lo || 1, w = 560, h = 170;
  const x = i => P.length < 2 ? w / 2 : 14 + i / (P.length - 1) * (w - 28), y = a => hi === lo ? h / 2 : h - 14 - (a - lo) / r * (h - 28);
  return `<div class="box"><div class="row sm" style="justify-content:space-between"><span class="mut">${fmt(P[0][0])}: ${nf(v[0])} ${u}</span>${P.length > 1 ? `<b>${fmt(P.at(-1)[0])}: ${nf(v.at(-1))} ${u}</b>` : ''}</div><svg viewBox="0 0 ${w} ${h}" style="width:100%;display:block" role="img" aria-label="Değişim grafiği"><polyline points="${P.map((p, i) => x(i) + ',' + y(p[1])).join(' ')}" fill="none" stroke="var(--act)" stroke-width="5" stroke-linejoin="round"/>${P.map((p, i) => `<circle cx="${x(i)}" cy="${y(p[1])}" r="${i === P.length - 1 ? 10 : 6}" fill="${i === P.length - 1 ? 'var(--red)' : 'var(--act)'}"/>`).join('')}</svg></div>`;
}
function menu(i) {
  const T = target(), raw = MENU[i].m, base = sum(raw.flatMap(([, L]) => L.map(([n, q]) => ({ ...F[n], q })))).k, k = Math.max(.6, Math.min(1.9, T.k / base));
  const m = raw.map(([o, L]) => [o, L.map(([n, z]) => ({ ...F[n], z: z * k, q: Math.max(.5, Math.round(z * k * 2) / 2) }))]), all = m.flatMap(a => a[1]);
  // yarım porsiyona yuvarlama hedeften saptırırsa düzelt
  for (let j = 0; j < 12; j++) { const d = T.k - sum(all).k, s = Math.sign(d); const c = all.filter(f => f.k / 2 < Math.abs(d) * 1.6 && f.q + s * .5 >= .5).sort((a, b) => (b.z - b.q) * s - (a.z - a.q) * s)[0]; if (Math.abs(d) < 60 || !c) break; c.q += s * .5; }
  return m;
}
const top = (t, a = 'close') => `<div class="row" style="padding:calc(10px + var(--st)) 0 10px"><h2 class="gr">${t}</h2><button class="sq" data-a="${a}" aria-label="Kapat">${I.x}</button></div>`;
const tools = `<div class="tools"><button class="rb" data-a="view" aria-label="Başka açıdan göster">${I.rot}</button><button class="rb" data-a="slow" aria-label="Yavaş oynat">½×</button></div>`;
const stage = (e, c) => `<div class="hero stg"><canvas class="st" style="height:320px" data-pl="${e.id}" ${c ? `data-c="${c.join('.')}"` : ''} aria-label="${e.n} animasyonu"></canvas>${tools}<p id="lab"></p></div>`;
const about = e => `<section><h3>Nasıl yapılır</h3><ol>${e.how.map(x => `<li>${x}</li>`).join('')}</ol></section><section><h3>Sık yapılan hata</h3><ul>${e.err.map(x => `<li>${x}</li>`).join('')}</ul></section>`;
const O = {
  ex: ({ id }) => { const e = X[id], l = lastOf(id); return top(e.n) + stage(e) + `<section><p>${EQ[e.eq]}. Asıl çalışan: ${e.p.map(m => MUS[m]).join(', ')}.${e.s.length ? ' Yardımcı: ' + e.s.map(m => MUS[m]).join(', ') + '.' : ''}</p>${l ? `<p class="mut">Son yaptığın (${fmt(l.k)}): ${l.s.map(s => (s.kg ? nf(s.kg) + '×' : '') + s.r).join(', ')}</p>` : ''}</section>` + about(e) + (e.alt.length ? `<section><h3>Yerine yapabileceklerin</h3>${e.alt.map(a => itemH(a, EQ[X[a].eq])).join('')}</section>` : ''); },
  wo() {
    const i = act.i, it = act.e[i], e = X[it.id], j = cur(), A = advise(it.id, it.lo, it.hi), dl = act.wk === 5, last = j === it.s.length - 1, all = act.e.every(x => x.s.every(s => s.ok));
    const st = j < 0 ? null : it.s[j], perS = e.side || e.id === 'dcu' ? ', her kol' : /lun|spl|srl/.test(e.id) ? ', her bacak' : '';
    const note = it.tq && (last || /slow|pause/.test(it.tq)) && j >= 0 && !dl ? `<p class="tip"><b>${TEQ[it.tq][0]}.</b> ${TEQ[it.tq][1]}</p>` : it.ss && j >= 0 ? `<p class="tip"><b>Süperset.</b> ${it.ss === 1 ? `Bu set bitince dinlenmeden ${X[act.e[i + 1].id].n.toLocaleLowerCase('tr')} yap.` : 'İkisi de bitince dinlen.'}</p>` : '';
    return `<div class="wtop"><button class="rb" data-a="min" aria-label="Küçült">${I.x}</button><div class="segs">${act.e.map((x, k) => `<button data-a="jump" data-v="${k}" aria-label="${X[x.id].n}" class="${k === i ? 'on' : ''}"><i style="width:${x.s.filter(s => s.ok).length / x.s.length * 100}%"></i></button>`).join('')}</div><button class="rb" data-a="list" aria-label="Hareket listesi">${I.li}</button></div>
    <div class="wst"><canvas data-pl="${e.id}" aria-label="${e.n} animasyonu"></canvas>${tools}<p id="lab"></p></div>
    <div class="wb"><div class="row"><div class="gr"><h1>${e.n}</h1><p class="mut">${j < 0 ? 'Bütün setler tamam' : `${j + 1}. set / ${it.s.length}, hedef ${rng(e, it.lo, it.hi)}${perS}`}</p></div><button class="rb" data-a="how" data-v="${e.id}" aria-label="Nasıl yapılır">${I.q}</button></div>
    ${j < 0 ? '' : `<div class="steps">${e.eq === 'bw' ? '' : `<div class="stp"><button data-a="stp" data-v="kg" data-w="-1" aria-label="Ağırlığı azalt">−</button><label><input id="w-kg" data-i="kg" inputmode="decimal" value="${st.kg ? nf(st.kg) : ''}" placeholder="0"><span>${e.eq === 'db2' ? 'kg, teki' : 'kg'}</span></label><button data-a="stp" data-v="kg" data-w="1" aria-label="Ağırlığı artır">+</button></div>`}
    <div class="stp"><button data-a="stp" data-v="r" data-w="-1" aria-label="Azalt">−</button><label><input id="w-r" data-i="r" inputmode="numeric" value="${st.r || ''}" placeholder="${it.lo}"><span>${unit(e)}</span></label><button data-a="stp" data-v="r" data-w="1" aria-label="Artır">+</button></div></div><div id="plt">${barH(e, st.kg)}</div>`}
    <div class="pills">${it.s.map((s, k) => `<button data-a="sel" data-v="${k}" class="${s.ok ? 'ok' : ''} ${k === j ? 'cur' : ''}">${s.ok ? `${s.kg ? nf(s.kg) + ' × ' : ''}${s.r}${s.pr ? ' ★' : ''}` : k + 1}</button>`).join('')}</div>
    ${note || (j >= 0 ? `<p class="tip">${tec() ? `<b>${rir(it.id) ? `${rir(it.id)} tekrar daha yapabilecekken bırak.` : 'Bu hafta zirve: formun bozulana kadar.'}</b> ` : ''}${A.t}</p>` : '')}</div>
    <div class="wgo"><button class="btn big" data-a="${all ? 'fin' : j < 0 ? 'next' : 'done'}">${all ? 'Antrenmanı bitir' : j < 0 ? 'Sıradaki hareket' : st.ok ? 'Seti düzelt' : `${j + 1}. seti bitir`}</button></div>`;
  },
  prog() {
    const Q = seq(), wi = week(), L = Q.flatMap(k => WO[k].e);
    return top('Programın') + `<section><h1>${tec() ? `Haftada ${Q.length} gün, ağır ve hacimli` : `Haftada ${Q.length} gün, başlangıç`}</h1>${tec() ? `<p>Altı haftalık döngü. Her hafta biraz daha zorlarsın, son hafta set sayısı yarıya iner ve vücut toparlar. Sonra daha ağır ağırlıkla baştan başlar.</p><div class="cyc">${WEEK.map(([n, q], i) => `<div class="${i === wi ? 'on' : ''}"><b class="num">${i + 1}</b><span style="height:${[34, 52, 60, 78, 96, 24][i]}px"></span><p class="sm">${n}</p></div>`).join('')}</div>
    <div class="box"><h3>Bu hafta: ${WEEK[wi][0].toLocaleLowerCase('tr')}</h3><p>${wi === 5 ? 'Aynı ağırlık, yarım set. Kolay bitmeli.' : WEEK[wi][1] ? `Her seti, ${WEEK[wi][1]} tekrar daha yapabilecekken bitir.` : 'Son setleri formun bozulana kadar götür. Halterli hareketlerde yalnızsan 1 tekrar cebinde kalsın.'}</p></div>` : ''}</section>
    ${Q.map((k, i) => `<section><h2>${i + 1}. gün: ${WO[k].n}</h2>${exList(WO[k])}</section>`).join('')}
    <section><h2>Haftalık set sayısı</h2><div class="box">${volH(volume(L))}</div><p class="mut sm">Yardımcı çalışan kas yarım set sayılır. Büyüme için genelde kas başına 10-20 set hedeflenir.</p></section>
    <section><h2>Kurallar</h2><ul><li>Bütün setlerde üst tekrar sayısına ulaşınca ağırlık artar. Uygulama söyler.</li><li>Ağırlığın yetmediğinde inişi 4 saniyeye çıkar, altta 2 saniye bekle.</li><li>Süpersetlerde iki hareket arasında dinlenme yok.</li><li>Uzun ara verdiysen ilk hafta ağırlıkları eskisinin yarısıyla başlat.</li><li>Eklem ağrısı olan hareketi listeden değiştir.</li></ul><button class="btn b2" data-a="setup">Gün sayısını değiştir</button></section>`;
  },
  warm: ({ c }) => top('Önce ısın') + `<section><p>5 dakika yeter. Soğuk kasla ağırlığa girme.</p><ol><li>1 dakika yerinde yürü, dizleri yukarı çek.</li><li>Kollarını öne ve arkaya 15'er kez çevir.</li><li>10 kez ağırlıksız çömel.</li><li>10 kez kalçadan öne eğilip kalk.</li><li>İlk hareketi yarı ağırlıkla 10 tekrar yap.</li></ol><div class="box"><h3>Yalnız çalışıyorsan</h3><p>Plaka vidalarını her set öncesi kontrol et. Tükenene kadar değil, 1-2 tekrar gücün kalınca bırak. Keskin ağrı, göğüs ağrısı ya da baş dönmesinde hemen dur ve doktora görün.</p></div><button class="btn" data-a="begin" data-v="${c}">Isındım, başla</button></section>`,
  sum: ({ w, d }) => top('Eline sağlık') + `<div class="hero"><div class="two" style="grid-template-columns:repeat(3,minmax(0,1fr))">${[[w.min, 'dakika'], [w.e.reduce((a, x) => a + x.s.length, 0), 'set'], [nf(w.e.reduce((a, x) => a + x.s.reduce((b, s) => b + s.kg * s.r * (X[x.id]?.eq === 'db2' ? 2 : 1), 0), 0), 0), 'kg toplam']].map(([a, b]) => `<div><div class="num" style="font-size:46px">${a}</div><p class="mut sm">${b}</p></div>`).join('')}</div></div><section>${w.e.filter(x => x.s.length && X[x.id]).map(x => `<div class="box"><h3>${X[x.id].n}</h3><p>${x.s.map(s => (s.kg ? nf(s.kg) + ' kg × ' : '') + s.r).join(', ')}${X[x.id].time ? ' sn' : ''}</p></div>`).join('')}${w.pr ? `<div class="box" style="background:var(--yel);color:#101a44"><h3>${w.pr} yeni rekor</h3></div>` : ''}${d ? `<button class="btn b3" data-a="delw" data-v="${d.k}" data-w="${d.i}">Bu kaydı sil</button>` : '<p class="mut">Şimdi 20-40 g proteinli bir öğün iyi gider. Uyku da antrenman kadar önemli: 7-9 saat.</p><button class="btn" data-a="food">Beslenmeye geç</button>'}</section>`,
  menu: ({ i }) => { const m = menu(i), z = sum(m.flatMap(a => a[1])); return top(MENU[i].n) + `<section><p>${nf(z.k, 0)} kcal, ${nf(z.p, 0)} g protein, ${nf(z.c, 0)} g karbonhidrat, ${nf(z.f, 0)} g yağ</p></section>` + m.map(([o, L], j) => `<section><div class="row"><h3 class="gr">${o}</h3><button class="chip" data-a="madd" data-v="${i}" data-w="${j}">Güne ekle</button></div>${L.map(f => `<div class="row" style="justify-content:space-between"><span>${f.n}<br><span class="mut sm">${nf(f.q, 1)} × ${f.u}</span></span><span>${nf(f.k * f.q, 0)} kcal</span></div>`).join('')}</section>`).join('') + `<section><button class="btn" data-a="madd" data-v="${i}" data-w="all">Tüm günü ekle</button></section>`; },
  add: () => top('Yemek ekle') + `<section><input id="fs-o" placeholder="Ara: tavuk, yumurta, pilav" aria-label="Yemek ara" value="${esc(q)}"><div id="fl">${flist()}</div></section>
    <section><h3>Listede yok mu?</h3><p class="mut sm">Etiketteki bir porsiyonun değerlerini yaz, listene kaydolur.</p><form data-f="own" style="display:grid;gap:12px"><label>Adı<input id="on" required maxlength="40"></label><div class="two"><label>Kalori<input id="ok1" inputmode="decimal" required></label><label>Protein (g)<input id="op" inputmode="decimal"></label><label>Karbonhidrat (g)<input id="oc" inputmode="decimal"></label><label>Yağ (g)<input id="of" inputmode="decimal"></label></div><button class="btn">Kaydet ve ekle</button></form></section>`,
  setup({ first }) {
    const p = S.prof, o = (n, L) => `<select id="${n}-o">${L.map(([v, t]) => `<option value="${v}" ${String(p[n]) === String(v) ? 'selected' : ''}>${t}</option>`).join('')}</select>`;
    const f = (n, l) => `<label>${l}<input id="s-${n}" inputmode="decimal" value="${p[n] ? nf(p[n]) : ''}" required></label>`;
    return (first ? `<div class="hero"><h1>Demir Defteri</h1><p class="mut" style="margin-top:6px">Setini ve kendini bir kez yaz, program, ağırlık ve kalori hedefi ona göre çıksın.</p></div>` : top('Ayarlar')) + `<form data-f="setup"><section><h2>Sen</h2><div class="two">${f('kg', 'Kilo (kg)')}${f('cm', 'Boy (cm)')}${f('age', 'Yaş')}<label>Cinsiyet${o('sex', [['e', 'Erkek'], ['k', 'Kadın']])}</label></div>
    <label>Hedef${o('goal', [['kas', 'Kas yapmak'], ['yag', 'Yağ yakıp kası korumak'], ['kor', 'Kilomu koruyup güçlenmek']])}</label><label>Gün içinde hareketin${o('act', [[1.4, 'Çoğunlukla oturuyorum'], [1.55, 'Motorda, inip çıkıyorum'], [1.7, 'Bütün gün ayaktayım']])}</label><label>Seviye${o('lv', [['tec', 'Tecrübeliyim, sağlam program'], ['yeni', 'Yeni başlıyorum']])}</label><label>Haftada kaç antrenman${o('days', [[2, '2 gün'], [3, '3 gün'], [4, '4 gün'], [5, '5 gün (itme, çekme, bacak, üst, alt)'], [6, '6 gün']])}</label></section>
    <section><h2>Setin</h2><p class="mut sm">Aşağıdakiler örnek. Plakaların üstünde yazan kiloya göre adetlerini düzelt.</p><div class="two">${f('bar', 'Boş halter barı (kg)')}${f('db', 'Bir boş dambıl sapı (kg)')}</div>
    <div>${[1, 1.25, 2, 2.5, 3, 5, 10, 15, 20].map(w => `<div class="food"><span>${nf(w)} kg plaka: <b id="pl${w}">${p.pl[w] || 0}</b> adet</span><button type="button" class="sq" data-a="pl" data-v="${w}" data-w="-1" aria-label="${nf(w)} kg azalt">−</button><button type="button" class="sq" data-a="pl" data-v="${w}" data-w="1" aria-label="${nf(w)} kg artır">+</button></div>`).join('')}</div>
    <button class="btn">${first ? 'Programımı hazırla' : 'Kaydet'}</button></section></form>
    ${first ? '' : `<section><h2>Uygulama</h2>${NAT ? `<p id="ust">Sürüm ${esc(NAT.versionName())}</p><button class="btn b2" data-a="upd">Güncellemeyi denetle</button>` : `<p>Android uygulaması: <a href="${APK}" style="color:var(--act);font-weight:600">APK'yı indir</a></p>`}</section>`}
    <section><h2>Yedek</h2><p class="mut sm">Kayıtlarını başka telefona ya da APK'ya taşımak için kopyala, orada yapıştır.</p><button class="btn b2" data-a="bak">Yedeği kopyala</button><textarea id="bk-o" rows="3" placeholder="Yedeği buraya yapıştır" aria-label="Yedek metni"></textarea><button class="btn b2" data-a="res">Yedeği geri yükle</button></section>`;
  }
};
const allF = () => [...(S.prof.own || []), ...FOOD];
const low = s => s.toLocaleLowerCase('tr');
const flist = () => { const L = allF().map((f, i) => [f, i]).filter(([f]) => low(f.n).includes(low(q.trim()))); return L.map(([f, i]) => `<button class="row" style="width:100%;text-align:left;border-bottom:1px solid var(--line);padding:8px 0" data-a="fadd" data-v="${i}"><span class="gr"><b style="font-weight:600">${esc(f.n)}</b><br><span class="mut sm">${esc(f.u)}, ${nf(f.k, 0)} kcal, ${nf(f.p, 0)} g protein</span></span><span class="sq">+</span></button>`).join('') || '<p class="mut">Bulunamadı. Aşağıdan kendin ekleyebilirsin.</p>'; };

// küçük resimler ekrana yaklaşınca çizilir
const seen = new IntersectionObserver(L => L.forEach(e => { if (e.isIntersecting) { seen.unobserve(e.target); Motion.thumb(e.target, LK(e.target.dataset.th)); } }), { rootMargin: '300px' });
const thumbs = root => root.querySelectorAll('[data-th]').forEach(c => seen.observe(c));
function mount(root) {
  player?.stop(); player = null;
  const c = root.querySelector('[data-pl]');
  const cmb = c?.dataset.c && combo(c.dataset.c.split('.'));
  if (c) player = new Motion.Player(c, cmb || LK(c.dataset.pl), { fix: c.dataset.fix ? [-.62, -.06, .62, 1.9] : 0, onLabel: t => { const l = root.querySelector('#lab'); if (l) l.textContent = t; } });
  const mp = root.querySelector('[data-map]');
  if (mp) { const ms = muscles(mp.dataset.map); player = new Motion.Player(mp, { ...POSE, p: ms, s: [] }, { yaw: ms.includes('sirt') || ms.includes('arkabacak') ? 3.6 : .35, spin: .32, fix: [-.47, -.12, .47, 1.84] }); }
  requestAnimationFrame(() => thumbs(root));
}
function render() {
  $('#nav').innerHTML = TABS.map(([k, n, i]) => `<button data-a="tab" data-v="${k}" ${k === tab ? 'aria-current="page"' : ''}>${i}${n}</button>`).join('');
  $('#app').innerHTML = V[tab](); if (!ov) mount($('#app')); updB();
}
function open(v, o = {}, keep) {
  const y = keep ? $('.sheet')?.scrollTop : 0;
  ov = { v, ...o }; $('#ov').innerHTML = `<div class="sheet ${v === 'wo' || v === 'rd' ? 'work' : ''}" role="dialog" aria-modal="true"><div>${O[v](o)}</div></div>`;
  document.body.style.overflow = 'hidden'; $('.sheet').scrollTop = y || 0; mount($('#ov')); try { NAT?.keepOn(v === 'wo' || v === 'rd'); } catch {} bars();
}
function closeOv() { closeBs(); FP.stop(); try { NAT?.keepOn(false); } catch {} ov = null; bars(); $('#ov').innerHTML = ''; document.body.style.overflow = ''; render(); }
let tt; function toast(t, undo) { $('#toast').innerHTML = `<div class="toast"><span>${esc(t)}</span>${undo ? '<button>Geri al</button>' : '<span></span>'}</div>`; if (undo) $('#toast button').onclick = () => { undo(); $('#toast').innerHTML = ''; }; clearTimeout(tt); tt = setTimeout(() => $('#toast').innerHTML = '', undo ? 4500 : 2200); }

/* ---------- alttan açılan ---------- */
let bs = 0, bp = null;
function openBs(h) { closeBs(); bs = 1; $('#bs').innerHTML = `<div class="shade" data-a="cbs"></div><div class="bs" role="dialog" aria-modal="true"><button class="grab" data-a="cbs" aria-label="Kapat"></button>${h}</div>`; requestAnimationFrame(() => thumbs($('#bs'))); }
function closeBs() { bs = 0; $('#bs').innerHTML = ''; }

/* ---------- dinlenme ---------- */
let restEnd = 0, restTot = 0, au = null, rt = 0, resting = 0;
function beep() { if (NAT) return; try { navigator.vibrate?.([200, 100, 200]); } catch {} try { [0, .25, .5].forEach(o => { const s = au.createOscillator(), g = au.createGain(); s.frequency.value = 880; g.gain.value = .25; s.connect(g).connect(au.destination); s.start(au.currentTime + o); s.stop(au.currentTime + o + .15); }); } catch {} }
const natRest = () => { try { NAT?.rest(Math.max(0, Math.round(restEnd - Date.now()))); } catch {} };
function rest(sec, pr) {
  if (!NAT) try { au ||= new AudioContext(); au.resume(); } catch {}
  restTot = sec; restEnd = Date.now() + sec * 1000; resting = 1; clearInterval(rt); natRest();
  const it = act.e[act.i], j = cur(), s = it.s[Math.max(0, j)], e = X[it.id];
  $('#rest').innerHTML = `<div class="rest" id="rbx"><div class="rin"><h2>${pr ? 'Yeni rekor!' : 'Dinlen'}</h2><button class="ring" data-a="rmin" aria-label="Küçült"><svg viewBox="0 0 200 200" aria-hidden="true"><circle cx="100" cy="100" r="88"/><circle id="rc" cx="100" cy="100" r="88" pathLength="100"/></svg><span class="num" id="rs"></span></button>
  <div class="radj"><button data-a="rst" data-v="-15">−15 sn</button><button data-a="rst" data-v="15">+15 sn</button></div>
  <div class="rnx"><canvas data-th="${it.id}"></canvas><div><p class="sm">Sırada</p><h3>${e.n}</h3><p>${j + 1}. set${s.kg ? `, ${nf(s.kg)} kg` : ''}, ${rng(e, it.lo, it.hi)}</p></div></div>
  <button class="btn big drk" data-a="rst" data-v="0">Hazırım</button></div></div>`;
  requestAnimationFrame(() => thumbs($('#rest')));
  const f = () => { const ms = restEnd - Date.now(), q = Math.ceil(ms / 1000); if (q <= 0) { noRest(1); beep(); return; } $('#rs').textContent = Math.floor(q / 60) + ':' + pad(q % 60); $('#rc').style.strokeDasharray = Math.min(100, ms / 10 / restTot) + ' 100'; };
  f(); rt = setInterval(f, 250); bars();
}
const bars = () => { try { NAT?.bars(resting && !$('#rbx')?.classList.contains('mini') ? true : !!ov && !/^(wo|rd)$/.test(ov.v) && !ov.first && matchMedia('(prefers-color-scheme:light)').matches); } catch {} };
function noRest(end) { clearInterval(rt); resting = 0; $('#rest').innerHTML = ''; bars(); if (!end) try { NAT?.rest(0); } catch {} }

/* ---------- güncelleme (APK) ---------- */
let UPD = null, updMsg = '';
async function check(man) {
  if (!NAT) { if (man) openBs(`<h2>Android uygulaması</h2><p>Güncelleme butonu telefona kurduğun uygulamada çalışır. Bu sayfa kendiliğinden güncellenir.</p><a class="btn big" style="display:grid;place-items:center;text-decoration:none" href="${APK}">APK'yı indir</a>`); return; }
  if (man) toast('Denetleniyor');
  try {
    const q = await fetch('https://api.github.com/repos/eLMlfo/T-rk-e/releases/tags/demir-apk', { headers: { Accept: 'application/vnd.github+json' }, cache: 'no-store' });
    if (!q.ok) throw new Error(q.status);
    const d = await q.json(), vc = +((d.body || '').match(/vc=(\d+)/)?.[1] || 0), a = (d.assets || []).find(x => /\.apk$/i.test(x.name));
    UPD = a && vc > NAT.versionCode() ? { url: a.browser_download_url, vc } : null; updB();
    if (man) UPD ? A.inst() : toast(`En son sürümdesin (${NAT.versionName()})`);
  } catch { if (man) toast('Denetlenemedi, internetine bak'); }
}
function updB() { const b = $('#updb'); if (b) b.innerHTML = UPD ? `<button class="upd" data-a="inst"><span>${updMsg || 'Yeni sürüm hazır'}</span><b>${updMsg ? '' : 'Güncelle'}</b></button>` : ''; }
window.onUpdateProgress = p => { updMsg = p < 0 ? '' : p >= 100 ? 'İndi, açılan ekranda Güncelle de' : `İndiriliyor, %${p}`; updB(); const u = $('#ust'); if (u) u.textContent = updMsg || 'İndirilemedi, tekrar dene'; if (p < 0) toast('İndirilemedi, tekrar dene'); };
window.toastFromApp = m => toast(m);
addEventListener('appresume', () => { if (updMsg.startsWith('İndi,')) updMsg = ''; check(); });
window.onBack = () => { if (bs) closeBs(); else if (resting && !$('#rbx').classList.contains('mini')) A.rmin(); else if (ov?.v === 'rd') A.fend(); else if (ov && !ov.first) closeOv(); else if (!ov && tab !== 'bugun') A.tab('bugun'); else return false; return true; };

/* ---------- işlemler ---------- */
const mk = ([id, n, lo, hi, tq, ss]) => { const a = advise(id, lo, hi); return { id, lo, hi, tq: tq || '', ss: ss || 0, s: Array.from({ length: nsets(n) }, () => ({ kg: a.kg, r: a.r, ok: 0 })) }; };
const cur = () => { const it = act.e[act.i]; return act.j != null && it.s[act.j] ? act.j : it.s.findIndex(s => !s.ok); };
const wo = () => { saveA(); open('wo'); };
// setlerin yanında barın bir ucu
function barH(e, kg) {
  if (e.eq === 'bw') return '';
  const m = loads(e.eq).find(x => Math.abs(x.kg - kg) < .02);
  if (!m) return `<p class="plt">${plates(e, kg)}</p>`;
  return `<div class="pbar"><i class="slv"></i>${m.l.map(w => `<span style="height:${Math.min(58, 28 + w * 2.4)}px;background:${w >= 20 ? '#3f6bf0' : w >= 15 ? '#ffd23c' : w >= 10 ? '#23a566' : w >= 5 ? '#fff' : w >= 2.5 ? '#ff6a4d' : '#aab3d0'}">${nf(w)}</span>`).join('')}<i></i><p>${m.l.length ? 'Her uca tak' : 'Boş, plakasız'}</p></div>`;
}
const addFood = (L, msg) => { const d = D(fday), n = d.food.length, k = fday; d.food.push(...L.map(f => ({ n: f.n, u: f.u, k: f.k, p: f.p, c: f.c, f: f.f, q: f.q || 1 }))); saveD(k); toast(msg, () => { S.days[k].food.splice(n, L.length); saveD(k); render(); }); render(); };
function setVal(f, v) {
  const it = act.e[act.i], j = cur(), s = it.s[j]; s[f] = v;
  if (f === 'kg') { for (let x = j + 1; x < it.s.length; x++) if (!it.s[x].ok) it.s[x].kg = v; $('#plt').innerHTML = barH(X[it.id], v); }
  saveA();
}
const A = {
  tab(v) { tab = v; pick = null; history.replaceState(null, '', '#' + v); render(); scrollTo(0, 0); },
  ex(v) { if (ov?.v === 'ex' || !ov) open('ex', { id: v }); }, close: closeOv, min() { noRest(); closeOv(); },
  grp(v) { grp = v; render(); }, pick(v) { pick = v; render(); scrollTo(0, 0); }, setup() { open('setup'); },
  start(v) { open('warm', { c: v }); }, resume() { open('wo'); },
  begin(v) { act = { c: v, i: 0, j: null, wk: tec() ? week() : 0, t0: Date.now(), e: WO[v].e.map(mk) }; wo(); },
  drop() { const o = act; act = null; saveA(); render(); toast('Yarım antrenman silindi', () => { act = o; saveA(); render(); }); },
  prog() { open('prog'); }, cbs: closeBs, rmin() { $('#rbx').classList.toggle('mini'); bars(); },
  upd() { check(true); }, inst() { if (UPD && !updMsg) { NAT.installUpdate(UPD.url); } },
  how(v) { openBs(`<h2>${X[v].n}</h2><p class="mut">${EQ[X[v].eq]}. Asıl çalışan: ${X[v].p.map(m => MUS[m]).join(', ')}.</p><h3>Nasıl yapılır</h3><ol>${X[v].how.map(x => `<li>${x}</li>`).join('')}</ol><h3>Sık yapılan hata</h3><ul>${X[v].err.map(x => `<li>${x}</li>`).join('')}</ul>${X[v].alt.length ? `<h3>Yerine şunu yap</h3>${X[v].alt.filter(a => !act.e.some(x => x.id === a)).map(a => itemH(a, EQ[X[a].eq], '', 'swap')).join('')}` : ''}`); },
  list() { openBs(`<div class="row"><h2 class="gr">${WO[act.c].n}</h2><span class="mut">${Math.max(0, Math.round((Date.now() - act.t0) / 60000))} dk</span></div>${act.e.map((x, k) => `<button class="item" data-a="jump" data-v="${k}"><canvas data-th="${x.id}"></canvas><span><b>${X[x.id].n}</b><span class="mut sm">${x.s.filter(s => s.ok).length} / ${x.s.length} set</span></span>${x.s.every(s => s.ok) ? I.ok : ''}</button>`).join('')}<div class="two"><button class="btn b2" data-a="sadd">Set ekle</button><button class="btn b2" data-a="sdel">Set çıkar</button></div><button class="btn b3" data-a="fin">Antrenmanı burada bitir</button>`); },
  jump(v) { act.i = +v; act.j = null; closeBs(); wo(); }, sel(v) { act.j = +v; wo(); },
  next() { const n = act.e.findIndex((x, k) => k > act.i && x.s.some(s => !s.ok)); act.i = n < 0 ? act.e.findIndex(x => x.s.some(s => !s.ok)) : n; act.j = null; wo(); },
  stp(f, d) {
    const it = act.e[act.i], j = cur(), s = it.s[j], e = X[it.id]; let v;
    if (f === 'r') v = Math.max(0, (s.r || it.lo - +d) + +d * (e.time ? 5 : 1));
    else { const L = loads(e.eq).map(x => x.kg); v = +d > 0 ? L.find(x => x > s.kg + .01) ?? s.kg : L.filter(x => x < s.kg - .01).pop() ?? s.kg; if (v === s.kg) toast(+d > 0 ? 'Plakaların bu kadar' : 'En hafifi bu'); }
    setVal(f, v); $('#w-' + f).value = v ? nf(v) : ''; try { NAT?.buzz(12); } catch {}
  },
  done() {
    const it = act.e[act.i], j = cur(), s = it.s[j], e = X[it.id];
    if (!s.r) { $('#w-r').focus(); return toast(e.time ? 'Kaç saniye durduğunu yaz' : 'Kaç tekrar yaptığını yaz'); }
    if (e.eq !== 'bw' && !s.kg) { $('#w-kg').focus(); return toast('Kaç kilo kaldırdığını yaz'); }
    const re = s.ok, b = Math.max(best(it.id), ...it.s.filter((q, k) => q.ok && k !== j).map(e1)), had = lastOf(it.id);
    s.ok = 1; s.pr = had && s.kg && e1(s) > b + .01 ? 1 : 0; act.j = null; try { NAT?.buzz(s.pr ? 90 : 35); } catch {}
    if (re) return wo();
    const n = it.s[j + 1]; if (n && !n.ok && !n.r) n.r = s.r; if (n && !n.ok && !n.kg) n.kg = s.kg;
    const a = act.e[act.i + 1], z = act.e[act.i - 1];
    if (it.ss === 1 && a?.ss === 2 && a.s.some(q => !q.ok)) { act.i++; wo(); return toast('Dinlenmeden devam: ' + X[a.id].n); }
    if (it.ss === 2 && z?.ss === 1 && z.s.some(q => !q.ok)) act.i--;
    else if (it.s.every(q => q.ok)) { const U = x => x.s.some(q => !q.ok), k = act.e.findIndex((x, k) => k > act.i && U(x)), f = k > 0 ? k : act.e.findIndex(U); if (f >= 0) act.i = f; }
    const left = act.e.some(x => x.s.some(q => !q.ok)); wo(); if (left && cur() >= 0) rest(e.rest, s.pr);
  },
  sadd() { const it = act.e[act.i]; if (it.s.length < 10) it.s.push({ ...it.s.at(-1), ok: 0, pr: 0 }); act.j = null; closeBs(); wo(); },
  sdel() { const s = act.e[act.i].s; if (s.length > 1) s.pop(); act.j = null; closeBs(); wo(); },
  swap(v) { const o = act.e[act.i]; if (o.s.some(s => s.ok)) return toast('Bu harekette set yaptın, önce onu bitir'); act.e[act.i] = { ...mk(X[v].time !== X[o.id].time ? [v, 0, ...(X[v].time ? [30, 60] : [10, 15]), '', o.ss] : [v, 0, o.lo, o.hi, o.tq, o.ss]) }; const a = advise(v, act.e[act.i].lo, act.e[act.i].hi); act.e[act.i].s = o.s.map(() => ({ kg: a.kg, r: a.r, ok: 0 })); closeBs(); wo(); },
  fin() {
    noRest(); closeBs(); const e = act.e.map(x => ({ id: x.id, s: x.s.filter(s => s.ok).map(s => ({ kg: s.kg, r: s.r })) })).filter(x => x.s.length);
    if (!e.length) { act = null; saveA(); closeOv(); toast('Hiç set bitirmedin, kaydedilmedi'); return; }
    const w = { c: act.c, min: Math.max(1, Math.min(240, Math.round((Date.now() - act.t0) / 60000))), pr: act.e.filter(x => x.s.some(s => s.pr)).length, e }, k = key();
    D(k).wo = [...(D(k).wo || []), w]; saveD(k); S.prof.last = act.c; S.prof.cyc = (S.prof.cyc || 0) + 1; save('prof'); act = null; saveA(); pick = null; open('sum', { w });
  },
  bak() { const t = JSON.stringify(S); const ok = () => toast('Yedek kopyalandı'); if (NAT) { NAT.copy(t); ok(); } else navigator.clipboard.writeText(t).then(ok, () => { $('#bk-o').value = t; $('#bk-o').select(); toast('Kutudaki metni kopyala'); }); },
  res() {
    let o; try { o = JSON.parse($('#bk-o').value); } catch {}
    if (!o?.prof || typeof o.days !== 'object') return toast('Bu bir yedek metni değil');
    const old = copy(S); S = { prof: { ...copy(DEF), ...o.prof }, days: { ...S.days } };
    for (const k in o.days) if (/^\d{4}-\d\d-\d\d$/.test(k)) { const d = o.days[k]; S.days[k] = { food: [], water: 0, kg: 0, ...d, wo: (d.wo || []).map(w => ({ ...w, e: (w.e || []).filter(x => X[x.id]) })) }; saveD(k); }
    save('prof'); closeOv(); toast('Yedek yüklendi', () => { S = old; Object.keys(S.days).forEach(saveD); save('prof'); render(); });
  },
  food() { closeOv(); A.tab('beslenme'); }, hist(k, i) { open('sum', { w: S.days[k].wo[i], d: { k, i } }); },
  delw(k, i) { const [w] = S.days[k].wo.splice(i, 1); saveD(k); closeOv(); toast('Silindi', () => { S.days[k].wo.splice(i, 0, w); saveD(k); render(); }); },
  rst(v) { if (v === '0') noRest(); else { restEnd += v * 1000; restTot = Math.max(15, restTot + +v); natRest(); } },
  view() { const p = player; p.touched = 1; p.vi = ((p.vi || 0) + 1) % 4; p.yaw = [p.ex.yaw ?? .9, 0, 1.57, 3.14][p.vi]; p.paint(); },
  slow(v, w, b) { player.speed = player.speed === 1 ? .4 : 1; b.classList.toggle('on', player.speed !== 1); },
  fd(v) { const n = shift(fday, +v); if (n <= key()) { fday = n; render(); } },
  add() { q = ''; open('add'); }, fadd(v) { const f = allF()[v]; addFood([f], f.n + ' eklendi'); },
  fq(i, d) { const L = D(fday).food, f = L[i]; f.q = +(f.q + +d).toFixed(1); if (f.q <= 0) { const k = fday; f.q = .5; L.splice(i, 1); toast(f.n + ' silindi', () => { S.days[k].food.splice(i, 0, f); saveD(k); render(); }); } saveD(fday); render(); },
  wat(v) { const d = D(fday); d.water = Math.max(0, Math.min(30, (d.water || 0) + +v)); saveD(fday); render(); },
  menu(i) { open('menu', { i: +i }); },
  madd(i, j) { const m = menu(i); addFood(j === 'all' ? m.flatMap(a => a[1]) : m[j][1], j === 'all' ? 'Tüm gün eklendi' : m[j][0] + ' eklendi'); },
  pl(w, d) { const p = S.prof.pl; p[w] = Math.max(0, Math.min(40, (p[w] || 0) + +d)); $(`[id="pl${w}"]`).textContent = p[w]; if (S.prof.t) save('prof'); }
};
const FP = fightPage({ $, I, S: () => S, save, D, saveD, key, toast, open, close: closeOv, render, top, NAT, pad, stage, tools, bars, player: () => player, show(ex, yaw) { if (!player) return; player.ex = ex; player.t = .25; player.yaw = player.touched ? player.yaw : yaw ?? .8; player.cache = player.cache.fix ? { fix: player.cache.fix } : {}; } });
Object.assign(O, FP.O); Object.assign(A, FP.act);
document.addEventListener('click', e => { const b = e.target.closest('[data-a]'); if (b && !b.disabled) A[b.dataset.a](b.dataset.v, b.dataset.w, b); });
document.addEventListener('input', e => {
  const t = e.target;
  if (t.id === 'fs-o') { q = t.value; $('#fl').innerHTML = flist(); }
  if (t.dataset.i) setVal(t.dataset.i, t.dataset.i === 'r' ? Math.round(num(t.value)) : num(t.value));
});
document.addEventListener('change', e => { if (e.target.id === 'gex-o') { gex = e.target.value; e.target.blur(); render(); } });
document.addEventListener('submit', e => {
  e.preventDefault(); const f = e.target.dataset.f, g = i => num($('#' + i).value);
  if (f === 'kg') { const k = g('kg-in'); if (k < 30 || k > 300) return toast('Kiloyu kontrol et'); D(key()).kg = k; saveD(key()); render(); toast('Kaydedildi'); }
  if (f === 'own') { const o = { n: $('#on').value.trim(), u: '1 porsiyon', k: g('ok1'), p: g('op'), c: g('oc'), f: g('of') }; if (!o.n || !o.k) return; S.prof.own = [o, ...(S.prof.own || [])]; save('prof'); addFood([o], o.n + ' eklendi'); open('add'); }
  if (f === 'setup') {
    const p = S.prof, v = { kg: g('s-kg'), cm: g('s-cm'), age: g('s-age') };
    const bad = v.kg < 35 || v.kg > 300 ? 'Kiloyu' : v.cm < 120 || v.cm > 230 ? 'Boyu cm olarak' : v.age < 18 || v.age > 90 ? 'Yaşı (18 ve üstü)' : '';
    if (bad) return toast(bad + ' kontrol et');
    if (v.kg !== p.kg) { D(key()).kg = v.kg; saveD(key()); }
    Object.assign(p, v, { bar: g('s-bar'), db: g('s-db'), sex: $('#sex-o').value, goal: $('#goal-o').value, act: +$('#act-o').value, lv: $('#lv-o').value, days: +$('#days-o').value });
    pick = null; save('prof'); closeOv(); scrollTo(0, 0); toast('Kaydedildi');
  }
});
document.addEventListener('keydown', e => { if (e.key === 'Escape') window.onBack(); });
addEventListener('hashchange', () => { const h = location.hash.slice(1); if (V[h] && h !== tab) { tab = h; render(); } });
addEventListener('resize', () => thumbs(document));

/* ---------- açılış ---------- */
const hot = window.claude?.hot;
function boot(d) {
  const h = location.hash.slice(1); tab = d?.tab && V[d.tab] ? d.tab : V[h] ? h : 'bugun';
  render();
  if (!S.prof.t) { open('setup', { first: 1 }); (d?.f || []).forEach(([i, v]) => { const e = document.getElementById(i); if (e) e.value = v; }); }
  else if (d?.wo && act) open('wo');
  sync(); check();
}
hot?.snapshot?.(() => ({ tab, wo: ov?.v === 'wo', f: ov?.v === 'setup' ? [...document.querySelectorAll('.sheet input,.sheet select')].map(e => [e.id, e.value]) : [] }));
hot?.ready ? hot.ready(boot) : boot(hot?.data);
}
