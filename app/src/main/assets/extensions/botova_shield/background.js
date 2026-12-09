"use strict";

const port = browser.runtime.connectNative("botova");

let config = {
  adBlockEnabled: true,
  blockGoogleSso: true,
  stripTrackingParams: true,
  forcedDark: false,
  devToolsOpen: false,
  pausedHosts: new Set()
};

let blockedDomains = new Set();
const reqMeta = new Map();

const TRACKING_PARAMS = new Set([
  "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
  "fbclid", "gclid", "gclsrc", "dclid", "msclkid", "yclid", "igshid", "si",
  "mc_cid", "mc_eid", "ref_src", "ref_url", "_hsenc", "_hsmi", "spm",
  "vero_id", "mkt_tok", "oly_anon_id", "oly_enc_id", "rb_clickid", "s_cid",
  "wickedid", "twclid", "ttclid", "scid", "epik", "cmpid", "ncid"
]);

const SSO_PATTERNS = [
  "accounts.google.com/gsi/",
  "apis.google.com/js/platform.js",
  "accounts.google.com/o/oauth2/iframe",
  "accounts.google.com/o/fedcm/",
  "appleid.cdn-apple.com/",
  "connect.facebook.net/"
];

function safePost(msg) {
  try {
    port.postMessage(msg);
  } catch (e) {}
}

function isDomainBlocked(hostname) {
  if (!hostname || blockedDomains.size === 0) return false;
  let host = hostname.toLowerCase();
  if (blockedDomains.has(host)) return true;
  let idx = host.indexOf(".");
  while (idx !== -1) {
    host = host.slice(idx + 1);
    if (host.indexOf(".") === -1) break;
    if (blockedDomains.has(host)) return true;
    idx = host.indexOf(".");
  }
  return false;
}

function getHost(urlStr) {
  try {
    return new URL(urlStr).hostname.toLowerCase();
  } catch (e) {
    return "";
  }
}

function isHostPaused(originUrl, docUrl, reqHost) {
  if (config.pausedHosts.size === 0) return false;
  const h1 = getHost(originUrl);
  const h2 = getHost(docUrl);
  return (h1 && config.pausedHosts.has(h1)) ||
         (h2 && config.pausedHosts.has(h2)) ||
         (reqHost && config.pausedHosts.has(reqHost));
}

function isGoogleSsoRequest(urlStr) {
  const lower = urlStr.toLowerCase();
  for (let i = 0; i < SSO_PATTERNS.length; i++) {
    if (lower.indexOf(SSO_PATTERNS[i]) !== -1) {
      if (SSO_PATTERNS[i] === "connect.facebook.net/") {
        return lower.indexOf("sdk.js") !== -1 || lower.indexOf("fbevents.js") !== -1;
      }
      return true;
    }
  }
  return false;
}

function stripParams(urlStr) {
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

browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    const url = details.url || "";
    if (!url.startsWith("http://") && !url.startsWith("https://")) return {};

    if (config.devToolsOpen) {
      trimMetaMap();
      reqMeta.set(details.requestId, { start: Date.now(), reqHeaders: "", resHeaders: "", hasAuth: false });
    }

    const reqHost = getHost(url);
    const paused = isHostPaused(details.originUrl, details.documentUrl, reqHost);

    if (details.type === "main_frame" && config.stripTrackingParams && !paused) {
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
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

browser.webRequest.onBeforeSendHeaders.addListener(
  (details) => {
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
  },
  { urls: ["<all_urls>"] },
  ["requestHeaders"]
);

browser.webRequest.onHeadersReceived.addListener(
  (details) => {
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
  },
  { urls: ["<all_urls>"] },
  ["responseHeaders"]
);

browser.webRequest.onCompleted.addListener(
  (details) => {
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
  },
  { urls: ["<all_urls>"] }
);

browser.webRequest.onErrorOccurred.addListener(
  (details) => {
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
  },
  { urls: ["<all_urls>"] }
);

browser.runtime.onMessage.addListener((msg) => {
  if (!msg) return;
  if (msg.type === "getConfig") {
    return Promise.resolve({
      blockGoogleSso: config.blockGoogleSso,
      forcedDark: config.forcedDark,
      devToolsOpen: config.devToolsOpen
    });
  }
  safePost(msg);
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
      if (typeof msg.stripTrackingParams === "boolean") config.stripTrackingParams = msg.stripTrackingParams;
      if (typeof msg.devToolsOpen === "boolean") {
        config.devToolsOpen = msg.devToolsOpen;
        if (!config.devToolsOpen) reqMeta.clear();
      }
      if (typeof msg.forcedDark === "boolean") {
        config.forcedDark = msg.forcedDark;
        sendToActiveTab({ cmd: "setForcedDark", enabled: msg.forcedDark });
      }
      if (Array.isArray(msg.pausedHosts)) {
        config.pausedHosts = new Set(msg.pausedHosts.map(h => String(h).toLowerCase()));
      }
      sendToActiveTab({
        cmd: "syncFlags",
        blockGoogleSso: config.blockGoogleSso,
        forcedDark: config.forcedDark,
        devToolsOpen: config.devToolsOpen
      });
      break;

    case "domainsReset":
      blockedDomains = new Set();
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
