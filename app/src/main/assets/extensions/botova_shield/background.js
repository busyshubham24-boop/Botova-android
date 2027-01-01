"use strict";

const port = browser.runtime.connectNative("botova");

let config = {
  adBlockEnabled: true,
  blockGoogleSso: false,
  passwordAutoSaveEnabled: false,
  stripTrackingParams: true,
  forcedDark: false,
  devToolsOpen: false,
  pausedHosts: new Set()
};

let blockedDomains = new Set();
const domainVerdictCache = new Map();
const MAX_VERDICT_CACHE = 512;
const reqMeta = new Map();

const DEVTOOLS_MESSAGE_TYPES = new Set(["console", "element", "storage", "source", "audit"]);

const TRACKING_PARAMS = new Set([
  "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
  "fbclid", "gclid", "gclsrc", "dclid", "msclkid", "yclid", "igshid", "si",
  "mc_cid", "mc_eid", "ref_src", "ref_url", "_hsenc", "_hsmi", "spm",
  "vero_id", "mkt_tok", "oly_anon_id", "oly_enc_id", "rb_clickid", "s_cid",
  "wickedid", "twclid", "ttclid", "scid", "epik", "cmpid", "ncid"
]);

const GOOGLE_SIGN_IN_PATTERNS = [
  "accounts.google.com/gsi/",
  "accounts.google.com/o/oauth2/iframe",
  "accounts.google.com/o/fedcm/"
];

function safePost(msg) {
  try {
    port.postMessage(msg);
  } catch (e) {}
}

// Fast hostname extractor to avoid allocating URL objects on every subresource request.
function extractHostFast(urlStr) {
  if (!urlStr || typeof urlStr !== "string") return "";
  const schemeEnd = urlStr.indexOf("://");
  if (schemeEnd === -1) return "";
  let start = schemeEnd + 3;
  let end = urlStr.indexOf("/", start);
  if (end === -1) end = urlStr.length;
  const qIdx = urlStr.indexOf("?", start);
  if (qIdx !== -1 && qIdx < end) end = qIdx;
  const hIdx = urlStr.indexOf("#", start);
  if (hIdx !== -1 && hIdx < end) end = hIdx;
  const atIdx = urlStr.lastIndexOf("@", end - 1);
  if (atIdx >= start) start = atIdx + 1;
  let hostPort = urlStr.slice(start, end);
  if (!hostPort) return "";
  if (hostPort.charCodeAt(0) === 91) { // IPv6 [::1]
    const close = hostPort.indexOf("]");
    return close !== -1 ? hostPort.slice(0, close + 1).toLowerCase() : hostPort.toLowerCase();
  }
  const colon = hostPort.indexOf(":");
  if (colon !== -1) hostPort = hostPort.slice(0, colon);
  return hostPort.toLowerCase();
}

function isDomainBlocked(hostname) {
  if (!hostname || blockedDomains.size === 0) return false;
  const cached = domainVerdictCache.get(hostname);
  if (cached !== undefined) return cached;

  let blocked = false;
  if (blockedDomains.has(hostname)) {
    blocked = true;
  } else {
    let host = hostname;
    let idx = host.indexOf(".");
    while (idx !== -1) {
      host = host.slice(idx + 1);
      if (host.indexOf(".") === -1) break;
      if (blockedDomains.has(host)) {
        blocked = true;
        break;
      }
      idx = host.indexOf(".");
    }
  }

  if (domainVerdictCache.size >= MAX_VERDICT_CACHE) {
    domainVerdictCache.clear();
  }
  domainVerdictCache.set(hostname, blocked);
  return blocked;
}

function isHostPaused(originUrl, docUrl, reqHost) {
  if (config.pausedHosts.size === 0) return false;
  if (reqHost && config.pausedHosts.has(reqHost)) return true;
  const h1 = originUrl ? extractHostFast(originUrl) : "";
  if (h1 && config.pausedHosts.has(h1)) return true;
  const h2 = docUrl ? extractHostFast(docUrl) : "";
  return !!(h2 && config.pausedHosts.has(h2));
}

function isGoogleSsoRequest(urlStr) {
  if (urlStr.indexOf("accounts.google.com") === -1) return false;
  const lower = urlStr.toLowerCase();
  for (let i = 0; i < GOOGLE_SIGN_IN_PATTERNS.length; i++) {
    if (lower.indexOf(GOOGLE_SIGN_IN_PATTERNS[i]) !== -1) return true;
  }
  return false;
}

