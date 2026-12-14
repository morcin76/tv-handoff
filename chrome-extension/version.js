const APP_VERSION = "1.6.4";

const CHANGELOG = [
  {
    version: "1.6.4",
    date: "2026-12-14",
    changes: [
      "İçerik tabanlı akış yakalama (stream-hook.js) eklendi: Dizibox (DBX Pro) gibi URL uzantısını ve Content-Type başlığını gizleyen oynatıcılarda #EXTM3U / <MPD / WEBVTT akışları gerçek HTTP başlıklarıyla birlikte otomatik yakalanır."
    ]
  },
  {
    version: "1.6.3",
    date: "2026-12-14",
    changes: [
      "Gizli/uzantısız HLS akış yakalama güçlendirildi: text/plain veya octet-stream dönen (ör. DBX Pro / .txt / /hls/) oynatıcılar ve iframe Performance Resource yedek taraması eklendi.",
      "Türkçe dublajlı akışların yanlışlıkla elenmesine yol açan 'dub' / 'ads?' filtreleri düzeltildi.",
      "Oto-Sonraki Bölüm tarayıcısı artık dizi genel (bölüm listesi) sayfalarındaki tüm bölümleri de tarayabilir; eski arka plan servisi tespit edilirse yenileme uyarısı gösterilir."
    ]
  },
  {
    version: "1.6.2",
    date: "2026-12-14",
    changes: [
      "Harici oynatıcı desteği kaldırıldı: Web akışlarının gerektirdiği Referer/Origin/Cookie/TLS başlıkları Android Intent üzerinden harici oynatıcılara güvenilir aktarılamadığı ve hata döndürdüğü için yalnızca kararlı dahili Media3 ExoPlayer (OkHttp) oynatıcısı bırakıldı."
    ]
  },
  {
    version: "1.6.1",
    date: "2026-12-14",
    changes: [
      "Android TV uygulamasına görünür, animasyonlu açılış (splash) ekranı eklendi."
    ]
  },
  {
    version: "1.6.0",
    date: "2026-12-14",
    changes: [
      "TV kuyruğunu tek tıkla temizleme eklendi: Hem TV ana ekranından, hem oynatıcı kuyruk menüsünden, hem de Chrome eklentisinden ('🗑 TV Kuyruğunu Temizle') TV kuyruğu silinebilir.",
      "Gelişmiş oynatıcı ayarları eklendi: Video kalitesi/çözünürlük seçici, ekran oranı/zoom (Fit/Zoom/Fill), oynatma hızı (0.5x–2.0x), altyazı renk/arka plan stili, ileri/geri atlama süresi (±5/10/15/30 sn), tekrar modu ve canlı akış/codec istatistikleri.",
      "Harici oynatıcı desteği eklendi: TV'de kurulu VLC, Nova Video Player, MX Player, Just Player, MPV veya Kodi gibi oynatıcılar varsayılan olarak seçilebilir veya izlerken tek tıkla devredilebilir.",
      "Yeni TV Handoff logosu, Android TV launcher banner'ı, açılış ekranı (splash) ve Chrome eklenti ikonları yenilendi."
    ]
  },
  {
    version: "1.5.0",
    date: "2026-12-14",
    changes: [
      "Faz 2 — Model B 'Oto-Sonraki Bölüm (PC Açıkken)' eklendi: TV'de bölüm bitince Chrome gerçek sekmede sıradaki bölüm sayfasını açıp taze akışı otomatik TV'ye gönderir (token süresi dolmaz, Cloudflare/reklam engeline takılmaz).",
      "Açık sekmeden tek tıkla sonraki bölüm linklerini toplayan '🔍 Sayfadan Bölümleri Tara' ve manuel '+ Bu Sayfayı Ekle' / '⏭ Sıradakini Şimdi Aç' kontrolleri eklendi.",
      "Model A (PC kapalıyken kuyruk) + Model B (PC açıkken taze link) hibrit olarak birlikte çalışır."
    ]
  },
  {
    version: "1.4.0",
    date: "2026-12-14",
    changes: [
      "Model A İzleme Kuyruğu eklendi: Yakalanan video akışlarını (+ Kuyruk) sıraya dizip tek tıkla TV'ye gönderin; PC kapalıyken bile bölümler art arda oynar.",
      "TV aktifken yeni bölümleri mevcut kuyruğun sonuna ekleme (+ TV'ye Ekle) ve kumandaya Önceki/Sonraki Bölüm (⏮/⏭) kontrolleri eklendi.",
      "Akıllı akış filtreleme güçlendirildi: Reklam/VAST/VPAID/pre-roll akışları otomatik elenir, en iyi akış '⭐ Önerilen' olarak öne çıkarılır."
    ]
  },
  {
    version: "1.3.2",
    date: "2026-12-14",
    changes: [
      "v1.3.0–v1.3.1 ile eklenen Sezon Kuyruğu (Playlist) ve TV içi StreamResolver yapılandırmaları verimsiz çalıştığı için geri alındı; uygulama kararlı v1.2.0 mimarisine döndürüldü."
    ]
  },
  {
    version: "1.3.1",
    date: "2026-12-14",
    changes: [
      "TV içi StreamResolver'da video öncesi reklam (VAST/VPAID/pre-roll MP4) engelleme, 'Reklamı Geç' otomatik tıklama ve HLS ana akış önceliği eklendi."
    ]
  },
  {
    version: "1.3.0",
    date: "2026-12-14",
    changes: [
      "Sezon Kuyruğu (Playlist) desteği eklendi: Dizi/sezon sayfalarındaki görünür bölümler otomatik toplanıp tek tıkla TV'ye gönderilir.",
      "PC kapalıyken TV bir sonraki bölümün taze akışını kendi içinde çözümleyip ExoPlayer'da (1080p + Türkçe ses) oynatır.",
      "Kumandaya Önceki/Sonraki Bölüm (⏮/⏭) kontrolleri eklendi."
    ]
  },
  {
    version: "1.2.0",
    date: "2026-12-13",
    changes: [
      "Tek tıkla 'Bu Sayfayı TV Tarayıcısında Aç' özelliği eklendi (Cloudflare WAF engelli siteler için aktif sekmeyi doğrudan TV'deki Yandex Tarayıcı'da açar)."
    ]
  },
  {
    version: "1.1.0",
    date: "2026-12-13",
    changes: [
      "TV oynatıcısında varsayılan olarak en yüksek çözünürlük ve Türkçe ses/altyazı seçimi eklendi.",
      "Sadece ses, sadece görüntü veya tekrarlı alt HLS listeleri (nl.php, chunklist vb.) gizlenerek liste sadeleştirildi.",
      "Ana akışlar (master / nm.php) en üste sabitlendi ve ★ Ana Akış etiketi eklendi."
    ]
  },
  {
    version: "1.0.3",
    date: "2026-12-13",
    changes: [
      "Android TV oynatıcısı DefaultHttpDataSource yerine OkHttpDataSource (HTTP/2 + modern TLS) motoruna geçirildi; Cloudflare korumalı HLS akışlarındaki HTTP 403 hatası giderildi.",
      "Referer mevcutken eksik kalan Origin ve Accept-Language başlıkları otomatik tamamlanmaya başlandı."
    ]
  },
  {
    version: "1.0.2",
    date: "2026-12-13",
    changes: [
      "Iframe video oynatıcıları için initiator tabanlı otomatik Referer/Origin yakalama eklendi (HTTP 403 düzeltmesi).",
      "Uzantısız HLS/DASH akışları (.php vb.) için medya türü (kind) TV'ye doğrudan iletilmeye başlandı."
    ]
  },
  {
    version: "1.0.1",
    date: "2026-12-13",
    changes: [
      "Hata düzeltmesi: Android TV'de /status sorgusu sırasında oluşan ExoPlayer thread çökmesi giderildi."
    ]
  },
  {
    version: "1.0.0",
    date: "2026-12-13",
    changes: [
      "İlk sürüm: Chrome'dan Android TV'ye doğrudan video akışı (URL + Headers + saniye) devri.",
      "HLS (.m3u8), DASH (.mpd), MP4/WebM/MKV ve YouTube otomatik tespiti.",
      "Referer, Origin, User-Agent ve Cookie başlıklarının otomatik aktarımı.",
      "Altyazı (.vtt / .srt) otomatik yakalama ve TV'ye gönderme.",
      "Kaldığın saniyeden başlatma, gönderince PC'de otomatik duraklatma ve TV uzaktan kumanda."
    ]
  }
];
