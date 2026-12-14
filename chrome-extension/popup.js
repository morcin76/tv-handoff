// TV Handoff — Popup Controller

const els = {
  versionBadge: document.getElementById("versionBadge"),
  statusDot: document.getElementById("statusDot"),
  statusText: document.getElementById("statusText"),
  testConnBtn: document.getElementById("testConnBtn"),
  tvIpInput: document.getElementById("tvIpInput"),
  tvPortInput: document.getElementById("tvPortInput"),
  resumePosCheck: document.getElementById("resumePosCheck"),
  pausePcCheck: document.getElementById("pausePcCheck"),
  detectedTime: document.getElementById("detectedTime"),
  remoteCard: document.getElementById("remoteCard"),
  remoteTitle: document.getElementById("remoteTitle"),
  remoteQueueBadge: document.getElementById("remoteQueueBadge"),
  remoteTime: document.getElementById("remoteTime"),
  remotePrevBtn: document.getElementById("remotePrevBtn"),
  remoteNextBtn: document.getElementById("remoteNextBtn"),
  tvQueueBar: document.getElementById("tvQueueBar"),
  tvQueueBarText: document.getElementById("tvQueueBarText"),
  clearTvQueueBtn: document.getElementById("clearTvQueueBtn"),
  queueSection: document.getElementById("queueSection"),
  queueCountBadge: document.getElementById("queueCountBadge"),
  queueList: document.getElementById("queueList"),
  clearQueueBtn: document.getElementById("clearQueueBtn"),
  sendQueueBtn: document.getElementById("sendQueueBtn"),
  appendQueueBtn: document.getElementById("appendQueueBtn"),
  autoNextToggle: document.getElementById("autoNextToggle"),
  autoNextBody: document.getElementById("autoNextBody"),
  autoNextStatus: document.getElementById("autoNextStatus"),
  scanNextPagesBtn: document.getElementById("scanNextPagesBtn"),
  addCurrentPageBtn: document.getElementById("addCurrentPageBtn"),
  pageQueueList: document.getElementById("pageQueueList"),
  pageQueueFooter: document.getElementById("pageQueueFooter"),
  triggerNextPageBtn: document.getElementById("triggerNextPageBtn"),
  clearPageQueueBtn: document.getElementById("clearPageQueueBtn"),
  subtitleSection: document.getElementById("subtitleSection"),
  subtitleSelect: document.getElementById("subtitleSelect"),
  mediaList: document.getElementById("mediaList"),
  clearListBtn: document.getElementById("clearListBtn"),
  openInBrowserBtn: document.getElementById("openInBrowserBtn"),
  manualUrlInput: document.getElementById("manualUrlInput"),
  manualSendBtn: document.getElementById("manualSendBtn"),
  toast: document.getElementById("toast"),
  changelogModal: document.getElementById("changelogModal"),
  changelogBody: document.getElementById("changelogBody"),
  closeChangelogBtn: document.getElementById("closeChangelogBtn")
};

let activeTab = null;
let detectedPositionSec = 0;
let capturedStreams = [];
let capturedSubtitles = [];
let lastTvStatus = null;
let streamQueue = [];
let showAllStreams = false;
let lastDomDirectSrc = null;
let lastDomFrameUrl = "";
let autoNextState = {
  enabled: false,
  tvBaseUrl: "",
  sourceTabId: null,
  pageQueue: [],
  pausePc: true,
  pendingHandoff: null,
  statusText: ""
};

