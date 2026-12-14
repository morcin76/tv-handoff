# TV Handoff — Proje Hafızası (`AGENTS.md`)

## Amaç
PC'de Chrome üzerinden izlenen videoları (YouTube, HLS `.m3u8`, DASH `.mpd`, `.mp4` ve altyazılar) ekran yansıtma (mirroring) yapmadan doğrudan aynı yerel ağdaki Android TV'ye devretmek. TV videoyu kendi donanım çözücüsüyle (4K/60fps kayıpsız) doğrudan internetten çeker; oynatma başladıktan sonra PC kapatılabilir.

## Mimari
- `chrome-extension/`: Manifest V3 Chrome eklentisi.
  - `background.js`: `webRequest` ile aktif sekmedeki medya akışlarını (`.m3u8`, `.mpd`, `.mp4`), altyazıları (`.vtt`, `.srt`) ve gerçek HTTP başlıklarını (`Referer`, `Origin`, `User-Agent`, `Cookie`) yakalar.
  - `popup.html` / `popup.css` / `popup.js`: TV IP/port ayarı, bağlantı testi, yakalanan akışları tek tıkla kaldığın saniyeden TV'ye gönderme, basit uzaktan kumanda ve tıklanabilir sürüm geçmişi.
  - `version.js`: `APP_VERSION` ve `CHANGELOG` kayıtları.
- `android-tv-app/`: Kotlin + Media3 (ExoPlayer) Android TV uygulaması (minSdk 21, targetSdk 34).
  - `HandoffServer.kt`: Yerel ağda `8765` portunu dinleyen hafif HTTP sunucu (`GET /status`, `POST /play`, `POST /queue`, `POST /control`, `POST /open-url`, CORS destekli).
  - `HandoffService.kt`: Sunucuyu arka planda canlı tutan Foreground Service.
  - `MainActivity.kt`: TV ana ekranı (yerel IP/port, durum, son oynatılan/kuyruk devamı, İzleme Geçmişi dialogu, tıklanabilir sürüm rozeti ve Changelog dialogu).
  - `PlayerActivity.kt`: Custom HTTP headers (`Referer`, `Origin`, `User-Agent`, `Cookie`), cross-protocol redirect, çoklu bölüm kuyruğu, TV kumandasıyla Ses/Altyazı/Boyut seçimi ve kaldığın saniyeden başlatma destekli Media3 ExoPlayer ekranı. YouTube linkleri doğrudan SmartTube / YouTube TV uygulamasında açılır.
  - `WatchHistoryStore.kt`: Son 15 videoyu ve kaldığı saniyeyi + altyazı boyut tercihini saklayan `SharedPreferences` deposu.
  - `AppVersion.kt`: Android tarafı `APP_VERSION` ve `CHANGELOG` sabitleri.
- `android-phone-app/`: Kotlin + WebView + OkHttp Android telefon uygulaması (`com.tvhandoff.mobile`, minSdk 23, targetSdk 34).
  - `MainActivity.kt`: Dahili koyu tema tarayıcı, yer imleri, reklam/pop-up engelleyici, çift motorlu akış yakalama (`shouldInterceptRequest` + `STREAM_HOOK_JS`), İzleme Kuyruğu, TV Uzaktan Kumanda, Android Paylaş (`ACTION_SEND`) hedefi ve tıklanabilir sürüm geçmişi.
  - `StreamSniffer.kt` / `StreamProber.kt` / `AdBlocker.kt` / `TvApiClient.kt` / `PrefsStore.kt` / `AppVersion.kt`: Cross-origin iframe `DOCUMENT_START_SCRIPT` + pasif OkHttp `StreamProber` ile akış/altyazı yakalama, 3 katmanlı reklam/pop-under/pre-roll/geometrik banner kalkanı, TV HTTP API istemcisi (`192.168.1.195:8765`), ayar/yer imi deposu ve mobil sürüm geçmişi (`v1.2.2`).

## Çalıştırma ve Kurulum
1. **Chrome Eklentisi**: `chrome://extensions` → Geliştirici modu → "Paketlenmemiş öğe yükle" → `chrome-extension/` klasörünü seç.
2. **Android TV Uygulaması**: `android-tv-app/build-apk.ps1` ile APK üretilir (`TV-Handoff-v<sürüm>.apk`). TV (`192.168.1.195:5555`) üzerine doğrudan ADB ile kurulur ve başlatılır:
   - `adb.exe`: `C:\Users\morci\AppData\Local\tv-handoff-toolchain\android-sdk\platform-tools\adb.exe`
   - Tek oturumda `adb connect 192.168.1.195:5555` → `adb -s 192.168.1.195:5555 install -r TV-Handoff-v<sürüm>.apk` → `adb -s 192.168.1.195:5555 shell am start -n com.tvhandoff/.MainActivity` → `http://192.168.1.195:8765/status` doğrulaması.
3. **Android Telefon Uygulaması (`TV Handoff Mobile`)**: `android-phone-app/build-apk.ps1` ile APK üretilir (`TV-Handoff-Mobile-v<sürüm>.apk`). Telefona doğrudan APK olarak kurulur.

## Sürümleme (SemVer) ve Sürüm Geçmişi Kuralı
- Mevcut sürüm (PC Eklenti + TV): `1.6.4` (2026-12-14) | Mobil (`android-phone-app/`): `1.2.2` (2026-12-14). GitHub reposu: `https://github.com/morcin76/tv-handoff`.
- Her hata düzeltmesinde `PATCH`, yeni özellikte `MINOR`, kırıcı değişiklikte `MAJOR` artırılır.
- Sürüm artırılırken tüm yerler senkronize güncellenir:
  1. `chrome-extension/manifest.json` (`version`)
  2. `chrome-extension/version.js` (`APP_VERSION` + `CHANGELOG`)
  3. `android-tv-app/app/build.gradle.kts` (`versionCode` + `versionName`)
  4. `android-tv-app/app/src/main/java/com/tvhandoff/AppVersion.kt` (`APP_VERSION` + `CHANGELOG`)
  5. Bu `AGENTS.md` dosyası.
