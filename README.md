# 📺 TV Handoff

**PC (Chrome)** veya **Android telefon** üzerinden izlediğin videoları (YouTube, film/dizi siteleri, HLS `.m3u8`, DASH `.mpd`, `.mp4` ve altyazılar) **ekran yansıtma (mirroring) yapmadan**, kayıpsız **4K / 60fps** kalitede aynı yerel ağdaki **Android TV**'ye devreden açık kaynak sistem.

Video URL'si, altyazılar ve gerçek HTTP başlıkları (`Referer`, `Origin`, `User-Agent`, `Cookie`) doğrudan TV'ye aktarılır. Android TV akışı kendi donanım çözücüsüyle (Media3 ExoPlayer) doğrudan internetten çeker; oynatma başladığı anda **PC'yi veya telefonu kapatabilirsin**.

> **Güncel Sürümler**
> - **Chrome Eklentisi & Android TV Uygulaması:** `v1.6.4`
> - **Android Telefon Uygulaması (`TV Handoff Mobile`):** `v1.2.2`

---

## 🧩 Bileşenler ve Özellikler

### 1. Android TV Uygulaması (`android-tv-app/` — `v1.6.4`)
- **Yerel HTTP Sunucu (`:8765`):** Arka planda Foreground Service ile sürekli hazır bekler (`/status`, `/play`, `/queue`, `/control`, `/open-url`).
- **Donanım Hızlandırmalı Oynatıcı (Media3 ExoPlayer + OkHttp):** Özel HTTP başlıkları (`Referer`, `Origin`, `User-Agent`, `Cookie`), cross-protocol yönlendirme ve kaldığın saniyeden başlatma desteği.
- **YouTube Entegrasyonu:** YouTube bağlantıları doğrudan TV'deki SmartTube / YouTube TV uygulamasında açılır.
- **İzleme Kuyruğu (Model A):** Birden fazla bölümü kendi HTTP başlıkları ve altyazılarıyla sıraya alır; bölüm bittiğinde PC/telefon kapalıyken bile sıradaki bölüme geçer. Ana ekrandan, oynatıcıdan veya eklentiden tek tıkla temizlenebilir.
- **İzleme Geçmişi:** Son 15 videoyu ve kaldığın saniyeyi TV'de saklar; ana ekrandan tek tıkla kaldığın yerden devam edebilirsin.
- **Gelişmiş Oynatıcı Ayarları (TV Kumandası):** Ses dili ve altyazı seçimi, altyazı boyutu ve renk/kenarlık stilleri, video kalitesi/çözünürlük seçici, ekran oranı (`Fit` / `Zoom` / `Fill`), oynatma hızı (`0.5x–2.0x`), ileri/geri atlama süresi (`±5/10/15/30 sn`), tekrar modu ve canlı akış/codec istatistikleri.
- **Arayüz:** Animasyonlu açılış (splash) ekranı ve tıklanabilir sürüm geçmişi.

### 2. Chrome Eklentisi (`chrome-extension/` — `v1.6.4`)
- **Çift Motorlu Akış Yakalama (Manifest V3):** `webRequest` dinleyicisi + içerik tabanlı kanca (`stream-hook.js` / `stream-bridge.js`) ile URL uzantısını veya `Content-Type` başlığını gizleyen oynatıcılarda bile (`#EXTM3U`, `<MPD`, `WEBVTT` — ör. DBX Pro, `.txt`, `/hls/`) akışları gerçek HTTP başlıklarıyla otomatik yakalar.
- **Akıllı Filtreleme & Altyazı Eşleştirme:** Reklam/kısa klipleri ayırır, gerçek video ve altyazıları (`.vtt` / `.srt`) öne çıkarır.
- **Model A & Model B Bölüm Geçişi:**
  - **Model A (Kuyruk):** Yakalanan bölümleri TV kuyruğuna ekle.
  - **Model B (Oto-Sonraki Bölüm):** PC açıkken dizi/bölüm listesi sayfalarını DOM'dan tarayıp bölüm bittiğinde sıradakini otomatik TV'ye aktar.
- **Uzaktan Kumanda:** Kaldığın saniyeden TV'de açma, oynat/duraklat, `±15 sn` sarma, durdurma, kuyruk temizleme ve tıklanabilir sürüm geçmişi.

### 3. Android Telefon Uygulaması (`android-phone-app/` — `v1.2.2`)
- **Dahili Koyu Tema Tarayıcı & Yer İmleri:** Dizi/film sitelerinde doğrudan telefondan gezinin ve tek dokunuşla TV'ye aktarın.
- **Çift Motorlu Akış Yakalama:** Cross-origin iframe `DOCUMENT_START_SCRIPT` + pasif OkHttp `StreamProber` ile gizli uzantılı HLS/DASH/MP4 ve altyazıları WebView'i yavaşlatmadan yakalar; 75 sn altı HLS reklamlarını ve küçük MP4 kliplerini otomatik eler.
- **3 Katmanlı Reklam, Pop-under & Pre-roll Kalkanı (`AdBlocker`):**
  - 100+ reklam/tracker/bahis ağı engelleme ve VAST/VMAP isteklerine anında boş XML yanıtı.
  - Pre-roll video reklam otomatik atlayıcı (`≤65 sn` reklam videolarını sessize alıp `16x` hızlandırarak atlar, "Reklamı Geç" butonlarına otomatik tıklar).
  - Harici siteye zorla yönlendirme (pop-under / clickjacking overlay) koruması ve geometrik/yapısal bahis banner temizleyici.
