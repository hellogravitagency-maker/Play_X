# GX Player / PlayX Android R8 Optimization & Keep Rules

# Strip verbose debug logging in release builds for faster runtime & smaller DEX
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# UniFFI + JNA native bindings for gx_crypto and gx_jam (R8 full mode safe)
-keep class uniffi.** { *; }
-keep class com.playx.player.jam.crypto.** { *; }
-keep class com.playx.player.jam.core.** { *; }
-keep class com.sun.jna.** { *; }
-keep class com.sun.jna.ptr.** { *; }
-keep interface com.sun.jna.** { *; }
-keep class * implements com.sun.jna.Library { *; }
-keepclasseswithmembers class * extends com.sun.jna.Structure {
    *;
}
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
-keepclassmembers,allowoptimization enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# Kotlinx Serialization (full mode + all Jam / signaling / WebRTC packets)
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.playx.player.**$$serializer { *; }
-keepclassmembers class com.playx.player.** {
    *** Companion;
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$Companion Companion;
}
-keepclasseswithmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room & SQLCipher
-keep class net.zetetic.** { *; }
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.playx.player.jam.friends.FriendsDatabase_Impl { *; }
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# WebRTC
-keep class org.webrtc.** { *; }
-keep class io.getstream.webrtc.** { *; }
-dontwarn org.webrtc.**

# Chromecast / MediaRouter
-keep class com.playx.player.cast.** { *; }
-dontwarn androidx.mediarouter.**

# SMBJ optional desktop JDK / Kerberos / mbassador EL references unused on Android NTLM auth
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn net.engio.mbassy.**
-keep class com.hierynomus.smbj.** { *; }

# Ktor / Supabase / SLF4J
-dontwarn io.ktor.**
-dontwarn io.github.jan.supabase.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.atomicfu.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.**

# Media3
-dontwarn androidx.media3.**

# ZXing / Firebase
-dontwarn com.google.zxing.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
