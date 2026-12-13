const APP_VERSION = "1.5.0";

const CHANGELOG = [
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
