# Jarvis — kaskta sesli asistan

Bu dal Jarvis'in kodunu tutar.

- `jarvis-android/`: telefon uygulaması. Kask interkomunun müzik tuşuyla dinler, ücretsiz Gemini ile konuşur, WhatsApp ve SMS mesajlarını sesli okur, sesle cevap yazar.
- `jarvis-beyin/`: Cloudflare Worker. İsteğe bağlı; kurulunca Gemini anahtarı telefonda değil burada durur. Sonraki fazlarda satış hattı ve araçlar buraya bağlanır.

APK her gönderimde derlenir ve `jarvis-apk` sürümüne `Jarvis.apk` olarak konur.

## Gizlilik

Gemini'nin ücretsiz katmanında gönderilen metni Google okuyabilir ve ürünlerini geliştirmek için kullanabilir. Jarvis bu yüzden kişi adlarını "Kişi 1" gibi takma adlara, telefon, e-posta ve IBAN'ları etiketlere çevirip öyle gönderir. Gerçek adlar yalnız telefonda kalır.
