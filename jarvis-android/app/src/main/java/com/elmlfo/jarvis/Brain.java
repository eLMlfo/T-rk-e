package com.elmlfo.jarvis;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Gemini ile konuşur: doğrudan (anahtar telefonda) ya da Jarvis Beyin üzerinden. */
final class Brain {
    private Brain() {}

    static final class Reply {
        String say = "";
        JSONArray actions = new JSONArray();
        boolean listen;
    }

    /** Ücretsiz katmanda en çok istek hakkı olan hafif modeller, sırayla denenir. */
    static final String[] MODELS = {"gemini-flash-lite-latest", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-2.5-flash-lite"};

    static final String SYSTEM =
        "Sen Jarvis'sin, Mehmet'in kaskta konuşan kişisel asistanısın. Mehmet Manavgat'ta motor kuryesi ve Webim Hazır adlı web ajansını yürütüyor. " +
        "Cevabın kaskta sesli okunacak: doğal, sıcak, kısa Türkçe; en fazla iki üç cümle; emoji, madde işareti, parantez yok. " +
        "Kişi adları gizlilik için 'Kişi 1' gibi takma adlarla geliyor; cevabında da aynı takma adı kullan. " +
        "Yalnız şu biçimde JSON döndür: {\"say\": \"sesli söylenecek cümle\", \"actions\": [], \"listen\": false}. " +
        "Eylemler: {\"type\":\"reply\",\"to\":\"Kişi 1\",\"text\":\"gönderilecek mesaj\"} Mehmet birine cevap yazmanı istediğinde; to, son mesajlar listesindeki takma adlardan biri olmalı, mesajı Mehmet'in ağzından ve onun söylediği anlamda yaz. " +
        "{\"type\":\"read\",\"from\":\"Kişi 1 ya da all\"} mesajları okumak için. {\"type\":\"note\",\"text\":\"...\"} Mehmet not almanı istediğinde. " +
        "Mesaj gönderiyorsan say alanında kime ne yazdığını kısaca söyle. Kime yazılacağı belirsizse gönderme, sor ve listen true yap. " +
        "Mehmet'e soru sorduysan listen true olsun. Bilmediğin şeyi uydurma; güncel bilgi gerekiyorsa bilmediğini söyle.";

    static Reply ask(Context c, String userText, List<JSONObject> history) {
        Reply r = new Reply();
        try {
            StringBuilder ctx = new StringBuilder();
            ctx.append("Şu an: ").append(new SimpleDateFormat("d MMMM yyyy EEEE HH:mm", new Locale("tr", "TR")).format(new Date())).append('\n');
            List<Inbox.Msg> recent = Inbox.recent(8);
            if (!BuildConfig.MESAJ) ctx.append("Bu Jarvis sürümü mesajları okuyamaz ve gönderemez; mesaj isterse bunu söyle, reply ve read eylemi kullanma.\n");
            else if (recent.isEmpty()) ctx.append("Son mesaj yok.\n");
            else {
                ctx.append("Son mesajlar:\n");
                SimpleDateFormat hf = new SimpleDateFormat("HH:mm", Locale.ROOT);
                for (Inbox.Msg m : recent) {
                    ctx.append("- ").append(m.alias()).append(" (").append(Prefs.appName(m.pkg)).append(", ").append(hf.format(new Date(m.time)))
                       .append(m.read ? "" : ", okunmadı").append(m.canReply() ? "" : ", cevap verilemez")
                       .append("): ").append(Anon.mask(m.text)).append('\n');
                }
            }
            String notes = Prefs.notes(c);
            if (!notes.isEmpty()) ctx.append("Mehmet'in notları:\n").append(Anon.mask(notes)).append('\n');

            JSONArray contents = new JSONArray();
            for (JSONObject h : history) contents.put(h);
            JSONObject user = turn("user", ctx + "\nMehmet diyor ki: " + Anon.mask(userText));
            contents.put(user);

            JSONObject req = new JSONObject();
            req.put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", SYSTEM))));
            req.put("contents", contents);
            req.put("generationConfig", new JSONObject().put("responseMimeType", "application/json").put("temperature", 0.6).put("maxOutputTokens", 600));

            String raw = call(c, req);
            if (raw.startsWith("!")) { r.say = raw.substring(1); return r; }
            JSONObject resp = new JSONObject(raw);
            JSONArray parts = resp.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) {
                JSONObject p = parts.getJSONObject(i);
                if (p.optBoolean("thought")) continue;
                text.append(p.optString("text"));
            }
            String t = text.toString().trim();
            if (t.startsWith("```")) t = t.replaceAll("^```(json)?", "").replaceAll("```$", "").trim();
            try {
                JSONObject j = new JSONObject(t);
                r.say = j.optString("say", "");
                JSONArray a = j.optJSONArray("actions");
                if (a != null) r.actions = a;
                r.listen = j.optBoolean("listen", false);
            } catch (Exception notJson) {
                r.say = t;
            }
            history.add(user);
            history.add(turn("model", t));
            while (history.size() > 14) history.remove(0);
        } catch (Exception e) {
            r.say = "Bir sorun çıktı: " + e.getClass().getSimpleName();
            JLog.add("Beyin hatası: " + e);
        }
        return r;
    }