function formatTime(sec) {
  const s = Math.max(0, Math.floor(sec || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  const pad = (n) => String(n).padStart(2, "0");
  return h > 0 ? `${h}:${pad(m)}:${pad(r)}` : `${pad(m)}:${pad(r)}`;
}

function isYouTubeUrl(url = "") {
  return /^https?:\/\/(www\.|m\.)?(youtube\.com\/(watch|shorts|live)|youtu\.be\/)/i.test(url);
}

function showToast(message, isError = false) {
  els.toast.textContent = message;
  els.toast.classList.toggle("toast-err", isError);
  els.toast.classList.remove("hidden");
  clearTimeout(showToast._timer);
  showToast._timer = setTimeout(() => {
    els.toast.classList.add("hidden");
  }, 3000);
}

function getTvBaseUrl() {
  const ip = els.tvIpInput.value.trim();
  const port = els.tvPortInput.value.trim() || "8765";
  if (!ip) return null;
  if (ip.startsWith("http://") || ip.startsWith("https://")) {
    return ip.replace(/\/+$/, "");
  }
  return `http://${ip}:${port}`;
}

async function saveSettings() {
  await chrome.storage.local.set({
    tvIp: els.tvIpInput.value.trim(),
    tvPort: els.tvPortInput.value.trim() || "8765",
    resumePos: els.resumePosCheck.checked,
    pausePc: els.pausePcCheck.checked
  });
}

async function loadSettings() {
  const data = await chrome.storage.local.get({
    tvIp: "",
    tvPort: "8765",
    resumePos: true,
    pausePc: true
  });
  els.tvIpInput.value = data.tvIp;
  els.tvPortInput.value = data.tvPort;
  els.resumePosCheck.checked = data.resumePos;
  els.pausePcCheck.checked = data.pausePc;
}

async function checkTvConnection() {
  const base = getTvBaseUrl();
  if (!base) {
    els.statusDot.className = "dot dot-idle";
    els.statusText.textContent = "TV IP adresini girin (TV ekranında yazar)";
    els.remoteCard.classList.add("hidden");
    return false;
  }

  els.statusDot.className = "dot dot-idle";
  els.statusText.textContent = "Bağlanıyor...";

  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 2500);
    const res = await fetch(`${base}/status`, { signal: controller.signal });
    clearTimeout(timer);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const data = await res.json();
    lastTvStatus = data;

    els.statusDot.className = "dot dot-ok";
    els.statusText.textContent = `Bağlı · ${data.deviceName || "Android TV"} (v${data.version || "?"})`;

    const qSize = Number(data.queueSize || 0);
    const qIdx = Number(data.queueIndex || 0);
    if (qSize > 1) {
      els.tvQueueBar.classList.remove("hidden");
      els.tvQueueBarText.textContent = `TV Kuyruğu: ${qIdx + 1}/${qSize} bölüm`;
    } else {
      els.tvQueueBar.classList.add("hidden");
    }

    if (data.playing) {
      els.remoteCard.classList.remove("hidden");
      els.remoteTitle.textContent = data.title || "TV'de Oynatılıyor";
      const pos = formatTime(data.positionSec);
      const dur = data.durationSec > 0 ? ` / ${formatTime(data.durationSec)}` : "";
      els.remoteTime.textContent = `${pos}${dur}`;

      if (qSize > 1) {
        els.remoteQueueBadge.textContent = `${qIdx + 1}/${qSize}`;
        els.remoteQueueBadge.classList.remove("hidden");
        els.remotePrevBtn.classList.remove("hidden");
        els.remoteNextBtn.classList.remove("hidden");
      } else {
        els.remoteQueueBadge.classList.add("hidden");
        els.remotePrevBtn.classList.add("hidden");
        els.remoteNextBtn.classList.add("hidden");
      }
      els.appendQueueBtn.classList.remove("hidden");
    } else {
      els.remoteCard.classList.add("hidden");
      els.appendQueueBtn.classList.add("hidden");
    }
    return true;
  } catch (err) {
    lastTvStatus = null;
    els.statusDot.className = "dot dot-err";
    els.statusText.textContent = "TV'ye ulaşılamadı (uygulama açık mı?)";
    els.remoteCard.classList.add("hidden");
    els.appendQueueBtn.classList.add("hidden");
    els.tvQueueBar.classList.add("hidden");
    return false;
  }
}

