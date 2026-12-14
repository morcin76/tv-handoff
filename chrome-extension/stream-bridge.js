// TV Handoff — Isolated-world bridge (MAIN-world stream-hook.js -> background.js)
(() => {
  window.addEventListener("message", (event) => {
    if (event.source !== window || !event.data || typeof event.data !== "object") return;

    if (event.data.__tvHandoffStream && typeof event.data.url === "string") {
      try {
        chrome.runtime.sendMessage({
          type: "REPORT_DISCOVERED_STREAM",
          url: event.data.url,
          kind: event.data.kind || "HLS",
          isMaster: Boolean(event.data.isMaster),
          frameUrl: event.data.frameUrl || window.location.href
        });
      } catch (_) {}
    } else if (event.data.__tvHandoffSub && typeof event.data.url === "string") {
      try {
        chrome.runtime.sendMessage({
          type: "REPORT_DISCOVERED_SUBTITLE",
          url: event.data.url,
          frameUrl: event.data.frameUrl || window.location.href
        });
      } catch (_) {}
    }
  });
})();