function isYouTubeNavigationHost(hostname) {
  return hostname === "youtube.com" || hostname.endsWith(".youtube.com") ||
    hostname === "youtu.be" || hostname.endsWith(".youtu.be") ||
    hostname === "youtube-nocookie.com" || hostname.endsWith(".youtube-nocookie.com");
}

function stripParams(urlStr) {
  if (urlStr.indexOf("?") === -1) return null;
  try {
    const u = new URL(urlStr);
    const toDelete = [];
    for (const [k] of u.searchParams.entries()) {
      const kl = k.toLowerCase();
      if (TRACKING_PARAMS.has(kl) || kl.startsWith("utm_")) {
        toDelete.push(k);
      }
    }
    if (toDelete.length > 0) {
      for (const k of toDelete) u.searchParams.delete(k);
      return u.toString();
    }
    return null;
  } catch (e) {
    return null;
  }
}

function compactHeaders(headers) {
  if (!Array.isArray(headers)) return "";
  const lines = [];
  for (let i = 0; i < Math.min(headers.length, 16); i++) {
    const h = headers[i];
    if (!h || !h.name) continue;
    lines.push(h.name + ": " + String(h.value || "").slice(0, 200));
  }
  return lines.join("\n");
}

function trimMetaMap() {
  if (reqMeta.size > 100) {
    const firstKey = reqMeta.keys().next().value;
    if (firstKey !== undefined) reqMeta.delete(firstKey);
  }
}

// Batched blocked-hit counter to avoid IPC flood during normal browsing
let pendingBlockedHits = 0;
let blockedFlushTimer = null;
function recordBlockedFast(url, method, resType, reason, status) {
  if (config.devToolsOpen) {
    safePost({
      type: "net", url, method: method || "GET", resType,
      status, blocked: true, reason, durationMs: 0,
      reqHeaders: "", resHeaders: "", hasAuth: false
    });
    return;
  }
  pendingBlockedHits++;
  if (!blockedFlushTimer) {
    blockedFlushTimer = setTimeout(() => {
      const count = pendingBlockedHits;
      pendingBlockedHits = 0;
      blockedFlushTimer = null;
      if (count > 0) {
        safePost({ type: "blockedBatch", count });
      }
    }, 600);
  }
}

function onBeforeRequestHandler(details) {
  const url = details.url || "";
  if (!url.startsWith("http://") && !url.startsWith("https://")) return {};

  if (config.devToolsOpen) {
    trimMetaMap();
    reqMeta.set(details.requestId, { start: Date.now(), reqHeaders: "", resHeaders: "", hasAuth: false });
  }

  const reqHost = extractHostFast(url);
  const paused = isHostPaused(details.originUrl, details.documentUrl, reqHost);

  const isGoogleRedirect = (reqHost === "www.google.com" || reqHost === "google.com" || reqHost.endsWith(".google.com") || reqHost.endsWith("googleadservices.com")) &&
    (url.indexOf("/url?") !== -1 || url.indexOf("/aclk?") !== -1 || reqHost.endsWith("googleadservices.com"));
  if (details.type === "main_frame" && config.stripTrackingParams && !paused &&
      !isGoogleRedirect && !isYouTubeNavigationHost(reqHost)) {
    const cleaned = stripParams(url);
    if (cleaned && cleaned !== url) {
      if (config.devToolsOpen) reqMeta.delete(details.requestId);
      recordBlockedFast(url, details.method, details.type, "tracker-param", 307);
      return { redirectUrl: cleaned };
    }
  }

  if (config.blockGoogleSso && !paused && details.type !== "main_frame") {
    if (isGoogleSsoRequest(url)) {
      if (config.devToolsOpen) reqMeta.delete(details.requestId);
      recordBlockedFast(url, details.method, details.type, "google-sso", 0);
      return { cancel: true };
    }
  }

  if (config.adBlockEnabled && !paused && details.type !== "main_frame") {
    if (isDomainBlocked(reqHost)) {
      if (config.devToolsOpen) reqMeta.delete(details.requestId);
      recordBlockedFast(url, details.method, details.type, "adblock", 0);
      return { cancel: true };
    }
  }

  return {};
}

function onBeforeSendHeadersHandler(details) {
  if (!config.devToolsOpen) return;
  const m = reqMeta.get(details.requestId);
  if (!m || !details.requestHeaders) return;
  m.reqHeaders = compactHeaders(details.requestHeaders);
  for (let i = 0; i < details.requestHeaders.length; i++) {
    const n = (details.requestHeaders[i].name || "").toLowerCase();
    if (n === "authorization" || n === "cookie" || n === "x-api-key" || n === "x-auth-token") {
      m.hasAuth = true;
      break;
    }
  }
}