async function probeActiveTabVideo() {
  if (!activeTab?.id) return { currentTime: 0, directSrc: null };
  try {
    const results = await chrome.scripting.executeScript({
      target: { tabId: activeTab.id, allFrames: true },
      func: () => {
        const videos = Array.from(document.querySelectorAll("video")).filter(
          (v) => (v.videoWidth > 0 && v.videoHeight > 0) || (!v.paused && v.readyState > 1)
        );
        if (!videos.length) return null;
        // Öncelik: oynayan video, yoksa en büyük/süresi en uzun video
        videos.sort((a, b) => {
          const aPlaying = !a.paused && !a.ended && a.readyState > 1 ? 1 : 0;
          const bPlaying = !b.paused && !b.ended && b.readyState > 1 ? 1 : 0;
          if (bPlaying !== aPlaying) return bPlaying - aPlaying;
          return (b.duration || 0) - (a.duration || 0);
        });
        const v = videos[0];
        const src = v.currentSrc || v.src || "";
        const hasVideoTrack = v.videoWidth > 0 && v.videoHeight > 0;
        let perfStream = null;
        try {
          const entries = performance.getEntriesByType("resource") || [];
          const candidates = entries
            .map((e) => e.name || "")
            .filter(
              (u) =>
                u.startsWith("http") &&
                !/(doubleclick|googlesyndication|google-analytics|imasdk|vast|vpaid)/i.test(u) &&
                (/\.(m3u8?|mpd|mp4|m4v)(\?|$|#)/i.test(u) ||
                  /(\/hls\/|\/m3u8\/|(?:^|\/)(?:master|playlist|manifest|index)\.(?:txt|m3u|php|bin))/i.test(u))
            );
          if (candidates.length > 0) {
            const master = candidates.find((u) => /(master|playlist|manifest|index|nm\.php)/i.test(u));
            perfStream = master || candidates[0];
          }
        } catch (_) {}
        return {
          currentTime: Number.isFinite(v.currentTime) ? Math.floor(v.currentTime) : 0,
          duration: Number.isFinite(v.duration) ? Math.floor(v.duration) : 0,
          directSrc: hasVideoTrack && src.startsWith("http") ? src : perfStream,
          frameUrl: window.location.href
        };
      }
    });

    let best = { currentTime: 0, duration: 0, directSrc: null, frameUrl: "" };
    for (const r of results) {
      const val = r.result;
      if (!val) continue;
      if (val.currentTime > best.currentTime || (val.duration > best.duration && best.currentTime === 0)) {
        best = { ...val, directSrc: val.directSrc || best.directSrc };
      } else if (!best.directSrc && val.directSrc) {
        best.directSrc = val.directSrc;
        best.frameUrl = val.frameUrl || best.frameUrl;
      }
    }
    return best;
  } catch {
    return { currentTime: 0, duration: 0, directSrc: null, frameUrl: "" };
  }
}

async function pauseVideosInActiveTab() {
  if (!activeTab?.id) return;
  try {
    await chrome.scripting.executeScript({
      target: { tabId: activeTab.id, allFrames: true },
      func: () => {
        document.querySelectorAll("video").forEach((v) => {
          try { v.pause(); } catch (_) {}
        });
      }
    });
  } catch (_) {}
}

function buildSelectedSubtitles() {
  const selectedSubUrl = els.subtitleSelect.value;
  if (!selectedSubUrl) return [];
  const sub = capturedSubtitles.find((s) => s.url === selectedSubUrl);
  return [
    {
      url: selectedSubUrl,
      label: sub?.label || "Altyazı",
      lang: "tr"
    }
  ];
}

async function loadQueue() {
  const data = await chrome.storage.local.get({ streamQueue: [] });
  streamQueue = Array.isArray(data.streamQueue) ? data.streamQueue : [];
  renderQueue();
}

async function saveQueue() {
  await chrome.storage.local.set({ streamQueue });
  renderQueue();
}

async function addToQueue(item) {
  if (item.isYouTube) {
    showToast("YouTube linkleri doğrudan SmartTube/YouTube'da açılır.", true);
    return;
  }
  const cleanTitle = (activeTab?.title || item.title || "Video").trim();
  const entry = {
    url: item.url,
    pageUrl: activeTab?.url || "",
    title: cleanTitle,
    kind: item.kind || "",
    positionSec: 0,
    headers: item.headers || {},
    subtitles: buildSelectedSubtitles(),
    isYouTube: false,
    addedAt: Date.now()
  };

  const existingIdx = streamQueue.findIndex((q) => q.url === entry.url);
  if (existingIdx >= 0) {
    streamQueue[existingIdx] = entry;
    await saveQueue();
    showToast(`Kuyruk güncellendi (#${existingIdx + 1})`);
    return;
  }

  streamQueue.push(entry);
  await saveQueue();
  showToast(`Kuyruğa eklendi (${streamQueue.length} bölüm)`);
}

function renderQueue() {
  els.queueCountBadge.textContent = String(streamQueue.length);
  if (!streamQueue.length) {
    els.queueSection.classList.add("hidden");
    els.queueList.innerHTML = "";
    return;
  }

  els.queueSection.classList.remove("hidden");
  els.queueList.innerHTML = "";

  streamQueue.forEach((item, idx) => {
    const row = document.createElement("div");
    row.className = "queue-item";
    row.innerHTML = `
      <span class="queue-idx">${idx + 1}.</span>
      <span class="queue-item-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</span>
      <div class="queue-item-btns">
        ${idx > 0 ? `<button class="btn-q-mini" data-act="up" title="Yukarı">↑</button>` : ""}
        ${idx < streamQueue.length - 1 ? `<button class="btn-q-mini" data-act="down" title="Aşağı">↓</button>` : ""}
        <button class="btn-q-mini btn-q-del" data-act="del" title="Kaldır">✕</button>
      </div>
    `;

    row.querySelectorAll("button").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const act = btn.dataset.act;
        if (act === "up" && idx > 0) {
          [streamQueue[idx - 1], streamQueue[idx]] = [streamQueue[idx], streamQueue[idx - 1]];
        } else if (act === "down" && idx < streamQueue.length - 1) {
          [streamQueue[idx + 1], streamQueue[idx]] = [streamQueue[idx], streamQueue[idx + 1]];
        } else if (act === "del") {
          streamQueue.splice(idx, 1);
        }
        await saveQueue();
      });
    });

    els.queueList.appendChild(row);
  });
}

