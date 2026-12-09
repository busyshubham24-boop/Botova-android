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
    if bytes.len() < 4 || bytes.len() > 120 {
        return false;
    }
    if !host.contains('.') {
        return false;
    }
    if host == "localhost" || host == "localhost.localdomain" || host == "0.0.0.0" {
        return false;
    }
    if host.starts_with('.') || host.ends_with('.') {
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
    {
        return None;
    }
    if let Some(idx) = line.find('#') {
        line = line[..idx].trim();
    }
    if line.starts_with("||") {
        let rest = &line[2..];
        let end = rest.find(['^', '/', '$']).unwrap_or(rest.len());
        let host = rest[..end].to_ascii_lowercase();
        return if is_valid_host(&host) { Some(host) } else { None };
    }

    let mut parts = line.split_whitespace();
    let first = parts.next()?;
    let candidate = if first == "0.0.0.0" || first == "127.0.0.1" || first == "::1" {
        parts.next()?
    } else if parts.next().is_none() {
        first
    } else {
        return None;
    };

    let host = candidate.to_ascii_lowercase();
    if is_valid_host(&host) {
        Some(host)
    } else {
        None
    }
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
    let raw_str = unsafe { CStr::from_ptr(raw_ptr) }.to_string_lossy();
    let cap = (max_cap.max(100)) as usize;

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
    let host = unsafe { CStr::from_ptr(host_ptr) }
        .to_string_lossy()
        .to_ascii_lowercase();
    let Ok(guard) = store().read() else {
        return 0;
    };
    if guard.is_empty() {
        return 0;
    }
    let mut cur: &str = &host;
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
    let Some(q_idx) = url.find('?') else {
        return CString::new(url.as_ref()).map_or(std::ptr::null_mut(), |c| c.into_raw());
    };
    let base = &url[..q_idx];
    let rest = &url[q_idx + 1..];
    let (query, frag) = match rest.find('#') {
        Some(f_idx) => (&rest[..f_idx], Some(&rest[f_idx..])),
        None => (rest, None),
    };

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
