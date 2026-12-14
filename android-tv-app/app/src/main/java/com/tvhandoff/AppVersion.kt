package com.tvhandoff

data class ChangelogEntry(
    val version: String,
    val date: String,
    val changes: List<String>
)

object AppVersion {
    const val VERSION = "1.6.4"

    val CHANGELOG = listOf(
        ChangelogEntry(
            version = "1.6.4",
            date = "2026-12-14",
            changes = listOf(
                "Chrome eklentisine içerik tabanlı (#EXTM3U / <MPD / WEBVTT) akış yakalayıcı eklendi; Dizibox (DBX Pro) gibi gizli uzantılı oynatıcılardan akışlar gerçek başlıklarla yakalanır."
            )
        ),
        ChangelogEntry(
            version = "1.6.3",
            date = "2026-12-14",
            changes = listOf(
                "Chrome eklentisinde gizli/uzantısız HLS akış (DBX Pro vb.) yakalama, dizi genel sayfası bölüm taraması ve eski arka plan servisi yenileme uyarısı eklendi."
            )
        ),
        ChangelogEntry(
            version = "1.6.2",
            date = "2026-12-14",
            changes = listOf(
                "Harici oynatıcı desteği kaldırıldı: Korumalı web akışlarının gerektirdiği özel HTTP başlıkları (Referer, Origin, Cookie, User-Agent) ve TLS/HTTP2 desteği harici oynatıcılara Intent ile aktarılamadığı için tüm videolar doğrudan kararlı dahili Media3 ExoPlayer ile oynatılır."
            )
        ),
        ChangelogEntry(
            version = "1.6.1",
            date = "2026-12-14",
            changes = listOf(
                "Açılış (Splash) ekranı görünür ve animasyonlu hale getirildi: Uygulama açıldığında büyük TV Handoff logosu ve başlığı ~1.4 sn gösterilip ana ekrana yumuşak geçiş yapar."
            )
        ),
        ChangelogEntry(
            version = "1.6.0",
            date = "2026-12-14",
            changes = listOf(
                "TV kuyruğunu tek tıkla temizleme eklendi: Ana ekrandan ('🗑 Kuyruğu Temizle'), oynatıcı kuyruk menüsünden ve Chrome eklentisinden ('clear_queue') aktif kuyruk temizlenebilir.",
                "Dahili oynatıcı ayarları genişletildi: Video kalitesi/çözünürlük seçici, ekran oranı/zoom (Fit/Zoom/Fill), oynatma hızı (0.5x–2.0x), altyazı renk ve kenarlık stilleri, ileri/geri atlama süresi (±5/10/15/30 sn), tekrar modu ve akış/codec bilgisi.",
                "Harici oynatıcı desteği eklendi: TV ana ekranından veya izlerken VLC, Nova Video Player, MX Player, Just Player, MPV, Kodi gibi kurulu oynatıcılar seçilebilir.",
                "Yeni TV Handoff logosu, Android TV banner'ı ve animasyonlu açılış (splash) ekranı eklendi."
            )
        ),
        ChangelogEntry(
            version = "1.5.0",
            date = "2026-12-14",
            changes = listOf(
                "Faz 2 — Model B (Oto-Sonraki Bölüm) uyumu: Bölüm doğal olarak bittiğinde TV ekranında bilgi kartı gösterilir ve /status üzerinden bitiş sinyali bildirilir.",
                "Manuel durdurma (stop) durumunda bitiş sinyali sıfırlanarak istenmeyen otomatik geçiş engellenir."
            )
        ),
        ChangelogEntry(
            version = "1.4.0",
            date = "2026-12-14",
            changes = listOf(
                "Model A İzleme Kuyruğu (POST /queue) eklendi: Her bölüm kendi HTTP başlıkları ve altyazılarıyla saklanır, bölüm bitince otomatik sıradakine geçilir (PC kapalıyken bile).",
                "TV kumandasına (▲ / Menü) Ses Dili seçici, Altyazı seçici, Altyazı Boyutu (Küçük–Çok Büyük) ve Kuyruk bölüm listesi eklendi.",
                "İzleme Geçmişi eklendi: Son 15 video ve kaldığın saniye TV'de kaydedilir, ana ekrandan PC'ye dokunmadan devam edilebilir."
            )
        ),
        ChangelogEntry(
            version = "1.3.2",
            date = "2026-12-14",
            changes = listOf(
                "v1.3.0–v1.3.1 ile eklenen Sezon Kuyruğu (POST /playlist), bölüm geçiş kartı ve TV içi StreamResolver yapılandırmaları geri alındı; kararlı v1.2.0 yapısına dönüldü."
            )
        ),
        ChangelogEntry(
            version = "1.3.1",
            date = "2026-12-14",
            changes = listOf(
                "StreamResolver'da VAST/VPAID/pre-roll reklam istekleri engellendi ve gizli WebView sesi susturuldu.",
                "Pre-roll .mp4 reklamlarının asıl bölümün önüne geçmesini önlemek için HLS ana akış önceliği ve 'Reklamı Geç / Skip' otomatik tıklama eklendi."
            )
        ),
        ChangelogEntry(
            version = "1.3.0",
            date = "2026-12-14",
            changes = listOf(
                "Sezon Kuyruğu (POST /playlist) ve TV içi arka plan StreamResolver (WebView) eklendi: PC kapalıyken bile bölümler arası taze akış çözülerek geçiş yapılır.",
                "Bölüm bittiğinde isteğe bağlı 'Sonraki Bölüme Geç' kartı ve TV kumandasında Yukarı (▲) tuşuyla tüm bölüm listesi açma eklendi.",
                "Ana ekrana aktif sezon kuyruğuna devam etme butonu eklendi."
            )
        ),
        ChangelogEntry(
            version = "1.2.0",
            date = "2026-12-13",
            changes = listOf(
                "POST /open-url uç noktası eklendi: Chrome'dan gönderilen sayfa linkleri doğrudan TV'deki Yandex Browser TV (yoksa diğer tarayıcı) üzerinden açılır.",
                "HTTP 403 site engeli durumunda kullanıcıya TV Tarayıcısında Aç önerisi gösterilmeye başlandı."
            )
        ),
        ChangelogEntry(
            version = "1.1.0",
            date = "2026-12-13",
            changes = listOf(
                "Varsayılan olarak desteklenen en yüksek çözünürlük ve bit hızı seçimi etkinleştirildi.",
                "Varsayılan ses ve altyazı dili mevcutsa otomatik Türkçe (tr) olarak seçilmeye başlandı.",
                "Seçilen video çözünürlüğü ve ses dili loglanmaya başlandı."
            )
        ),
        ChangelogEntry(
            version = "1.0.3",
            date = "2026-12-13",
            changes = listOf(
                "ExoPlayer HTTP motoru OkHttpDataSource (HTTP/2 + modern TLS) ile değiştirildi; Cloudflare korumalı akışlardaki HTTP 403 hatası giderildi.",
                "Referer mevcutken eksik kalan Origin ve Accept-Language başlıkları otomatik eklenmeye başlandı.",
                "Oynatma hatalarında tam HTTP durum kodu, URL ve sunucu yanıtı loglanmaya başlandı."
            )
        ),
        ChangelogEntry(
            version = "1.0.2",
            date = "2026-12-13",
            changes = listOf(
                "Uzantısız HLS/DASH akışları (.php vb.) için medya türü desteği eklendi.",
                "Iframe oynatıcıları için otomatik Referer/Origin ve Accept başlık fallback'i eklendi (HTTP 403 düzeltmesi)."
            )
        ),
        ChangelogEntry(
            version = "1.0.1",
            date = "2026-12-13",
            changes = listOf(
                "Hata düzeltmesi: /status sorgusunda ExoPlayer'a arka plan thread'inden erişilmesi kaynaklı çökme giderildi."
            )
        ),
        ChangelogEntry(
            version = "1.0.0",
            date = "2026-12-13",
            changes = listOf(
                "İlk sürüm: Yerel ağ üzerinden doğrudan video akışı alıcı sunucusu (port 8765).",
                "Media3 ExoPlayer ile donanım hızlandırmalı 4K/60fps HLS (.m3u8), DASH (.mpd) ve MP4 oynatma.",
                "Referer, Origin, User-Agent ve Cookie başlıklarıyla korumalı video akışlarına tam destek.",
                "Altyazı (.vtt / .srt) ve kaldığın saniyeden başlatma desteği.",
                "YouTube linklerini doğrudan SmartTube veya YouTube TV uygulamasında açma.",
                "Oynatma başladıktan sonra PC kapatılsa dahi kesintisiz devam."
            )
        )
    )
}
