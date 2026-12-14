package com.tvhandoff.mobile

import android.net.Uri

/**
 * Cok katmanli dahili reklam, bahis banner'i, pop-under ve gorunmez tiklama tuzagi engelleyici.
 * 1) Ag seviyesi host + URL engelleme (shouldInterceptRequest)
 * 2) Harici bahis/pop-under yonlendirme kalkani (shouldOverrideUrlLoading)
 * 3) Kozmetik CSS + window.open + gorunmez overlay temizleyici (DOCUMENT_START_SCRIPT)
 */
object AdBlocker {

    // Bilinen reklam, pop-under, tracker, VAST/IMA ve bahis-reklam agi hostlari
    private val BLOCKED_HOST_REGEX = Regex(
        """(doubleclick|googlesyndication|google-analytics|googletagmanager|googleadservices|adservice|adserver|adsystem|imasdk|ima3|analytics|telemetry|beacon|pixel|jwpltx|pubmatic|rubiconproject|openx|taboola|outbrain|exoclick|juicyads|trafficjunky|popads|popcash|propellerads|adnxs|criteo|spotx|springserve|aniview|vidazoo|mgid|hilltopads|clickadu|adsterra|adcash|popunder|pushwoosh|onesignal|mc\.yandex\.ru|yandex\.ru/metrika|bidvertiser|revcontent|adblade|adroll|adform|adcolony|applovin|unityads|vungle|chartboost|inmobi|mopub|smartadserver|yieldmo|sharethrough|triplelift|casalemedia|indexexchange|sovrn|33across|gumgum|teads|outbrain|zedo|undertone|conversantmedia|mediavine|adthrive|ezoic|monetag|onclickalgo|onclickperformance|acscdn|tsyndicate|realsrv|magsrv|pemsrv|dolohen|propu\.sh|pushame|notifpush|inpagepush|richpush|evadav|galaksion|rollerads|trafee|losPollos|mybid|kadam|daoclick|adskeeper|lentainform|marketgid|directadvert|bet365|1xbet|betwon|holigan|matbet|jojobet|grandpasha|casibom|sahabet|onwin|rexbet|bets10|mobilbahis|jetbahis|discountcasino|bahiscom|meritking|marsbahis|tipobet|betist|supertotobet|mariobet|extrabet|ultrabet|vdcasino|bycasino|fixbet|betoffice|pinbahis|sekabet|klasbahis|imajbet|pasacasino|piabet|tempobet|youwin|hepsibahis|superbahis|betboo|cratosslot|kingroyal|tarafbet|matadorbet|padisahbet|zbahis|tulipbet|restbet|betpas|betnano|betpark|betebet|betgram|betper|betkanyon|betlike|betpipo|betvole|betmatik|betbaba|betturkey|betzmark|betgaranti|betroad|hovarda|intobet|genzobet|davegas|betchip|milyar|hitbet|nerobet|wslot|turkbet|bahsegel|casinometropol|casinomaxi|anadolucasino|eliteslot|kavbet|fenomenbet|maltcasino|asya?bahis|kralbet|biabet|limanbet|maksibet|polobet|routebet|pusulabet|celtabet|lidyabet|perabet|modabet|setrabet|supertoto|dinamobet|golegol|vevobahis|yorkbet|jokerbet|nerobet|bahisal|betine|redwin|winbir|esbet|tumbet|betyap|hizlicasino|paribahis|lordcasino|royalbet|betcio|betkom|starzbet|olabahis|palacebet|mroyun|forvetbet)""",
        RegexOption.IGNORE_CASE
    )

    // Kesin reklam/VAST/pop-under script veya medya yollari (host + path)
    private val BLOCKED_PATH_REGEX = Regex(
        """(/(vast|vmap|vpaid|preroll|pre[-_]?roll|midroll|postroll|popunder|pop[-_]?up|ad[-_]?banner|ad[-_]?script|adtag|reklam|reklamlar|ads[-_]?banner|bet[-_]?banner|casino[-_]?banner)(/|\.|_|-|$)|/ads?/|/adserver/|/pagead/|/gampad/|pop\.js|popunder\.js|adblock|fuckadblock|blockadblock|vast\.xml|vmap\.xml|ads\.xml|ad\.xml)""",
        RegexOption.IGNORE_CASE
    )