async function sendQueueToTv(append = false) {
  if (!streamQueue.length) {
    showToast("Kuyruk boş.", true);
    return;
  }
  const base = getTvBaseUrl();
  if (!base) {
    showToast("Önce TV IP adresini girin!", true);
    els.tvIpInput.focus();
    return;
  }

  await saveSettings();

  try {
    const res = await fetch(`${base}/queue`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        items: streamQueue,
        startIndex: 0,
        append
      })
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.ok === false) {
      throw new Error(data.error || `HTTP ${res.status}`);
    }

    if (els.pausePcCheck.checked) {
      await pauseVideosInActiveTab();
    }

    showToast(
      append
        ? `${streamQueue.length} bölüm TV kuyruğunun sonuna eklendi!`
        : `${streamQueue.length} bölümlük kuyruk TV'ye gönderildi! PC'yi kapatabilirsin.`
    );
    await syncAutoNextContext();
    setTimeout(checkTvConnection, 900);
  } catch (err) {
    showToast(`Kuyruk gönderilemedi: ${err.message}`, true);
  }
}

async function sendToTv(payload) {
  const base = getTvBaseUrl();
  if (!base) {
    showToast("Önce TV IP adresini girin!", true);
    els.tvIpInput.focus();
    return;
  }

  await saveSettings();

  const subtitles = buildSelectedSubtitles();

  const body = {
    url: payload.url,
    pageUrl: activeTab?.url || "",
    title: payload.title || activeTab?.title || "Video",
    kind: payload.kind || "",
    positionSec: els.resumePosCheck.checked ? Math.floor(detectedPositionSec || 0) : 0,
    headers: payload.headers || {},
    subtitles,
    isYouTube: Boolean(payload.isYouTube)
  };

  try {
    const res = await fetch(`${base}/play`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.ok === false) {
      throw new Error(data.error || `HTTP ${res.status}`);
    }

    if (els.pausePcCheck.checked) {
      await pauseVideosInActiveTab();
    }

    showToast("TV'ye gönderildi! Artık PC'yi kapatabilirsin.");
    await syncAutoNextContext();
    setTimeout(checkTvConnection, 900);
  } catch (err) {
    showToast(`Gönderilemedi: ${err.message}`, true);
  }
}

async function openCurrentTabInTvBrowser() {
  const base = getTvBaseUrl();
  if (!base) {
    showToast("Önce TV IP adresini girin!", true);
    els.tvIpInput.focus();
    return;
  }
  const pageUrl = activeTab?.url || "";
  if (!pageUrl.startsWith("http://") && !pageUrl.startsWith("https://")) {
    showToast("Bu sekme geçerli bir web sayfası değil.", true);
    return;
  }

  await saveSettings();

  try {
    const res = await fetch(`${base}/open-url`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ url: pageUrl })
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok || data.ok === false) {
      throw new Error(data.error || `HTTP ${res.status}`);
    }
    if (els.pausePcCheck.checked) {
      await pauseVideosInActiveTab();
    }
    showToast("Sayfa TV tarayıcısında açıldı! Artık PC'yi kapatabilirsin.");
  } catch (err) {
    showToast(`TV tarayıcısında açılamadı: ${err.message}`, true);
  }
}

async function sendRemoteControl(action) {
  const base = getTvBaseUrl();
  if (!base) return;
  let body = { action };

  if (action === "seek_back" || action === "seek_fwd") {
    const cur = lastTvStatus?.positionSec || 0;
    const delta = action === "seek_fwd" ? 15 : -15;
    body = { action: "seek", positionSec: Math.max(0, cur + delta) };
  }

  try {
    await fetch(`${base}/control`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    });
    setTimeout(checkTvConnection, 350);
  } catch (err) {
    showToast(`Kumanda hatası: ${err.message}`, true);
  }
}

function renderSubtitles() {
  els.subtitleSelect.innerHTML = `<option value="">Altyazı gönderme</option>`;
  if (!capturedSubtitles.length) {
    els.subtitleSection.classList.add("hidden");
    return;
  }
  els.subtitleSection.classList.remove("hidden");
  capturedSubtitles.forEach((sub, idx) => {
    const opt = document.createElement("option");
    opt.value = sub.url;
    opt.textContent = sub.label || `Altyazı ${idx + 1}`;
    if (idx === 0) opt.selected = true;
    els.subtitleSelect.appendChild(opt);
  });
}

