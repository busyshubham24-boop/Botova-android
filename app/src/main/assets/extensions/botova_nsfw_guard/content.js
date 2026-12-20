"use strict";

(function () {
  let active = false;

  function blockThisPage(reason) {
    try {
      window.stop();
    } catch (e) {}
    try {
      const media = document.querySelectorAll("video, audio");
      for (let i = 0; i < media.length; i++) {
        media[i].pause();
        media[i].src = "";
      }
    } catch (e) {}

    browser.runtime.sendMessage({ type: "nsfwPageBlocked", url: location.href, reason }).catch(() => {});

    const host = location.hostname || "this site";
    const blockedUrl = browser.runtime.getURL("blocked.html") + "?u=" + encodeURIComponent(host);
    try {
      location.replace(blockedUrl);
    } catch (e) {
      if (document.documentElement) {
        while (document.documentElement.firstChild) {
          document.documentElement.removeChild(document.documentElement.firstChild);
        }
        const body = document.createElement("body");
        body.style.cssText = "margin:0;background:#0D0F14;color:#E6E9F0;font-family:system-ui,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;padding:24px";
        const card = document.createElement("div");
        card.style.cssText = "max-width:380px;background:#161923;border-radius:16px;padding:24px";
        const tag = document.createElement("div");
        tag.style.cssText = "color:#F43F5E;font-size:11px;font-weight:700;text-transform:uppercase;margin-bottom:8px";
        tag.textContent = "Adult Content Filter";
        const heading = document.createElement("h2");
        heading.style.cssText = "margin:0 0 8px";
        heading.textContent = "Page blocked";
        const desc = document.createElement("p");
        desc.style.cssText = "color:#949EB2;font-size:14px";
        desc.textContent = "Botova blocked this page because the built-in adult content filter is active.";
        card.appendChild(tag);
        card.appendChild(heading);
        card.appendChild(desc);
        body.appendChild(card);
        document.documentElement.appendChild(body);
      }
    }
  }

  function scanDocumentMeta() {
    if (!active) return;

    // 1. Official RTA (Restricted To Adults) & adult rating meta tags
    const metas = document.querySelectorAll("meta");
    let metaText = "";
    for (let i = 0; i < metas.length; i++) {
      const m = metas[i];
      const name = (m.getAttribute("name") || m.getAttribute("http-equiv") || "").toLowerCase();
      const content = (m.getAttribute("content") || "").toLowerCase();
      if (name === "rating" && (content.includes("rta-5042") || content === "adult" || content === "mature" || content === "restricted")) {
        blockThisPage("rta-meta");
        return;
      }
      if (name === "description" || name === "keywords") {
        metaText += " " + content;
      }
    }

    // 2. High-confidence title + meta scoring for unlisted adult tubes/cam sites
    const title = (document.title || "").toLowerCase();
    const combined = title + " " + metaText;
    const strongMarkers = [
      "free porn", "porn videos", "sex videos", "xxx videos", "hardcore porn",
      "live sex cams", "free sex cams", "hentai videos", "watch porn", "adult videos",
      "porno gratis", "free xxx", "cam girls", "nude cams", "tube porn"
    ];
    let score = 0;
    for (let i = 0; i < strongMarkers.length; i++) {
      if (combined.indexOf(strongMarkers[i]) !== -1) {
        score += 2;
      }
    }
    if (score >= 2) {
      blockThisPage("content-score");
    }
  }

  browser.runtime.sendMessage({ type: "getNsfwConfig" }).then((cfg) => {
    if (cfg && cfg.enabled) {
      active = true;
      if (document.readyState === "loading") {
        document.addEventListener("DOMContentLoaded", scanDocumentMeta, { once: true });
      } else {
        scanDocumentMeta();
      }
    }
  }).catch(() => {});
})();