    private val VAST_URL_REGEX = Regex("""(vast|vmap|adtag|preroll|midroll|postroll|reklam.*\.xml|ads?\.xml)""", RegexOption.IGNORE_CASE)

    fun isVastUrl(url: String): Boolean = VAST_URL_REGEX.containsMatchIn(url)

    // Pop-under / yonlendirme icin sik kullanilan link kisaltma ve tracker domain'leri
    private val REDIRECT_SHORTENER_HOST_REGEX = Regex(
        """(^|\.)(bit\.ly|tinyurl\.com|cutt\.ly|rebrand\.ly|t\.ly|rb\.gy|shorturl\.at|is\.gd|v\.gd|ow\.ly|buff\.ly|adf\.ly|bc\.vc|ouo\.io|shrinkme\.io|clk\.sh|exe\.io|tr\.link|lnk\.to|linktr\.ee|t\.me|telegram\.me|wa\.me)$""",
        RegexOption.IGNORE_CASE
    )

    // Video/player veya normal navigasyon icin izin verilen harici domain'ler
    private val TRUSTED_EXTERNAL_HOST_REGEX = Regex(
        """(^|\.)(google\.com|google\.com\.tr|youtube\.com|youtu\.be|vimeo\.com|dailymotion\.com|ok\.ru|odnoklassniki\.ru|vk\.com|sibnet\.ru|vidmoly\.\w+|molystream\.\w+|filemoon\.\w+|streamtape\.\w+|dood\w*\.\w+|mixdrop\.\w+|upstream\.\w+|voe\.\w+|uqload\.\w+|vidoza\.\w+|netu\.\w+|hqq\.\w+|fembed\.\w+|cloudflare\.com|challenges\.cloudflare\.com|hcaptcha\.com|recaptcha\.net|gstatic\.com|googleapis\.com|jsdelivr\.net|cdnjs\.cloudflare\.com)$""",
        RegexOption.IGNORE_CASE
    )

    fun shouldBlockRequest(url: String, isMainFrame: Boolean): Boolean {
        val u = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        if (BLOCKED_HOST_REGEX.containsMatchIn(host)) return true
        if (!isMainFrame) {
            val path = u.path?.lowercase() ?: ""
            if (BLOCKED_PATH_REGEX.containsMatchIn(path)) return true
        }
        return false
    }

    /**
     * Sayfa icindeki tiklamayla baska bir siteye zorla yonlendirmeyi (pop-under / bahis sitesi) engeller.
     * - Bilinen bahis/reklam/kisaltma domain'leri her zaman engellenir.
     * - Kullanici adres cubugundan veya yer iminden gitmediyse ve hedef domain mevcut siteden
     *   farkli + guvenilir video/arama domain'i degilse pop-under olarak engellenir.
     */
    fun shouldBlockNavigation(targetUrl: String, currentPageUrl: String, userTypedOrBookmarked: Boolean): Boolean {
        if (userTypedOrBookmarked) return false
        val targetUri = runCatching { Uri.parse(targetUrl) }.getOrNull() ?: return false
        val targetHost = targetUri.host?.lowercase() ?: return false

        if (BLOCKED_HOST_REGEX.containsMatchIn(targetHost)) return true
        if (REDIRECT_SHORTENER_HOST_REGEX.containsMatchIn(targetHost)) return true

        val currentHost = runCatching { Uri.parse(currentPageUrl).host?.lowercase() }.getOrNull() ?: return false
        if (currentHost.isBlank()) return false

        // Ayni site (veya alt domain) icindeki gezintiye her zaman izin ver
        if (sameRootDomain(targetHost, currentHost)) return false

        // Google aramadan bir siteye tiklandiginda izin ver
        if (currentHost.contains("google.")) return false

        // Bilinen video/player/captcha hostlarina izin ver
        if (TRUSTED_EXTERNAL_HOST_REGEX.containsMatchIn(targetHost)) return false

        // Dizi/film sitesindeyken tamamen alakasiz baska bir domain'e firlatma -> pop-under engelle!
        return true
    }