function renderMediaList(domDirectSrc) {
  lastDomDirectSrc = domDirectSrc;
  els.mediaList.innerHTML = "";
  const items = [];

  if (activeTab?.url && isYouTubeUrl(activeTab.url)) {
    items.push({
      isYouTube: true,
      isRecommended: true,
      kind: "YOUTUBE",
      title: activeTab.title?.replace(/\s*-\s*YouTube$/i, "") || "YouTube Videosu",
      url: activeTab.url,
      headers: {}
    });
  }

  for (const s of capturedStreams) {
    items.push({
      isYouTube: false,
      isMaster: Boolean(s.isMaster),
      isRecommended: Boolean(s.isRecommended),
      kind: s.kind,
      title: extractShortLabel(s.url),
      url: s.url,
      headers: s.headers || {}
    });
  }

  if (domDirectSrc && !items.some((i) => i.url === domDirectSrc)) {
    const isHlsFallback =
      /\.m3u8?(\?|$|#)/i.test(domDirectSrc) ||
      /(\/hls\/|\/m3u8\/|(?:^|\/)(?:master|playlist|manifest|index)\.(?:txt|m3u|php|bin))/i.test(domDirectSrc);
    const refUrl = lastDomFrameUrl || activeTab?.url || "";
    const fallbackHeaders = {};
    if (refUrl.startsWith("http")) {
      fallbackHeaders.Referer = refUrl;
      try {
        fallbackHeaders.Origin = new URL(refUrl).origin;
      } catch (_) {}
    }
    items.push({
      isYouTube: false,
      isRecommended: items.length === 0,
      kind: isHlsFallback ? "HLS" : "VIDEO",
      title: extractShortLabel(domDirectSrc),
      url: domDirectSrc,
      headers: fallbackHeaders
    });
  }

  if (!items.length) {
    els.mediaList.innerHTML = `
      <div class="empty-state">
        Bu sekmede henüz video akışı yakalanmadı.<br/>
        Videoyu <strong>1–2 saniye oynatıp</strong> tekrar açın veya aşağıdan manuel link yapıştırın.
      </div>
    `;
    return;
  }

  const maxVisible = showAllStreams ? items.length : 2;
  const visibleItems = items.slice(0, maxVisible);
  const hiddenCount = items.length - visibleItems.length;

  for (const item of visibleItems) {
    const row = document.createElement("div");
    row.className = `media-item${item.isRecommended ? " media-item-recommended" : ""}`;

    const badgeClass =
      item.kind === "YOUTUBE"
        ? "badge-yt"
        : item.kind === "HLS"
        ? "badge-hls"
        : item.kind === "DASH"
        ? "badge-dash"
        : "";

    const headerCount = Object.keys(item.headers || {}).length;
    const hdrBadge = headerCount > 0 ? `<span class="badge badge-hdr">+${headerCount} header</span>` : "";
    const recBadge = item.isRecommended ? `<span class="badge badge-recommended">⭐ Önerilen</span>` : "";
    const masterBadge = item.isMaster ? `<span class="badge badge-master">★ Ana Akış</span>` : "";

    row.innerHTML = `
      <div class="media-info">
        <div class="media-badges">
          <span class="badge ${badgeClass}">${item.kind}</span>
          ${recBadge}
          ${masterBadge}
          ${hdrBadge}
        </div>
        <div class="media-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</div>
        <div class="media-url" title="${escapeHtml(item.url)}">${escapeHtml(item.url)}</div>
      </div>
      <div class="media-actions">
        <button class="btn-primary ${item.isYouTube ? "btn-yt" : ""}" data-role="play">TV'de Aç</button>
        ${!item.isYouTube ? `<button class="btn-queue-add" data-role="queue" title="İzleme kuyruğuna ekle">+ Kuyruk</button>` : ""}
      </div>
    `;

    row.querySelector('[data-role="play"]').addEventListener("click", () => {
      sendToTv({
        url: item.url,
        title: item.isYouTube ? item.title : activeTab?.title || item.title,
        kind: item.kind,
        headers: item.headers,
        isYouTube: item.isYouTube
      });
    });

    const queueBtn = row.querySelector('[data-role="queue"]');
    if (queueBtn) {
      queueBtn.addEventListener("click", () => {
        addToQueue(item);
      });
    }

    els.mediaList.appendChild(row);
  }

  if (hiddenCount > 0) {
    const moreBtn = document.createElement("button");
    moreBtn.className = "btn-more-streams";
    moreBtn.textContent = `Diğer ${hiddenCount} akışı göster`;
    moreBtn.addEventListener("click", () => {
      showAllStreams = true;
      renderMediaList(lastDomDirectSrc);
    });
    els.mediaList.appendChild(moreBtn);
  } else if (showAllStreams && items.length > 2) {
    const lessBtn = document.createElement("button");
    lessBtn.className = "btn-more-streams";
    lessBtn.textContent = "Daha az akış göster";
    lessBtn.addEventListener("click", () => {
      showAllStreams = false;
      renderMediaList(lastDomDirectSrc);
    });
    els.mediaList.appendChild(lessBtn);
  }
}

function extractShortLabel(url) {
  try {
    const u = new URL(url);
    const parts = u.pathname.split("/").filter(Boolean);
    const tail = parts[parts.length - 1] || u.hostname;
    return `${u.hostname} / ${tail}`;
  } catch {
    return url;
  }
}

function escapeHtml(str = "") {
  return String(str)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function renderChangelog() {
  els.versionBadge.textContent = `v${APP_VERSION} · 📜`;
  els.changelogBody.innerHTML = CHANGELOG.map(
    (entry) => `
      <div class="changelog-entry">
        <h4>v${entry.version} — ${entry.date}</h4>
        <ul>
          ${entry.changes.map((c) => `<li>${escapeHtml(c)}</li>`).join("")}
        </ul>
      </div>
    `
  ).join("");
}

async function loadAutoNextState() {
  try {
    const state = await chrome.runtime.sendMessage({ type: "GET_AUTO_NEXT_STATE" });
    if (state) autoNextState = state;
  } catch (_) {}
  renderAutoNext();
}

async function updateAutoNext(patch) {
  let ok = false;
  try {
    const state = await chrome.runtime.sendMessage({
      type: "UPDATE_AUTO_NEXT_STATE",
      patch
    });
    if (state && typeof state === "object") {
      autoNextState = state;
      ok = true;
    }
  } catch (_) {}
  if (!ok) {
    showToast("Eklenti arka planı eski sürümde! chrome://extensions → Yenile (🔄) yapın.", true);
  }
  renderAutoNext();
}

async function syncAutoNextContext() {
  const base = getTvBaseUrl();
  if (!base) return;
  await updateAutoNext({
    tvBaseUrl: base,
    sourceTabId: activeTab?.id ?? autoNextState.sourceTabId,
    pausePc: els.pausePcCheck.checked
  });
}

function renderAutoNext() {
  const enabled = Boolean(autoNextState.enabled);
  const queue = Array.isArray(autoNextState.pageQueue) ? autoNextState.pageQueue : [];

  els.autoNextToggle.checked = enabled;
  const showBody = enabled || queue.length > 0;
  els.autoNextBody.classList.toggle("hidden", !showBody);

  if (autoNextState.pendingHandoff) {
    els.autoNextStatus.textContent = `⏳ Taze akış bekleniyor: ${autoNextState.pendingHandoff.title}`;
  } else if (autoNextState.statusText) {
    els.autoNextStatus.textContent = autoNextState.statusText;
  } else if (enabled && queue.length > 0) {
    els.autoNextStatus.textContent = `Hazır · TV bölümü bitirince sıradaki açılacak (${queue.length} bölüm)`;
  } else if (enabled) {
    els.autoNextStatus.textContent = "Açık · Sayfadan bölümleri tarayın veya manuel ekleyin.";
  } else {
    els.autoNextStatus.textContent = "Kapalı · Açtığınızda bölüm bitince sıradaki otomatik yüklenir.";
  }

  els.pageQueueList.innerHTML = "";
  if (!queue.length) {
    els.pageQueueFooter.classList.add("hidden");
    return;
  }

  els.pageQueueFooter.classList.remove("hidden");
  queue.forEach((item, idx) => {
    const row = document.createElement("div");
    row.className = "queue-item";
    row.innerHTML = `
      <span class="queue-idx">${idx + 1}.</span>
      <span class="queue-item-title" title="${escapeHtml(item.url)}">${escapeHtml(item.title || item.url)}</span>
      <div class="queue-item-btns">
        ${idx > 0 ? `<button class="btn-q-mini" data-act="up" title="Yukarı">↑</button>` : ""}
        ${idx < queue.length - 1 ? `<button class="btn-q-mini" data-act="down" title="Aşağı">↓</button>` : ""}
        <button class="btn-q-mini btn-q-del" data-act="del" title="Kaldır">✕</button>
      </div>
    `;
    row.querySelectorAll("button").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const nextList = [...queue];
        const act = btn.dataset.act;
        if (act === "up" && idx > 0) {
          [nextList[idx - 1], nextList[idx]] = [nextList[idx], nextList[idx - 1]];
        } else if (act === "down" && idx < nextList.length - 1) {
          [nextList[idx + 1], nextList[idx]] = [nextList[idx], nextList[idx + 1]];
        } else if (act === "del") {
          nextList.splice(idx, 1);
        }
        await updateAutoNext({ pageQueue: nextList });
      });
    });
    els.pageQueueList.appendChild(row);
  });
}

