use std::collections::HashSet;
use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_int};
use std::sync::{OnceLock, RwLock};

static BLOCKED_DOMAINS: OnceLock<RwLock<HashSet<String>>> = OnceLock::new();

fn store() -> &'static RwLock<HashSet<String>> {
    BLOCKED_DOMAINS.get_or_init(|| RwLock::new(HashSet::with_capacity(4096)))
}

fn is_valid_host(host: &str) -> bool {
    let bytes = host.as_bytes();
    // RFC 1035 allows hostnames up to 253 bytes (fixes BOT-005).
    if bytes.len() < 4 || bytes.len() > 253 {
        return false;
    }
    if !host.contains('.') {
        return false;
    }
    if host == "localhost"
        || host == "localhost.localdomain"
        || host == "0.0.0.0"
        || host == "127.0.0.1"
    {
        return false;
    }
    if host.starts_with('.') || host.ends_with('.') {
        return false;
    }
    // Reject bare numeric IPv4 addresses while allowing standard DNS labels.
    if !bytes.iter().any(|b| b.is_ascii_alphabetic()) {
        return false;
    }
    bytes.iter().all(|&b| {
        b.is_ascii_alphanumeric() || b == b'.' || b == b'-' || b == b'_'
    })
}

fn extract_domain(raw: &str) -> Option<String> {
    let mut line = raw.trim();
    if line.is_empty()
        || line.starts_with('#')
        || line.starts_with('!')
        || line.starts_with('[')
        || line.starts_with("@@")
    {
        return None;
    }
    // Skip Adblock Plus / uBO cosmetic & procedural rules BEFORE stripping '#' comments (fixes BOT-003).
    if line.contains("##") || line.contains("#@#") || line.contains("#?#") {
        return None;
    }
    if let Some(idx) = line.find('#') {
        line = line[..idx].trim();
    }
    if line.is_empty() {
        return None;
    }
    if line.starts_with("||") {
        let rest = &line[2..];
        let end = rest.find(['^', '/', '$']).unwrap_or(rest.len());
        let host = rest[..end].trim_end_matches('.').to_ascii_lowercase();
        return if is_valid_host(&host) { Some(host) } else { None };
    }

    let mut parts = line.split_whitespace();
    let first = parts.next()?;
    let candidate = if first == "0.0.0.0" || first == "127.0.0.1" || first == "::1" || first == "::" {
        parts.next()?
    } else if parts.next().is_none() {
        first
    } else {
        return None;
    };
    // Accept plain domain rules such as `ads.example.com^` (EasyList / EasyPrivacy / OISD).
    let cut = candidate.find(['^', '/', '$']).unwrap_or(candidate.len());
    let host = candidate[..cut].trim_end_matches('.').to_ascii_lowercase();
    if is_valid_host(&host) {
        Some(host)
    } else {
        None
    }
}

/// Returns the built-in DoH resolver endpoint for a preset id (Mullvad, Quad9,
/// Cloudflare, NextDNS), or an empty string for unknown/off presets.
#[no_mangle]
pub extern "C" fn botova_doh_preset_url(preset_ptr: *const c_char) -> *mut c_char {
    if preset_ptr.is_null() {
        return CString::new("").map_or(std::ptr::null_mut(), |c| c.into_raw());
    }
    let preset = unsafe { CStr::from_ptr(preset_ptr) }
        .to_string_lossy()
        .trim()
        .to_ascii_lowercase();
    let url = match preset.as_str() {
        "mullvad" => "https://dns.mullvad.net/dns-query",
        "quad9" => "https://dns.quad9.net/dns-query",
        "cloudflare" => "https://cloudflare-dns.com/dns-query",
        "nextdns" => "https://dns.nextdns.io/",
        _ => "",
    };
    CString::new(url).map_or(std::ptr::null_mut(), |c| c.into_raw())
}

