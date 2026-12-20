// Ekip Kurye sunucusu (Cloudflare Worker + D1 + KV).
// Ekip kodu (X-Team başlığı) hem kimlik hem anahtar görevi görür.

const SCHEMA = [
  `CREATE TABLE IF NOT EXISTS teams (code TEXT PRIMARY KEY, name TEXT, created INTEGER)`,
  `CREATE TABLE IF NOT EXISTS couriers (id INTEGER PRIMARY KEY AUTOINCREMENT, team TEXT, name TEXT, phone TEXT, color TEXT,
     lat REAL, lng REAL, acc REAL, speed REAL, loc_at INTEGER, active INTEGER DEFAULT 0, device TEXT, created INTEGER)`,
  `CREATE TABLE IF NOT EXISTS packages (id INTEGER PRIMARY KEY AUTOINCREMENT, team TEXT, owner_id INTEGER, carrier_id INTEGER,
     customer TEXT, address TEXT, phone TEXT, note TEXT, photo TEXT, state TEXT, created INTEGER, updated INTEGER, created_by INTEGER)`,
  `CREATE TABLE IF NOT EXISTS queue (id INTEGER PRIMARY KEY AUTOINCREMENT, team TEXT, courier_id INTEGER, state TEXT,
     created INTEGER, done_by INTEGER, done_at INTEGER)`,
  `CREATE TABLE IF NOT EXISTS events (id INTEGER PRIMARY KEY AUTOINCREMENT, team TEXT, type TEXT, from_id INTEGER,
     target_id INTEGER, text TEXT, created INTEGER)`,
  `CREATE INDEX IF NOT EXISTS ix_c ON couriers(team)`,
  `CREATE INDEX IF NOT EXISTS ix_p ON packages(team)`,
  `CREATE INDEX IF NOT EXISTS ix_q ON queue(team)`,
  `CREATE INDEX IF NOT EXISTS ix_e ON events(team, id)`,
];

const COLORS = ['#FF5A36', '#2E86DE', '#10AC84', '#F39C12', '#8E44AD', '#E84393', '#00A8A8', '#6C5CE7', '#D35400', '#27AE60'];
const HOUR = 3600e3;

const cors = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET,POST,PUT,DELETE,OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type,X-Team',
  'Access-Control-Max-Age': '86400',
};
const json = (d, s = 200) => new Response(JSON.stringify(d), { status: s, headers: { 'Content-Type': 'application/json; charset=utf-8', ...cors } });
const err = (m, s = 400) => json({ error: m }, s);
const clean = (v, n = 200) => (v == null ? '' : String(v)).trim().slice(0, n);

let ready = false;
async function init(env) {
  if (ready) return;
  await env.DB.batch(SCHEMA.map((q) => env.DB.prepare(q)));
  try { await env.DB.prepare('ALTER TABLE packages ADD COLUMN grp TEXT').run(); } catch (e) { /* zaten var */ }
  try { await env.DB.prepare('ALTER TABLE packages ADD COLUMN pool INTEGER').run(); } catch (e) { /* zaten var */ }
  try { await env.DB.prepare('ALTER TABLE events ADD COLUMN ref INTEGER').run(); } catch (e) { /* zaten var */ }
  for (const col of ['extra TEXT', 'lat REAL', 'lng REAL', 'photo2 TEXT']) {
    try { await env.DB.prepare('ALTER TABLE packages ADD COLUMN ' + col).run(); } catch (e) { /* zaten var */ }
  }
  try { await env.DB.prepare('ALTER TABLE couriers ADD COLUMN stat TEXT').run(); } catch (e) { /* zaten var */ }
  try { await env.DB.prepare('ALTER TABLE couriers ADD COLUMN stat_at INTEGER').run(); } catch (e) { /* zaten var */ }
  await env.DB.prepare('CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, team TEXT, from_id INTEGER, to_id INTEGER, kind TEXT, text TEXT, ref INTEGER, created INTEGER)').run();
  await env.DB.prepare('CREATE TABLE IF NOT EXISTS pools (id INTEGER PRIMARY KEY AUTOINCREMENT, team TEXT, name TEXT, members TEXT, idx INTEGER, created INTEGER)').run();
  ready = true;
}

