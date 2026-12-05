# Ekip Kurye

5 kişilik kurye ekibi için: canlı konum, "kimin paketini kim götürüyor" kartları
(ekran görüntüsünden ad/adres okuma), AVM sıra alarmı ve uygulama içi güncelleme.

- `android/` — Android uygulaması (WebView + yerel servis). GitHub Actions derler → `ekip-apk` sürümü.
- `server/worker.js` — Cloudflare Worker + D1 + KV (https://ekip-kurye.oneopen773.workers.dev)

İndir: https://github.com/eLMlfo/T-rk-e/releases/download/ekip-apk/EkipKurye.apk
