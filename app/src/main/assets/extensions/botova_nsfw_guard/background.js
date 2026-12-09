"use strict";

const port = browser.runtime.connectNative("botova_nsfw");
let enabled = false;

const BLOCKED_TLDS = new Set([
  "xxx", "porn", "sex", "adult", "cam", "cams", "sexy", "webcam"
]);

const BLOCKED_DOMAINS = new Set([
  // Major adult tubes & video platforms
  "pornhub.com", "pornhubpremium.com", "xvideos.com", "xvideos2.com", "xvideos-cdn.com",
  "xnxx.com", "xnxx2.com", "xnxx-cdn.com", "xhamster.com", "xhamster2.com", "xhamsterlive.com",
  "xhcdn.com", "redtube.com", "youporn.com", "tube8.com", "spankbang.com", "eporner.com",
  "tnaflix.com", "empflix.com", "beeg.com", "motherless.com", "txxx.com", "hclips.com",
  "upornia.com", "vjav.com", "javhd.com", "javbus.com", "javdb.com", "missav.com", "missav.ws",
  "hqporner.com", "daftsex.com", "youjizz.com", "drtuber.com", "nuvid.com", "sunporno.com",
  "porntrex.com", "sxyprn.com", "xvids.com", "ixxx.com", "pornone.com", "porn.com",
  "sex.com", "fapello.com", "erome.com", "coomer.su", "coomer.party", "kemono.su",
  "kemono.party", "literotica.com", "naughtyblog.org", "porndoe.com", "porntube.com",
  "4tube.com", "fux.com", "extremetube.com", "keezmovies.com", "spankwire.com",
  "gotporn.com", "thumbzilla.com", "fuq.com", "xbabe.com", "vporn.com", "pornhd.com",
  "pornhd3x.tv", "pornzog.com", "porn300.com", "anyporn.com", "anysex.com", "tubegalore.com",
  "alotporn.com", "drpornofilme.com", "iceporn.com", "porndig.com", "porngo.com",
  "pornhat.com", "pornktube.com", "porno365.com", "porntop.com", "pornwhite.com",
  "yespornplease.com", "yourporn.sexy", "xozilla.com", "xhaccess.com", "xfreehd.com",
  "xmegadrive.com", "xmoviesforyou.com", "xshare.com", "xv-ru.com", "zbporn.com",
  // Cam & creator adult platforms
  "chaturbate.com", "stripchat.com", "bongacams.com", "livejasmin.com", "cam4.com",
  "myfreecams.com", "camsoda.com", "flirt4free.com", "imlive.com", "streamate.com",
  "jerkmate.com", "dirtyroulette.com", "flingster.com", "onlyfans.com", "fansly.com",
  "manyvids.com", "clips4sale.com", "iwantclips.com", "loyalfans.com", "justfor.fans",
  "avnstars.com", "admireme.vip", "fancentro.com", "isMyGirl.com", "slushy.com",
  // Studios & pay sites
  "brazzers.com", "bangbros.com", "naughtyamerica.com", "realitykings.com", "mofos.com",
  "twistys.com", "digitalplayground.com", "babes.com", "vixen.com", "blacked.com",
  "tushy.com", "deeper.com", "slayed.com", "evilangel.com", "kink.com", "teamskeet.com",
  "mylf.com", "nubiles.net", "adulttime.com", "fakehub.com", "publicagent.com",
  "czechav.com", "dorcelclub.com", "metart.com", "hegre.com", "joymii.com",
  // Hentai, R34, & explicit image boards
  "rule34.xxx", "rule34.paheal.net", "rule34video.com", "e621.net", "nhentai.net",
  "nhentai.to", "hanime.tv", "hentaihaven.xxx", "hentaihaven.org", "hentaifox.com",
  "hentai2read.com", "hitomi.la", "exhentai.org", "e-hentai.org", "tsumino.com",
  "luscious.net", "gelbooru.com", "danbooru.donmai.us", "sankakucomplex.com",
  "f95zone.to", "nutaku.net", "fakku.net", "simply-hentai.com", "muchohentai.com",
  "hentaigasm.com", "hentaimama.io", "hentai.tv", "ohentai.org", "pururin.to",
  "asmhentai.com", "imhentai.xxx", "wnacg.com", "18comic.vip", "jmcomic.me",
  // Adult dating / escort / misc
  "adultfriendfinder.com", "ashleymadison.com", "fetlife.com", "skokka.com",
  "leolist.cc", "tryst.link", "eros.com", "slixa.com", "megapersonals.eu",
  "imagefap.com", "pichunter.com", "pornpics.com", "nudevista.com", "boobpedia.com",
  "iafd.com", "indexxx.com", "theporndude.com", "mrdeepfakes.com", "thothub.to",
  "thothub.lol", "simpcity.su", "bunkr.sk", "cyberdrop.me", "nudostar.com"
]);

const HOST_SUBSTRINGS = [
  "porn", "hentai", "xvideos", "xnxx", "xhamster", "redtube", "youporn",
  "spankbang", "chaturbate", "stripchat", "livejasmin", "brazzers", "bangbros",
  "rule34", "nhentai", "hanime", "nsfw", "camsoda", "bongacams", "myfreecams",
  "eporner", "hqporner", "pornhub", "fapello", "javhd", "missav", "sxyprn",
  "thothub", "onlyfans", "fansly", "erome", "motherless", "youjizz", "tnaflix"
];