/// Validates a custom DoH endpoint: must be an https:// URL with a host, at most
/// 512 characters, and free of whitespace/control characters.
#[no_mangle]
pub extern "C" fn botova_validate_doh_url(url_ptr: *const c_char) -> c_int {
    if url_ptr.is_null() {
        return 0;
    }
    let raw = unsafe { CStr::from_ptr(url_ptr) }.to_string_lossy();
    let url = raw.trim();
    let bytes = url.as_bytes();
    if bytes.len() < 10 || bytes.len() > 512 {
        return 0;
    }
    // Compare raw bytes so non-ASCII input can never slice inside a UTF-8 code point and panic.
    if !bytes[..8].eq_ignore_ascii_case(b"https://") {
        return 0;
    }
    if url.bytes().any(|b| b <= 0x20 || b == 0x7f) {
        return 0;
    }
    let rest = &url[8..];
    let host_end = rest.find(['/', '?', '#']).unwrap_or(rest.len());
    let authority = &rest[..host_end];
    if authority.is_empty() || authority.contains('@') {
        return 0;
    }
    let host = if authority.starts_with('[') {
        match authority.find(']') {
            Some(idx) if idx > 1 => &authority[..=idx],
            _ => return 0,
        }
    } else {
        match authority.find(':') {
            Some(idx) => &authority[..idx],
            None => authority,
        }
    };
    if host.is_empty() || host.starts_with('.') || host.ends_with('.') {
        return 0;
    }
    if !host.contains('.') && !host.starts_with('[') {
        return 0;
    }
    1
}

#[no_mangle]
pub extern "C" fn botova_clear_domains() {
    if let Ok(mut guard) = store().write() {
        guard.clear();
    }
}

/// Parses raw hosts/adblock text in Rust, deduplicates up to `max_cap`,
/// loads into the native HashSet, and returns a newline-separated string
/// for the Gecko WebExtension bridge. Caller must free with `botova_free_string`.
#[no_mangle]
pub extern "C" fn botova_load_hosts_text(
    raw_ptr: *const c_char,
    max_cap: c_int,
    out_count: *mut c_int,
) -> *mut c_char {
    if raw_ptr.is_null() {
        return std::ptr::null_mut();
    }
    // Honor caller cap strictly and reject non-positive caps (fixes BOT-011).
    if max_cap <= 0 {
        if !out_count.is_null() {
            unsafe { *out_count = 0 };
        }
        if let Ok(mut guard) = store().write() {
            guard.clear();
        }
        return CString::new("").map_or(std::ptr::null_mut(), |c| c.into_raw());
    }
    let raw_str = unsafe { CStr::from_ptr(raw_ptr) }.to_string_lossy();
    let cap = max_cap as usize;

    let mut set = HashSet::with_capacity(cap.min(40_000));
    for line in raw_str.lines() {
        if set.len() >= cap {
            break;
        }
        if let Some(d) = extract_domain(line) {
            set.insert(d);
        }
    }

    let count = set.len() as c_int;
    if !out_count.is_null() {
        unsafe { *out_count = count };
    }

    let mut joined = String::with_capacity(set.len() * 20);
    for (i, d) in set.iter().enumerate() {
        if i > 0 {
            joined.push('\n');
        }
        joined.push_str(d);
    }

    if let Ok(mut guard) = store().write() {
        *guard = set;
    }

    CString::new(joined).map_or(std::ptr::null_mut(), |c| c.into_raw())
}

#[no_mangle]
pub extern "C" fn botova_is_blocked_host(host_ptr: *const c_char) -> c_int {
    if host_ptr.is_null() {
        return 0;
    }
    // Normalize trailing-dot FQDNs before lookup (fixes BOT-005).
    let host_owned = unsafe { CStr::from_ptr(host_ptr) }
        .to_string_lossy()
        .trim_end_matches('.')
        .to_ascii_lowercase();
    if host_owned.is_empty() {
        return 0;
    }
    let Ok(guard) = store().read() else {
        return 0;
    };
    if guard.is_empty() {
        return 0;
    }
    let mut cur: &str = &host_owned;
    loop {
        if guard.contains(cur) {
            return 1;
        }
        match cur.find('.') {
            Some(idx) => {
                let next = &cur[idx + 1..];
                if !next.contains('.') {
                    break;
                }
                cur = next;
            }
            None => break,
        }
    }
    0
}

