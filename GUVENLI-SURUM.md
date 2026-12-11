# FadCam Güvenli

Bu dal, açık kaynak [FadCam](https://github.com/anonfaded/FadCam) uygulamasının (GPL-3.0) sıkılaştırılmış bir sürümüdür.
Orijinal yazar: anonfaded / FadSec Lab. Lisans: GNU GPL v3 (bkz. LICENSE). Kaynak kodun tamamı bu daldadır.

Yapılan değişiklikler:
- `android.permission.INTERNET` kaldırıldı (birleştirilmiş manifestten de silinir) → uygulama internete hiç çıkamaz.
- `MANAGE_EXTERNAL_STORAGE` kaldırıldı.
- Uygulama kimliği `com.fadcam.guvenli`, adı "FadCam Güvenli" (resmî sürümle karışmaz).
- `design-assets/` klasörü ve resmî CI iş akışları çıkarıldı (derlemede kullanılmıyor).

İnternet gerektiren özellikler (uzaktan/canlı yayın, güncelleme kontrolü, adresli konum damgası, hava durumu) bu sürümde çalışmaz.
- Derleme, yazarın yamalı Media3 kütüphanesini (github.com/anonfaded/media3-patched) sabit bir commit'ten (6edf3a0) çeker.