function onHeadersReceivedHandler(details) {
  if (!config.devToolsOpen) return;
  const m = reqMeta.get(details.requestId);
  if (!m || !details.responseHeaders) return;
  m.resHeaders = compactHeaders(details.responseHeaders);
  for (let i = 0; i < details.responseHeaders.length; i++) {
    const n = (details.responseHeaders[i].name || "").toLowerCase();
    if (n === "set-cookie") {
      m.hasAuth = true;
      break;
    }
  }
}

function onCompletedHandler(details) {
  if (!config.devToolsOpen) return;
  const url = details.url || "";
  if (!url.startsWith("http")) return;
  const m = reqMeta.get(details.requestId);
  reqMeta.delete(details.requestId);
  safePost({
    type: "net",
    url,
    method: details.method || "GET",
    resType: details.type,
    status: details.statusCode || 200,
    blocked: false,
    reason: "",
    durationMs: m ? Math.max(0, Date.now() - m.start) : 0,
    reqHeaders: m ? m.reqHeaders : "",
    resHeaders: m ? m.resHeaders : "",
    hasAuth: m ? m.hasAuth : false
  });
}

function onErrorOccurredHandler(details) {
  if (!config.devToolsOpen) return;
  const m = reqMeta.get(details.requestId);
  reqMeta.delete(details.requestId);
  if (details.error === "NS_ERROR_ABORT") return;
  const url = details.url || "";
  if (!url.startsWith("http")) return;
  safePost({
    type: "net",
    url,
    method: details.method || "GET",
    resType: details.type,
    status: -1,
    blocked: false,
    reason: details.error || "error",
    durationMs: m ? Math.max(0, Date.now() - m.start) : 0,
    reqHeaders: m ? m.reqHeaders : "",
    resHeaders: m ? m.resHeaders : "",
    hasAuth: m ? m.hasAuth : false
  });
}

let beforeRequestKey = "";
let devToolsListenersAttached = false;

// Dynamically attach/detach webRequest listeners with narrow resource-type filters so CSS, fonts,
// video/audio streams, websockets, and (when clean-links is off) main_frame never pay blocking IPC.
function syncWebRequestListeners() {
  const needSubresources = config.adBlockEnabled || config.blockGoogleSso;
  const needMainFrame = config.stripTrackingParams;
  const needAll = config.devToolsOpen;
  let filter = null;
  let key = "";
  if (needAll) {
    filter = { urls: ["<all_urls>"] };
    key = "all";
  } else if (needSubresources || needMainFrame) {
    const types = [];
    if (needMainFrame) types.push("main_frame");
    if (needSubresources) {
      types.push("script", "xmlhttprequest", "sub_frame", "image", "ping", "beacon", "object", "other");
    }
    filter = { urls: ["<all_urls>"], types };
    key = types.join(",");
  }

  if (key !== beforeRequestKey) {
    if (beforeRequestKey) {
      try { browser.webRequest.onBeforeRequest.removeListener(onBeforeRequestHandler); } catch (e) {}
    }
    if (filter) {
      browser.webRequest.onBeforeRequest.addListener(
        onBeforeRequestHandler,
        filter,
        ["blocking"]
      );
    }
    beforeRequestKey = key;
  }

  if (config.devToolsOpen && !devToolsListenersAttached) {
    browser.webRequest.onBeforeSendHeaders.addListener(
      onBeforeSendHeadersHandler,
      { urls: ["<all_urls>"] },
      ["requestHeaders"]
    );
    browser.webRequest.onHeadersReceived.addListener(
      onHeadersReceivedHandler,
      { urls: ["<all_urls>"] },
      ["responseHeaders"]
    );
    browser.webRequest.onCompleted.addListener(
      onCompletedHandler,
      { urls: ["<all_urls>"] }
    );
    browser.webRequest.onErrorOccurred.addListener(
      onErrorOccurredHandler,
      { urls: ["<all_urls>"] }
    );
    devToolsListenersAttached = true;
  } else if (!config.devToolsOpen && devToolsListenersAttached) {
    browser.webRequest.onBeforeSendHeaders.removeListener(onBeforeSendHeadersHandler);
    browser.webRequest.onHeadersReceived.removeListener(onHeadersReceivedHandler);
    browser.webRequest.onCompleted.removeListener(onCompletedHandler);
    browser.webRequest.onErrorOccurred.removeListener(onErrorOccurredHandler);
    reqMeta.clear();
    devToolsListenersAttached = false;
  }
}

