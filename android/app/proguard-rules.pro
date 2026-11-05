# =====================================================================
# APiX TV — THE ULTIMATE R8 RULES (ROOT FLATTENING + DICTIONARY)
# =====================================================================

# 1. CORE AGGRESSIVE OBFUSCATION & FLATTENING
-optimizationpasses 5
-allowaccessmodification
-repackageclasses ''
-flattenpackagehierarchy ''
-mergeinterfacesaggressively
-dontusemixedcaseclassnames
-overloadaggressively
-useuniqueclassmembernames
-adaptclassstrings

# استخدام القاموس المخصص لجعل أسماء الملفات مربكة جداً (I, l, O, 0)
-obfuscationdictionary dictionary.txt
-classobfuscationdictionary dictionary.txt
-packageobfuscationdictionary dictionary.txt

# 2. Strip verbose logs, retain warnings/errors and stack traces for diagnosis
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int d(...);
}

# 3. METADATA STRIPPING & EXCEPTIONS (STABILITY)
-renamesourcefileattribute ""
-keepattributes Exceptions,Signature,*Annotation*,InnerClasses,EnclosingMethod

# 4. GOOGLE ADS (STRICT MINIMUM)
-dontwarn com.google.android.gms.**

# 5. MEDIA3 / EXOPLAYER (TIGHTENED)
-keep class androidx.media3.common.PlaybackException { *; }
-keep class androidx.media3.exoplayer.ExoPlayer { *; }
-dontwarn androidx.media3.**

# 6. ANDROID LIFECYCLE (CONSTRUCTORS ONLY)
-keepnames class * extends android.app.Activity
-keepnames class * extends androidx.appcompat.app.AppCompatActivity
-keepnames class * extends androidx.fragment.app.Fragment
-keepnames class * extends android.app.Service
-keepnames class * extends android.content.BroadcastReceiver
-keepnames class * extends android.app.Application

-keepclassmembers class * extends android.app.Activity { public <init>(); }
-keepclassmembers class * extends androidx.appcompat.app.AppCompatActivity { public <init>(); }
-keepclassmembers class * extends androidx.fragment.app.Fragment { public <init>(); }
-keepclassmembers class * extends android.app.Service { public <init>(); }
-keepclassmembers class * extends android.content.BroadcastReceiver { public <init>(); }
-keepclassmembers class * extends android.app.Application { public <init>(); }

-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# 7. GSON & DATA MODELS (INVISIBLE MODELS)
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# 8. ROOM & SQLCIPHER (EXPERT RESTRICTION)
-keep @androidx.room.Database class *
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Dao class *
-keep class net.sqlcipher.database.SQLiteDatabase { *; }
-dontwarn net.sqlcipher.**

# 9. RETROFIT & OKHTTP
-keepclassmembers class * {
    @retrofit2.http.* <methods>;
}

# 10. COMPOSE STABILITY
-keep class androidx.compose.runtime.Composer { *; }
-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.compose.**

# 11. ANDROID SECURITY CRYPTO
-keep class androidx.security.crypto.EncryptedSharedPreferences { *; }
-keep class androidx.security.crypto.MasterKey { *; }

# 12. NDK JNI BRIDGE (THE LONE SURVIVOR)
-adaptresourcefilenames
-adaptresourcefilecontents
# نحافظ على جسر C++ فقط لكي لا ينهار التطبيق
-keep class com.apix.app.x { 
    native <methods>; 
}

# JNI callback target used by tostinfo.cpp in Debug diagnostics. Its exact
# binary name and callback method must survive any non-debuggable minified build.
-keep class com.apix.app.security.TostInfo {
    public static void showToastStatic(java.lang.String);
    native <methods>;
}

# Net owns the independent nvp.cpp JNI surface; keep native method names stable.
-keepclasseswithmembernames class com.apix.app.Net {
    native <methods>;
}

# 13. KOTLIN 2.x METADATA (R8 compatibility)
-dontwarn kotlin.**
-keepclassmembers class * {
    @kotlin.Metadata <fields>;
    @kotlin.Metadata <methods>;
}

# 14. RHINO & DESKTOP JAVA COMPATIBILITY (EXTRACTORS JS ENGINE)
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn org.mozilla.javascript.**
-keep class org.mozilla.javascript.** { *; }


