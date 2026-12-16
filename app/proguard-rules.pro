# ==============================================================================
# Botova Browser — R8 Shrinking & Obfuscation Rules (Issue #31)
# ==============================================================================

-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*

# 1. Mozilla GeckoView & Gecko JNI bindings
-keep class org.mozilla.geckoview.** { *; }
-keep class org.mozilla.gecko.** { *; }
-keepclassmembers class * {
    @org.mozilla.gecko.annotation.WrapForJNI *;
}
-dontwarn org.mozilla.geckoview.**
-dontwarn org.mozilla.gecko.**

# 2. Native Rust + C JNI Core (libbotova_core.so)
-keep class com.botova.browser.NativeCore {
    public static final com.botova.browser.NativeCore INSTANCE;
    native <methods>;
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# 3. Android Manifest Entry Points, Widget Receivers, and Icon Aliases
-keep public class com.botova.browser.BotovaApp { *; }
-keep public class com.botova.browser.MainActivity { *; }
-keep public class com.botova.browser.BotovaSearchWidgetProvider { *; }
-keep public class com.botova.browser.Icon* { *; }

# 4. WebExtension Bridges & Native Messaging Contracts
-keep class com.botova.browser.ShieldBridge { *; }
-keep class com.botova.browser.NsfwGuardBridge { *; }

# 5. Serialized Data Models (Vault, Session Restore, Permissions)
-keep class com.botova.browser.SavedCredential { *; }
-keep class com.botova.browser.SavedTabRecord { *; }
-keep class com.botova.browser.SitePermissionRecord { *; }

# 6. Standard AndroidX / Parcelable / Enum Safety
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