async function scanNextEpisodePagesInActiveTab() {
  if (!activeTab?.id || !activeTab.url?.startsWith("http")) {
    showToast("Önce geçerli bir dizi/bölüm sayfası açın.", true);
    return;
  }

  try {
    const results = await chrome.scripting.executeScript({
      target: { tabId: activeTab.id, allFrames: false },
      func: () => {
        const currentUrl = new URL(window.location.href);
        const currentClean = `${currentUrl.origin}${currentUrl.pathname}`.replace(/\/+$/, "");

        function parseEp(urlStr) {
          const path = urlStr.toLowerCase();
          let m = path.match(/s(\d{1,2})e(\d{1,3})/i);
          if (m) return { season: parseInt(m[1], 10), ep: parseInt(m[2], 10) };
          m = path.match(/(\d{1,2})-?sezon[^/]*?(\d{1,3})-?bolum/i);
          if (m) return { season: parseInt(m[1], 10), ep: parseInt(m[2], 10) };
          m = path.match(/(\d{1,3})-?bolum/i) || path.match(/bolum-?(\d{1,3})/i);
          if (m) return { season: null, ep: parseInt(m[1], 10) };
          m = path.match(/episode[-_]?(\d{1,3})/i) || path.match(/(\d{1,3})x(\d{1,3})/i);
          if (m) return { season: m[2] ? parseInt(m[1], 10) : null, ep: parseInt(m[2] || m[1], 10) };
          return null;
        }

        const curInfo = parseEp(currentUrl.pathname);
        const anchors = Array.from(document.querySelectorAll("a[href]"));
        const numericMatches = [];
        let explicitNext = null;
        const seen = new Set([currentClean]);

        for (const a of anchors) {
          let href;
          try {
            href = new URL(a.getAttribute("href"), currentUrl.href);
          } catch {
            continue;
          }
          if (href.origin !== currentUrl.origin) continue;
          if (!href.protocol.startsWith("http")) continue;
          const clean = `${href.origin}${href.pathname}`.replace(/\/+$/, "");
          if (!clean || seen.has(clean)) continue;
          if (/(login|register|giris|kayit|yorum|comment|kategori|category|etiket|tag|profil|ara|search)/i.test(href.pathname)) {
            continue;
          }

          const text = (a.textContent || a.getAttribute("title") || a.getAttribute("aria-label") || "")
            .replace(/\s+/g, " ")
            .trim();
          const rel = (a.getAttribute("rel") || "").toLowerCase();

          if (
            !explicitNext &&
            (rel === "next" ||
              /^(sonraki\s*bölüm|sonraki|next\s*episode|next\s*ep|next)$/i.test(text) ||
              /(sonraki\s*bölüm|next\s*episode)/i.test(text))
          ) {
            explicitNext = {
              url: href.href,
              title: text && !/^sonraki|^next/i.test(text) ? text : `Sonraki Bölüm (${href.pathname.split("/").filter(Boolean).pop() || ""})`
            };
          }

          const epInfo = parseEp(href.pathname);
          if (epInfo) {
            if (curInfo) {
              if (curInfo.season !== null && epInfo.season !== null && epInfo.season !== curInfo.season) {
                continue;
              }
              if (epInfo.ep > curInfo.ep) {
                seen.add(clean);
                numericMatches.push({
                  season: epInfo.season ?? 0,
                  ep: epInfo.ep,
                  url: href.href,
                  title: text && text.length <= 80 ? text : `Bölüm ${epInfo.ep}`
                });
              }
            } else {
              seen.add(clean);
              numericMatches.push({
                season: epInfo.season ?? 0,
                ep: epInfo.ep,
                url: href.href,
                title: text && text.length <= 80 ? text : `S${epInfo.season ?? 1}E${epInfo.ep}`
              });
            }
          }
        }

        if (numericMatches.length > 0) {
          numericMatches.sort((a, b) => (a.season !== b.season ? a.season - b.season : a.ep - b.ep));
          return numericMatches.slice(0, 24).map(({ url, title }) => ({ url, title }));
        }
        return explicitNext ? [explicitNext] : [];
      }
    });

    const found = results?.[0]?.result || [];
    if (!found.length) {
      showToast("Bu sayfada sonraki bölüm linki bulunamadı.", true);
      return;
    }

    const existing = Array.isArray(autoNextState.pageQueue) ? [...autoNextState.pageQueue] : [];
    let added = 0;
    for (const item of found) {
      if (!existing.some((x) => x.url === item.url)) {
        existing.push(item);
        added++;
      }
    }

    await updateAutoNext({
      enabled: true,
      tvBaseUrl: getTvBaseUrl() || autoNextState.tvBaseUrl,
      sourceTabId: activeTab.id,
      pausePc: els.pausePcCheck.checked,
      pageQueue: existing,
      statusText: `${existing.length} bölüm sırada (TV bitirince otomatik açılır)`
    });

    showToast(added > 0 ? `${added} sonraki bölüm sıraya eklendi!` : "Bulunan bölümler zaten sırada.");
  } catch (err) {
    showToast(`Sayfa taranamadı: ${err.message}`, true);
  }
}

