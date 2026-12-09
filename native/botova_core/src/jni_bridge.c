#include <jni.h>
#include <stddef.h>

extern void botova_clear_domains(void);
extern char* botova_load_hosts_text(const char* raw_ptr, int max_cap, int* out_count);
extern int botova_is_blocked_host(const char* host_ptr);
extern char* botova_strip_url_params(const char* url_ptr);
extern int botova_domain_count(void);
extern void botova_free_string(char* ptr);

JNIEXPORT jstring JNICALL
Java_com_botova_browser_NativeCore_parseAndLoadHosts(
        JNIEnv* env, jclass clazz, jstring rawText, jint maxCap) {
    (void)clazz;
    if (rawText == NULL) return (*env)->NewStringUTF(env, "");
    const char* raw = (*env)->GetStringUTFChars(env, rawText, NULL);
    if (raw == NULL) return (*env)->NewStringUTF(env, "");

    int count = 0;
    char* joined = botova_load_hosts_text(raw, (int)maxCap, &count);
    (*env)->ReleaseStringUTFChars(env, rawText, raw);

    if (joined == NULL) return (*env)->NewStringUTF(env, "");
    jstring result = (*env)->NewStringUTF(env, joined);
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
    if (url == NULL) return (*env)->NewStringUTF(env, "");
    const char* u = (*env)->GetStringUTFChars(env, url, NULL);
    if (u == NULL) return (*env)->NewStringUTF(env, "");
    char* cleaned = botova_strip_url_params(u);
    (*env)->ReleaseStringUTFChars(env, url, u);
    if (cleaned == NULL) return url;
    jstring result = (*env)->NewStringUTF(env, cleaned);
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
