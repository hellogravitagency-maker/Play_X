# GX Player / PlayX Android R8 Optimization & Keep Rules

# Strip verbose debug logging in release builds for faster runtime & smaller DEX
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# UniFFI + JNA native bindings for gx_crypto
-keep class uniffi.** { *; }
-keep class com.playx.player.jam.crypto.** { *; }
-keep class com.sun.jna.** { *; }
-keep interface com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure {
    <fields>;
    <init>(...);
}
-keepclassmembers class * extends com.sun.jna.Union {
    <fields>;
    <init>(...);
}
-keepclassmembers class * implements com.sun.jna.Callback {
    *;
}
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.playx.player.jam.domain.**$$serializer { *; }
-keepclassmembers class com.playx.player.jam.domain.** {
    *** Companion;
}

# Room & SQLCipher
-keep class net.zetetic.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# WebRTC
-keep class org.webrtc.** { *; }
-keep class io.getstream.webrtc.** { *; }
-dontwarn org.webrtc.**

# Ktor / Supabase / SLF4J
-dontwarn io.ktor.**
-dontwarn io.github.jan.supabase.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.atomicfu.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.**

# Media3
-dontwarn androidx.media3.**

# ML Kit / ZXing / Firebase
-dontwarn com.google.mlkit.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