syncWebRequestListeners();

browser.runtime.onMessage.addListener((msg, sender) => {
  if (!msg || typeof msg !== "object" || typeof msg.type !== "string") return;
  if (!sender || sender.id !== browser.runtime.id) return;

  if (msg.type === "getConfig") {
    return Promise.resolve({
      blockGoogleSso: config.blockGoogleSso,
      passwordAutoSaveEnabled: config.passwordAutoSaveEnabled,
      forcedDark: config.forcedDark,
      devToolsOpen: config.devToolsOpen
    });
  }

  if (msg.type === "credential_detected") {
    if (!config.passwordAutoSaveEnabled || !sender.tab) return;
    const url = typeof msg.url === "string" ? msg.url.slice(0, 2048) : "";
    if (!url.startsWith("http://") && !url.startsWith("https://")) return;
    safePost({
      type: "credential_detected",
      url,
      title: typeof msg.title === "string" ? msg.title.slice(0, 512) : "",
      username: typeof msg.username === "string" ? msg.username.slice(0, 512) : "",
      password: typeof msg.password === "string" ? msg.password.slice(0, 1024) : ""
    });
    return;
  }

  if (DEVTOOLS_MESSAGE_TYPES.has(msg.type)) {
    if (!config.devToolsOpen) return;
    safePost(msg);
  }
});

async function sendToActiveTab(payload) {
  try {
    const tabs = await browser.tabs.query({ active: true });
    if (tabs && tabs.length > 0) {
      await browser.tabs.sendMessage(tabs[0].id, payload);
    }
  } catch (e) {
    if (config.devToolsOpen) {
      safePost({ type: "console", level: "warn", text: "Tab bridge unavailable: " + e.message });
    }
  }
}

port.onMessage.addListener((msg) => {
  if (!msg || !msg.cmd) return;

  switch (msg.cmd) {
    case "config":
      if (typeof msg.adBlockEnabled === "boolean") config.adBlockEnabled = msg.adBlockEnabled;
      if (typeof msg.blockGoogleSso === "boolean") config.blockGoogleSso = msg.blockGoogleSso;
      if (typeof msg.passwordAutoSaveEnabled === "boolean") config.passwordAutoSaveEnabled = msg.passwordAutoSaveEnabled;
      if (typeof msg.stripTrackingParams === "boolean") config.stripTrackingParams = msg.stripTrackingParams;
      if (typeof msg.devToolsOpen === "boolean") {
        config.devToolsOpen = msg.devToolsOpen;
      }
      if (typeof msg.forcedDark === "boolean") {
        config.forcedDark = msg.forcedDark;
        sendToActiveTab({ cmd: "setForcedDark", enabled: msg.forcedDark });
      }
      if (Array.isArray(msg.pausedHosts)) {
        config.pausedHosts = new Set(msg.pausedHosts.map(h => String(h).toLowerCase()));
      }
      syncWebRequestListeners();
      sendToActiveTab({
        cmd: "syncFlags",
        blockGoogleSso: config.blockGoogleSso,
        passwordAutoSaveEnabled: config.passwordAutoSaveEnabled,
        forcedDark: config.forcedDark,
        devToolsOpen: config.devToolsOpen
      });
      break;

    case "domainsReset":
      blockedDomains = new Set();
      domainVerdictCache.clear();
      break;

    case "domainsChunk":
      if (typeof msg.data === "string" && msg.data.length > 0) {
        const lines = msg.data.split("\n");
        for (let i = 0; i < lines.length; i++) {
          const d = lines[i].trim();
          if (d) blockedDomains.add(d);
        }
      }
      if (msg.done) {
        domainVerdictCache.clear();
        safePost({ type: "domainsReady", count: blockedDomains.size });
      }
      break;

    case "evalJs":
    case "toggleInspector":
    case "removeInspected":
    case "editElement":
    case "getStorage":
    case "setCookie":
    case "deleteCookie":
    case "setStorageItem":
    case "deleteStorageItem":
    case "clearStorage":
    case "getSource":
    case "getAudit":
    case "toggleReader":
    case "setForcedDark":
      sendToActiveTab(msg);
      break;
  }
});

safePost({ type: "ready" });