const b64url = (s) => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4)), (c) => c.charCodeAt(0));
async function verifyGithubOidc(jwt) {
  const [h, pl, sig] = jwt.split('.');
  const head = JSON.parse(new TextDecoder().decode(b64url(h)));
  const claims = JSON.parse(new TextDecoder().decode(b64url(pl)));
  if (head.alg !== 'RS256') throw new Error('alg');
  if (claims.iss !== 'https://token.actions.githubusercontent.com') throw new Error('iss');
  const now = Date.now() / 1000;
  if (!(claims.exp > now) || (claims.nbf && claims.nbf > now + 60)) throw new Error('exp');
  const jwks = await fetch('https://token.actions.githubusercontent.com/.well-known/jwks').then((r) => r.json());
  const jwk = jwks.keys.find((k) => k.kid === head.kid);
  if (!jwk) throw new Error('kid');
  const key = await crypto.subtle.importKey('jwk', { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: 'RS256', ext: true },
    { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
  const ok = await crypto.subtle.verify('RSASSA-PKCS1-v1_5', key, b64url(sig), new TextEncoder().encode(h + '.' + pl));
  if (!ok) throw new Error('sig');
  return claims;
}

function iyelik(name) { // Tolga'nın, Umut'un, Salih'in
  const n = String(name || '').trim().split(/\s+/)[0];
  if (!n) return '';
  const low = n.toLocaleLowerCase('tr');
  const vs = low.match(/[aeıioöuü]/g); const v = vs ? vs[vs.length - 1] : 'e';
  const h = { a: 'ı', ı: 'ı', o: 'u', u: 'u', e: 'i', i: 'i', ö: 'ü', ü: 'ü' }[v];
  return n + "'" + (/[aeıioöuü]$/.test(low) ? 'n' : '') + h + 'n';
}

// Ortak hesap: paketi kime verelim? Mesaide + boşta olan, sonra bugün bu hesaptan en az paket atan, sonra sıra.
async function pickCarrier(env, T, pool, exclude) {
  const now = Date.now();
  let mem = [];
  try { mem = JSON.parse(pool.members || '[]').map(Number); } catch (e) {}
  const cs = (await env.DB.prepare('SELECT id,active,loc_at FROM couriers WHERE team=?').bind(T).all()).results;
  const busy = (await env.DB.prepare(`SELECT carrier_id AS id, COUNT(*) AS n FROM packages WHERE team=? AND state!='teslim' GROUP BY carrier_id`).bind(T).all()).results;
  const today = (await env.DB.prepare(`SELECT carrier_id AS id, COUNT(*) AS n FROM packages WHERE team=? AND pool=? AND created>? GROUP BY carrier_id`).bind(T, pool.id, now - 14 * HOUR).all()).results;
  const n = mem.length;
  const list = mem.map((id, i) => {
    const c = cs.find((x) => x.id === id);
    if (!c || exclude.includes(id)) return null;
    const live = c.active && c.loc_at && now - c.loc_at < 10 * 60e3 ? 0 : 1;
    return { id, i, k: [live, (busy.find((x) => x.id === id) || {}).n || 0, (today.find((x) => x.id === id) || {}).n || 0, (i - (pool.idx || 0) + n) % n] };
  }).filter(Boolean);
  if (!list.length) return null;
  list.sort((a, b) => { for (let j = 0; j < 4; j++) if (a.k[j] !== b.k[j]) return a.k[j] - b.k[j]; return 0; });
  await env.DB.prepare('UPDATE pools SET idx=? WHERE id=?').bind((list[0].i + 1) % n, pool.id).run();
  return list[0].id;
}

// Adres → konum (OpenStreetMap Nominatim, ücretsiz). Düzeltilen konumlar kalıcı hatırlanır.
const geoNorm = (s) => String(s || '').toLocaleLowerCase('tr').replace(/[^a-z0-9çğıöşü]+/g, ' ').trim();
function geoParts(addr) {
  let a = String(addr || '').replace(/\s+/g, ' ');
  a = a.replace(/\b(kat|daire|apt\.?\s*no|apt|blok|şirket|d)\s*[:.]?\s*[\w./-]*/gi, ' ').replace(/\s+/g, ' ').trim();
  const no = (String(addr).match(/\bno\s*[:.]?\s*(\d+[a-z]?)/i) || [])[1] || '';
  const sm = a.match(/(\d+\s*\.?\s*(sokak|sk|sok|cadde|cad|cd|bulvar|blv)\.?)|([a-zçğıöşüA-ZÇĞİÖŞÜ]+\s+(caddesi|cad\.?|cd\.?|sokağı|sokak|sk\.?|bulvarı|blv\.?))/i);
  const st = sm ? sm[0] : '';
  const street = st.replace(/\bsk\b\.?|\bsok\b\.?/i, 'Sokak').replace(/\bcd\b\.?|\bcad\b\.?/i, 'Caddesi').replace(/\bblv\b\.?/i, 'Bulvarı').replace(/(\d+)\s*\.?\s*Sokak/i, '$1. Sokak').trim();
  let mah = (a.match(/([a-zçğıöşüA-ZÇĞİÖŞÜ]+(\s+[a-zçğıöşüA-ZÇĞİÖŞÜ]+)?)\s+(mahallesi|mah\.?|mh\.?)/i) || [])[1] || '';
  if (!mah && sm && sm.index > 0) { // "Yukarı Hisar Şelale Cd." / "Kavaklı Antalya 6531. Sokak" → sokaktan önceki kelimeler mahalledir
    const pre = a.slice(0, sm.index).replace(/\b(antalya|manavgat|türkiye)\b/gi, ' ').replace(/[,.]/g, ' ').replace(/\s+/g, ' ').trim();
    if (pre && pre.split(' ').length <= 3) mah = pre;
  }
  return { street, no, mah: mah.replace(/\b(antalya|manavgat)\b/gi, '').trim() };
}
// Sonucun gerçekten o mahallede olduğunu doğrula (yanlış yere işaret koymamak için)
function inMah(d, mah) {
  if (!mah) return true;
  const hay = geoNorm(JSON.stringify(d.address || {}) + ' ' + (d.display_name || '')).replace(/\s/g, '');
  const m = geoNorm(mah).replace(/\s/g, '');
  return hay.includes(m) || hay.includes(m.replace(/ı/g, 'i'));
}
async function geocode(env, addr) {
  const p = geoParts(addr);
  const key = geoNorm([p.mah, p.street, p.no].join(' ')) || geoNorm(addr).slice(0, 80);
  const fix = await env.FOTO.get('geo:fix:' + key, 'json');
  if (fix) return { ...fix, level: 'kesin', key };
  const cached = await env.FOTO.get('geo:' + key, 'json');
  if (cached) return { ...cached, key };
  const base = 'https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=3&countrycodes=tr&viewbox=31.20,36.95,31.70,36.62&bounded=1&accept-language=tr';
  const tries = [];
  if (p.street && p.mah) tries.push(['sokak', `&q=${encodeURIComponent((p.no ? p.no + ' ' : '') + p.street + ', ' + p.mah + ', Manavgat')}`, true]);
  if (p.street && p.mah) tries.push(['sokak', `&q=${encodeURIComponent(p.street + ', ' + p.mah + ', Manavgat')}`, true]);
  if (p.street && !p.mah) tries.push(['sokak', `&street=${encodeURIComponent((p.no ? p.no + ' ' : '') + p.street)}&city=Manavgat&state=Antalya`, false]);
  if (p.mah) tries.push(['mahalle', `&q=${encodeURIComponent(p.mah + ', Manavgat, Antalya')}`, true]);
  for (const [level, qs, check] of tries) {
    try {
      const r = await fetch(base + qs, { headers: { 'User-Agent': 'EkipKurye/1.0 (github.com/eLMlfo/T-rk-e)' } });
      const list = await r.json();
      const d = (list || []).find((x) => !check || inMah(x, p.mah));
      if (d) {
        const out = { lat: +d.lat, lng: +d.lon, level };
        await env.FOTO.put('geo:' + key, JSON.stringify(out), { expirationTtl: 30 * 86400 });
        return { ...out, key };
      }
    } catch (e) {}
  }
  return { lat: null, lng: null, level: 'bulunamadı', key };
}
// Google Haritalar paylaşım linkinden kesin konum (Fiyuu → Haritada Aç → Paylaş)
async function resolveMapLink(u) {
  const pick = (s) => {
    s = decodeURIComponent(String(s || ''));
    let m = s.match(/!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)/) || s.match(/[?&](?:q|ll|query|destination|daddr|center)=(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)/) || s.match(/@(-?\d+\.\d+),(-?\d+\.\d+)/) || s.match(/\b(3[5-8]\.\d{4,}),\s*(3[0-3]\.\d{4,})\b/);
    return m ? { lat: +m[1], lng: +m[2] } : null;
  };
  let url = String(u || '').trim();
  let got = pick(url);
  for (let i = 0; i < 6 && !got; i++) {
    if (!/^https:\/\/([\w-]+\.)*(google\.[a-z.]+|goo\.gl|app\.goo\.gl)\//i.test(url)) break;
    const r = await fetch(url, { redirect: 'manual', headers: { 'User-Agent': 'Mozilla/5.0' } });
    const loc = r.headers.get('location');
    if (loc) { url = new URL(loc, url).toString(); got = pick(url); continue; }
    const html = (await r.text()).slice(0, 200000);
    got = pick(html);
    break;
  }
  return got;
}

function newCode() {
  const a = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  const b = crypto.getRandomValues(new Uint8Array(8));
  return Array.from(b, (x) => a[x % a.length]).join('');
}

async function event(env, team, type, from, target, text, ref) {
  await env.DB.prepare('INSERT INTO events (team,type,from_id,target_id,text,created,ref) VALUES (?,?,?,?,?,?,?)')
    .bind(team, type, from || null, target || null, text, Date.now(), ref || null).run();
}
// Kodlar sadece alıcısına görünür
const maskEv = (list, me) => list.map((e) => (e.type === 'code' && e.target_id !== me ? { ...e, text: e.text.replace(/: \S+$/, '') } : e));

// Ekran görüntüsünden gelen ek bilgiler (ön/arka yüz), konum, ikinci fotoğraf, ortak hesap
async function savePkgExtra(env, T, body, grp, id) {
  const sets = [], vals = [];
  if (body.extra !== undefined) { sets.push('extra=?'); vals.push(clean(typeof body.extra === 'string' ? body.extra : JSON.stringify(body.extra), 3000)); }
  if (body.lat !== undefined && body.lng !== undefined) { sets.push('lat=?', 'lng=?'); vals.push(isFinite(+body.lat) && body.lat !== null ? +body.lat : null, isFinite(+body.lng) && body.lng !== null ? +body.lng : null); }
  if (body.pool !== undefined && grp) { sets.push('pool=?'); vals.push(+body.pool || null); }
  for (const [k, col] of [['photo', 'photo'], ['photo2', 'photo2']]) {
    if (!body[k] || (k === 'photo' && grp)) continue;
    const b64 = String(body[k]).replace(/^data:image\/\w+;base64,/, '');
    if (b64.length > 2_000_000) continue;
    const key = T + '-' + crypto.randomUUID();
    await env.FOTO.put(key, Uint8Array.from(atob(b64), (ch) => ch.charCodeAt(0)), { expirationTtl: 36 * 3600 });
    sets.push(col + '=?'); vals.push(key);
  }
  if (!sets.length) return;
  if (grp) await env.DB.prepare(`UPDATE packages SET ${sets.join(',')} WHERE team=? AND grp=?`).bind(...vals, T, grp).run();
  else await env.DB.prepare(`UPDATE packages SET ${sets.join(',')} WHERE team=? AND id=?`).bind(...vals, T, id).run();
}

async function nameOf(env, team, id) {
  if (!id) return '';
  const r = await env.DB.prepare('SELECT name FROM couriers WHERE id=? AND team=?').bind(id, team).first();
  return r ? r.name : '';
}

async function cleanup(env, team) {
  const now = Date.now();
  const old = await env.DB.prepare(`SELECT id, photo FROM packages WHERE team=? AND state='teslim' AND updated < ?`)
    .bind(team, now - 12 * HOUR).all();
  for (const p of old.results) if (p.photo) await env.FOTO.delete(p.photo);
  await env.DB.batch([
    env.DB.prepare(`DELETE FROM packages WHERE team=? AND state='teslim' AND updated < ?`).bind(team, now - 12 * HOUR),
    env.DB.prepare(`DELETE FROM packages WHERE team=? AND created < ?`).bind(team, now - 48 * HOUR),
    env.DB.prepare(`DELETE FROM queue WHERE team=? AND created < ?`).bind(team, now - 12 * HOUR),
    env.DB.prepare(`DELETE FROM events WHERE team=? AND created < ?`).bind(team, now - 48 * HOUR),
    env.DB.prepare(`DELETE FROM messages WHERE team=? AND created < ?`).bind(team, now - 48 * HOUR),
    env.DB.prepare(`UPDATE messages SET text='••••' WHERE team=? AND kind='code' AND created < ?`).bind(team, now - 10 * 60e3),
  ]);
}

export default {
  async fetch(req, env) {
    if (req.method === 'OPTIONS') return new Response(null, { headers: cors });
    const url = new URL(req.url);
    const p = url.pathname.replace(/\/+$/, '');
    if (p === '' || p === '/') return new Response('Ekip Kurye sunucusu çalışıyor', { headers: cors });
    try {
      await init(env);
      return await route(req, env, url, p);
    } catch (e) {
      return err('Sunucu hatası: ' + e.message, 500);
    }
  },
};

async function route(req, env, url, p) {
  const m = req.method;
  const body = m === 'POST' || m === 'PUT' ? await req.json().catch(() => ({})) : {};
  const now = Date.now();

  // APK imza anahtarı: sadece bu deponun "ekip" dalındaki GitHub Actions derlemesine verilir (OIDC ile doğrulanır)
  // İlk derlemede anahtar yoksa derleme kendisi üretip buraya bir kez yükler; sonra hep aynısı kullanılır.
  if (p === '/ci/keystore' && (m === 'POST' || m === 'PUT')) {
    const tok = (req.headers.get('Authorization') || '').replace(/^Bearer\s+/i, '');
    const claims = await verifyGithubOidc(tok).catch(() => null);
    if (!claims || claims.aud !== 'ekip-kurye' || String(claims.repository).toLowerCase() !== 'elmlfo/t-rk-e' || claims.ref !== 'refs/heads/ekip')
      return err('Yetkisiz', 401);
    const ks = await env.FOTO.get('ci:keystore'), pass = await env.FOTO.get('ci:keypass');
    if (m === 'PUT') {
      if (ks) return err('Anahtar zaten var', 409);
      if (!body.keystore || !body.pass) return err('Eksik');
      await env.FOTO.put('ci:keystore', String(body.keystore));
      await env.FOTO.put('ci:keypass', String(body.pass));
      return json({ ok: true });
    }
    if (!ks || !pass) return json({ missing: true }, 404);
    return json({ keystore: ks, pass });
  }

  // Yeni ekip oluştur
  if (p === '/api/team' && m === 'POST') {
    const name = clean(body.name, 60) || 'Ekibimiz';
    let code;
    for (let i = 0; i < 5; i++) {
      code = newCode();
      if (!(await env.DB.prepare('SELECT 1 FROM teams WHERE code=?').bind(code).first())) break;
    }
    await env.DB.prepare('INSERT INTO teams (code,name,created) VALUES (?,?,?)').bind(code, name, now).run();
    return json({ code, name });
  }

  // Fotoğraf (ekip kodu sorgu parametresinde, <img> için)
  let mm = p.match(/^\/api\/photo\/([\w-]+)$/);
  if (mm && m === 'GET') {
    const t = clean(url.searchParams.get('t'), 12).toUpperCase();
    if (!mm[1].startsWith(t + '-')) return err('Yok', 404);
    const v = await env.FOTO.get(mm[1], 'arrayBuffer');
    if (!v) return err('Fotoğraf silinmiş', 404);
    return new Response(v, { headers: { 'Content-Type': 'image/jpeg', 'Cache-Control': 'private, max-age=86400', ...cors } });
  }

  // Buradan sonrası ekip kodu ister
  const code = clean(req.headers.get('X-Team') || url.searchParams.get('t'), 12).toUpperCase();
  const team = code && (await env.DB.prepare('SELECT code,name FROM teams WHERE code=?').bind(code).first());
  if (!team) return err('Ekip kodu yanlış', 403);
  const T = team.code;

  if (p === '/api/team' && m === 'GET') {
    const c = await env.DB.prepare('SELECT id,name,phone,color FROM couriers WHERE team=? ORDER BY id').bind(T).all();
    return json({ team, couriers: c.results });
  }
  if (p === '/api/team' && m === 'PUT') {
    const name = clean(body.name, 60);
    if (name) await env.DB.prepare('UPDATE teams SET name=? WHERE code=?').bind(name, T).run();
    return json({ ok: true });
  }

  // Tüm durum (uygulama açıkken birkaç saniyede bir)
  if (p === '/api/state' && m === 'GET') {
    if (Math.random() < 0.05) await cleanup(env, T);
    const since = parseInt(url.searchParams.get('since') || '0', 10) || 0;
    const [c, pk, q, ev] = await env.DB.batch([
      env.DB.prepare('SELECT id,name,phone,color,lat,lng,acc,speed,loc_at,active,stat,stat_at FROM couriers WHERE team=? ORDER BY id').bind(T),
      env.DB.prepare(`SELECT * FROM packages WHERE team=? AND (state!='teslim' OR updated > ?) ORDER BY id DESC`).bind(T, now - 12 * HOUR),
      env.DB.prepare(`SELECT * FROM queue WHERE team=? AND (state='bekliyor' OR done_at > ?) ORDER BY id`).bind(T, now - 2 * HOUR),
      since
        ? env.DB.prepare('SELECT * FROM events WHERE team=? AND id>? ORDER BY id LIMIT 50').bind(T, since)
        : env.DB.prepare('SELECT * FROM events WHERE team=? ORDER BY id DESC LIMIT 1').bind(T),
    ]);
    const pools = (await env.DB.prepare('SELECT * FROM pools WHERE team=? ORDER BY id').bind(T).all()).results;
    const me = parseInt(url.searchParams.get('me') || '0', 10) || 0;
    const msgs = me ? (await env.DB.prepare('SELECT * FROM messages WHERE team=? AND created>? AND (to_id IS NULL OR to_id=? OR from_id=?) ORDER BY id DESC LIMIT 150').bind(T, now - 36 * HOUR, me, me).all()).results.reverse() : [];
    for (const x of msgs) if (x.kind === 'code' && now - x.created > 10 * 60e3) x.text = '••••';
    return json({ team, now, pools, messages: msgs, couriers: c.results, packages: pk.results, queue: q.results, events: since ? maskEv(ev.results, me) : [], last: ev.results.length ? ev.results[ev.results.length - 1].id : since });
  }

  // Bildirimler (telefondaki arka plan servisi okur)
  if (p === '/api/events' && m === 'GET') {
    const since = parseInt(url.searchParams.get('since') || '0', 10) || 0;
    if (!since) {
      const r = await env.DB.prepare('SELECT MAX(id) AS id FROM events WHERE team=?').bind(T).first();
      return json({ events: [], last: (r && r.id) || 0 });
    }
    const ev = await env.DB.prepare('SELECT * FROM events WHERE team=? AND id>? ORDER BY id LIMIT 30').bind(T, since).all();
    const last = ev.results.length ? ev.results[ev.results.length - 1].id : since;
    return json({ events: maskEv(ev.results, parseInt(url.searchParams.get('me') || '0', 10) || 0), last });
  }

  // Kuryeler
  if (p === '/api/couriers' && m === 'POST') {
    const name = clean(body.name, 40);
    if (!name) return err('İsim gerekli');
    const n = await env.DB.prepare('SELECT COUNT(*) AS n FROM couriers WHERE team=?').bind(T).first();
    if (n.n >= 30) return err('En fazla 30 kurye');
    const color = clean(body.color, 9) || COLORS[n.n % COLORS.length];
    const r = await env.DB.prepare('INSERT INTO couriers (team,name,phone,color,created) VALUES (?,?,?,?,?)')
      .bind(T, name, clean(body.phone, 20), color, now).run();
    return json({ id: r.meta.last_row_id });
  }
  mm = p.match(/^\/api\/couriers\/(\d+)$/);
  if (mm && m === 'PUT') {
    const id = +mm[1];
    const cur = await env.DB.prepare('SELECT * FROM couriers WHERE id=? AND team=?').bind(id, T).first();
    if (!cur) return err('Kurye yok', 404);
    await env.DB.prepare('UPDATE couriers SET name=?, phone=?, color=? WHERE id=?')
      .bind(clean(body.name ?? cur.name, 40) || cur.name, clean(body.phone ?? cur.phone, 20), clean(body.color ?? cur.color, 9), id).run();
    return json({ ok: true });
  }
  if (mm && m === 'DELETE') {
    await env.DB.prepare('DELETE FROM couriers WHERE id=? AND team=?').bind(+mm[1], T).run();
    return json({ ok: true });
  }

  // Konum
  if (p === '/api/loc' && m === 'POST') {
    const id = +body.courier;
    if (!id) return err('Kurye seçilmedi');
    if (body.active === false || body.active === 0) {
      await env.DB.prepare('UPDATE couriers SET active=0 WHERE id=? AND team=?').bind(id, T).run();
      return json({ ok: true });
    }
    const lat = +body.lat, lng = +body.lng;
    if (!isFinite(lat) || !isFinite(lng)) return err('Konum yok');
    await env.DB.prepare('UPDATE couriers SET lat=?,lng=?,acc=?,speed=?,loc_at=?,active=1,device=? WHERE id=? AND team=?')
      .bind(lat, lng, +body.acc || null, +body.speed || null, now, clean(body.device, 40), id, T).run();
    return json({ ok: true });
  }

  // Paketler
  if (p === '/api/packages' && m === 'POST') {
    const owner = +body.owner || null, by = +body.by || null;
    let carrier = +body.carrier || null;
    const count = Math.max(1, Math.min(3, +body.count || 1));
    const poolId = +body.pool || null;
    let poolRow = null;
    if (poolId) {
      poolRow = await env.DB.prepare('SELECT * FROM pools WHERE id=? AND team=?').bind(poolId, T).first();
      if (!poolRow) return err('Ortak hesap yok');
      if (!carrier) carrier = await pickCarrier(env, T, poolRow, []);
    }
    const grp = clean(body.grp, 40) || crypto.randomUUID().slice(0, 12);
    let photo = null;
    if (body.photo) {
      const b64 = String(body.photo).replace(/^data:image\/\w+;base64,/, '');
      if (b64.length > 2_000_000) return err('Fotoğraf çok büyük');
      const bin = Uint8Array.from(atob(b64), (ch) => ch.charCodeAt(0));
      photo = T + '-' + crypto.randomUUID();
      await env.FOTO.put(photo, bin, { expirationTtl: 36 * 3600 });
    }
    if (body.grp) {
      const n = await env.DB.prepare('SELECT COUNT(*) AS n FROM packages WHERE team=? AND grp=?').bind(T, grp).first();
      if (n.n + count > 3) return err('En fazla 3 paket');
    }
    const ins = [];
    for (let i = 0; i < count; i++) ins.push(env.DB.prepare(`INSERT INTO packages (team,owner_id,carrier_id,customer,address,phone,note,photo,state,created,updated,created_by,grp)
      VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)`).bind(T, owner, carrier, clean(body.customer, 80), clean(body.address, 300),
      clean(body.phone, 20), clean(body.note, 300), i ? null : photo, body.state === 'yolda' ? 'yolda' : 'alindi', now, now, by, grp));
    const res = await env.DB.batch(ins);
    await savePkgExtra(env, T, body, grp);
    if (carrier && owner && carrier !== owner) {
      const cn = await nameOf(env, T, carrier), on = await nameOf(env, T, owner);
      await event(env, T, 'pkg', carrier, owner, body.grp ? `${cn} senin 1 paketini daha aldı 📦` : `${cn}, ${count === 1 ? 'senin paketini' : 'senin ' + count + ' paketini'} götürüyor 🛵`);
    } else if (carrier && by && carrier !== by) {
      await event(env, T, 'pkg', by, carrier, `${await nameOf(env, T, by)} sana paket verdi: ${clean(body.customer, 40) || 'müşteri'}`);
    }
    if (poolRow && carrier && carrier !== by) await event(env, T, 'pkg', by, carrier, `📥 ${poolRow.name}: paket sende! ${clean(body.customer, 30)} ${clean(body.address, 60)}`.trim());
    return json({ id: res[0].meta.last_row_id, grp, carrier });
  }
  mm = p.match(/^\/api\/packages\/(\d+)$/);
  if (mm && m === 'PUT') {
    const id = +mm[1];
    const cur = await env.DB.prepare('SELECT * FROM packages WHERE id=? AND team=?').bind(id, T).first();
    if (!cur) return err('Paket yok', 404);
    const st = ['alindi', 'yolda', 'teslim'].includes(body.state) ? body.state : cur.state;
    const carrier = body.carrier !== undefined ? +body.carrier || null : cur.carrier_id;
    const owner = body.owner !== undefined ? +body.owner || null : cur.owner_id;
    await env.DB.prepare(`UPDATE packages SET state=?, carrier_id=?, owner_id=?, customer=?, address=?, phone=?, note=?, updated=? WHERE id=?`)
      .bind(st, carrier, owner, clean(body.customer ?? cur.customer, 80), clean(body.address ?? cur.address, 300),
        clean(body.phone ?? cur.phone, 20), clean(body.note ?? cur.note, 300), now, id).run();
    await savePkgExtra(env, T, body, null, id);
    const by = +body.by || carrier;
    if (st === 'teslim' && cur.state !== 'teslim' && owner && owner !== by) {
      let prog = '';
      if (cur.grp) {
        const g = await env.DB.prepare(`SELECT COUNT(*) AS n, SUM(state='teslim') AS d FROM packages WHERE team=? AND grp=?`).bind(T, cur.grp).first();
        prog = ` (${g.d}/${g.n})`;
      }
      await event(env, T, 'pkg', by, owner, `${await nameOf(env, T, by)} paketini teslim etti${prog}${cur.customer ? ': ' + cur.customer : ''} ✅`);
    }
    if (carrier && carrier !== cur.carrier_id && carrier !== by) {
      await event(env, T, 'pkg', by, carrier, `${await nameOf(env, T, by)} paketi sana devretti: ${cur.customer || 'müşteri'}`);
    }
    return json({ ok: true });
  }
  if (mm && m === 'DELETE') {
    const cur = await env.DB.prepare('SELECT photo FROM packages WHERE id=? AND team=?').bind(+mm[1], T).first();
    if (cur && cur.photo) await env.FOTO.delete(cur.photo);
    await env.DB.prepare('DELETE FROM packages WHERE id=? AND team=?').bind(+mm[1], T).run();
    return json({ ok: true });
  }

  // Tek tuş durum
  mm = p.match(/^\/api\/couriers\/(\d+)\/stat$/);
  if (mm && m === 'PUT') {
    const id = +mm[1], st = clean(body.stat, 60);
    await env.DB.prepare('UPDATE couriers SET stat=?, stat_at=? WHERE id=? AND team=?').bind(st || null, st ? now : null, id, T).run();
    if (st) {
      const sos = st.startsWith('🆘');
      await event(env, T, sos ? 'sos' : 'status', id, null, sos ? `🆘 ${await nameOf(env, T, id)} YARDIM İSTİYOR! Konumuna bak, ara.` : `${await nameOf(env, T, id)}: ${st}`);
    }
    return json({ ok: true });
  }

  // Paylaşılan harita linkinden kesin konum
  if (p === '/api/resolve' && m === 'GET') {
    const g = await resolveMapLink(clean(url.searchParams.get('u'), 1000)).catch(() => null);
    return json(g || { lat: null, lng: null });
  }
  // Adres → konum
  if (p === '/api/geo' && m === 'GET') {
    return json(await geocode(env, clean(url.searchParams.get('q'), 300)));
  }
  if (p === '/api/geo' && m === 'PUT') {
    const key = clean(body.key, 120), lat = +body.lat, lng = +body.lng;
    if (!key || !isFinite(lat) || !isFinite(lng)) return err('Eksik');
    await env.FOTO.put('geo:fix:' + key, JSON.stringify({ lat, lng }));
    return json({ ok: true });
  }

  // Sohbet + kod isteme
  if (p === '/api/messages' && m === 'POST') {
    const from = +body.from;
    if (!from) return err('Kurye seçilmedi');
    const to = +body.to || null;
    const kind = ['msg', 'code_req', 'code'].includes(body.kind) ? body.kind : 'msg';
    const text = clean(body.text, kind === 'code' ? 12 : 500);
    if (!text) return err('Boş mesaj');
    const r = await env.DB.prepare('INSERT INTO messages (team,from_id,to_id,kind,text,ref,created) VALUES (?,?,?,?,?,?,?)')
      .bind(T, from, to, kind, text, +body.ref || null, now).run();
    const fn = await nameOf(env, T, from);
    const note = kind === 'code_req' ? `🔑 ${fn} kod istiyor: ${text}` : kind === 'code' ? `🔑 ${fn} kodu gönderdi: ${text}` : `💬 ${fn}${to ? '' : ' (ekip)'}: ${text}`;
    await event(env, T, kind === 'msg' ? 'chat' : kind, from, to, note.slice(0, 160), r.meta.last_row_id);
    return json({ id: r.meta.last_row_id });
  }

  // Ortak hesaplar
  if (p === '/api/pools' && m === 'POST') {
    const name = clean(body.name, 40) || 'Ortak hesap';
    const mem = (Array.isArray(body.members) ? body.members : []).map(Number).filter(Boolean).slice(0, 10);
    const r = await env.DB.prepare('INSERT INTO pools (team,name,members,idx,created) VALUES (?,?,?,0,?)').bind(T, name, JSON.stringify(mem), now).run();
    return json({ id: r.meta.last_row_id });
  }
  mm = p.match(/^\/api\/pools\/(\d+)$/);
  if (mm && m === 'PUT') {
    const cur = await env.DB.prepare('SELECT * FROM pools WHERE id=? AND team=?').bind(+mm[1], T).first();
    if (!cur) return err('Ortak hesap yok', 404);
    const mem = Array.isArray(body.members) ? JSON.stringify(body.members.map(Number).filter(Boolean).slice(0, 10)) : cur.members;
    await env.DB.prepare('UPDATE pools SET name=?, members=? WHERE id=?').bind(clean(body.name ?? cur.name, 40) || cur.name, mem, cur.id).run();
    return json({ ok: true });
  }
  if (mm && m === 'DELETE') {
    await env.DB.prepare('DELETE FROM pools WHERE id=? AND team=?').bind(+mm[1], T).run();
    return json({ ok: true });
  }
  mm = p.match(/^\/api\/pools\/(\d+)\/drop$/);
  if (mm && m === 'POST') {
    const pool = await env.DB.prepare('SELECT * FROM pools WHERE id=? AND team=?').bind(+mm[1], T).first();
    if (!pool) return err('Ortak hesap yok', 404);
    const count = Math.max(1, Math.min(3, +body.count || 1));
    const by = +body.by || null;
    const carrier = +body.to || (await pickCarrier(env, T, pool, []));
    if (!carrier) return err('Ortak hesapta üye yok');
    const grp = crypto.randomUUID().slice(0, 12);
    const ins = [];
    for (let i = 0; i < count; i++) ins.push(env.DB.prepare(`INSERT INTO packages (team,owner_id,carrier_id,customer,address,phone,note,photo,state,created,updated,created_by,grp,pool)
      VALUES (?,NULL,?,'','','','',NULL,'alindi',?,?,?,?,?)`).bind(T, carrier, now, now, by, grp, pool.id));
    await env.DB.batch(ins);
    if (carrier !== by) await event(env, T, 'pkg', by, carrier, `📥 ${pool.name}: ${count} paket sende! Sıra sendeydi.`);
    return json({ carrier, grp });
  }
  mm = p.match(/^\/api\/pools\/pass\/([\w-]+)$/);
  if (mm && m === 'POST') {
    const rows = (await env.DB.prepare(`SELECT * FROM packages WHERE team=? AND grp=? AND state!='teslim'`).bind(T, mm[1]).all()).results;
    if (!rows.length || !rows[0].pool) return err('Paket yok', 404);
    const pool = await env.DB.prepare('SELECT * FROM pools WHERE id=? AND team=?').bind(rows[0].pool, T).first();
    if (!pool) return err('Ortak hesap yok', 404);
    const by = +body.by || rows[0].carrier_id;
    const next = await pickCarrier(env, T, pool, [rows[0].carrier_id]);
    if (!next) return err('Sırada başka kimse yok');
    await env.DB.prepare(`UPDATE packages SET carrier_id=?, updated=? WHERE team=? AND grp=? AND state!='teslim'`).bind(next, now, T, mm[1]).run();
    await event(env, T, 'pkg', by, next, `📥 ${pool.name}: ${await nameOf(env, T, by)} alamadı, ${rows.length} paket sende!`);
    return json({ carrier: next });
  }

  // AVM sırası
  if (p === '/api/queue' && m === 'POST') {
    const id = +body.courier;
    if (!id) return err('Kurye seçilmedi');
    const open = await env.DB.prepare(`SELECT id FROM queue WHERE team=? AND courier_id=? AND state='bekliyor'`).bind(T, id).first();
    if (open) return json({ id: open.id, already: true });
    const r = await env.DB.prepare('INSERT INTO queue (team,courier_id,state,created) VALUES (?,?,?,?)').bind(T, id, 'bekliyor', now).run();
    await event(env, T, 'queue', id, null, `${await nameOf(env, T, id)} sıraya girmek istiyor 🔔`, r.meta.last_row_id);
    return json({ id: r.meta.last_row_id });
  }
  mm = p.match(/^\/api\/queue\/(\d+)$/);
  if (mm && m === 'PUT') {
    const q = await env.DB.prepare('SELECT * FROM queue WHERE id=? AND team=?').bind(+mm[1], T).first();
    if (!q) return err('İstek yok', 404);
    const by = +body.by || null;
    await env.DB.prepare(`UPDATE queue SET state='alindi', done_by=?, done_at=? WHERE id=?`).bind(by, now, q.id).run();
    await event(env, T, 'queue_ok', by, q.courier_id, `${(await nameOf(env, T, by)) || 'AVM'} seni sıraya aldı ✅`);
    return json({ ok: true });
  }
  if (mm && m === 'DELETE') {
    await env.DB.prepare('DELETE FROM queue WHERE id=? AND team=?').bind(+mm[1], T).run();
    return json({ ok: true });
  }

  return err('Bulunamadı', 404);
}
