# Keeps saved crash details readable. Harbor is open source, so there is nothing to hide
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# SMBj & BouncyCastle
-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class net.engio.** { *; }
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
-dontwarn net.engio.**

# Media3 & NextLib FFmpeg native JNI
-keep class io.github.anilbeesetti.nextlib.** { *; }
-keep class androidx.media3.** { *; }
-dontwarn io.github.anilbeesetti.nextlib.**
-dontwarn androidx.media3.**

# JNA finds these by name (DolbyRangeControl)
-keep class com.sun.jna.** { *; }
-keep interface * extends com.sun.jna.Library { *; }
-dontwarn java.awt.**

# Kotlinx Serialization
-keepattributes *Annotation*,InnerClasses
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.harbor.tv.**$$serializer { *; }
-keepclassmembers class com.harbor.tv.** {
    *** Companion;
}
-keepclasseswithmembers class com.harbor.tv.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities & DAOs
-keep class com.harbor.tv.data.db.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Ktor / OkHttp / Coroutines / SLF4J optional platform refs
-keep class io.ktor.server.cio.** { *; }
-keep class io.ktor.server.engine.** { *; }
-keep class io.ktor.http.** { *; }
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.**
-dontwarn javax.naming.**
-dontwarn javax.security.**