# 15. CLOUDSTREAM & EXTENSION PLUGIN ENGINE (Reflection & Dynamic Loading)
# Preserve plugin engine contracts for runtime DEX loading (.cs3)
-keep class com.lagradost.cloudstream3.** { *; }
-keep interface com.lagradost.cloudstream3.** { *; }
-keep class com.lagradost.api.** { *; }
-keep class com.lagradost.nicehttp.** { *; }
-keep class com.lagradost.cloudstream3.plugins.** { *; }
# Keep all serialization data models used by RepositoryManager and PluginManager
-keepclassmembers class com.lagradost.cloudstream3.plugins.** {
    <fields>;
    <methods>;
}
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
# Do not repackage or flatten Cloudstream core packages
-keeppackagenames com.lagradost.cloudstream3.**
-keeppackagenames com.lagradost.api.**

-keep class com.lagradost.cloudstream3.** { *; }
-keep interface com.lagradost.cloudstream3.** { *; }
-keep class com.lagradost.api.** { *; }
-keep interface com.lagradost.api.** { *; }
-dontwarn com.lagradost.cloudstream3.**
-dontwarn com.lagradost.api.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.JsonProperty <fields>;
    @com.fasterxml.jackson.annotation.JsonProperty <methods>;
}


# 16. RELEASE EXTENSION LOADING (dex plugins are compiled against ORIGINAL names)
# Downloaded plugins call straight into the host app by class/member name and rely on
# reflection + serialization. Anything they can touch must keep its name and members,
# otherwise they work in unobfuscated debug runs and fail only in release.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

# Plugin entry points, discovery and manifests
-keep class * extends com.lagradost.cloudstream3.plugins.Plugin { *; }
-keep class * extends com.lagradost.cloudstream3.MainAPI { *; }
-keep class * extends com.lagradost.cloudstream3.utils.ExtractorApi { *; }
-keep @com.lagradost.cloudstream3.plugins.CloudstreamPlugin class * { *; }
-keep class com.lagradost.cloudstream3.plugins.** { *; }
-keep class com.lagradost.cloudstream3.apix.** { *; }
-keep class com.lagradost.cloudstream3.utils.** { *; }
-keep class com.lagradost.nicehttp.** { *; }
-dontwarn com.lagradost.nicehttp.**

# Kotlin runtime used by plugins (names, reflection, coroutines, serialization)
-keep class kotlin.** { *; }
-keep interface kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class **$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class kotlin.reflect.** { *; }
-dontwarn kotlin.reflect.**
-dontwarn kotlinx.serialization.**

# Jackson (CloudStream parsing: parsedSafe / tryParseJson / data classes)
-keep class com.fasterxml.jackson.** { *; }
-keep interface com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.JsonCreator <init>(...);
    @com.fasterxml.jackson.annotation.JsonProperty *;
    @com.fasterxml.jackson.annotation.JsonAlias *;
    @com.fasterxml.jackson.annotation.JsonIgnore *;
}

# Gson + Moshi (reflection-based models)
-keep class com.google.gson.** { *; }
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
    @com.google.gson.annotations.Expose <fields>;
}
-keep class com.squareup.moshi.** { *; }
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
    @com.squareup.moshi.FromJson *;
    @com.squareup.moshi.ToJson *;
}
-dontwarn com.squareup.moshi.**

# Networking and parsing libraries that plugins link against
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }
-keep class org.jsoup.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class com.fasterxml.jackson.module.kotlin.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Fuzzy matching / NewPipe extractors used by plugins
-keep class me.xdrop.fuzzywuzzy.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**

# Enums & Parcelables used reflectively
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
-keepclassmembers class * implements android.os.Parcelable { public static final ** CREATOR; }

# Encrypted playlist persistence uses Gson reflection on these two local models.
-keep,allowoptimization class com.apix.app.iptv.M3uItem { *; }
-keep,allowoptimization class com.apix.app.iptv.M3uPlaylist { *; }

# Protect host application classes and activities from repackaging or member stripping
-keep class com.apix.app.** { *; }
-keepclassmembers class com.apix.app.** { *; }
-keeppackagenames com.apix.app.**

# Protect Cloudstream plugin loading reflection targets
-keep class com.lagradost.cloudstream3.plugins.BasePlugin$Manifest { *; }
-keepclassmembers class com.lagradost.cloudstream3.plugins.BasePlugin$Manifest { *; }
-keep class com.lagradost.cloudstream3.plugins.BasePlugin { *; }
-keepclassmembers class com.lagradost.cloudstream3.plugins.BasePlugin { *; }
-keep class com.apix.app.StreamConfig { *; }
-keepclassmembers class com.apix.app.StreamConfig { *; }