#[no_mangle]
pub extern "C" fn botova_strip_url_params(url_ptr: *const c_char) -> *mut c_char {
    if url_ptr.is_null() {
        return std::ptr::null_mut();
    }
    let url = unsafe { CStr::from_ptr(url_ptr) }.to_string_lossy();
    // Split RFC 3986 fragment '#' BEFORE searching for '?' so SPA hash routes are never mutated (fixes BOT-004).
    let (pre_frag, frag) = match url.find('#') {
        Some(f_idx) => (&url[..f_idx], Some(&url[f_idx..])),
        None => (url.as_ref(), None),
    };
    let Some(q_idx) = pre_frag.find('?') else {
        return CString::new(url.as_ref()).map_or(std::ptr::null_mut(), |c| c.into_raw());
    };
    let base = &pre_frag[..q_idx];
    let query = &pre_frag[q_idx + 1..];

    const TRACKERS: &[&str] = &[
        "fbclid", "gclid", "gclsrc", "dclid", "msclkid", "yclid", "igshid",
        "si", "mc_cid", "mc_eid", "ref_src", "ref_url", "_hsenc", "_hsmi",
        "spm", "vero_id", "mkt_tok", "twclid", "ttclid", "epik", "cmpid",
    ];

    let mut kept = Vec::new();
    for pair in query.split('&') {
        if pair.is_empty() {
            continue;
        }
        let key = pair.split('=').next().unwrap_or("").to_ascii_lowercase();
        if key.starts_with("utm_") || TRACKERS.contains(&key.as_str()) {
            continue;
        }
        kept.push(pair);
    }

    let mut out = String::with_capacity(url.len());
    out.push_str(base);
    if !kept.is_empty() {
        out.push('?');
        out.push_str(&kept.join("&"));
    }
    if let Some(f) = frag {
        out.push_str(f);
    }
    CString::new(out).map_or(std::ptr::null_mut(), |c| c.into_raw())
}

#[no_mangle]
pub extern "C" fn botova_domain_count() -> c_int {
    store().read().map_or(0, |g| g.len() as c_int)
}