async function init() {
  renderChangelog();
  await loadSettings();
  await loadQueue();
  await loadAutoNextState();

  const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
  activeTab = tabs[0] || null;

  if (!activeTab?.url || (!activeTab.url.startsWith("http://") && !activeTab.url.startsWith("https://"))) {
    els.openInBrowserBtn.disabled = true;
  }

  const [probe, mediaState] = await Promise.all([
    probeActiveTabVideo(),
    activeTab?.id
      ? chrome.runtime.sendMessage({ type: "GET_TAB_MEDIA", tabId: activeTab.id })
      : Promise.resolve({ streams: [], subtitles: [] })
  ]);

  detectedPositionSec = probe.currentTime || 0;
  els.detectedTime.textContent = formatTime(detectedPositionSec);

  capturedStreams = mediaState?.streams || [];
  capturedSubtitles = mediaState?.subtitles || [];

  lastDomFrameUrl = probe.frameUrl || "";
  renderSubtitles();
  renderMediaList(probe.directSrc);
  checkTvConnection();
}

// Event listeners
els.testConnBtn.addEventListener("click", async () => {
  await saveSettings();
  checkTvConnection();
});

els.tvIpInput.addEventListener("change", saveSettings);
els.tvPortInput.addEventListener("change", saveSettings);
els.resumePosCheck.addEventListener("change", saveSettings);
els.pausePcCheck.addEventListener("change", saveSettings);