    private fun sameRootDomain(hostA: String, hostB: String): Boolean {
        val a = extractRootDomain(hostA)
        val b = extractRootDomain(hostB)
        return a.isNotBlank() && a == b
    }

    private fun extractRootDomain(host: String): String {
        val clean = host.lowercase().removePrefix("www.").removePrefix("m.")
        val parts = clean.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return clean
        // .com.tr, .co.uk gibi ikili TLD'ler icin son 3 parcayi al
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in setOf("com.tr", "net.tr", "org.tr", "co.uk", "com.br")) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }

    // Tum frame'lere (cross-origin iframe dahil) document_start aninda enjekte edilen
    // kozmetik reklam temizleyici + window.open engelleme + gorunmez tiklama katmani kalkani
    val ADBLOCK_JS: String = """
        (function() {
          if (window.__tvHandoffAdBlock) return;
          window.__tvHandoffAdBlock = true;

          // 1) Pop-up / yeni pencere acmayi engelle
          try {
            window.open = function() {
              try { if (window.TVHandoffBridge) window.TVHandoffBridge.onAdBlocked(); } catch (_) {}
              return null;
            };
          } catch (_) {}

          // 2) Kozmetik CSS: Bilinen reklam, bahis banner'i, sticky/floating ad ve pop-up kutularini gizle
          var CSS = [
            'ins.adsbygoogle, .adsbygoogle, [id^="google_ads"], [id^="div-gpt-ad"],',
            '.reklam, .reklamlar, .reklam-alani, .reklam-kutusu, .reklam-ust, .reklam-alt, .reklam-sag, .reklam-sol,',
            '[class*="reklam"], [id*="reklam"],',
            '.ad-banner, .ads-banner, .ad-box, .ads-box, .ad-container, .ads-container, .ad-wrapper, .ads-wrapper,',
            '.sticky-ad, .floating-ad, .popup-ad, .overlay-ad, .banner-ad, .top-ad, .bottom-ad, .side-ad, .video-ad,',
            '.sponsor-banner, .bet-banner, .casino-banner, .bahis-banner,',
            'iframe[src*="doubleclick"], iframe[src*="googlesyndication"], iframe[src*="reklam"], iframe[src*="banner"], iframe[src*="bet"], iframe[src*="casino"], iframe[src*="bahis"],',
            'a[target="_blank"][href*="bet"] img, a[target="_blank"][href*="casino"] img, a[target="_blank"][href*="bahis"] img, a[target="_blank"][href*="slot"] img, a[target="_blank"][href*="bonus"] img, a[target="_blank"][href*="1x"] img, a[target="_blank"][href*="pasha"] img, a[target="_blank"][href*="casi"] img, a[target="_blank"][href*="holigan"] img, a[target="_blank"][href*="jojo"] img, a[target="_blank"][href*="matbet"] img, a[target="_blank"][href*="saha"] img, a[target="_blank"][href*="onwin"] img',
            '{ display: none !important; visibility: hidden !important; opacity: 0 !important; pointer-events: none !important; max-height: 0 !important; overflow: hidden !important; }'
          ].join('\n');

          function injectCss() {
            try {
              var parent = document.head || document.documentElement;
              if (!parent || document.getElementById('__tvh_adblock_css')) return;
              var st = document.createElement('style');
              st.id = '__tvh_adblock_css';
              st.textContent = CSS;
              parent.appendChild(st);
            } catch (_) {}
          }
          injectCss();

          var AD_LINK_RE = /(bet365|1xbet|betwon|holigan|matbet|jojobet|grandpasha|casibom|sahabet|onwin|rexbet|bets10|mobilbahis|jetbahis|bahis|casino|slot|spin|maxwin|winbet|deneme[-_]?bonus|meritking|marsbahis|tipobet|betist|supertotobet|mariobet|extrabet|ultrabet|vdcasino|fixbet|pinbahis|sekabet|klasbahis|imajbet|pasacasino|piabet|tempobet|youwin|tarafbet|matadorbet|padisahbet|zbahis|tulipbet|restbet|betpas|betpark|betebet|betgram|betkanyon|betvole|betmatik|betroad|hovarda|intobet|genzobet|betchip|milyar|hitbet|nerobet|bahsegel|maltcasino|kralbet|biabet|limanbet|maksibet|polobet|pusulabet|celtabet|lidyabet|perabet|dinamobet|golegol|vevobahis|jokerbet|betine|redwin|tumbet|paribahis|lordcasino|royalbet|betcio|betkom|starzbet|olabahis|venombet|exonbet|radissonbet|kareasbet|operabet|galyabet|mrwinbet|tekelbet|reklam|popunder|banner|\/go\/|\/git\/|\/out\/|\/redirect|bit\.ly|cutt\.ly|t2m\.io|rebrand\.ly|t\.me\/)/i;
          var BANNER_META_RE = /(bet|win|spin|slot|casino|bahis|bonus|reklam|banner|sponsor|promo)/i;

          function isExternalOrBlankLink(a) {
            try {
              if (!a) return false;
              var target = (a.getAttribute('target') || '').toLowerCase();
              var rel = (a.getAttribute('rel') || '').toLowerCase();
              if (target === '_blank' || rel.indexOf('sponsored') !== -1 || rel.indexOf('nofollow') !== -1) return true;
              var href = a.href || '';
              if (/^https?:\/\//i.test(href)) {
                var lh = new URL(href).hostname.replace(/^www\./, '').toLowerCase();
                var ph = (window.location.hostname || '').replace(/^www\./, '').toLowerCase();
                if (lh && ph && lh !== ph) return true;
              }
            } catch (_) {}
            return false;
          }

          function hideEl(el) {
            if (!el || el.__tvhHidden) return;
            el.__tvhHidden = true;
            try {
              el.style.setProperty('display', 'none', 'important');
              el.style.setProperty('visibility', 'hidden', 'important');
              el.style.setProperty('pointer-events', 'none', 'important');
              el.style.setProperty('height', '0', 'important');
              el.style.setProperty('margin', '0', 'important');
              el.style.setProperty('padding', '0', 'important');
              if (window.TVHandoffBridge) window.TVHandoffBridge.onAdBlocked();
            } catch (_) {}
          }

          function hideWithEmptyParent(el) {
            hideEl(el);
            try {
              var p = el.parentElement;
              if (p && p.tagName !== 'BODY' && p.tagName !== 'HTML' && !p.querySelector('video, iframe, input')) {
                var visibleKids = 0;
                for (var c = 0; c < p.children.length; c++) {
                  if (!p.children[c].__tvhHidden) visibleKids++;
                }
                if (visibleKids === 0 && (p.innerText || '').trim().length < 25) {
                  hideEl(p);
                }
              }
            } catch (_) {}
          }

          function sweepDom() {
            injectCss();
            try {
              // 3) Bahis/reklam linklerini ve geometrik yatay banner seritlerini (width/height >= 3.0) gizle
              var links = document.querySelectorAll('a[href]');
              for (var i = 0; i < links.length; i++) {
                var a = links[i];
                if (a.__tvhHidden) continue;
                var href = a.getAttribute('href') || '';
                var fullHref = a.href || href;
                if (AD_LINK_RE.test(href) || AD_LINK_RE.test(fullHref)) {
                  hideWithEmptyParent(a);
                  continue;
                }

                // Header/nav icindeki site logosuna dokunma
                var inNav = false;
                try { inNav = !!a.closest('header, nav'); } catch (_) {}
                var extOrBlank = isExternalOrBlankLink(a);

                var media = a.querySelector('img, picture, canvas, video');
                if (media && (!inNav || extOrBlank)) {
                  var src = (media.getAttribute('src') || media.currentSrc || '').toLowerCase();
                  var alt = ((media.getAttribute('alt') || '') + ' ' + (a.getAttribute('title') || '')).toLowerCase();
                  var rect = media.getBoundingClientRect();
                  var w = rect.width || media.naturalWidth || 0;
                  var h = rect.height || media.naturalHeight || 0;
                  var ratio = (w > 0 && h > 0) ? (w / h) : 0;

                  var isWideBanner = w >= 180 && h >= 22 && h <= 145 && ratio >= 3.0;
                  var isGifBanner = /\.gif(\?|#|$)/i.test(src) && w >= 150 && ratio >= 2.2;
                  var isMetaAd = extOrBlank && (BANNER_META_RE.test(src) || BANNER_META_RE.test(alt));

                  if (isMetaAd || isGifBanner || (isWideBanner && (extOrBlank || (a.innerText || '').trim().length < 8))) {
                    hideWithEmptyParent(a);
                    continue;
                  }
                }
              }

              // 3b) <a> icinde olmayan bagimsiz yatay .gif/.webp bahis banner gorselleri
              var imgs = document.querySelectorAll('img');
              for (var g = 0; g < imgs.length; g++) {
                var img = imgs[g];
                if (img.__tvhHidden) continue;
                var isrc = (img.getAttribute('src') || '').toLowerCase();
                var r = img.getBoundingClientRect();
                if (r.width >= 180 && r.height >= 22 && r.height <= 145 && (r.width / r.height) >= 3.2) {
                  var inHeader = false;
                  try { inHeader = !!img.closest('header, nav'); } catch (_) {}
                  if (!inHeader && (/\.gif(\?|#|$)/i.test(isrc) || BANNER_META_RE.test(isrc) || BANNER_META_RE.test(img.alt || ''))) {
                    hideWithEmptyParent(img);
                  }
                }
              }

              // 4) Gorunmez tiklama katmani (clickjacking / pop-under overlay) temizle
              var vw = window.innerWidth || 360;
              var vh = window.innerHeight || 640;
              var all = document.querySelectorAll('div, a, section, aside');
              for (var j = 0; j < all.length; j++) {
                var el = all[j];
                if (el.__tvhHidden || el.tagName === 'BODY' || el.tagName === 'HTML') continue;
                var cs = window.getComputedStyle(el);
                if (!cs) continue;
                var pos = cs.position;
                if (pos !== 'fixed' && pos !== 'absolute') continue;
                var z = parseInt(cs.zIndex, 10);
                if (isNaN(z) || z < 900) continue;
                if (el.querySelector('video, iframe, input')) continue;
                var rect = el.getBoundingClientRect();
                var coversLarge = rect.width >= vw * 0.65 && rect.height >= vh * 0.45;
                var isTransparent = cs.opacity === '0' || cs.backgroundColor === 'rgba(0, 0, 0, 0)' || cs.backgroundColor === 'transparent';
                var hasAlmostNoText = ((el.innerText || '').trim().length < 5) && !el.querySelector('img');
                if (coversLarge && (isTransparent || hasAlmostNoText)) {
                  hideEl(el);
                }
              }

              // 5) "Reklami Gec / Skip Ad" butonlarini sinif VE metin bazli otomatik tikla
              var skipBtns = document.querySelectorAll('.ytp-ad-skip-button, .ytp-skip-ad-button, .jw-skip, .vjs-skip-ad, [class*="skip-ad"], [class*="skipAd"], [id*="skip-ad"], .reklam-gec, .reklami-gec');
              for (var k = 0; k < skipBtns.length; k++) {
                try {
                  var b = skipBtns[k];
                  if (b.offsetParent !== null) {
                    b.click();
                    if (window.TVHandoffBridge) window.TVHandoffBridge.onAdBlocked();
                  }
                } catch (_) {}
              }
              var SKIP_TEXT_RE = /^(reklam[ıi]\s*(ge[çc]|atla)|skip\s*ad|skip)$/i;
              var clickables = document.querySelectorAll('button, a, div, span');
              for (var m = 0; m < clickables.length; m++) {
                try {
                  var c = clickables[m];
                  if (c.children.length > 1 || c.offsetParent === null) continue;
                  var t = (c.textContent || '').trim();
                  if (t.length >= 4 && t.length <= 22 && SKIP_TEXT_RE.test(t)) {
                    c.click();
                    if (window.TVHandoffBridge) window.TVHandoffBridge.onAdBlocked();
                  }
                } catch (_) {}
              }
            } catch (_) {}
          }

          // 6) Pre-roll kisa video reklamlarini (<= 65 sn) aninda sessize al, 16x hizlandir ve sonuna sar
          // (YouTube/Shorts/sosyal medya haric — sadece dizi/film siteleri ve player iframe'lerinde)
          var SOCIAL_HOST_RE = /(^|\.)(youtube\.com|youtu\.be|instagram\.com|tiktok\.com|twitter\.com|x\.com|facebook\.com|twitch\.tv)$/i;
          var skipShortVideoAds = !SOCIAL_HOST_RE.test(window.location.hostname || '');

          function handleVideoAdSkip(v) {
            if (!skipShortVideoAds || !v) return;
            try {
              var dur = v.duration;
              if (!isNaN(dur) && isFinite(dur) && dur > 1 && dur <= 65) {
                if (!v.__tvhAdSkipped) {
                  v.__tvhAdSkipped = true;
                  v.__tvhPrevMuted = v.muted;
                  if (window.TVHandoffBridge) window.TVHandoffBridge.onAdBlocked();
                }
                v.muted = true;
                try { v.playbackRate = 16.0; } catch (_) { try { v.playbackRate = 8.0; } catch (_) {} }
                if (v.currentTime < dur - 0.25) {
                  try { v.currentTime = Math.max(0, dur - 0.05); } catch (_) {}
                }
              } else if (dur > 65 && v.__tvhAdSkipped) {
                // Asil dizi/film basladi — hizi ve sesi normale dondur
                v.__tvhAdSkipped = false;
                try { v.playbackRate = 1.0; } catch (_) {}
                if (v.__tvhPrevMuted === false) {
                  try { v.muted = false; } catch (_) {}
                }
              }
            } catch (_) {}
          }

          if (skipShortVideoAds) {
            document.addEventListener('loadedmetadata', function(e) {
              if (e.target && e.target.tagName === 'VIDEO') handleVideoAdSkip(e.target);
            }, true);
            document.addEventListener('playing', function(e) {
              if (e.target && e.target.tagName === 'VIDEO') handleVideoAdSkip(e.target);
            }, true);
            document.addEventListener('timeupdate', function(e) {
              if (e.target && e.target.tagName === 'VIDEO') handleVideoAdSkip(e.target);
            }, true);
            setInterval(function() {
              try {
                var vids = document.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) handleVideoAdSkip(vids[i]);
              } catch (_) {}
            }, 250);
          }

          // Reklam linklerine tiklanirsa yonlendirmeyi iptal et
          document.addEventListener('click', function(e) {
            try {
              var t = e.target;
              while (t && t !== document) {
                if (t.tagName === 'A' && t.href && AD_LINK_RE.test(t.href)) {
                  e.preventDefault();
                  e.stopImmediatePropagation();
                  hideEl(t);
                  return false;
                }
                t = t.parentElement;
              }
            } catch (_) {}
          }, true);

          document.addEventListener('DOMContentLoaded', function() {
            sweepDom();
            setTimeout(sweepDom, 350);
            try {
              var moTimer = null;
              var mo = new MutationObserver(function() {
                if (moTimer) return;
                moTimer = setTimeout(function() { moTimer = null; sweepDom(); }, 250);
              });
              mo.observe(document.documentElement || document.body, { childList: true, subtree: true });
            } catch (_) {}
          });
          window.addEventListener('load', sweepDom);
          setInterval(sweepDom, 1500);
        })();
    """.trimIndent()
}