    private static JSONObject turn(String role, String text) throws Exception {
        return new JSONObject().put("role", role).put("parts", new JSONArray().put(new JSONObject().put("text", text)));
    }

    /** Ham Gemini cevabını döndürür; kullanıcıya söylenecek bir hata varsa "!" ile başlar. */
    private static String call(Context c, JSONObject req) throws Exception {
        String beyin = Prefs.beyinUrl(c);
        if (!beyin.isEmpty()) {
            JSONObject body = new JSONObject().put("pass", Prefs.beyinPass(c)).put("request", req);
            String m = Prefs.model(c);
            if (!m.isEmpty()) body.put("model", m);
            Res res = post(beyin, body.toString(), null);
            if (res.code == 200) return res.body;
            return "!" + explain(res);
        }
        String key = Prefs.key(c);
        if (key.isEmpty()) return "!Önce uygulamaya Gemini anahtarını gir.";
        List<String> models = new ArrayList<>();
        if (!Prefs.model(c).isEmpty()) models.add(Prefs.model(c));
        else for (String m : MODELS) models.add(m);
        Res last = null;
        for (String m : models) {
            last = post("https://generativelanguage.googleapis.com/v1beta/models/" + m + ":generateContent", req.toString(), key);
            if (last.code == 200) return last.body;
            if (last.code != 404) break;
            JLog.add("Model yok, sıradakine geçiyorum: " + m);
        }
        return "!" + explain(last);
    }

    private static String explain(Res r) {
        if (r == null) return "Gemini'ye ulaşamadım.";
        JLog.add("Gemini " + r.code + ": " + (r.body.length() > 200 ? r.body.substring(0, 200) : r.body));
        switch (r.code) {
            case 429: return "Gemini'nin ücretsiz sınırı doldu. Biraz sonra yine dene.";
            case 400: return r.body.contains("API key") ? "Gemini anahtarı geçersiz görünüyor." : "Gemini isteği kabul etmedi.";
            case 401: return "Jarvis Beyin şifresi tutmadı.";
            case 403: return "Gemini bu anahtara izin vermedi.";
            case 404: return "Uygun Gemini modeli bulamadım.";
            case -1: return "İnternete ulaşamadım.";
            default: return "Gemini hata verdi, kod " + r.code + ".";
        }
    }

    static final class Res { int code; String body = ""; }

    private static Res post(String url, String body, String key) {
        Res res = new Res();
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setRequestMethod("POST");
            h.setConnectTimeout(10000);
            h.setReadTimeout(30000);
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (key != null) h.setRequestProperty("x-goog-api-key", key);
            try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            res.code = h.getResponseCode();
            InputStream in = res.code < 400 ? h.getInputStream() : h.getErrorStream();
            if (in != null) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                in.close();
                res.body = b.toString("UTF-8");
            }
        } catch (Exception e) {
            res.code = -1;
            res.body = String.valueOf(e);
        } finally {
            if (h != null) h.disconnect();
        }
        return res;
    }
}