els.openInBrowserBtn.addEventListener("click", openCurrentTabInTvBrowser);

els.clearQueueBtn.addEventListener("click", async () => {
  streamQueue = [];
  await saveQueue();
  showToast("PC kuyruğu temizlendi.");
});

els.clearTvQueueBtn.addEventListener("click", async () => {
  await sendRemoteControl("clear_queue");
  showToast("TV kuyruğu temizlendi.");
});

els.sendQueueBtn.addEventListener("click", () => sendQueueToTv(false));
els.appendQueueBtn.addEventListener("click", () => sendQueueToTv(true));

els.autoNextToggle.addEventListener("change", async () => {
  await updateAutoNext({
    enabled: els.autoNextToggle.checked,
    tvBaseUrl: getTvBaseUrl() || autoNextState.tvBaseUrl,
    sourceTabId: activeTab?.id ?? autoNextState.sourceTabId,
    pausePc: els.pausePcCheck.checked,
    statusText: ""
  });
});

els.scanNextPagesBtn.addEventListener("click", scanNextEpisodePagesInActiveTab);

els.addCurrentPageBtn.addEventListener("click", async () => {
  if (!activeTab?.url?.startsWith("http")) {
    showToast("Bu sekme geçerli bir web sayfası değil.", true);
    return;
  }
  const existing = Array.isArray(autoNextState.pageQueue) ? [...autoNextState.pageQueue] : [];
  if (existing.some((x) => x.url === activeTab.url)) {
    showToast("Bu sayfa zaten sırada.");
    return;
  }
  existing.push({
    url: activeTab.url,
    title: (activeTab.title || activeTab.url).trim()
  });
  await updateAutoNext({
    enabled: true,
    tvBaseUrl: getTvBaseUrl() || autoNextState.tvBaseUrl,
    sourceTabId: activeTab.id,
    pausePc: els.pausePcCheck.checked,
    pageQueue: existing
  });
  showToast(`Sayfa sıraya eklendi (${existing.length})`);
});

els.triggerNextPageBtn.addEventListener("click", async () => {
  const base = getTvBaseUrl();
  if (!base) {
    showToast("Önce TV IP adresini girin!", true);
    return;
  }
  await updateAutoNext({
    enabled: true,
    tvBaseUrl: base,
    sourceTabId: activeTab?.id ?? autoNextState.sourceTabId,
    pausePc: els.pausePcCheck.checked
  });
  const res = await chrome.runtime.sendMessage({ type: "TRIGGER_NEXT_PAGE_NOW" });
  if (res?.ok) {
    showToast(`Yükleniyor: ${res.item?.title || "Sonraki bölüm"}`);
    await loadAutoNextState();
  } else {
    showToast(res?.error || "Sıradaki bölüm başlatılamadı.", true);
  }
});

els.clearPageQueueBtn.addEventListener("click", async () => {
  await updateAutoNext({
    pageQueue: [],
    pendingHandoff: null,
    statusText: ""
  });
  showToast("Sayfa kuyruğu temizlendi.");
});

els.clearListBtn.addEventListener("click", async () => {
  if (!activeTab?.id) return;
  await chrome.runtime.sendMessage({ type: "CLEAR_TAB_MEDIA", tabId: activeTab.id });
  capturedStreams = [];
  capturedSubtitles = [];
  renderSubtitles();
  renderMediaList(null);
  showToast("Liste temizlendi.");
});

els.manualSendBtn.addEventListener("click", () => {
  const url = els.manualUrlInput.value.trim();
  if (!url) {
    showToast("Lütfen geçerli bir video linki girin.", true);
    return;
  }
  sendToTv({
    url,
    title: extractShortLabel(url),
    headers: {},
    isYouTube: isYouTubeUrl(url)
  });
});

document.querySelectorAll(".btn-remote").forEach((btn) => {
  btn.addEventListener("click", () => {
    sendRemoteControl(btn.dataset.action);
  });
});

els.versionBadge.addEventListener("click", () => {
  els.changelogModal.classList.remove("hidden");
});

els.closeChangelogBtn.addEventListener("click", () => {
  els.changelogModal.classList.add("hidden");
});

els.changelogModal.addEventListener("click", (e) => {
  if (e.target === els.changelogModal) {
    els.changelogModal.classList.add("hidden");
  }
});

init();
