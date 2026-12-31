#include <jni.h>
#include <stddef.h>
#include <stdint.h>
#include <stdlib.h>

extern void botova_clear_domains(void);
extern char* botova_load_hosts_text(const char* raw_ptr, int max_cap, int* out_count);
extern int botova_is_blocked_host(const char* host_ptr);
extern char* botova_strip_url_params(const char* url_ptr);
extern int botova_domain_count(void);
extern void botova_free_string(char* ptr);
extern char* botova_doh_preset_url(const char* preset_ptr);
extern int botova_validate_doh_url(const char* url_ptr);

/*
 * Converts standard UTF-8 (including 4-byte supplementary plane code points such as emojis)
 * into a UTF-16 jchar array and returns a JNI jstring via (*env)->NewString().
 * Avoids passing raw 4-byte UTF-8 to NewStringUTF(), which expects JNI Modified UTF-8
 * and can abort under Android ART CheckJNI (fixes BOT-006).
 */
static jstring utf8_to_jstring(JNIEnv* env, const char* utf8) {
    if (utf8 == NULL) {
        jchar empty = 0;
        return (*env)->NewString(env, &empty, 0);
    }

    /* First pass: compute exact UTF-16 code unit count */
    const unsigned char* p = (const unsigned char*)utf8;
    size_t utf16_len = 0;
    while (*p != 0) {
        unsigned char b0 = *p;
        if (b0 < 0x80) {
            p += 1;
            utf16_len += 1;
        } else if ((b0 & 0xE0) == 0xC0 && p[1] != 0) {
            p += 2;
            utf16_len += 1;
        } else if ((b0 & 0xF0) == 0xE0 && p[1] != 0 && p[2] != 0) {
            p += 3;
            utf16_len += 1;
        } else if ((b0 & 0xF8) == 0xF0 && p[1] != 0 && p[2] != 0 && p[3] != 0) {
            p += 4;
            utf16_len += 2; /* surrogate pair */
        } else {
            p += 1;
            utf16_len += 1; /* U+FFFD replacement */
        }
    }

    if (utf16_len == 0) {
        jchar empty = 0;
        return (*env)->NewString(env, &empty, 0);
    }

    jchar* buf = (jchar*)malloc(utf16_len * sizeof(jchar));
    if (buf == NULL) {
        return (*env)->NewStringUTF(env, "");
    }

    /* Second pass: decode UTF-8 into UTF-16 code units */
    p = (const unsigned char*)utf8;
    size_t out = 0;
    while (*p != 0 && out < utf16_len) {
        unsigned char b0 = *p;
        if (b0 < 0x80) {
            buf[out++] = (jchar)b0;
            p += 1;
        } else if ((b0 & 0xE0) == 0xC0 && p[1] != 0) {
            uint32_t cp = ((uint32_t)(b0 & 0x1F) << 6) | (uint32_t)(p[1] & 0x3F);
            buf[out++] = (jchar)cp;
            p += 2;
        } else if ((b0 & 0xF0) == 0xE0 && p[1] != 0 && p[2] != 0) {
            uint32_t cp = ((uint32_t)(b0 & 0x0F) << 12) |
                          ((uint32_t)(p[1] & 0x3F) << 6) |
                          (uint32_t)(p[2] & 0x3F);
            buf[out++] = (jchar)cp;
            p += 3;
        } else if ((b0 & 0xF8) == 0xF0 && p[1] != 0 && p[2] != 0 && p[3] != 0) {
            uint32_t cp = ((uint32_t)(b0 & 0x07) << 18) |
                          ((uint32_t)(p[1] & 0x3F) << 12) |
                          ((uint32_t)(p[2] & 0x3F) << 6) |
                          (uint32_t)(p[3] & 0x3F);
            if (cp >= 0x10000 && cp <= 0x10FFFF && out + 1 < utf16_len) {
                cp -= 0x10000;
                buf[out++] = (jchar)(0xD800 + (cp >> 10));
                buf[out++] = (jchar)(0xDC00 + (cp & 0x3FF));
            } else {
                buf[out++] = (jchar)0xFFFD;
            }
            p += 4;
        } else {
            buf[out++] = (jchar)0xFFFD;
            p += 1;
        }
    }

    jstring res = (*env)->NewString(env, buf, (jsize)out);
    free(buf);
    return res;
}

JNIEXPORT jstring JNICALL
Java_com_botova_browser_NativeCore_parseAndLoadHosts(
        JNIEnv* env, jclass clazz, jstring rawText, jint maxCap) {
    (void)clazz;
    if (rawText == NULL) return utf8_to_jstring(env, "");
    const char* raw = (*env)->GetStringUTFChars(env, rawText, NULL);
    if (raw == NULL) return utf8_to_jstring(env, "");

    int count = 0;
    char* joined = botova_load_hosts_text(raw, (int)maxCap, &count);
    (*env)->ReleaseStringUTFChars(env, rawText, raw);

    if (joined == NULL) return utf8_to_jstring(env, "");
    jstring result = utf8_to_jstring(env, joined);
    botova_free_string(joined);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_botova_browser_NativeCore_isBlockedHost(
        JNIEnv* env, jclass clazz, jstring host) {
    (void)clazz;
    if (host == NULL) return JNI_FALSE;
    const char* h = (*env)->GetStringUTFChars(env, host, NULL);
    if (h == NULL) return JNI_FALSE;
    int blocked = botova_is_blocked_host(h);
    (*env)->ReleaseStringUTFChars(env, host, h);
    return blocked ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_botova_browser_NativeCore_stripUrlParams(
        JNIEnv* env, jclass clazz, jstring url) {
    (void)clazz;
    if (url == NULL) return utf8_to_jstring(env, "");
    const char* u = (*env)->GetStringUTFChars(env, url, NULL);
    if (u == NULL) return utf8_to_jstring(env, "");
    char* cleaned = botova_strip_url_params(u);
    (*env)->ReleaseStringUTFChars(env, url, u);
    if (cleaned == NULL) return url;
    jstring result = utf8_to_jstring(env, cleaned);
    botova_free_string(cleaned);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_botova_browser_NativeCore_domainCount(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)botova_domain_count();
}

JNIEXPORT void JNICALL
Java_com_botova_browser_NativeCore_clearDomains(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    botova_clear_domains();
}

JNIEXPORT jstring JNICALL
Java_com_botova_browser_NativeCore_dohPresetUrl(
        JNIEnv* env, jclass clazz, jstring preset) {
    (void)clazz;
    if (preset == NULL) return utf8_to_jstring(env, "");
    const char* p = (*env)->GetStringUTFChars(env, preset, NULL);
    if (p == NULL) return utf8_to_jstring(env, "");
    char* url = botova_doh_preset_url(p);
    (*env)->ReleaseStringUTFChars(env, preset, p);
    if (url == NULL) return utf8_to_jstring(env, "");
    jstring result = utf8_to_jstring(env, url);
    botova_free_string(url);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_botova_browser_NativeCore_validateDohUrl(
        JNIEnv* env, jclass clazz, jstring url) {
    (void)clazz;
    if (url == NULL) return JNI_FALSE;
    const char* u = (*env)->GetStringUTFChars(env, url, NULL);
    if (u == NULL) return JNI_FALSE;
    int valid = botova_validate_doh_url(u);
    (*env)->ReleaseStringUTFChars(env, url, u);
    return valid ? JNI_TRUE : JNI_FALSE;
}
