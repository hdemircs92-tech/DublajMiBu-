# Dublaj Mı Bu? TV (beta)

PS5 oyunlarına **Android TV'de** canlı Türkçe altyazı ve ekran çevirisi.

- PS5'e Remote Play ile bağlanır (açık kaynak [chiaki-ng](https://github.com/streetpea/chiaki-ng) altyapısı).
- Görüntü mümkünse TV'nin HDMI girişinden gösterilir (PS5'in kendi kalitesi); Remote Play görüntüsü yalnız okumak için kullanılır.
  TV HDMI'ı uygulamaya vermezse oyun Remote Play görüntüsüyle oynanır.
- Altyazı ve ekran yazıları cihazda okunur (internetsiz); Türkçesi oyunun hazır çeviri paketinden anında gelir,
  pakette olmayanları cihazın kendi çevirmeni çevirir.

## Kurulum (TV)
1. TV'de **Downloader** uygulamasını aç, adres olarak şunu yaz:
   `https://github.com/hdemircs92-tech/DublajMiBu-/releases/download/tv-beta/DublajMiBu-TV.apk`
2. İndirilen dosyayı kur (ilk seferde "bilinmeyen kaynaklara izin ver" sorulur).
3. Uygulamayı aç: PlayStation girişi → PS5 eşleştirme (bir kez) → **OYNA**.

Güncellemeler uygulamanın içinden tek tıkla kurulur.

## Geliştirme
Bu depo chiaki-ng'nin Android uygulamasının üstüne eklenen dosyaları içerir. `patch/apply.py` eklemeleri uygular,
GitHub Actions APK'yı derleyip `beta` yayınına koyar. Oyun listesi `oyunlar.json` dosyasındadır; yeni oyun eklemek ya da
okuma ayarlarını değiştirmek için uygulamayı güncellemek gerekmez.

## Lisans
chiaki-ng gibi AGPL-3.0. Dublaj Mı Bu? bağımsız bir hayran projesidir; Sony, Rockstar Games veya Take-Two ile bağlantısı yoktur.
