// Jarvis Beyin: Cloudflare Worker (ücretsiz katman). Gemini anahtarı telefonda değil burada, gizli değişkende durur.
// İstek: POST { pass, request: <Gemini generateContent gövdesi>, model? }  →  Gemini'nin cevabı aynen döner.
// Gizli değişkenler: GEMINI_KEY, JARVIS_PASS.  İsteğe bağlı: MODELS (virgüllü model listesi).
const DEFAULT_MODELS = 'gemini-flash-lite-latest,gemini-3.5-flash-lite,gemini-3.1-flash-lite,gemini-2.5-flash-lite';

const json = (o, status = 200) =>
  new Response(JSON.stringify(o), { status, headers: { 'content-type': 'application/json; charset=utf-8' } });

export default {
  async fetch(req, env) {
    if (req.method === 'GET') return new Response('Jarvis Beyin çalışıyor');
    if (req.method !== 'POST') return json({ error: 'yöntem yok' }, 405);
    const body = await req.json().catch(() => null);
    if (!body || !env.JARVIS_PASS || body.pass !== env.JARVIS_PASS) return json({ error: 'yetki yok' }, 401);
    if (!env.GEMINI_KEY) return json({ error: 'GEMINI_KEY tanımlı değil' }, 500);
    if (!body.request || !Array.isArray(body.request.contents)) return json({ error: 'istek eksik' }, 400);

    const models = body.model ? [String(body.model)] : (env.MODELS || DEFAULT_MODELS).split(',').map((s) => s.trim());
    let last;
    for (const m of models) {
      if (!/^[\w.-]+$/.test(m)) continue;
      last = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${m}:generateContent`, {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'x-goog-api-key': env.GEMINI_KEY },
        body: JSON.stringify(body.request),
      });
      if (last.status === 404) continue;
      return new Response(last.body, { status: last.status, headers: { 'content-type': 'application/json; charset=utf-8', 'x-model': m } });
    }
    return json({ error: 'uygun model yok' }, 404);
  },
};
