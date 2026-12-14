// TV Handoff — MAIN-world stream sniffer
// Gizli uzantılı (.jpg, .png, .txt vb.) veya farklı Content-Type'lı HLS (#EXTM3U), DASH (<MPD) ve VTT akışlarını içerikten tespit eder.
(() => {
  if (window.__tvHandoffHooked) return;
  window.__tvHandoffHooked = true;

  const SKIP_URL_REGEX = /\.(js|css|woff2?|ttf|eot|svg|ico|ts|m4s|mp4|webm|mkv|mp3|aac|ogg|opus)(\?.*|#.*|$)/i;
  const SKIP_CT_REGEX = /^(video\/|audio\/|font\/|text\/css|application\/javascript|text\/javascript)/i;
  const reportedUrls = new Set();

  function inspectText(url, text) {
    if (!url || !url.startsWith("http") || !text || reportedUrls.has(url)) return;
    const head = text.slice(0, 2048).trimStart();
    if (!head) return;

    if (head.startsWith("#EXTM3U")) {
      reportedUrls.add(url);
      const isMaster = text.includes("#EXT-X-STREAM-INF");
      window.postMessage(
        {
          __tvHandoffStream: true,
          url,
          kind: "HLS",
          isMaster,
          frameUrl: window.location.href
        },
        "*"
      );
      return;
    }

    if (head.startsWith("WEBVTT")) {
      reportedUrls.add(url);
      window.postMessage(
        {
          __tvHandoffSub: true,
          url,
          frameUrl: window.location.href
        },
        "*"
      );
      return;
    }

    if (head.startsWith("<MPD") || (head.startsWith("<?xml") && head.includes("<MPD"))) {
      reportedUrls.add(url);
      window.postMessage(
        {
          __tvHandoffStream: true,
          url,
          kind: "DASH",
          isMaster: true,
          frameUrl: window.location.href
        },
        "*"
      );
    }
  }

  // 1) fetch() kancası (orijinal yanıtı asla geciktirmez veya değiştirmez)
  const origFetch = window.fetch;
  if (typeof origFetch === "function") {
    window.fetch = function (...args) {
      const promise = origFetch.apply(this, args);
      try {
        promise
          .then((res) => {
            if (!res || !res.ok || res.type === "opaque") return;
            const url = res.url || (typeof args[0] === "string" ? args[0] : args[0]?.url) || "";
            if (!url.startsWith("http") || reportedUrls.has(url) || SKIP_URL_REGEX.test(url)) return;

            const ct = res.headers?.get("content-type") || "";
            if (ct && SKIP_CT_REGEX.test(ct)) return;

            const cl = parseInt(res.headers?.get("content-length") || "0", 10);
            if (!Number.isNaN(cl) && cl > 512 * 1024) return;

            const cloned = res.clone();
            cloned
              .text()
              .then((txt) => inspectText(url, txt))
              .catch(() => {});
          })
          .catch(() => {});
      } catch (_) {}
      return promise;
    };
  }

  // 2) XMLHttpRequest kancası
  const origOpen = XMLHttpRequest.prototype.open;
  const origSend = XMLHttpRequest.prototype.send;

  XMLHttpRequest.prototype.open = function (method, url, ...rest) {
    try {
      this._tvhUrl = typeof url === "string" ? new URL(url, window.location.href).href : "";
    } catch (_) {
      this._tvhUrl = "";
    }
    return origOpen.call(this, method, url, ...rest);
  };

  XMLHttpRequest.prototype.send = function (...args) {
    try {
      this.addEventListener("load", function () {
        try {
          if (this.status < 200 || this.status >= 400) return;
          const url = this.responseURL || this._tvhUrl || "";
          if (!url.startsWith("http") || reportedUrls.has(url) || SKIP_URL_REGEX.test(url)) return;

          if (this.responseType === "" || this.responseType === "text") {
            const txt = this.responseText;
            if (typeof txt === "string" && txt.length > 6 && txt.length <= 512 * 1024) {
              inspectText(url, txt);
            }
          } else if (this.responseType === "arraybuffer" && this.response instanceof ArrayBuffer) {
            if (this.response.byteLength > 6 && this.response.byteLength <= 512 * 1024) {
              const slice = new Uint8Array(this.response, 0, Math.min(this.response.byteLength, 2048));
              const txt = new TextDecoder("utf-8", { fatal: false }).decode(slice);
              inspectText(url, txt);
            }
          }
        } catch (_) {}
      });
    } catch (_) {}
    return origSend.apply(this, args);
  };
})();
