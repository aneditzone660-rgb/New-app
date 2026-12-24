# KazisTube R8 / ProGuard keep rules

# Keep WebView JavaScript bridge methods intact
-keepclassmembers class com.example.ui.screens.ValidatedMediaBridge {
    @android.webkit.JavascriptInterface public *;
}
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Room entities & generated database helpers
-keep class com.example.data.db.** { *; }

# Keep BuildConfig fields
-keep class com.example.BuildConfig { *; }

# Suppress harmless warnings from optional OkHttp / Conscrypt / annotation refs
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**
-dontwarn javax.annotation.**

# Preserve line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