const EXPLICIT_QUERY_TERMS = [
  "porn", "pornhub", "xvideos", "xnxx", "xhamster", "hentai", "rule34",
  "chaturbate", "stripchat", "brazzers", "redtube", "youporn", "spankbang",
  "nhentai", "hanime", "fapello", "nsfw", "xxx video", "sex video"
];

function safePost(msg) {
  try { port.postMessage(msg); } catch (e) {}
}

function getHost(urlStr) {
  try {
    return new URL(urlStr).hostname.toLowerCase().replace(/^www\./, "");
  } catch (e) {
    return "";
  }
}

function isDomainBlocked(hostname) {
  if (!hostname) return false;
  const dotIdx = hostname.lastIndexOf(".");
  if (dotIdx !== -1 && BLOCKED_TLDS.has(hostname.slice(dotIdx + 1))) return true;

  let cur = hostname;
  while (cur) {
    if (BLOCKED_DOMAINS.has(cur)) return true;
    const i = cur.indexOf(".");
    if (i === -1) break;
    cur = cur.slice(i + 1);
    if (cur.indexOf(".") === -1) break;
  }

  for (let i = 0; i < HOST_SUBSTRINGS.length; i++) {
    if (hostname.indexOf(HOST_SUBSTRINGS[i]) !== -1) return true;
  }
  return false;
}

function enforceSafeSearch(urlStr) {
  try {
    const u = new URL(urlStr);
    const h = u.hostname.toLowerCase();
    let changed = false;

    // Block explicit search queries directly
    const q = (u.searchParams.get("q") || u.searchParams.get("query") || u.searchParams.get("p") || "").toLowerCase();
    if (q) {
      for (let i = 0; i < EXPLICIT_QUERY_TERMS.length; i++) {
        const term = EXPLICIT_QUERY_TERMS[i];
        if (q === term || q.includes(" " + term) || q.includes(term + " ")) {
          return "__BLOCK_QUERY__";
        }
      }
    }

    if (h.includes("google.") && (u.pathname.startsWith("/search") || u.searchParams.has("q"))) {
      if (u.searchParams.get("safe") !== "active") {
        u.searchParams.set("safe", "active");
        changed = true;
      }
    } else if (h.includes("bing.com") && u.searchParams.has("q")) {
      if (u.searchParams.get("adlt") !== "strict") {
        u.searchParams.set("adlt", "strict");
        changed = true;
      }
    } else if (h.includes("duckduckgo.com") && u.searchParams.has("q")) {
      if (u.searchParams.get("kp") !== "1") {
        u.searchParams.set("kp", "1");
        changed = true;
      }
    } else if (h.includes("search.brave.com") && u.searchParams.has("q")) {
      if (u.searchParams.get("safesearch") !== "strict") {
        u.searchParams.set("safesearch", "strict");
        changed = true;
      }
    } else if (h.includes("ecosia.org") && u.searchParams.has("q")) {
      if (u.searchParams.get("safesearch") !== "strict") {
        u.searchParams.set("safesearch", "strict");
        changed = true;
      }
    }
    return changed ? u.toString() : null;
  } catch (e) {
    return null;
  }
}

browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    if (!enabled) return {};
    const url = details.url || "";
    if (!url.startsWith("http://") && !url.startsWith("https://")) return {};

    const host = getHost(url);
    if (isDomainBlocked(host)) {
      safePost({ type: "nsfwBlocked", url });
      if (details.type === "main_frame") {
        const blockedPage = browser.runtime.getURL("blocked.html") + "?u=" + encodeURIComponent(host);
        return { redirectUrl: blockedPage };
      }
      return { cancel: true };
    }

    if (details.type === "main_frame") {
      const safe = enforceSafeSearch(url);
      if (safe === "__BLOCK_QUERY__") {
        safePost({ type: "nsfwBlocked", url });
        const blockedPage = browser.runtime.getURL("blocked.html") + "?u=" + encodeURIComponent("Restricted search query");
        return { redirectUrl: blockedPage };
      }
      if (safe && safe !== url) {
        return { redirectUrl: safe };
      }
    }

    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

// Enforce YouTube Restricted Mode & SafeSearch headers when enabled
browser.webRequest.onBeforeSendHeaders.addListener(
  (details) => {
    if (!enabled) return {};
    const host = getHost(details.url || "");
    if (host.endsWith("youtube.com") || host.endsWith("youtu.be")) {
      const headers = details.requestHeaders || [];
      headers.push({ name: "YouTube-Restrict", value: "Strict" });
      return { requestHeaders: headers };
    }
    return {};
  },
  { urls: ["*://*.youtube.com/*", "*://*.youtu.be/*"] },
  ["blocking", "requestHeaders"]
);

browser.runtime.onMessage.addListener((msg) => {
  if (!msg) return;
  if (msg.type === "getNsfwConfig") {
    return Promise.resolve({ enabled });
  }
  if (msg.type === "nsfwPageBlocked") {
    safePost({ type: "nsfwBlocked", url: msg.url || "" });
  }
});

port.onMessage.addListener((msg) => {
  if (!msg) return;
  if (msg.cmd === "setEnabled" && typeof msg.enabled === "boolean") {
    enabled = msg.enabled;
  }
});

safePost({ type: "ready" });
