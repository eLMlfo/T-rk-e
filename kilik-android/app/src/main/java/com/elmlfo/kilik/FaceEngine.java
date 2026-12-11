package com.elmlfo.kilik;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;

import org.json.JSONObject;

import java.io.File;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Telefonda çalışan yüz motoru (FaceFusion'ın yolu): yüz bul → hizala → tanı → değiştir → yerine yapıştır → (HD) netleştir.
 * Tüm işlem cihazda, internet gerekmez.
 */
public final class FaceEngine {

    /* ---------- hizalama şablonları (0..1) ---------- */
    private static final float[] ARCFACE_112_V2 = {0.34191607f, 0.46157411f, 0.65653393f, 0.45983393f, 0.50022500f, 0.64050536f, 0.37097589f, 0.82469196f, 0.63151696f, 0.82325089f};
    private static final float[] ARCFACE_128 = {0.36167656f, 0.40387734f, 0.63696719f, 0.40235469f, 0.50019687f, 0.56044219f, 0.38710391f, 0.72160547f, 0.61507734f, 0.72034453f};
    private static final float[] FFHQ_512 = {0.37691676f, 0.46864664f, 0.62285697f, 0.46912813f, 0.50123859f, 0.61331904f, 0.39308822f, 0.72541100f, 0.61150205f, 0.72490465f};

    public static final class Face {
        public float x1, y1, x2, y2, score;
        public final float[] kps = new float[10]; // 5 nokta: sol göz, sağ göz, burun, ağız sol, ağız sağ
        float area() { return (x2 - x1) * (y2 - y1); }
    }

    public static final class Result {
        public Bitmap image;
        public float similarity; // 0..1 (ArcFace kosinüs)
        public int faces;
    }

    public interface Progress { void step(int pct, String text); }

    private static FaceEngine inst;

    public static synchronized FaceEngine get(Context c) {
        if (inst == null) inst = new FaceEngine(c.getApplicationContext());
        return inst;
    }

    private final Context ctx;
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final Map<String, OrtSession> sessions = new HashMap<>();
    private final Map<Integer, float[]> masks = new HashMap<>();

    private FaceEngine(Context c) { ctx = c; }

    /* ---------- oturumlar ---------- */
    private synchronized OrtSession session(String key) throws Exception {
        OrtSession s = sessions.get(key);
        if (s != null) return s;
        File f = Models.file(ctx, key);
        if (f == null || !f.exists()) throw new Exception("Model henüz inmedi: " + key);
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        o.setIntraOpNumThreads(Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors())));
        s = env.createSession(f.getAbsolutePath(), o);
        sessions.put(key, s);
        return s;
    }

    /** Büyük modelleri bellekten atar (zayıf telefonlarda her işten sonra). */
    public synchronized void releaseHeavy() {
        for (String k : new String[]{"swap", "enh"}) {
            OrtSession s = sessions.remove(k);
            if (s != null) try { s.close(); } catch (Exception ignored) {}
        }
    }

    /* =================================================================== */
    /*  YÜZ BULMA (yoloface_8n, 640x640, BGR 0..1)                          */
    /* =================================================================== */
    public synchronized List<Face> detect(Bitmap img) throws Exception {
        final int S = 640;
        int w = img.getWidth(), h = img.getHeight();
        float r = Math.min(1f, Math.min((float) S / w, (float) S / h));
        int sw = Math.max(1, Math.round(w * r)), sh = Math.max(1, Math.round(h * r));
        Bitmap canvasBmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(canvasBmp);
        cv.drawColor(Color.BLACK);
        Bitmap small = Bitmap.createScaledBitmap(img, sw, sh, true);
        cv.drawBitmap(small, 0, 0, null);
        if (small != img) small.recycle();
        float[] t = toCHW(canvasBmp, true, 0f, 1f);
        canvasBmp.recycle();

        OrtSession s = session("det");
        String in = s.getInputNames().iterator().next();
        List<Face> raw = new ArrayList<>();
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(t), new long[]{1, 3, S, S});
             OrtSession.Result res = s.run(Collections.singletonMap(in, x))) {
            FloatBuffer o = ((OnnxTensor) res.get(0)).getFloatBuffer();
            long[] shp = ((OnnxTensor) res.get(0)).getInfo().getShape(); // [1,20,N]
            int N = (int) shp[2];
            float[] a = new float[o.remaining()];
            o.get(a);
            float sx = 1f / r, sy = 1f / r;
            for (int i = 0; i < N; i++) {
                float score = a[4 * N + i];
                if (score < 0.5f) continue;
                float cx = a[i], cy = a[N + i], bw = a[2 * N + i], bh = a[3 * N + i];
                Face f = new Face();
                f.score = score;
                f.x1 = (cx - bw / 2) * sx; f.y1 = (cy - bh / 2) * sy;
                f.x2 = (cx + bw / 2) * sx; f.y2 = (cy + bh / 2) * sy;
                for (int k = 0; k < 5; k++) {
                    f.kps[2 * k] = a[(5 + 3 * k) * N + i] * sx;
                    f.kps[2 * k + 1] = a[(6 + 3 * k) * N + i] * sy;
                }
                raw.add(f);
            }
        }
        return nms(raw, 0.4f);
    }

    private static List<Face> nms(List<Face> in, float iou) {
        Collections.sort(in, (p, q) -> Float.compare(q.score, p.score));
        List<Face> keep = new ArrayList<>();
        for (Face f : in) {
            boolean ok = true;
            for (Face k : keep) {
                float ix = Math.max(0, Math.min(f.x2, k.x2) - Math.max(f.x1, k.x1));
                float iy = Math.max(0, Math.min(f.y2, k.y2) - Math.max(f.y1, k.y1));
                float inter = ix * iy;
                if (inter / (f.area() + k.area() - inter + 1e-6f) > iou) { ok = false; break; }
            }
            if (ok) keep.add(f);
        }
        return keep;
    }

    /* =================================================================== */
    /*  YÜZ TANIMA (arcface_w600k_r50, 112, RGB -1..1)                      */
    /* =================================================================== */
    public synchronized float[] embedding(Bitmap img, float[] kps) throws Exception {
        float[] M = similarity(kps, ARCFACE_112_V2, 112);
        Bitmap crop = warp(img, M, 112);
        float[] t = toCHW(crop, false, 0.5f, 0.5f);
        crop.recycle();
        OrtSession s = session("rec");
        String in = s.getInputNames().iterator().next();
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(t), new long[]{1, 3, 112, 112});
             OrtSession.Result res = s.run(Collections.singletonMap(in, x))) {
            FloatBuffer o = ((OnnxTensor) res.get(0)).getFloatBuffer();
            float[] e = new float[o.remaining()];
            o.get(e);
            return e;
        }
    }

    public static float[] norm(float[] e) {
        double n = 0;
        for (float v : e) n += v * v;
        n = Math.sqrt(n) + 1e-9;
        float[] o = new float[e.length];
        for (int i = 0; i < e.length; i++) o[i] = (float) (e[i] / n);
        return o;
    }

    public static float cos(float[] a, float[] b) {
        float[] p = norm(a), q = norm(b);
        double s = 0;
        for (int i = 0; i < p.length; i++) s += p[i] * q[i];
        return (float) s;
    }

    /* =================================================================== */
    /*  DEĞİŞTİRME (hyperswap_1b_256, arcface_128 şablonu, RGB ±1)          */
    /* =================================================================== */
    private float[] runSwap(Bitmap crop256, float[] srcNorm) throws Exception {
        float[] t = toCHW(crop256, false, 0.5f, 0.5f);
        OrtSession s = session("swap");
        Map<String, OnnxTensor> ins = new HashMap<>();
        OnnxTensor tgt = OnnxTensor.createTensor(env, FloatBuffer.wrap(t), new long[]{1, 3, 256, 256});
        OnnxTensor src = OnnxTensor.createTensor(env, FloatBuffer.wrap(srcNorm), new long[]{1, srcNorm.length});
        try {
            for (Map.Entry<String, ai.onnxruntime.NodeInfo> e : s.getInputInfo().entrySet()) {
                String name = e.getKey();
                long[] shp = ((ai.onnxruntime.TensorInfo) e.getValue().getInfo()).getShape();
                if (name.equals("source") || (!name.equals("target") && shp.length == 2)) ins.put(name, src);
                else ins.put(name, tgt);
            }
            try (OrtSession.Result res = s.run(ins)) {
                FloatBuffer o = ((OnnxTensor) res.get(0)).getFloatBuffer();
                float[] out = new float[o.remaining()];
                o.get(out);
                return out; // CHW, ±1
            }
        } finally {
            tgt.close();
            src.close();
        }
    }

    /* =================================================================== */
    /*  HD NETLEŞTİRME (gfpgan_1.4, ffhq_512, RGB ±1)                       */
    /* =================================================================== */
    private float[] runEnhance(Bitmap crop512) throws Exception {
        float[] t = toCHW(crop512, false, 0.5f, 0.5f);
        OrtSession s = session("enh");
        String in = s.getInputNames().iterator().next();
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(t), new long[]{1, 3, 512, 512});
             OrtSession.Result res = s.run(Collections.singletonMap(in, x))) {
            FloatBuffer o = ((OnnxTensor) res.get(0)).getFloatBuffer();
            float[] out = new float[o.remaining()];
            o.get(out);
            return out;
        }
    }

    /* =================================================================== */
    /*  ANA İŞLEM                                                           */
    /* =================================================================== */

    /**
     * mode: "biggest" (en büyük yüz), "all" (tüm yüzler), "shuffle" (yüz ruleti: kişilerin yüzleri birbiriyle karışır).
     * srcRaw: kullanıcının profil yüzünün ham gömmesi (shuffle'da kullanılmaz).
     */
    public synchronized Result process(Bitmap target, float[] srcRaw, String mode, boolean hd, int power, Progress p) throws Exception {
        p.step(5, "Yüzler aranıyor");
        List<Face> faces = detect(target);
        if (faces.isEmpty()) throw new UserError("Bu fotoğrafta yüz bulamadım. Yüzün net göründüğü bir fotoğraf seç.");

        List<Face> chosen = new ArrayList<>();
        List<float[]> sources = new ArrayList<>();
        if ("shuffle".equals(mode)) {
            if (faces.size() < 2) throw new UserError("Yüz ruleti için fotoğrafta en az 2 kişi olmalı.");
            List<float[]> embs = new ArrayList<>();
            for (Face f : faces) embs.add(embedding(target, f.kps));
            for (int i = 0; i < faces.size(); i++) {
                chosen.add(faces.get(i));
                sources.add(norm(embs.get((i + 1) % faces.size())));
            }
        } else if ("all".equals(mode)) {
            float[] s = norm(srcRaw);
            for (Face f : faces) { chosen.add(f); sources.add(s); }
        } else {
            Face big = faces.get(0);
            for (Face f : faces) if (f.area() > big.area()) big = f;
            chosen.add(big);
            sources.add(norm(srcRaw));
        }

        int w = target.getWidth(), h = target.getHeight();
        int[] px = new int[w * h];
        target.getPixels(px, 0, w, 0, 0, w, h);
        float simSum = 0;

        // Kimlik gücü: kaynak yüzü hedef yüzden "uzağa" iterek (FaceFusion face_swapper_weight) senin yüz hatlarını öne çıkarır.
        float weight = power <= 0 ? 0.10f : power == 1 ? 0.25f : 0.35f;
        int passes = power <= 0 ? 1 : 2;
        int B = hd ? 512 : 256; // HD'de "piksel güçlendirme": yüz 512'de, 4 parça hâlinde işlenir → daha çok detay
        for (int i = 0; i < chosen.size(); i++) {
            Face f = chosen.get(i);
            float[] src = sources.get(i);
            String lbl = chosen.size() > 1 ? "Yüz " + (i + 1) + "/" + chosen.size() : "Yüz";
            int base = 10 + 60 * i / chosen.size(), span = 60 / chosen.size();
            p.step(base, lbl + " tanınıyor");

            float[] tgtNorm = norm(embedding(target, f.kps));
            float[] bal = new float[src.length];
            for (int k = 0; k < bal.length; k++) bal[k] = src[k] * (1 + weight) - tgtNorm[k] * weight;

            float[] M = similarity(f.kps, ARCFACE_128, B);
            Bitmap crop = warp(target, M, B);
            Bitmap swapped = crop;
            for (int pass = 0; pass < passes; pass++) {
                p.step(base + span * (pass + 1) / (passes + 1), lbl + (pass == 0 ? " değişiyor" : " sana benzetiliyor"));
                Bitmap next = swapBoost(swapped, bal, B);
                if (swapped != crop) swapped.recycle();
                swapped = next;
            }
            float sim = checkSim(swapped, f.kps, M, src);
            simSum += sim;
            int[] cp = new int[B * B];
            swapped.getPixels(cp, 0, B, 0, 0, B, B);
            paste(px, w, h, cp, B, mask(B), M, 1f);
            crop.recycle();
            swapped.recycle();
        }

        Bitmap result = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);

        if (hd && Models.ready(ctx, "enh")) {
            for (int i = 0; i < chosen.size(); i++) {
                p.step(72 + 25 * i / chosen.size(), "HD netleştiriliyor");
                Face f = chosen.get(i);
                float[] M = similarity(f.kps, FFHQ_512, 512);
                Bitmap crop = warp(result, M, 512);
                float[] out = runEnhance(crop);
                Bitmap enh = fromCHW(out, 512, 0.5f, 0.5f);
                int[] cp = new int[512 * 512];
                enh.getPixels(cp, 0, 512, 0, 0, 512, 512);
                paste(px, w, h, cp, 512, mask(512), M, 0.8f);
                crop.recycle();
                enh.recycle();
            }
            result.recycle();
            result = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        }
        p.step(99, "Son dokunuşlar");
        Result r = new Result();
        r.image = result;
        r.faces = chosen.size();
        r.similarity = simSum / chosen.size();
        return r;
    }

    /** 256'lık modelle B×B (256 ya da 512) kırpımı değiştirir. 512'de pikseller 2×2 araya serpiştirilmiş 4 alt kareye bölünür. */
    private Bitmap swapBoost(Bitmap crop, float[] src, int B) throws Exception {
        if (B == 256) return fromCHW(runSwap(crop, src), 256, 0.5f, 0.5f);
        int t = B / 256;
        int[] in = new int[B * B], out = new int[B * B], sub = new int[256 * 256];
        crop.getPixels(in, 0, B, 0, 0, B, B);
        for (int a = 0; a < t; a++) for (int b = 0; b < t; b++) {
            for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) sub[y * 256 + x] = in[(y * t + a) * B + x * t + b];
            Bitmap sb = Bitmap.createBitmap(sub, 256, 256, Bitmap.Config.ARGB_8888);
            Bitmap ob = fromCHW(runSwap(sb, src), 256, 0.5f, 0.5f);
            sb.recycle();
            ob.getPixels(sub, 0, 256, 0, 0, 256, 256);
            ob.recycle();
            for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) out[(y * t + a) * B + x * t + b] = sub[y * 256 + x];
        }
        return Bitmap.createBitmap(out, B, B, Bitmap.Config.ARGB_8888);
    }

    /** Değişen yüzün kaynak yüze ne kadar benzediği (kırpılmış 256'lık kare üzerinden). */
    private float checkSim(Bitmap swapped256, float[] kps, float[] M, float[] srcNorm) throws Exception {
        float[] k = new float[10];
        for (int i = 0; i < 5; i++) {
            float x = kps[2 * i], y = kps[2 * i + 1];
            k[2 * i] = M[0] * x + M[1] * y + M[2];
            k[2 * i + 1] = M[3] * x + M[4] * y + M[5];
        }
        float[] e = embedding(swapped256, k);
        return cos(e, srcNorm);
    }

    /* =================================================================== */
    /*  REHBERLİ ÇEKİM: kameradan gelen kareyi değerlendir                  */
    /* =================================================================== */
    public synchronized JSONObject analyze(Bitmap frame) throws Exception {
        JSONObject o = new JSONObject();
        List<Face> faces = detect(frame);
        o.put("n", faces.size());
        if (faces.size() != 1) return o;
        Face f = faces.get(0);
        int w = frame.getWidth(), h = frame.getHeight();
        float fw = f.x2 - f.x1;
        o.put("size", fw / w);
        o.put("dx", ((f.x1 + f.x2) / 2 - w / 2f) / w);
        o.put("dy", ((f.y1 + f.y2) / 2 - h / 2f) / h);
        o.put("score", f.score);
        // Baş dönüşü: burnun gözlerin ortasına göre kayması (göz arası mesafeye oranla)
        float ex = (f.kps[0] + f.kps[2]) / 2, ed = Math.abs(f.kps[2] - f.kps[0]) + 1e-3f;
        o.put("yaw", (f.kps[4] - ex) / ed);
        // Baş eğikliği
        o.put("roll", Math.toDegrees(Math.atan2(f.kps[3] - f.kps[1], f.kps[2] - f.kps[0])));
        // Işık ve netlik: hizalanmış 112'lik yüz üzerinde
        float[] M = similarity(f.kps, ARCFACE_112_V2, 112);
        Bitmap crop = warp(frame, M, 112);
        int[] p = new int[112 * 112];
        crop.getPixels(p, 0, 112, 0, 0, 112, 112);
        crop.recycle();
        float[] g = new float[p.length];
        double sum = 0;
        for (int i = 0; i < p.length; i++) {
            int c = p[i];
            g[i] = 0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255);
            sum += g[i];
        }
        o.put("light", sum / p.length);
        double ls = 0, ls2 = 0;
        int n = 0;
        for (int y = 1; y < 111; y++) for (int x = 1; x < 111; x++) {
            float l = 4 * g[y * 112 + x] - g[y * 112 + x - 1] - g[y * 112 + x + 1] - g[(y - 1) * 112 + x] - g[(y + 1) * 112 + x];
            ls += l; ls2 += l * l; n++;
        }
        double mean = ls / n;
        o.put("sharp", ls2 / n - mean * mean);
        return o;
    }

    /** Profil: birkaç çekimden tek, sağlam bir yüz kimliği çıkarır. */
    public synchronized float[] profile(List<Bitmap> shots, StringBuilder why) throws Exception {
        List<float[]> embs = new ArrayList<>();
        for (Bitmap b : shots) {
            List<Face> fs = detect(b);
            if (fs.isEmpty()) continue;
            Face big = fs.get(0);
            for (Face f : fs) if (f.area() > big.area()) big = f;
            embs.add(embedding(b, big.kps));
        }
        if (embs.isEmpty()) { why.append("Fotoğraflarda yüz bulamadım."); return null; }
        for (int i = 0; i < embs.size(); i++)
            for (int j = i + 1; j < embs.size(); j++)
                if (cos(embs.get(i), embs.get(j)) < 0.3f) {
                    why.append("Çekimler birbirine benzemiyor; hepsi aynı kişi ve net olmalı. Tekrar deneyelim.");
                    return null;
                }
        float[] avg = new float[embs.get(0).length];
        for (float[] e : embs) for (int i = 0; i < avg.length; i++) avg[i] += e[i] / embs.size();
        return avg;
    }

    public synchronized Face biggestFace(Bitmap b) throws Exception {
        List<Face> fs = detect(b);
        if (fs.isEmpty()) return null;
        Face big = fs.get(0);
        for (Face f : fs) if (f.area() > big.area()) big = f;
        return big;
    }

    /* =================================================================== */
    /*  YARDIMCILAR                                                         */
    /* =================================================================== */

    /** 5 noktadan şablona en küçük kareler benzerlik dönüşümü (döndürme+ölçek+öteleme). M: görüntü→kırpım, [a b tx; c d ty]. */
    static float[] similarity(float[] kps, float[] tmpl, int size) {
        double mx = 0, my = 0, qx = 0, qy = 0;
        for (int i = 0; i < 5; i++) {
            mx += kps[2 * i]; my += kps[2 * i + 1];
            qx += tmpl[2 * i] * size; qy += tmpl[2 * i + 1] * size;
        }
        mx /= 5; my /= 5; qx /= 5; qy /= 5;
        double num_a = 0, num_b = 0, den = 0;
        for (int i = 0; i < 5; i++) {
            double px = kps[2 * i] - mx, py = kps[2 * i + 1] - my;
            double ux = tmpl[2 * i] * size - qx, uy = tmpl[2 * i + 1] * size - qy;
            num_a += px * ux + py * uy;
            num_b += px * uy - py * ux;
            den += px * px + py * py;
        }
        double a = num_a / (den + 1e-9), b = num_b / (den + 1e-9);
        double tx = qx - (a * mx - b * my), ty = qy - (b * mx + a * my);
        return new float[]{(float) a, (float) -b, (float) tx, (float) b, (float) a, (float) ty};
    }

    /** Görüntüden dönüşümle kare kırpım. Çok küçültmede bulanıklaşmasın diye önce yarıya yarıya küçültür. */
    static Bitmap warp(Bitmap src, float[] M, int size) {
        float scale = (float) Math.sqrt(Math.abs(M[0] * M[4] - M[1] * M[3]));
        Bitmap use = src;
        float f = 1f;
        while (scale * f < 0.5f && use.getWidth() > 64 && use.getHeight() > 64) {
            Bitmap half = Bitmap.createScaledBitmap(use, use.getWidth() / 2, use.getHeight() / 2, true);
            if (use != src) use.recycle();
            use = half;
            f *= 2f;
        }
        float k = (float) src.getWidth() / use.getWidth();
        Matrix m = new Matrix();
        m.setValues(new float[]{M[0] * k, M[1] * k, M[2], M[3] * k, M[4] * k, M[5], 0, 0, 1});
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.BLACK);
        cv.drawBitmap(use, m, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        if (use != src) use.recycle();
        return out;
    }

    /** Bitmap → [3,H,W] float; (v/255 - mean)/std. bgr=true ise kanal sırası BGR. */
    static float[] toCHW(Bitmap b, boolean bgr, float mean, float std) {
        int w = b.getWidth(), h = b.getHeight(), n = w * h;
        int[] p = new int[n];
        b.getPixels(p, 0, w, 0, 0, w, h);
        float[] t = new float[3 * n];
        for (int i = 0; i < n; i++) {
            int c = p[i];
            float r = (((c >> 16) & 255) / 255f - mean) / std;
            float g = (((c >> 8) & 255) / 255f - mean) / std;
            float bl = ((c & 255) / 255f - mean) / std;
            if (bgr) { t[i] = bl; t[n + i] = g; t[2 * n + i] = r; }
            else { t[i] = r; t[n + i] = g; t[2 * n + i] = bl; }
        }
        return t;
    }

    /** [3,S,S] RGB → Bitmap; v*std+mean, 0..1 sınırla. */
    static Bitmap fromCHW(float[] t, int S, float mean, float std) {
        int n = S * S;
        int[] p = new int[n];
        for (int i = 0; i < n; i++) {
            int r = clamp255((t[i] * std + mean) * 255f);
            int g = clamp255((t[n + i] * std + mean) * 255f);
            int b = clamp255((t[2 * n + i] * std + mean) * 255f);
            p[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return Bitmap.createBitmap(p, S, S, Bitmap.Config.ARGB_8888);
    }

    private static int clamp255(float v) {
        int i = Math.round(v);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    /** Kenarları yumuşak kutu maskesi (FaceFusion: blur 0.3). */
    private synchronized float[] mask(int S) {
        float[] m = masks.get(S);
        if (m != null) return m;
        int blurAmount = (int) (S * 0.5f * 0.3f);
        int area = Math.max(blurAmount / 2, 1);
        m = new float[S * S];
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++)
            m[y * S + x] = (x < area || y < area || x >= S - area || y >= S - area) ? 0f : 1f;
        float sigma = blurAmount * 0.25f;
        if (sigma > 0.5f) m = gauss(m, S, sigma);
        masks.put(S, m);
        return m;
    }

    private static float[] gauss(float[] src, int S, float sigma) {
        int r = (int) Math.ceil(sigma * 3);
        float[] k = new float[2 * r + 1];
        float ks = 0;
        for (int i = -r; i <= r; i++) { k[i + r] = (float) Math.exp(-(i * i) / (2 * sigma * sigma)); ks += k[i + r]; }
        for (int i = 0; i < k.length; i++) k[i] /= ks;
        float[] tmp = new float[S * S], out = new float[S * S];
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            float s = 0;
            for (int i = -r; i <= r; i++) { int xx = Math.min(S - 1, Math.max(0, x + i)); s += src[y * S + xx] * k[i + r]; }
            tmp[y * S + x] = s;
        }
        for (int y = 0; y < S; y++) for (int x = 0; x < S; x++) {
            float s = 0;
            for (int i = -r; i <= r; i++) { int yy = Math.min(S - 1, Math.max(0, y + i)); s += tmp[yy * S + x] * k[i + r]; }
            out[y * S + x] = s;
        }
        return out;
    }

    /** Kırpımı (S×S) maskeyle orijinal görüntüye geri yapıştırır. M: görüntü→kırpım. */
    static void paste(int[] img, int w, int h, int[] crop, int S, float[] mask, float[] M, float alpha) {
        // kırpım köşelerinin görüntüdeki yeri (ters dönüşüm)
        double det = M[0] * M[4] - M[1] * M[3];
        double ia = M[4] / det, ib = -M[1] / det, ic = -M[3] / det, id = M[0] / det;
        double itx = -(ia * M[2] + ib * M[5]), ity = -(ic * M[2] + id * M[5]);
        double minx = 1e9, miny = 1e9, maxx = -1e9, maxy = -1e9;
        int[][] cs = {{0, 0}, {S, 0}, {0, S}, {S, S}};
        for (int[] c : cs) {
            double x = ia * c[0] + ib * c[1] + itx, y = ic * c[0] + id * c[1] + ity;
            minx = Math.min(minx, x); maxx = Math.max(maxx, x);
            miny = Math.min(miny, y); maxy = Math.max(maxy, y);
        }
        int x0 = Math.max(0, (int) Math.floor(minx)), x1 = Math.min(w - 1, (int) Math.ceil(maxx));
        int y0 = Math.max(0, (int) Math.floor(miny)), y1 = Math.min(h - 1, (int) Math.ceil(maxy));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float u = M[0] * x + M[1] * y + M[2];
                float v = M[3] * x + M[4] * y + M[5];
                if (u < 0 || v < 0 || u >= S - 1 || v >= S - 1) continue;
                int ux = (int) u, vy = (int) v;
                float fu = u - ux, fv = v - vy;
                int i00 = vy * S + ux, i10 = i00 + 1, i01 = i00 + S, i11 = i01 + 1;
                float m = (mask[i00] * (1 - fu) + mask[i10] * fu) * (1 - fv) + (mask[i01] * (1 - fu) + mask[i11] * fu) * fv;
                m *= alpha;
                if (m <= 0.002f) continue;
                int c00 = crop[i00], c10 = crop[i10], c01 = crop[i01], c11 = crop[i11];
                int o = img[y * w + x];
                int r = mix((o >> 16) & 255, bil((c00 >> 16) & 255, (c10 >> 16) & 255, (c01 >> 16) & 255, (c11 >> 16) & 255, fu, fv), m);
                int g = mix((o >> 8) & 255, bil((c00 >> 8) & 255, (c10 >> 8) & 255, (c01 >> 8) & 255, (c11 >> 8) & 255, fu, fv), m);
                int b = mix(o & 255, bil(c00 & 255, c10 & 255, c01 & 255, c11 & 255, fu, fv), m);
                img[y * w + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
    }

    private static float bil(int a, int b, int c, int d, float fu, float fv) {
        return (a * (1 - fu) + b * fu) * (1 - fv) + (c * (1 - fu) + d * fu) * fv;
    }

    private static int mix(int o, float n, float m) {
        return clamp255(o * (1 - m) + n * m);
    }

    /** Kullanıcıya gösterilecek, anlaşılır hata. */
    public static final class UserError extends Exception {
        public UserError(String m) { super(m); }
    }
}
