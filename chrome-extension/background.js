// TV Handoff — Background Service Worker
// Yakalanan medya akışlarını (HLS/DASH/MP4), altyazıları (.vtt/.srt) ve HTTP başlıklarını sekme bazlı saklar.

const MEDIA_URL_REGEX = /\.(m3u8?|mpd|mp4|m4v|webm|mkv)(\?.*|#.*|$)/i;
const DISGUISED_HLS_URL_REGEX = /(\/hls\/|\/m3u8\/|[?&][^=]*=.*m3u8|(?:^|\/)(?:master|playlist|manifest|index|stream)\.(?:txt|m3u|php|bin|dat)(?:\?.*|#.*|$))/i;
const SUBTITLE_URL_REGEX = /\.(vtt|srt)(\?.*|#.*|$)/i;
const SEGMENT_IGNORE_REGEX = /\.(ts|m4s|m4a|aac|mp3|ogg|opus|wav|flac|jpg|jpeg|png|webp|gif|css|js|woff2?)(\?.*|#.*|$)/i;
const TRACKING_IGNORE_REGEX = /(doubleclick|googlesyndication|google-analytics|adservice|adserver|adsystem|imasdk|ima3|analytics|telemetry|beacon|pixel|jwpltx|pubmatic|rubiconproject|openx|taboola|outbrain|exoclick|juicyads|trafficjunky|popads|propellerads|adnxs|criteo|spotx|springserve|aniview|vidazoo|mgid)/i;
const AD_MEDIA_REGEX = /(^|[\/_\-.?&=])(vast|vpaid|preroll|pre[-_]?roll|midroll|mid[-_]?roll|postroll|post[-_]?roll|ad[-_]?break|advert|commercial|reklam|promo[-_]?ad)([\/_\-.?&=]|$)/i;
// Sadece ses, sadece görüntü, altyazı veya önizleme akışlarını ele
const AUDIO_OR_VIDEO_ONLY_REGEX = /(^|[\/_\-.?&=])(audio[-_]?only|video[-_]?only|a[-_]?only|v[-_]?only|audio|sound|voice|aac|mp3|opus|subtitle|subtitles|caption|captions|thumb|thumbs|thumbnail|sprite|preview|teaser|storyboard)([\/_\-.?&=]|$)/i;
const MASTER_HLS_REGEX = /(^|[\/_\-.])(master|playlist|manifest|index|nm\.php)([\/_\-.?]|$)/i;
const CHILD_HLS_REGEX = /(^|[\/_\-.])(nl\.php|chunklist|prog_index|media[_-]?\d*|variant|rendition|subplaylist|sublist[_-]?\d*|720p?|1080p?|480p?|360p?|240p?|1440p?|2160p?|4k|hd|sd)([\/_\-.?]|$)/i;

const MEDIA_CONTENT_TYPES = [
  "application/vnd.apple.mpegurl",
  "application/x-mpegurl",
  "audio/mpegurl",
  "application/dash+xml",
  "video/mp4",
  "video/webm",
  "video/x-matroska",
  "video/quicktime"
];

const SUBTITLE_CONTENT_TYPES = [
  "text/vtt",
  "application/x-subrip",
  "text/srt"
];

const IMPORTANT_HEADERS = new Set([
  "referer",
  "origin",
  "user-agent",
  "cookie",
  "authorization"
]);

// requestId -> { headers, tabId, url, timestamp }
const pendingRequestHeaders = new Map();
// url -> { headers, timestamp } (stream-hook.js içerik tespiti için son başlık önbelleği)
const recentHeadersByUrl = new Map();

function normalizeHeaders(requestHeaders = [], initiator = "") {
  const result = {};
  for (const h of requestHeaders) {
    if (!h || !h.name || !h.value) continue;
    const lower = h.name.toLowerCase();
    if (IMPORTANT_HEADERS.has(lower)) {
      result[h.name] = h.value;
    }
  }
  // Iframe'den yapılan isteklerde Referer/Origin eksikse initiator'ı kullan
  if (initiator && initiator.startsWith("http")) {
    const cleanOrigin = initiator.replace(/\/+$/, "");
    const hasReferer = Object.keys(result).some((k) => k.toLowerCase() === "referer");
    const hasOrigin = Object.keys(result).some((k) => k.toLowerCase() === "origin");
    if (!hasReferer) result["Referer"] = `${cleanOrigin}/`;
    if (!hasOrigin) result["Origin"] = cleanOrigin;
  }
  return result;
}

function detectMediaKind(url, contentType = "") {
  const ct = contentType.toLowerCase();
  const u = url.toLowerCase();

  if (ct.includes("mpegurl") || /\.m3u8?(\?|$|#)/.test(u) || DISGUISED_HLS_URL_REGEX.test(u)) return "HLS";
  if (ct.includes("dash+xml") || /\.mpd(\?|$|#)/.test(u)) return "DASH";
  if (ct.includes("video/mp4") || /\.(mp4|m4v)(\?|$|#)/.test(u)) return "MP4";
  if (ct.includes("video/webm") || /\.webm(\?|$|#)/.test(u)) return "WEBM";
  if (ct.includes("matroska") || /\.mkv(\?|$|#)/.test(u)) return "MKV";
  return "VIDEO";
}

function isMasterPlaylist(kind, url) {
  if (kind !== "HLS" && kind !== "DASH") return false;
  const lower = url.toLowerCase();
  if (CHILD_HLS_REGEX.test(lower)) return false;
  return MASTER_HLS_REGEX.test(lower);
}

function isChildVariantPlaylist(kind, url) {
  if (kind !== "HLS") return false;
  const lower = url.toLowerCase();
  return CHILD_HLS_REGEX.test(lower);
}

function getStreamHost(url) {
  try {
    return new URL(url).hostname.toLowerCase();
  } catch {
    return "";
  }
}

function getStreamDedupeKey(url) {
  try {
    const u = new URL(url);
    return `${u.origin}${u.pathname}`.toLowerCase();
  } catch {
    return url.toLowerCase();
  }
}

function getStreamPriority(kind, url) {
  let score = 0;
  if (kind === "HLS") score += 100;
  else if (kind === "DASH") score += 90;
  else if (kind === "MP4") score += 70;
  else score += 50;

  if (isMasterPlaylist(kind, url)) {
    score += 50;
  } else if (isChildVariantPlaylist(kind, url)) {
    score -= 30;
  }
  return score;
}

function filterVisibleStreams(streams = []) {
  // Aynı hostta ana (master) HLS akışı varsa, o hosttaki alt (video-only/audio-only/chunklist/nl.php) listeleri gizle
  const masterHosts = new Set(
    streams
      .filter((s) => s.isMaster)
      .map((s) => getStreamHost(s.url))
      .filter(Boolean)
  );

  const filtered = streams.filter((s) => {
    const host = getStreamHost(s.url);
    if (s.kind === "HLS" && !s.isMaster && host && masterHosts.has(host)) {
      return false;
    }
    return true;
  });

  // Hiçbir şey kalmadıysa (beklenmedik durum) orijinali döndür
  const visible = filtered.length > 0 ? filtered : streams;
  return visible.map((s, idx) => ({
    ...s,
    isRecommended: idx === 0
  }));
}

function isYouTubeUrl(url = "") {
  return /^https?:\/\/(www\.|m\.)?(youtube\.com\/(watch|shorts|live)|youtu\.be\/)/i.test(url);
}

async function getTabState(tabId) {
  const key = `tab_${tabId}`;
  const data = await chrome.storage.session.get(key);
  return data[key] || { streams: [], subtitles: [] };
}

async function saveTabState(tabId, state) {
  const key = `tab_${tabId}`;
  await chrome.storage.session.set({ [key]: state });
  await updateBadge(tabId, state);
}

async function clearTabState(tabId) {
  const key = `tab_${tabId}`;
  await chrome.storage.session.remove(key);
  try {
    const tab = await chrome.tabs.get(tabId);
    if (tab && isYouTubeUrl(tab.url)) {
      await chrome.action.setBadgeText({ tabId, text: "YT" });
      await chrome.action.setBadgeBackgroundColor({ tabId, color: "#ef4444" });
      return;
    }
  } catch (_) {}
  try {
    await chrome.action.setBadgeText({ tabId, text: "" });
  } catch (_) {}
}

async function updateBadge(tabId, state) {
  try {
    const tab = await chrome.tabs.get(tabId);
    if (tab && isYouTubeUrl(tab.url)) {
      await chrome.action.setBadgeText({ tabId, text: "YT" });
      await chrome.action.setBadgeBackgroundColor({ tabId, color: "#ef4444" });
      return;
    }
    const visibleStreams = filterVisibleStreams(state.streams);
    const count = visibleStreams.length;
    await chrome.action.setBadgeText({
      tabId,
      text: count > 0 ? String(count) : ""
    });
    if (count > 0) {
      await chrome.action.setBadgeBackgroundColor({ tabId, color: "#10b981" });
    }
  } catch (_) {
    // Sekme kapanmış olabilir
  }
}

async function recordStream(tabId, item) {
  if (tabId < 0) return;
  if (AUDIO_OR_VIDEO_ONLY_REGEX.test(item.url)) return;
  if (AD_MEDIA_REGEX.test(item.url)) return;

  const state = await getTabState(tabId);
  const resolvedMaster = typeof item.isMaster === "boolean" ? item.isMaster : isMasterPlaylist(item.kind, item.url);
  const enriched = {
    ...item,
    isMaster: resolvedMaster,
    priority:
      typeof item.priority === "number"
        ? item.priority
        : getStreamPriority(item.kind, item.url) + (resolvedMaster ? 50 : 0),
    dedupeKey: getStreamDedupeKey(item.url)
  };

  // Aynı URL veya aynı host+pathname (ör. tekrarlı nl.php?v=...) varsa üzerine yaz
  const existingIdx = state.streams.findIndex(
    (s) => s.url === enriched.url || (s.dedupeKey && s.dedupeKey === enriched.dedupeKey)
  );
  if (existingIdx >= 0) {
    state.streams[existingIdx] = {
      ...state.streams[existingIdx],
      ...enriched,
      headers: { ...state.streams[existingIdx].headers, ...enriched.headers },
      capturedAt: enriched.capturedAt
    };
  } else {
    state.streams.unshift(enriched);
  }

  // Öncelik (ana akış en üstte) ve yakalanma zamanına göre sırala
  state.streams.sort((a, b) => {
    if (b.priority !== a.priority) return b.priority - a.priority;
    return b.capturedAt - a.capturedAt;
  });
  state.streams = state.streams.slice(0, 20);

  await saveTabState(tabId, state);
  maybeDispatchPendingAutoNext(tabId, state).catch(() => {});
}

async function recordSubtitle(tabId, item) {
  if (tabId < 0) return;
  const state = await getTabState(tabId);
  if (!state.subtitles.some((s) => s.url === item.url)) {
    state.subtitles.unshift(item);
    state.subtitles = state.subtitles.slice(0, 10);
    await saveTabState(tabId, state);
  }
}

// 1) İstek başlıklarını yakala
chrome.webRequest.onBeforeSendHeaders.addListener(
  (details) => {
    if (details.tabId < 0) return;
    if (!details.url.startsWith("http")) return;
    if (TRACKING_IGNORE_REGEX.test(details.url)) return;
    if (AD_MEDIA_REGEX.test(details.url)) return;

    const headers = normalizeHeaders(details.requestHeaders, details.initiator || "");
    if (details.type === "xmlhttprequest" || details.type === "other" || !SEGMENT_IGNORE_REGEX.test(details.url)) {
      recentHeadersByUrl.set(details.url, { headers, timestamp: Date.now() });
      if (recentHeadersByUrl.size > 300) {
        const cutoff = Date.now() - 60000;
        for (const [u, val] of recentHeadersByUrl.entries()) {
          if (val.timestamp < cutoff) recentHeadersByUrl.delete(u);
        }
      }
    }

    if (SEGMENT_IGNORE_REGEX.test(details.url)) return;

    pendingRequestHeaders.set(details.requestId, {
      headers,
      tabId: details.tabId,
      url: details.url,
      timestamp: Date.now()
    });

    // Eski kayıtları temizle
    if (pendingRequestHeaders.size > 400) {
      const cutoff = Date.now() - 30000;
      for (const [reqId, val] of pendingRequestHeaders.entries()) {
        if (val.timestamp < cutoff) pendingRequestHeaders.delete(reqId);
      }
    }

    // URL uzantısından doğrudan medya veya altyazı tespiti
    if (SUBTITLE_URL_REGEX.test(details.url)) {
      recordSubtitle(details.tabId, {
        url: details.url,
        label: extractFileName(details.url) || "Altyazı",
        headers,
        capturedAt: Date.now()
      });
      return;
    }

    if (MEDIA_URL_REGEX.test(details.url)) {
      const kind = detectMediaKind(details.url);
      recordStream(details.tabId, {
        url: details.url,
        kind,
        priority: getStreamPriority(kind, details.url),
        headers,
        capturedAt: Date.now()
      });
    }
  },
  { urls: ["<all_urls>"] },
  ["requestHeaders", "extraHeaders"]
);

// 2) Uzantısız video/playlist akışlarını Content-Type üzerinden yakala
chrome.webRequest.onHeadersReceived.addListener(
  (details) => {
    if (details.tabId < 0) return;
    const saved = pendingRequestHeaders.get(details.requestId);
    pendingRequestHeaders.delete(details.requestId);

    if (details.statusCode < 200 || details.statusCode >= 400) return;
    if (!details.url.startsWith("http")) return;
    if (TRACKING_IGNORE_REGEX.test(details.url)) return;
    if (AD_MEDIA_REGEX.test(details.url)) return;
    if (SEGMENT_IGNORE_REGEX.test(details.url)) return;

    const ctHeader = (details.responseHeaders || []).find(
      (h) => h.name && h.name.toLowerCase() === "content-type"
    );
    const contentType = ctHeader ? ctHeader.value.toLowerCase() : "";
    if (!contentType) return;

    const headers = saved
      ? saved.headers
      : normalizeHeaders([], details.initiator || "");

    if (SUBTITLE_CONTENT_TYPES.some((t) => contentType.includes(t))) {
      recordSubtitle(details.tabId, {
        url: details.url,
        label: extractFileName(details.url) || "Altyazı",
        headers,
        capturedAt: Date.now()
      });
      return;
    }

    const isTextOrOctet =
      contentType.includes("text/plain") ||
      contentType.includes("octet-stream") ||
      contentType.includes("application/x-www-form-urlencoded");
    const isDisguisedHls = isTextOrOctet && DISGUISED_HLS_URL_REGEX.test(details.url);

    if (MEDIA_CONTENT_TYPES.some((t) => contentType.includes(t)) || isDisguisedHls) {
      // Çok küçük video önizlemelerini atlamak için content-length kontrolü (mp4/webm için < 300KB atla)
      const clHeader = (details.responseHeaders || []).find(
        (h) => h.name && h.name.toLowerCase() === "content-length"
      );
      const isPlaylist =
        isDisguisedHls || contentType.includes("mpegurl") || contentType.includes("dash+xml");
      if (!isPlaylist && clHeader) {
        const size = parseInt(clHeader.value, 10);
        if (!Number.isNaN(size) && size > 0 && size < 300 * 1024) {
          return;
        }
      }

      const kind = isDisguisedHls ? "HLS" : detectMediaKind(details.url, contentType);
      recordStream(details.tabId, {
        url: details.url,
        kind,
        priority: getStreamPriority(kind, details.url),
        headers,
        capturedAt: Date.now()
      });
    }
  },
  { urls: ["<all_urls>"] },
  ["responseHeaders"]
);

// Sekme navigasyonunda temizle / YouTube rozeti göster
chrome.tabs.onUpdated.addListener((tabId, changeInfo, tab) => {
  if (changeInfo.status === "loading" && changeInfo.url) {
    clearTabState(tabId);
  } else if (changeInfo.status === "complete" && tab?.url && isYouTubeUrl(tab.url)) {
    chrome.action.setBadgeText({ tabId, text: "YT" }).catch(() => {});
    chrome.action.setBadgeBackgroundColor({ tabId, color: "#ef4444" }).catch(() => {});
  } else if (changeInfo.status === "complete") {
    onTabCompleteForAutoNext(tabId).catch(() => {});
  }
});

chrome.tabs.onRemoved.addListener((tabId) => {
  chrome.storage.session.remove(`tab_${tabId}`).catch(() => {});
});

// ============================================================
// Model B: Oto-Sonraki Bölüm (PC Açıkken — Taze Akış Yakalama)
// ============================================================

const AUTO_NEXT_ALARM = "tv_handoff_autonext_poll";
const DEFAULT_AUTO_NEXT = {
  enabled: false,
  tvBaseUrl: "",
  sourceTabId: null,
  pageQueue: [],
  pausePc: true,
  pendingHandoff: null, // { tabId, targetUrl, title, startedAt }
  statusText: ""
};

let fastPollTimer = null;
let handoffSettleTimer = null;

async function getAutoNextState() {
  const data = await chrome.storage.local.get({ autoNextState: DEFAULT_AUTO_NEXT });
  return { ...DEFAULT_AUTO_NEXT, ...(data.autoNextState || {}) };
}

async function setAutoNextState(patch) {
  const current = await getAutoNextState();
  const next = { ...current, ...patch };
  await chrome.storage.local.set({ autoNextState: next });
  await syncAutoNextScheduler(next);
  return next;
}

async function syncAutoNextScheduler(state) {
  const shouldPoll = Boolean(state.enabled && state.tvBaseUrl && (state.pageQueue.length > 0 || state.pendingHandoff));
  if (shouldPoll) {
    try {
      await chrome.alarms.create(AUTO_NEXT_ALARM, { periodInMinutes: 0.5 });
    } catch (_) {}
    if (!fastPollTimer) {
      fastPollTimer = setInterval(() => {
        pollTvForAutoNext().catch(() => {});
      }, 5000);
    }
  } else {
    try {
      await chrome.alarms.clear(AUTO_NEXT_ALARM);
    } catch (_) {}
    if (fastPollTimer) {
      clearInterval(fastPollTimer);
      fastPollTimer = null;
    }
  }
}

chrome.alarms.onAlarm.addListener((alarm) => {
  if (alarm.name === AUTO_NEXT_ALARM) {
    pollTvForAutoNext().catch(() => {});
  }
});

async function pollTvForAutoNext() {
  const state = await getAutoNextState();
  if (!state.enabled || !state.tvBaseUrl) {
    await syncAutoNextScheduler(state);
    return;
  }

  // Bekleyen taze akış yakalama zaman aşımı (45 sn)
  if (state.pendingHandoff) {
    const elapsed = Date.now() - (state.pendingHandoff.startedAt || 0);
    if (elapsed > 45000) {
      await setAutoNextState({
        pendingHandoff: null,
        statusText: "Akış otomatik yakalanamadı (45sn) — sekmeyi kontrol edin."
      });
    }
    return;
  }

  if (!state.pageQueue.length) {
    await syncAutoNextScheduler(state);
    return;
  }

  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 3000);
    const res = await fetch(`${state.tvBaseUrl}/status`, { signal: controller.signal });
    clearTimeout(timer);
    if (!res.ok) return;
    const tv = await res.json();

    const qSize = Number(tv.queueSize || 0);
    const qIdx = Number(tv.queueIndex || 0);
    const hasMoreModelA = qSize > 1 && qIdx < qSize - 1;

    if (tv.ended === true && !hasMoreModelA) {
      await advanceToNextPageEpisode();
    }
  } catch (_) {
    // TV kapalı veya ağ geçici olarak ulaşılamıyor
  }
}

async function advanceToNextPageEpisode() {
  const state = await getAutoNextState();
  if (!state.tvBaseUrl) {
    return { ok: false, error: "TV adresi kayıtlı değil." };
  }
  if (!state.pageQueue.length) {
    return { ok: false, error: "Sayfa kuyruğu boş." };
  }

  const [nextItem, ...rest] = state.pageQueue;
  let targetTabId = state.sourceTabId;

  // Mevcut kaynak sekme hâlâ açıksa onu kullan, yoksa yeni sekme aç
  let tabExists = false;
  if (typeof targetTabId === "number") {
    try {
      await chrome.tabs.get(targetTabId);
      tabExists = true;
    } catch (_) {
      tabExists = false;
    }
  }

  if (tabExists) {
    await chrome.tabs.update(targetTabId, { url: nextItem.url });
  } else {
    const created = await chrome.tabs.create({ url: nextItem.url, active: false });
    targetTabId = created.id;
  }

  await clearTabState(targetTabId);
  await setAutoNextState({
    sourceTabId: targetTabId,
    pageQueue: rest,
    pendingHandoff: {
      tabId: targetTabId,
      targetUrl: nextItem.url,
      title: nextItem.title || nextItem.url,
      startedAt: Date.now()
    },
    statusText: `Yükleniyor: ${nextItem.title || nextItem.url}`
  });

  return { ok: true, item: nextItem };
}

async function onTabCompleteForAutoNext(tabId) {
  const state = await getAutoNextState();
  if (!state.pendingHandoff || state.pendingHandoff.tabId !== tabId) return;

  // Sayfa yüklendikten 2.5 sn sonra hâlâ akış yakalanmadıysa video/play butonunu nazikçe tetikle
  setTimeout(async () => {
    const latest = await getAutoNextState();
    if (!latest.pendingHandoff || latest.pendingHandoff.tabId !== tabId) return;
    const tabState = await getTabState(tabId);
    if (filterVisibleStreams(tabState.streams).length > 0) {
      await maybeDispatchPendingAutoNext(tabId, tabState);
      return;
    }
    try {
      await chrome.scripting.executeScript({
        target: { tabId, allFrames: true },
        func: () => {
          const v = document.querySelector("video");
          if (v && v.paused) {
            try { v.muted = true; v.play().catch(() => {}); } catch (_) {}
          }
          const playBtn = document.querySelector(
            '.vjs-big-play-button, .jw-display-icon-container, .plyr__control--overlaid, button[aria-label*="Play" i], button[aria-label*="Oynat" i]'
          );
          if (playBtn) {
            try { playBtn.click(); } catch (_) {}
          }
        }
      });
    } catch (_) {}
  }, 2500);
}

async function maybeDispatchPendingAutoNext(tabId, tabState) {
  const state = await getAutoNextState();
  const pending = state.pendingHandoff;
  if (!pending || pending.tabId !== tabId) return;

  const visible = filterVisibleStreams(tabState.streams);
  if (!visible.length) return;

  const top = visible[0];
  if (top.isMaster) {
    if (handoffSettleTimer) {
      clearTimeout(handoffSettleTimer);
      handoffSettleTimer = null;
    }
    await dispatchCapturedStreamToTv(tabId, pending, top, tabState.subtitles || [], state);
    return;
  }

  // Master HLS gelmesi için kısa bir 2.5 sn pencere bekle, gelmezse mevcut en iyi akışı gönder
  if (!handoffSettleTimer) {
    handoffSettleTimer = setTimeout(async () => {
      handoffSettleTimer = null;
      const freshState = await getAutoNextState();
      if (!freshState.pendingHandoff || freshState.pendingHandoff.tabId !== tabId) return;
      const freshTab = await getTabState(tabId);
      const freshVisible = filterVisibleStreams(freshTab.streams);
      if (!freshVisible.length) return;
      await dispatchCapturedStreamToTv(
        tabId,
        freshState.pendingHandoff,
        freshVisible[0],
        freshTab.subtitles || [],
        freshState
      );
    }, 2500);
  }
}

async function dispatchCapturedStreamToTv(tabId, pending, stream, subtitles, state) {
  // Çift gönderimi önlemek için önce pendingHandoff'u temizle
  await setAutoNextState({
    pendingHandoff: null,
    statusText: `TV'ye gönderiliyor: ${pending.title}`
  });

  let finalTitle = pending.title;
  try {
    const tab = await chrome.tabs.get(tabId);
    if (tab?.title && tab.title.trim()) {
      finalTitle = tab.title.trim();
    }
  } catch (_) {}

  const subPayload = subtitles.length > 0
    ? [{ url: subtitles[0].url, label: subtitles[0].label || "Altyazı", lang: "tr" }]
    : [];

  try {
    const res = await fetch(`${state.tvBaseUrl}/play`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        url: stream.url,
        pageUrl: pending.targetUrl,
        title: finalTitle,
        kind: stream.kind || "",
        positionSec: 0,
        headers: stream.headers || {},
        subtitles: subPayload,
        isYouTube: false
      })
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);

    if (state.pausePc) {
      try {
        await chrome.scripting.executeScript({
          target: { tabId, allFrames: true },
          func: () => {
            document.querySelectorAll("video").forEach((v) => {
              try { v.pause(); } catch (_) {}
            });
          }
        });
      } catch (_) {}
    }

    const remaining = (await getAutoNextState()).pageQueue.length;
    await setAutoNextState({
      statusText: remaining > 0
        ? `Gönderildi: ${finalTitle} (${remaining} bölüm kaldı)`
        : `Son bölüm gönderildi: ${finalTitle}`
    });
  } catch (err) {
    await setAutoNextState({
      statusText: `Gönderim hatası: ${err.message}`
    });
  }
}

// Service worker uyandığında zamanlayıcıyı geri yükle
getAutoNextState().then((s) => syncAutoNextScheduler(s)).catch(() => {});

// Popup ve içerik betikleri ile mesajlaşma
chrome.runtime.onMessage.addListener((msg, sender, sendResponse) => {
  if (msg.type === "REPORT_DISCOVERED_STREAM" && sender?.tab?.id >= 0 && msg.url) {
    const cached = recentHeadersByUrl.get(msg.url);
    const headers = cached ? { ...cached.headers } : {};
    if (msg.frameUrl && msg.frameUrl.startsWith("http")) {
      const hasReferer = Object.keys(headers).some((k) => k.toLowerCase() === "referer");
      const hasOrigin = Object.keys(headers).some((k) => k.toLowerCase() === "origin");
      if (!hasReferer) headers["Referer"] = msg.frameUrl;
      if (!hasOrigin) {
        try {
          headers["Origin"] = new URL(msg.frameUrl).origin;
        } catch (_) {}
      }
    }
    const kind = msg.kind || "HLS";
    const isMaster = Boolean(msg.isMaster);
    recordStream(sender.tab.id, {
      url: msg.url,
      kind,
      isMaster,
      priority: (kind === "HLS" ? 100 : kind === "DASH" ? 90 : 70) + (isMaster ? 60 : 10),
      headers,
      capturedAt: Date.now()
    }).then(() => sendResponse({ ok: true }));
    return true;
  }
  if (msg.type === "REPORT_DISCOVERED_SUBTITLE" && sender?.tab?.id >= 0 && msg.url) {
    const cached = recentHeadersByUrl.get(msg.url);
    const headers = cached ? { ...cached.headers } : {};
    recordSubtitle(sender.tab.id, {
      url: msg.url,
      label: extractFileName(msg.url) || "Altyazı",
      headers,
      capturedAt: Date.now()
    }).then(() => sendResponse({ ok: true }));
    return true;
  }
  if (msg.type === "GET_TAB_MEDIA") {
    getTabState(msg.tabId).then((state) =>
      sendResponse({
        ...state,
        streams: filterVisibleStreams(state.streams)
      })
    );
    return true;
  }
  if (msg.type === "CLEAR_TAB_MEDIA") {
    clearTabState(msg.tabId).then(() => sendResponse({ ok: true }));
    return true;
  }
  if (msg.type === "GET_AUTO_NEXT_STATE") {
    getAutoNextState().then((state) => sendResponse(state));
    return true;
  }
  if (msg.type === "UPDATE_AUTO_NEXT_STATE") {
    setAutoNextState(msg.patch || {}).then((state) => sendResponse(state));
    return true;
  }
  if (msg.type === "TRIGGER_NEXT_PAGE_NOW") {
    advanceToNextPageEpisode().then((res) => sendResponse(res));
    return true;
  }
});

function extractFileName(url) {
  try {
    const parsed = new URL(url);
    const parts = parsed.pathname.split("/").filter(Boolean);
    return parts[parts.length - 1] || "";
  } catch {
    return "";
  }
}
