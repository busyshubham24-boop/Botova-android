"use strict";

(function () {
  const CHANNEL = "__botova_bridge__";
  const ALLOWED_PAGE_CONSOLE_LEVELS = new Set(["log", "info", "warn", "error", "result"]);
  const MAX_CONSOLE_TEXT_LEN = 2048;

  // Cryptographically random per-document nonce to prevent untrusted page scripts
  // from forging or replaying bridge messages.
  const BRIDGE_NONCE = (function generateNonce() {
    const bytes = new Uint8Array(16);
    crypto.getRandomValues(bytes);
    return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
  })();

  const TARGET_ORIGIN = (window.location && window.location.origin && window.location.origin !== "null")
    ? window.location.origin
    : "*";

  let blockGoogleSso = false;
  let passwordAutoSaveEnabled = false;
  let forcedDark = false;
  let devToolsOpen = false;
  let inspectorActive = false;
  let lastInspectedEl = null;
  let highlightBox = null;
  let readerOverlay = null;
  let darkStyleEl = null;
  let darkMetaEl = null;
  let darkSchemeStyleEl = null;

  const fastClickCss = document.createElement("style");
  fastClickCss.textContent = "html, body, a, button, [role='button'], input { touch-action: manipulation; }";
  if (document.documentElement) document.documentElement.appendChild(fastClickCss);

  let pageHookInjected = false;
  function ensurePageHook() {
    if (pageHookInjected) return;
    pageHookInjected = true;
    try { injectPageHook(BRIDGE_NONCE); } catch (_) {}
  }

  function postToPage(payload) {
    if (!pageHookInjected) {
      const needsHook = payload && (payload.enabled === true || payload.cmd === "eval");
      if (!needsHook) return;
      ensurePageHook();
    }
    try {
      window.postMessage(
        Object.assign({ __ch: CHANNEL + "_in", __nonce: BRIDGE_NONCE }, payload),
        TARGET_ORIGIN
      );
    } catch (_) {}
  }

  function injectPageHook(nonce) {
    const code = `
      (function(NONCE) {
        if (window.__botovaHooked) return;
        window.__botovaHooked = true;
        const CH = "${CHANNEL}";
        const ORIGIN = (window.location && window.location.origin && window.location.origin !== "null")
          ? window.location.origin
          : "*";
        let dtOpen = false;
        let forceDark = false;
        let blockSso = false;

        function sendConsole(level, text) {
          if (!dtOpen) return;
          try {
            window.postMessage(
              { __ch: CH, __nonce: NONCE, type: "console", level: String(level || "log"), text: String(text || "").slice(0, 2000) },
              ORIGIN
            );
          } catch (e) {}
        }
        function fmt(arg) {
          if (arg === null) return "null";
          if (arg === undefined) return "undefined";
          if (typeof arg === "string") return arg;
          if (arg instanceof Error) return arg.stack || arg.message || String(arg);
          try { return JSON.stringify(arg); } catch (e) { return String(arg); }
        }
        ["log", "info", "warn", "error"].forEach(function(lvl) {
          const orig = console[lvl];
          console[lvl] = function() {
            if (dtOpen) {
              const parts = [];
              for (let i = 0; i < arguments.length; i++) parts.push(fmt(arguments[i]));
              sendConsole(lvl, parts.join(" ").slice(0, 1200));
            }
            if (orig) return orig.apply(console, arguments);
          };
        });
        window.addEventListener("error", function(e) {
          if (!dtOpen) return;
          sendConsole("error", (e.message || "Script error") + (e.lineno ? " (line " + e.lineno + ")" : ""));
        });
        window.addEventListener("unhandledrejection", function(e) {
          if (!dtOpen) return;
          sendConsole("error", "Unhandled Promise: " + fmt(e.reason));
        });

        if (window.matchMedia) {
          const origMatchMedia = window.matchMedia.bind(window);
          window.matchMedia = function(query) {
            const mql = origMatchMedia(query);
            if (!forceDark || typeof query !== "string") return mql;
            const q = query.toLowerCase();
            if (q.includes("prefers-color-scheme") && q.includes("dark")) {
              return new Proxy(mql, {
                get(target, prop) {
                  if (prop === "matches") return true;
                  const v = target[prop];
                  return typeof v === "function" ? v.bind(target) : v;
                }
              });
            }
            if (q.includes("prefers-color-scheme") && q.includes("light")) {
              return new Proxy(mql, {
                get(target, prop) {
                  if (prop === "matches") return false;
                  const v = target[prop];
                  return typeof v === "function" ? v.bind(target) : v;
                }
              });
            }
            return mql;
          };
        }

        if (navigator.credentials && navigator.credentials.get) {
          const origGet = navigator.credentials.get.bind(navigator.credentials);
          navigator.credentials.get = function(opts) {
            if (blockSso && opts && (opts.identity || opts.federated)) {
              sendConsole("info", "[Shield] Blocked FedCM / Google SSO prompt");
              return Promise.reject(new DOMException("Blocked by Botova", "NotAllowedError"));
            }
            return origGet(opts);
          };
        }

        window.addEventListener("message", function(ev) {
          if (ev.source !== window) return;
          if (ORIGIN !== "*" && ev.origin !== ORIGIN) return;
          if (!ev.data || typeof ev.data !== "object") return;
          if (ev.data.__ch !== CH + "_in" || ev.data.__nonce !== NONCE) return;
          if (ev.data.cmd === "setSsoFlag") {
            blockSso = !!ev.data.enabled;
          } else if (ev.data.cmd === "setDarkFlag") {
            forceDark = !!ev.data.enabled;
          } else if (ev.data.cmd === "setDevToolsFlag") {
            dtOpen = !!ev.data.enabled;
          } else if (ev.data.cmd === "eval" && dtOpen && typeof ev.data.code === "string") {
            try {
              const res = (0, eval)(ev.data.code);
              sendConsole("result", fmt(res).slice(0, 2000));
            } catch (err) {
              sendConsole("error", fmt(err).slice(0, 1200));
            }
          }
        });
      })(${JSON.stringify(nonce)});
    `;
    const s = document.createElement("script");
    s.textContent = code;
    (document.documentElement || document.head || document).appendChild(s);
    s.remove();
  }

  // Page hook is injected lazily by ensurePageHook() only when DevTools/Forced Dark/SSO block is active.

  const ssoStyle = document.createElement("style");
  ssoStyle.id = "__botova_sso_css";
  ssoStyle.textContent = `
    #credential_picker_container,
    #credential_picker_iframe,
    #g_id_onload,
    iframe[src*="accounts.google.com/gsi"],
    div[data-client_id][id*="g_id"] {
      display: none !important;
      visibility: hidden !important;
      pointer-events: none !important;
    }
  `;

  function applySsoCss(enabled) {
    blockGoogleSso = enabled;
    postToPage({ cmd: "setSsoFlag", enabled: enabled });
    if (enabled) {
      if (!ssoStyle.parentNode && (document.head || document.documentElement)) {
        (document.head || document.documentElement).appendChild(ssoStyle);
      }
    } else if (ssoStyle.parentNode) {
      ssoStyle.remove();
    }
  }

  function parseLuminance(rgbStr) {
    if (!rgbStr || rgbStr === "transparent") return -1;
    const m = rgbStr.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)(?:,\s*([0-9.]+))?\)/i);
    if (!m) return -1;
    if (m[4] !== undefined && parseFloat(m[4]) < 0.25) return -1;
    const toLinear = (v) => {
      const c = v / 255;
      return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    };
    const r = toLinear(parseInt(m[1], 10));
    const g = toLinear(parseInt(m[2], 10));
    const b = toLinear(parseInt(m[3], 10));
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
  }

  function hasDarkAttributeOrClass(el) {
    if (!el) return false;
    const cls = (typeof el.className === "string" ? el.className : "").toLowerCase();
    if (/(^|\s)(dark|dark-mode|dark-theme|theme-dark|night|night-mode)(\s|$)/.test(cls)) return true;
    if (el.getAttribute("dark") !== null) return true;
    const attrs = ["data-theme", "data-color-mode", "data-bs-theme", "data-mode", "data-dark-theme"];
    for (let i = 0; i < attrs.length; i++) {
      const v = (el.getAttribute(attrs[i]) || "").toLowerCase();
      if (v.includes("dark") || v.includes("night")) return true;
    }
    return false;
  }

  function pageAlreadyNativeDark() {
    try {
      const root = document.documentElement;
      const body = document.body;

      if (hasDarkAttributeOrClass(root) || hasDarkAttributeOrClass(body)) return true;

      const metas = document.querySelectorAll('meta[name="color-scheme"]');
      for (let i = 0; i < metas.length; i++) {
        if (metas[i] === darkMetaEl) continue;
        const c = (metas[i].getAttribute("content") || "").toLowerCase();
        if (c.includes("dark")) return true;
      }

      const candidates = [
        body,
        root,
        document.querySelector("main"),
        document.querySelector("#app"),
        document.querySelector("#root"),
        document.querySelector("ytd-app"),
        document.querySelector('[role="main"]')
      ];
      for (let i = 0; i < candidates.length; i++) {
        const el = candidates[i];
        if (!el) continue;
        const cs = getComputedStyle(el);
        const bgLum = parseLuminance(cs.backgroundColor);
        if (bgLum >= 0) {
          return bgLum < 0.44;
        }
      }

      if (body) {
        const fgLum = parseLuminance(getComputedStyle(body).color);
        if (fgLum > 0.55) return true;
      }
    } catch (e) {}
    return false;
  }

  const DARK_SKIP_TAGS = new Set([
    "SCRIPT", "STYLE", "NOSCRIPT", "LINK", "META", "HEAD", "TITLE",
    "IMG", "VIDEO", "PICTURE", "CANVAS", "SVG", "IFRAME", "AUDIO",
    "SOURCE", "TRACK", "OBJECT", "EMBED"
  ]);
  const darkModifiedElements = new Set();
  const darkOriginalInline = new WeakMap();
  let darkMutationObserver = null;
  let darkPendingNodes = new Set();
  let darkFlushTimer = null;

  function parseRgba(str) {
    if (!str || str === "transparent" || str === "none") return null;
    const m = str.match(/rgba?\((\d+(?:\.\d+)?),\s*(\d+(?:\.\d+)?),\s*(\d+(?:\.\d+)?)(?:,\s*([0-9.]+))?\)/i);
    if (!m) return null;
    const r = Math.min(255, Math.max(0, parseFloat(m[1])));
    const g = Math.min(255, Math.max(0, parseFloat(m[2])));
    const b = Math.min(255, Math.max(0, parseFloat(m[3])));
    const a = m[4] !== undefined ? Math.min(1, Math.max(0, parseFloat(m[4]))) : 1;
    return { r, g, b, a };
  }

  function rgbToHsl(r, g, b) {
    const rn = r / 255, gn = g / 255, bn = b / 255;
    const max = Math.max(rn, gn, bn), min = Math.min(rn, gn, bn);
    let h = 0, s = 0;
    const l = (max + min) / 2;
    if (max !== min) {
      const d = max - min;
      s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
      switch (max) {
        case rn: h = ((gn - bn) / d + (gn < bn ? 6 : 0)) / 6; break;
        case gn: h = ((bn - rn) / d + 2) / 6; break;
        default: h = ((rn - gn) / d + 4) / 6; break;
      }
    }
    return { h, s, l };
  }

  function hslToRgbaString(h, s, l, a) {
    const hue2rgb = (p, q, t) => {
      if (t < 0) t += 1;
      if (t > 1) t -= 1;
      if (t < 1 / 6) return p + (q - p) * 6 * t;
      if (t < 1 / 2) return q;
      if (t < 2 / 3) return p + (q - p) * (2 / 3 - t) * 6;
      return p;
    };
    let r, g, b;
    if (s === 0) {
      r = g = b = l;
    } else {
      const q = l < 0.5 ? l * (1 + s) : l + s - l * s;
      const p = 2 * l - q;
      r = hue2rgb(p, q, h + 1 / 3);
      g = hue2rgb(p, q, h);
      b = hue2rgb(p, q, h - 1 / 3);
    }
    const ri = Math.round(r * 255);
    const gi = Math.round(g * 255);
    const bi = Math.round(b * 255);
    if (a < 0.999) {
      return `rgba(${ri}, ${gi}, ${bi}, ${Number(a.toFixed(3))})`;
    }
    return `rgb(${ri}, ${gi}, ${bi})`;
  }

  function rememberInlineProp(el, prop) {
    let saved = darkOriginalInline.get(el);
    if (!saved) {
      saved = Object.create(null);
      darkOriginalInline.set(el, saved);
    }
    if (!(prop in saved)) {
      saved[prop] = {
        value: el.style.getPropertyValue(prop),
        priority: el.style.getPropertyPriority(prop)
      };
    }
    darkModifiedElements.add(el);
  }

  function setDarkInlineProp(el, prop, value) {
    rememberInlineProp(el, prop);
    el.style.setProperty(prop, value, "important");
  }

  function restoreDynamicDarkElements() {
    if (darkMutationObserver) {
      try { darkMutationObserver.disconnect(); } catch (_) {}
      darkMutationObserver = null;
    }
    if (darkFlushTimer) {
      clearTimeout(darkFlushTimer);
      darkFlushTimer = null;
    }
    darkPendingNodes.clear();
    darkModifiedElements.forEach((el) => {
      const saved = darkOriginalInline.get(el);
      if (!saved || !el.style) return;
      Object.keys(saved).forEach((prop) => {
        const prev = saved[prop];
        if (prev.value) {
          el.style.setProperty(prop, prev.value, prev.priority || "");
        } else {
          el.style.removeProperty(prop);
        }
      });
      darkOriginalInline.delete(el);
    });
    darkModifiedElements.clear();
  }

  function themeElementSemantically(el) {
    if (!el || el.nodeType !== 1) return;
    if (DARK_SKIP_TAGS.has(el.tagName)) return;
    if (el === readerOverlay || el === highlightBox) return;
    if (el.dataset && el.dataset.botovaDarkThemed === "1") return;

    let cs;
    try {
      cs = window.getComputedStyle(el);
    } catch (_) {
      return;
    }
    if (!cs) return;

    const bgImg = cs.backgroundImage || "";
    const hasPhotoBg = bgImg && bgImg !== "none" && bgImg.includes("url(");
    const bg = parseRgba(cs.backgroundColor);
    if (bg && bg.a >= 0.18 && !hasPhotoBg) {
      const hsl = rgbToHsl(bg.r, bg.g, bg.b);
      if (hsl.l > 0.48) {
        const newL = Math.min(0.22, Math.max(0.07, 0.08 + (1.0 - hsl.l) * 0.16));
        const newS = Math.min(hsl.s, 0.42);
        setDarkInlineProp(el, "background-color", hslToRgbaString(hsl.h, newS, newL, bg.a));
      }
    }

    const fg = parseRgba(cs.color);
    if (fg && fg.a >= 0.25) {
      const hsl = rgbToHsl(fg.r, fg.g, fg.b);
      if (hsl.l < 0.55) {
        const newL = Math.min(0.94, Math.max(0.76, 0.78 + (0.55 - hsl.l) * 0.30));
        const newS = hsl.s > 0.15 ? Math.min(0.85, Math.max(hsl.s, 0.45)) : hsl.s;
        setDarkInlineProp(el, "color", hslToRgbaString(hsl.h, newS, newL, fg.a));
      }
    }

    const borderSides = [
      ["border-top-width", "border-top-color"],
      ["border-right-width", "border-right-color"],
      ["border-bottom-width", "border-bottom-color"],
      ["border-left-width", "border-left-color"]
    ];
    for (let i = 0; i < borderSides.length; i++) {
      const wVal = parseFloat(cs.getPropertyValue(borderSides[i][0]) || "0");
      if (wVal <= 0) continue;
      const bc = parseRgba(cs.getPropertyValue(borderSides[i][1]));
      if (bc && bc.a >= 0.2) {
        const hsl = rgbToHsl(bc.r, bc.g, bc.b);
        if (hsl.l > 0.52) {
          const newL = Math.min(0.34, Math.max(0.18, 0.20 + (1.0 - hsl.l) * 0.15));
          setDarkInlineProp(el, borderSides[i][1], hslToRgbaString(hsl.h, Math.min(hsl.s, 0.35), newL, bc.a));
        }
      }
    }

    if (el.dataset) el.dataset.botovaDarkThemed = "1";
  }

  function themeSubtreeSemantically(root, limit) {
    if (!root || !forcedDark) return;
    let processed = 0;
    const maxNodes = limit || 1600;
    if (root.nodeType === 1) {
      themeElementSemantically(root);
      processed++;
    }
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT);
    let node = walker.nextNode();
    while (node && processed < maxNodes) {
      themeElementSemantically(node);
      processed++;
      node = walker.nextNode();
    }
  }

  function ensureDarkMutationObserver() {
    if (darkMutationObserver || !document.body || !window.MutationObserver) return;
    darkMutationObserver = new MutationObserver((mutations) => {
      if (!forcedDark) return;
      for (let i = 0; i < mutations.length; i++) {
        const added = mutations[i].addedNodes;
        for (let j = 0; j < added.length; j++) {
          if (added[j] && added[j].nodeType === 1) {
            darkPendingNodes.add(added[j]);
          }
        }
      }
      if (darkPendingNodes.size > 0 && !darkFlushTimer) {
        darkFlushTimer = setTimeout(() => {
          darkFlushTimer = null;
          if (!forcedDark) {
            darkPendingNodes.clear();
            return;
          }
          const batch = Array.from(darkPendingNodes).slice(0, 120);
          darkPendingNodes.clear();
          for (let i = 0; i < batch.length; i++) {
            themeSubtreeSemantically(batch[i], 240);
          }
        }, 120);
      }
    });
    darkMutationObserver.observe(document.body, { childList: true, subtree: true });
  }

  function evaluateDynamicDarkTheme() {
    if (!forcedDark) {
      if (darkStyleEl && darkStyleEl.parentNode) darkStyleEl.remove();
      restoreDynamicDarkElements();
      return;
    }
    // Temporarily detach Botova's own dark stylesheet before sampling native page colors (fixes BOT-001).
    const wasDarkAttached = !!(darkStyleEl && darkStyleEl.parentNode);
    if (wasDarkAttached) darkStyleEl.remove();
    const nativeDark = pageAlreadyNativeDark();
    if (nativeDark) {
      restoreDynamicDarkElements();
      return;
    }
    if (!darkStyleEl) {
      darkStyleEl = document.createElement("style");
      darkStyleEl.id = "__botova_dark_css";
      darkStyleEl.textContent = `
        html, body {
          background-color: #101218 !important;
          color: #E5E7EB !important;
        }
        a:link { color: #8AB4F8 !important; }
        a:visited { color: #C58AF9 !important; }
        input, textarea, select, button {
          background-color: #181C26 !important;
          color: #F1F5F9 !important;
          border-color: #2E3445 !important;
        }
        pre, code, kbd, samp {
          background-color: #161A24 !important;
          color: #E2E8F0 !important;
        }
        hr { border-color: #2A2F3D !important; }
        ::placeholder { color: #94A3B8 !important; opacity: 1 !important; }
      `;
    }
    if (!darkStyleEl.parentNode && (document.head || document.documentElement)) {
      (document.head || document.documentElement).appendChild(darkStyleEl);
    }
    if (document.body) {
      themeSubtreeSemantically(document.body, 1800);
      ensureDarkMutationObserver();
    }
  }

  function applyForcedDark(enabled) {
    forcedDark = enabled;
    postToPage({ cmd: "setDarkFlag", enabled: enabled });

    if (enabled) {
      if (!darkMetaEl) {
        darkMetaEl = document.createElement("meta");
        darkMetaEl.name = "color-scheme";
        darkMetaEl.content = "dark";
      }
      if (!darkSchemeStyleEl) {
        darkSchemeStyleEl = document.createElement("style");
        darkSchemeStyleEl.id = "__botova_color_scheme";
        darkSchemeStyleEl.textContent = ":root { color-scheme: dark !important; }";
      }
      const target = document.head || document.documentElement;
      if (target) {
        if (!darkMetaEl.parentNode) target.appendChild(darkMetaEl);
        if (!darkSchemeStyleEl.parentNode) target.appendChild(darkSchemeStyleEl);
      }

      const scheduleCheck = () => {
        setTimeout(evaluateDynamicDarkTheme, 120);
        setTimeout(evaluateDynamicDarkTheme, 650);
      };
      if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", scheduleCheck, { once: true });
      } else {
        scheduleCheck();
      }
    } else {
      if (darkMetaEl && darkMetaEl.parentNode) darkMetaEl.remove();
      if (darkSchemeStyleEl && darkSchemeStyleEl.parentNode) darkSchemeStyleEl.remove();
      if (darkStyleEl && darkStyleEl.parentNode) darkStyleEl.remove();
      restoreDynamicDarkElements();
      document.querySelectorAll("[data-botova-dark-themed]").forEach((el) => {
        delete el.dataset.botovaDarkThemed;
      });
    }
  }

  function applyDevToolsFlag(open) {
    devToolsOpen = !!open;
    postToPage({ cmd: "setDevToolsFlag", enabled: devToolsOpen });
  }

  browser.runtime.sendMessage({ type: "getConfig" }).then((cfg) => {
    if (!cfg) return;
    applySsoCss(cfg.blockGoogleSso === true);
    passwordAutoSaveEnabled = cfg.passwordAutoSaveEnabled === true;
    applyDevToolsFlag(!!cfg.devToolsOpen);
    if (cfg.forcedDark) applyForcedDark(true);
  }).catch(() => {
    applySsoCss(false);
    passwordAutoSaveEnabled = false;
  });

  // Strictly validated page-to-content bridge:
  // Only console output from the matching window, origin, and per-document nonce is accepted,
  // and only while DevTools is open. Untrusted pages cannot spoof any other message type.
  window.addEventListener("message", (ev) => {
    if (!devToolsOpen) return;
    if (ev.source !== window) return;
    if (TARGET_ORIGIN !== "*" && ev.origin !== TARGET_ORIGIN) return;
    const data = ev.data;
    if (!data || typeof data !== "object") return;
    if (data.__ch !== CHANNEL || data.__nonce !== BRIDGE_NONCE) return;
    if (data.type !== "console") return;
    const level = ALLOWED_PAGE_CONSOLE_LEVELS.has(data.level) ? data.level : "log";
    const text = typeof data.text === "string" ? data.text.slice(0, MAX_CONSOLE_TEXT_LEN) : "";
    browser.runtime.sendMessage({ type: "console", level, text }).catch(() => {});
  });

  function ensureHighlightBox() {
    if (highlightBox) return highlightBox;
    highlightBox = document.createElement("div");
    highlightBox.style.cssText =
      "position:fixed;z-index:2147483646;pointer-events:none;border:2px solid #6366F1;" +
      "background:rgba(99,102,241,0.18);border-radius:4px;transition:all 80ms ease;display:none;";
    document.documentElement.appendChild(highlightBox);
    return highlightBox;
  }

  function sendElementInfo(el) {
    if (!el || !devToolsOpen) return;
    const rect = el.getBoundingClientRect();
    const cs = window.getComputedStyle(el);
    const info = {
      type: "element",
      tag: el.tagName ? el.tagName.toLowerCase() : "node",
      id: el.id || "",
      classes: typeof el.className === "string" ? el.className.trim().slice(0, 120) : "",
      size: Math.round(rect.width) + " x " + Math.round(rect.height) + " px",
      display: cs.display + " / " + cs.position,
      color: cs.color,
      bg: cs.backgroundColor,
      font: cs.fontSize + " " + (cs.fontFamily || "").split(",")[0],
      html: (el.outerHTML || "").slice(0, 900)
    };
    browser.runtime.sendMessage(info).catch(() => {});
  }

  function onInspectTap(e) {
    if (!inspectorActive) return;
    e.preventDefault();
    e.stopPropagation();
    const el = e.target;
    if (!el || el === highlightBox) return;
    lastInspectedEl = el;
    const rect = el.getBoundingClientRect();
    const box = ensureHighlightBox();
    box.style.display = "block";
    box.style.left = rect.left + "px";
    box.style.top = rect.top + "px";
    box.style.width = Math.max(rect.width, 4) + "px";
    box.style.height = Math.max(rect.height, 4) + "px";
    sendElementInfo(el);
  }

  function setInspector(active) {
    inspectorActive = active;
    if (active) {
      document.addEventListener("click", onInspectTap, true);
    } else {
      document.removeEventListener("click", onInspectTap, true);
      if (highlightBox) highlightBox.style.display = "none";
    }
  }

  function tryDecodeJwt(val) {
    if (typeof val !== "string") return "";
    const m = val.match(/eyJ[A-Za-z0-9_-]+\.eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/);
    if (!m) return "";
    try {
      const payload = m[0].split(".")[1].replace(/-/g, "+").replace(/_/g, "/");
      return atob(payload).slice(0, 350);
    } catch (e) {
      return "";
    }
  }

  function sendStorageAndAuth() {
    if (!devToolsOpen) return;
    const ls = [];
    const ss = [];
    const authTokens = [];
    const authRx = /(token|auth|jwt|session|bearer|api[_-]?key|access|refresh|csrf|xsrf|user)/i;

    try {
      for (let i = 0; i < Math.min(localStorage.length, 60); i++) {
        const k = localStorage.key(i);
        const v = String(localStorage.getItem(k) || "");
        ls.push({ k, v: v.slice(0, 260) });
        if (authRx.test(k) || v.includes("eyJ")) {
          authTokens.push({ src: "localStorage", k, v: v.slice(0, 220), jwt: tryDecodeJwt(v) });
        }
      }
    } catch (e) {}

    try {
      for (let i = 0; i < Math.min(sessionStorage.length, 60); i++) {
        const k = sessionStorage.key(i);
        const v = String(sessionStorage.getItem(k) || "");
        ss.push({ k, v: v.slice(0, 260) });
        if (authRx.test(k) || v.includes("eyJ")) {
          authTokens.push({ src: "sessionStorage", k, v: v.slice(0, 220), jwt: tryDecodeJwt(v) });
        }
      }
    } catch (e) {}

    const cookiePairs = [];
    try {
      (document.cookie || "").split(";").forEach((c) => {
        const idx = c.indexOf("=");
        if (idx > 0) {
          const k = c.slice(0, idx).trim();
          const v = c.slice(idx + 1).trim();
          cookiePairs.push({ k, v: v.slice(0, 260) });
          if (authRx.test(k) || v.includes("eyJ")) {
            authTokens.push({ src: "cookie", k, v: v.slice(0, 220), jwt: tryDecodeJwt(v) });
          }
        }
      });
    } catch (e) {}

    browser.runtime.sendMessage({
      type: "storage",
      origin: location.origin,
      cookies: (document.cookie || "").slice(0, 2000),
      cookiePairs,
      local: ls,
      session: ss,
      authTokens: authTokens.slice(0, 30)
    }).catch(() => {});
  }

  function sendAudit() {
    if (!devToolsOpen) return;
    browser.runtime.sendMessage({
      type: "audit",
      title: document.title || "",
      url: location.href,
      protocol: location.protocol,
      viewport: window.innerWidth + " x " + window.innerHeight + " (DPR " + window.devicePixelRatio + ")",
      scripts: document.scripts ? document.scripts.length : 0,
      iframes: document.querySelectorAll("iframe").length,
      forms: document.forms ? document.forms.length : 0,
      links: document.links ? document.links.length : 0,
      images: document.images ? document.images.length : 0,
      cookiesCount: (document.cookie ? document.cookie.split(";").filter(x => x.trim()).length : 0)
    }).catch(() => {});
  }

  function toggleReader() {
    if (readerOverlay && readerOverlay.parentNode) {
      readerOverlay.remove();
      readerOverlay = null;
      return;
    }
    const article = document.querySelector("article") || document.querySelector("main") || document.body;
    const title = document.title || "Reader View";
    const paragraphs = Array.from(article.querySelectorAll("h1,h2,h3,p,li,blockquote"))
      .map(el => el.innerText.trim())
      .filter(t => t.length > 24)
      .slice(0, 140);

    readerOverlay = document.createElement("div");
    readerOverlay.style.cssText =
      "position:fixed;inset:0;z-index:2147483647;background:#0C0E14;color:#E5E7EB;overflow-y:auto;" +
      "padding:28px 22px 80px;font-family:system-ui,-apple-system,sans-serif;line-height:1.72;font-size:17px;";
    const h = document.createElement("h1");
    h.textContent = title;
    h.style.cssText = "font-size:24px;line-height:1.3;color:#F8FAFC;margin:0 0 18px;font-weight:700;";
    readerOverlay.appendChild(h);

    if (paragraphs.length === 0) {
      const p = document.createElement("p");
      p.textContent = (document.body.innerText || "").slice(0, 8000);
      readerOverlay.appendChild(p);
    } else {
      paragraphs.forEach(txt => {
        const p = document.createElement("p");
        p.textContent = txt;
        p.style.cssText = "margin:0 0 14px;color:#CBD5E1;";
        readerOverlay.appendChild(p);
      });
    }
    document.documentElement.appendChild(readerOverlay);
  }

  browser.runtime.onMessage.addListener((msg) => {
    if (!msg || !msg.cmd) return;
    switch (msg.cmd) {
      case "syncFlags":
        applySsoCss(msg.blockGoogleSso === true);
        passwordAutoSaveEnabled = msg.passwordAutoSaveEnabled === true;
        applyDevToolsFlag(!!msg.devToolsOpen);
        applyForcedDark(!!msg.forcedDark);
        break;
      case "setForcedDark":
        applyForcedDark(!!msg.enabled);
        break;
      case "evalJs":
        if (devToolsOpen) {
          postToPage({ cmd: "eval", code: typeof msg.code === "string" ? msg.code : "" });
        }
        break;
      case "toggleInspector":
        setInspector(!!msg.enabled);
        break;
      case "removeInspected":
        if (lastInspectedEl && lastInspectedEl.parentNode) {
          lastInspectedEl.remove();
          lastInspectedEl = null;
          if (highlightBox) highlightBox.style.display = "none";
          browser.runtime.sendMessage({ type: "console", level: "info", text: "[Elements] Removed selected element" }).catch(() => {});
        }
        break;
      case "editElement":
        if (lastInspectedEl) {
          if (msg.cssText !== undefined) lastInspectedEl.style.cssText += ";" + msg.cssText;
          if (msg.text !== undefined && msg.text.length > 0) lastInspectedEl.innerText = msg.text;
          sendElementInfo(lastInspectedEl);
        }
        break;
      case "getStorage":
        sendStorageAndAuth();
        break;
      case "setCookie":
        try {
          document.cookie = msg.name + "=" + msg.value + "; path=/";
          sendStorageAndAuth();
        } catch (e) {}
        break;
      case "deleteCookie":
        try {
          document.cookie = msg.name + "=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/";
          sendStorageAndAuth();
        } catch (e) {}
        break;
      case "setStorageItem":
        try {
          if (msg.store === "session") sessionStorage.setItem(msg.key, msg.value);
          else localStorage.setItem(msg.key, msg.value);
          sendStorageAndAuth();
        } catch (e) {}
        break;
      case "deleteStorageItem":
        try {
          if (msg.store === "session") sessionStorage.removeItem(msg.key);
          else localStorage.removeItem(msg.key);
          sendStorageAndAuth();
        } catch (e) {}
        break;
      case "clearStorage":
        try { localStorage.clear(); } catch (e) {}
        try { sessionStorage.clear(); } catch (e) {}
        try {
          document.cookie.split(";").forEach((c) => {
            const name = c.split("=")[0].trim();
            if (name) document.cookie = name + "=;expires=Thu, 01 Jan 1970 00:00:00 GMT;path=/";
          });
        } catch (e) {}
        sendStorageAndAuth();
        break;
      case "getSource":
        if (devToolsOpen) {
          browser.runtime.sendMessage({
            type: "source",
            html: (document.documentElement ? document.documentElement.outerHTML : "").slice(0, 18000)
          }).catch(() => {});
        }
        break;
      case "getAudit":
        sendAudit();
        break;
      case "toggleReader":
        toggleReader();
        break;
    }
  });

  // Zero-breadcrumb local password form detector (memory-only, no storage/console writes)
  (function initZeroBreadcrumbPasswordDetector() {
    let lastSentKey = "";
    function extractFromRoot(root) {
      if (!passwordAutoSaveEnabled) return;
      try {
        const pwInputs = Array.from((root || document).querySelectorAll('input[type="password"]'))
          .filter((el) => el && typeof el.value === "string" && el.value.length >= 2);
        if (!pwInputs.length) return;
        const pw = pwInputs[pwInputs.length - 1].value;
        const scope = pwInputs[0].form || root || document;
        const userCandidates = Array.from(scope.querySelectorAll(
          'input[type="email"], input[type="text"], input[type="tel"], input[autocomplete="username"], input[name*="user" i], input[name*="mail" i], input[name*="login" i]'
        )).filter((el) => el && el.type !== "password" && el.type !== "hidden" && typeof el.value === "string" && el.value.trim().length > 0);
        const username = userCandidates.length ? userCandidates[0].value.trim() : "";
        const url = location.href || "";
        if (!url.startsWith("http://") && !url.startsWith("https://")) return;
        const dedup = location.hostname + "|" + username + "|" + pw.length;
        if (dedup === lastSentKey) return;
        lastSentKey = dedup;
        browser.runtime.sendMessage({
          type: "credential_detected",
          url: url.slice(0, 2048),
          title: (document.title || "").slice(0, 512),
          username: username.slice(0, 512),
          password: pw.slice(0, 1024)
        }).catch(() => {});
      } catch (_) {}
    }
    document.addEventListener("submit", (ev) => {
      extractFromRoot(ev.target);
    }, true);
    document.addEventListener("keydown", (ev) => {
      if (ev.key === "Enter" && ev.target && ev.target.type === "password") {
        extractFromRoot(ev.target.form || document);
      }
    }, true);
  })();
})();
