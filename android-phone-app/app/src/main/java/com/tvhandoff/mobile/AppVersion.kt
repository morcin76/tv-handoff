package com.tvhandoff.mobile

data class ChangelogEntry(
    val version: String,
    val date: String,
    val changes: List<String>
)

object AppVersion {
    const val VERSION = "1.2.2"

    val CHANGELOG = listOf(
        ChangelogEntry(
            version = "1.2.2",
            date = "2026-12-14",
            changes = listOf(
                "Geometrik & yapısal bahis banner temizleyici: Dizipal vb. sitelerde sayfa boyunca dizilen tüm ince-uzun yatay bahis banner'ları (genişlik/yükseklik ≥ 3.0, GIF/harici/yönlendirme linkleri) marka adından bağımsız olarak boşluk bırakmadan gizlenir.",
                "MutationObserver ile dinamik eklenen reklam banner'ları sayfa yüklenirken anında temizlenir."
            )
        ),
        ChangelogEntry(
            version = "1.2.1",
            date = "2026-12-14",
            changes = listOf(
                "Pre-roll video reklam otomatik atlayıcı: Dizipal vb. sitelerde filmden önce art arda gelen ≤65 sn kısa reklam videoları anında sessize alınıp 16x hızlandırılır ve sonuna sarılır; asıl film başlayınca hız ve ses normale döner.",
                "Boş VAST/VMAP yanıtı: VAST/preroll reklam istekleri timeout bekletmeden geçerli boş VAST XML ile anında kapatılır.",
                "Metin tabanlı 'Reklamı Geç / Reklamı Atla / Skip Ad' butonlarına otomatik tıklama eklendi."
            )
        ),
        ChangelogEntry(
            version = "1.2.0",
            date = "2026-12-14",
            changes = listOf(
                "3 katmanlı güçlü Reklam & Pop-under Kalkanı (AdBlocker): 100+ reklam/tracker/bahis ağı ve VAST/preroll istekleri ağ seviyesinde kesilir.",
                "Harici siteye fırlatma (pop-under / bahis yönlendirmesi) engelleyici: Dizi sayfasındayken tıklama ile başka domain'e zorla yönlendirme otomatik bloke edilir.",
                "Kozmetik reklam temizleyici + şeffaf tıklama tuzağı (clickjacking overlay) engelleyici: Bahis banner'ları, pop-up pencereler (window.open) ve videonun üstündeki görünmez reklam katmanları tüm iframe'lerde otomatik temizlenir; 'Reklamı Geç' butonları otomatik tıklanır."
            )
        ),
        ChangelogEntry(
            version = "1.1.0",
            date = "2026-12-14",
            changes = listOf(
                "Cross-origin iframe akış yakalama: WebView DOCUMENT_START_SCRIPT ile Dizibox, Dizipal ve diğer harici oynatıcı iframe'lerinin içindeki gizli uzantılı HLS/DASH/MP4 ve altyazılar artık doğrudan yakalanıyor.",
                "Pasif arka plan akış tarayıcısı (StreamProber): Uzantısız veya gizli uzantılı (.txt/.png/.php) akışları Content-Type ve #EXTM3U / <MPD / MP4 başlığından WebView'i yavaşlatmadan tespit eder.",
                "Akıllı reklam eleme: 75 saniyeden kısa HLS reklam/intro listeleri, <350 KB küçük MP4 klipler ve bahis/reklam URL'leri otomatik elenir; gerçek dizi akışları her zaman en üstte önerilir.",
                "Iframe içindeki videolarda kaldığın saniyeden TV'de başlatma ve gerçekçi WebView User-Agent uyumluluğu iyileştirildi."
            )
        ),
        ChangelogEntry(
            version = "1.0.0",
            date = "2026-12-14",
            changes = listOf(
                "İlk sürüm: Android telefondan aynı ağdaki TV Handoff (Android TV) uygulamasına doğrudan video devri.",
                "Dahili koyu tema tarayıcı, yer imleri ve reklam/pop-up engelleyici.",
                "Çift motorlu akış yakalama: Ağ istekleri + içerik tabanlı (#EXTM3U / <MPD / WEBVTT) kanca ile gizli uzantılı HLS/DASH/MP4 ve altyazı tespiti.",
                "Cookie, Referer, Origin ve User-Agent başlıklarının otomatik aktarımı; kaldığın saniyeden TV'de başlatma.",
                "Android Paylaş (Share) menüsü desteği: YouTube veya web sayfalarını doğrudan TV'ye veya dahili tarayıcıya gönderme.",
                "İzleme Kuyruğu ve dahili TV uzaktan kumandası (±15 sn, duraklat, durdur, önceki/sonraki bölüm)."
            )
        )
    )
}
