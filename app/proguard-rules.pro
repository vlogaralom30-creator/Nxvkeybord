# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# --- NXV: safe release rules (no obfuscation of app code: Moshi reflection / Room / Retrofit models stay intact) ---
-keep class com.example.** { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class kotlin.Metadata { *; }
# Drop verbose/debug logging in release builds (clipboard/typing data must not reach logcat)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Tink (androidx.security.crypto) / annotation processors reference classes that are not shipped
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn javax.annotation.concurrent.**
-dontwarn org.checkerframework.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class com.google.crypto.tink.** { *; }
-keep class androidx.security.crypto.** { *; }
# Moshi (reflection adapter for Kotlin)
-keep class kotlin.reflect.** { *; }
-keep class com.squareup.moshi.** { *; }