#[no_mangle]
pub extern "C" fn botova_free_string(ptr: *mut c_char) {
    if !ptr.is_null() {
        unsafe {
            drop(CString::from_raw(ptr));
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::ptr;
    use std::sync::Mutex;

    static TEST_LOCK: Mutex<()> = Mutex::new(());

    fn cstr(s: &str) -> CString {
        CString::new(s).unwrap()
    }

    #[test]
    fn bot003_cosmetic_and_exception_rules_do_not_block_domains() {
        let _g = TEST_LOCK.lock().unwrap();
        botova_clear_domains();
        let raw = cstr("example.com##.ad-banner\nnews.site#@#.sponsored\nshop.test#?#.promo\n@@||safe.org^\n||ads.tracker.net^\n");
        let mut count = 0;
        let res = botova_load_hosts_text(raw.as_ptr(), 1000, &mut count);
        assert!(!res.is_null());
        botova_free_string(res);
        assert_eq!(count, 1);
        assert_eq!(botova_is_blocked_host(cstr("example.com").as_ptr()), 0);
        assert_eq!(botova_is_blocked_host(cstr("news.site").as_ptr()), 0);
        assert_eq!(botova_is_blocked_host(cstr("shop.test").as_ptr()), 0);
        assert_eq!(botova_is_blocked_host(cstr("safe.org").as_ptr()), 0);
        assert_eq!(botova_is_blocked_host(cstr("ads.tracker.net").as_ptr()), 1);
    }

    #[test]
    fn bot004_spa_hash_fragment_is_preserved_untouched() {
        let _g = TEST_LOCK.lock().unwrap();
        let url = cstr("https://app.example.com/#/dashboard?utm_source=email&tab=1");
        let res = botova_strip_url_params(url.as_ptr());
        let out = unsafe { CStr::from_ptr(res) }.to_string_lossy().into_owned();
        botova_free_string(res);
        assert_eq!(out, "https://app.example.com/#/dashboard?utm_source=email&tab=1");

        let url2 = cstr("https://app.example.com/p?utm_medium=cpc&id=42#/view?utm_source=keep");
        let res2 = botova_strip_url_params(url2.as_ptr());
        let out2 = unsafe { CStr::from_ptr(res2) }.to_string_lossy().into_owned();
        botova_free_string(res2);
        assert_eq!(out2, "https://app.example.com/p?id=42#/view?utm_source=keep");
    }

    #[test]
    fn bot005_trailing_dot_fqdn_and_rfc1035_long_hosts_work() {
        let _g = TEST_LOCK.lock().unwrap();
        botova_clear_domains();
        let long_host = format!("{}.{}.{}.example.com", "a".repeat(40), "b".repeat(40), "c".repeat(35));
        assert!(long_host.len() > 120 && long_host.len() <= 253);
        let input = format!("0.0.0.0 doubleclick.net.\n0.0.0.0 {}\n", long_host);
        let mut count = 0;
        let res = botova_load_hosts_text(cstr(&input).as_ptr(), 1000, &mut count);
        botova_free_string(res);
        assert_eq!(count, 2);
        assert_eq!(botova_is_blocked_host(cstr("doubleclick.net").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("doubleclick.net.").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("sub.doubleclick.net.").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr(&long_host).as_ptr()), 1);
    }

    #[test]
    fn bot011_max_cap_honors_small_and_rejects_non_positive() {
        let _g = TEST_LOCK.lock().unwrap();
        botova_clear_domains();
        let mut lines = String::new();
        for i in 0..50 {
            lines.push_str(&format!("0.0.0.0 ad{}.example.net\n", i));
        }
        let mut count = -1;
        let res = botova_load_hosts_text(cstr(&lines).as_ptr(), -5, &mut count);
        botova_free_string(res);
        assert_eq!(count, 0);
        assert_eq!(botova_domain_count(), 0);

        let res2 = botova_load_hosts_text(cstr(&lines).as_ptr(), 5, &mut count);
        botova_free_string(res2);
        assert_eq!(count, 5);
        assert_eq!(botova_domain_count(), 5);
    }

    #[test]
    fn filter_lists_parse_abp_hosts_and_domain_rules() {
        let _g = TEST_LOCK.lock().unwrap();
        botova_clear_domains();
        let raw = cstr("[Adblock Plus 2.0]\n! comment\n||ads.easylist.example^$third-party\n||tracker.easyprivacy.example^\nads.oisd.example^\n0.0.0.0 hosts.oisd.example\n@@||allowed.example^\n##.banner\n/regex-ad/\n");
        let mut count = 0;
        let res = botova_load_hosts_text(raw.as_ptr(), 1000, &mut count);
        botova_free_string(res);
        assert_eq!(count, 4);
        assert_eq!(botova_is_blocked_host(cstr("ads.easylist.example").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("sub.ads.easylist.example").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("tracker.easyprivacy.example").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("ads.oisd.example").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("hosts.oisd.example").as_ptr()), 1);
        assert_eq!(botova_is_blocked_host(cstr("allowed.example").as_ptr()), 0);
    }

    #[test]
    fn doh_presets_and_url_validation_are_safe() {
        let expected = [
            ("mullvad", "https://dns.mullvad.net/dns-query"),
            ("quad9", "https://dns.quad9.net/dns-query"),
            ("cloudflare", "https://cloudflare-dns.com/dns-query"),
            ("nextdns", "https://dns.nextdns.io/"),
            ("off", ""),
        ];
        for (id, want) in expected {
            let ptr = botova_doh_preset_url(cstr(id).as_ptr());
            let got = unsafe { CStr::from_ptr(ptr) }.to_string_lossy().into_owned();
            botova_free_string(ptr);
            assert_eq!(got, want);
        }
        assert_eq!(botova_validate_doh_url(cstr("https://dns.quad9.net/dns-query").as_ptr()), 1);
        assert_eq!(botova_validate_doh_url(cstr("https://dns.nextdns.io/abc123").as_ptr()), 1);
        assert_eq!(botova_validate_doh_url(cstr("http://dns.quad9.net/dns-query").as_ptr()), 0);
        assert_eq!(botova_validate_doh_url(cstr("https://").as_ptr()), 0);
        assert_eq!(botova_validate_doh_url(cstr("https://bad host/dns-query").as_ptr()), 0);
        assert_eq!(botova_validate_doh_url(cstr("https://user@dns.example/dns-query").as_ptr()), 0);
    }

    #[test]
    fn null_pointers_are_safe() {
        let _g = TEST_LOCK.lock().unwrap();
        assert_eq!(botova_is_blocked_host(ptr::null()), 0);
        assert!(botova_load_hosts_text(ptr::null(), 100, ptr::null_mut()).is_null());
        assert!(botova_strip_url_params(ptr::null()).is_null());
        assert_eq!(botova_validate_doh_url(ptr::null()), 0);
        let empty = botova_doh_preset_url(ptr::null());
        assert!(!empty.is_null());
        botova_free_string(empty);
        botova_free_string(ptr::null_mut());
    }
}