- **Android Paylaş (`Share`) Hedefi:** YouTube veya herhangi bir web sayfasını Android paylaş menüsünden doğrudan TV'ye gönderin.
- **İzleme Kuyruğu & TV Kumandası:** Telefondan kuyruk yönetimi ve tam uzaktan kumanda.

---

## 📁 Proje Yapısı

```text
tv-handoff/
├── android-tv-app/      # Kotlin + Media3 ExoPlayer Android TV uygulaması (v1.6.4)
├── android-phone-app/   # Kotlin + WebView + OkHttp Android telefon uygulaması (v1.2.2)
├── chrome-extension/    # Manifest V3 Chrome eklentisi (v1.6.4)
├── AGENTS.md            # Proje hafızası ve geliştirme kuralları
└── README.md
```

---

## 🚀 Kurulum ve Derleme

### 1. Android TV Uygulaması
1. APK'yı derlemek için PowerShell'de:
   ```powershell
   .\android-tv-app\build-apk.ps1
   ```
   *(Proje kökünde `TV-Handoff-v<sürüm>.apk` üretilir.)*
2. APK'yı Android TV'ye USB, "Send Files to TV" veya ADB ile kurun:
   ```powershell
   adb connect <TV_IP>:5555
   adb -s <TV_IP>:5555 install -r TV-Handoff-v1.6.4.apk
   adb -s <TV_IP>:5555 shell am start -n com.tvhandoff/.MainActivity
   ```
3. TV ekranında görünen yerel adresi not alın (ör. `192.168.1.195:8765`).

### 2. Chrome Eklentisi
1. Chrome'da `chrome://extensions` adresini açın.
2. Sağ üstten **Geliştirici modu (Developer mode)** anahtarını açın.
3. **Paketlenmemiş öğe yükle (Load unpacked)** butonuna tıklayıp `chrome-extension/` klasörünü seçin.
4. Eklenti penceresinde TV IP adresini girip **Test Et**'e tıklayın.

### 3. Android Telefon Uygulaması (`TV Handoff Mobile`)
1. APK'yı derlemek için PowerShell'de:
   ```powershell
   .\android-phone-app\build-apk.ps1
   ```
   *(Proje kökünde `TV-Handoff-Mobile-v<sürüm>.apk` üretilir.)*
2. Üretilen APK'yı Android telefonunuza kurun ve ayarlar bölümünden TV IP adresinizi girin.

---

## 🔌 Yerel HTTP API (`:8765`)

Android TV uygulaması yerel ağda aşağıdaki CORS destekli uç noktaları sunar:

| Yöntem | Uç Nokta | Açıklama |
| :--- | :--- | :--- |
| `GET` | `/status` | TV bağlantı durumu, aktif video/pozisyon, kuyruk bilgisi ve bölüm bitiş sinyali |
| `POST` | `/play` | Akış URL'si, HTTP başlıkları, altyazılar ve başlangıç saniyesiyle hemen oynat |
| `POST` | `/queue` | Akışı kendi başlıkları ve altyazılarıyla izleme kuyruğuna ekle |
| `POST` | `/control` | Uzaktan kumanda komutları (`play`, `pause`, `toggle`, `seek`, `stop`, `next`, `prev`, `clear_queue`) |
| `POST` | `/open-url` | YouTube vb. bağlantıları doğrudan TV'nin ilgili uygulamasında aç |

---

## 📜 Öne Çıkan Sürüm Geçmişi

### Chrome Eklentisi & Android TV
- **`v1.6.4`** — İçerik tabanlı akış yakalayıcı (`stream-hook.js` / `stream-bridge.js`) ile gizli uzantılı `#EXTM3U` / `<MPD` / `WEBVTT` akış tespiti.
- **`v1.6.3`** — Uzantısız HLS akış yakalama iyileştirmeleri, dizi genel sayfası bölüm taraması, dublaj akış filtresi düzeltmesi.
- **`v1.6.0–v1.6.2`** — Yeni logo ve animasyonlu splash ekranı, tek tıkla kuyruk temizleme, gelişmiş oynatıcı ayarları (kalite, hız, oran, altyazı stili, codec bilgisi) ve kararlı dahili Media3 ExoPlayer odağı.
- **`v1.5.0`** — Model B Oto-Sonraki Bölüm desteği ve DOM bölüm tarayıcısı.
- **`v1.4.0`** — Model A İzleme Kuyruğu, TV kumandasından Ses/Altyazı/Boyut seçimi ve İzleme Geçmişi.

### Android Telefon Uygulaması (`TV Handoff Mobile`)
- **`v1.2.2`** — Geometrik & yapısal bahis banner temizleyici + `MutationObserver` ile anlık dinamik temizlik.
- **`v1.2.1`** — Pre-roll video reklam otomatik atlayıcı (`≤65 sn` sessiz `16x` hızlandırma), boş VAST/VMAP yanıtı ve "Reklamı Geç" otomatik tıklama.
- **`v1.2.0`** — 3 katmanlı Reklam & Pop-under Kalkanı (`AdBlocker`), harici yönlendirme ve clickjacking overlay koruması.
- **`v1.1.0`** — Cross-origin iframe `DOCUMENT_START_SCRIPT`, pasif `StreamProber` ve akıllı reklam akışı eleme.
- **`v1.0.0`** — İlk sürüm: koyu tema tarayıcı, çift motorlu akış yakalama, Share hedefi, kuyruk ve TV kumandası.
