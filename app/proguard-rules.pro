# ExamBro ProGuard Rules

# ── WebView ──
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class * extends android.webkit.WebViewClient {
    public void *(android.webkit.WebView, java.lang.String, android.graphics.Bitmap);
    public boolean *(android.webkit.WebView, java.lang.String);
    public void *(android.webkit.WebView, java.lang.String);
}
-keepclassmembers class * extends android.webkit.WebChromeClient {
    public void *(android.webkit.WebView, int);
}

# ── Hilt / Dagger ──
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }
-dontwarn dagger.internal.codegen.**
-dontwarn javax.annotation.**

# ── Kotlin ──
-keepattributes *Annotation*
-keepattributes InnerClasses
-keepattributes Signature
-keepattributes SourceFile,LineNumberTable
-dontwarn kotlin.**
-dontwarn kotlinx.**

# ── DataStore ──
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# ── Compose ──
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# ── OkHttp / Network ──
-dontwarn okhttp3.**
-dontwarn okio.**

# ── Security Crypto ──
-keep class androidx.security.crypto.** { *; }

# ── App classes yang perlu tetap ──
-keep class com.smapra.exambro.ExamBroApp { *; }
-keep class com.smapra.exambro.presentation.MainActivity { *; }
-keep class com.smapra.exambro.data.ExamPreferences { *; }
-keep class com.smapra.exambro.security.** { *; }

# ── JSON parsing (org.json) ──
-keepclassmembers class * {
    public <init>(org.json.JSONObject);
}

# ── R8 full mode compatibility ──
-dontwarn java.lang.invoke.StringConcatFactory

# ── Firebase ──
-keep class com.google.firebase.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
