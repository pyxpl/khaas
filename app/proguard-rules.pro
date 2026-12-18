# ---- Khaas R8 rules -------------------------------------------------------------------------------------------------
# OkHttp optional TLS providers (not on Android)
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**

# WorkManager workers are created by class name
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# Room / Media3 / Compose / DataStore ship their own consumer rules. Keep readable crash reports:
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Room entities and DAOs are touched by generated code
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class ai.onnxruntime.** { *; }

# JNI methods are looked up by their stable Java symbol names.
-keep class com.khaas.player.lyrics.WhisperNative { *; }
# JNI entry points of the Rust core (libkhaas_core.so) are looked up by name.
-keep class com.khaas.player.nativecore.KhaasCore { *; }
