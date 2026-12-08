# ProGuard / R8 rules for QQ NekoRewrite v2

# Keep Xposed hook entrypoint and module classes
-keep class com.neko.rewrite.hook.MainHook { *; }
-keep class com.neko.rewrite.** { *; }
-dontwarn de.robv.android.xposed.**
-keep class de.robv.android.xposed.** { *; }

-keepattributes *Annotation*, InnerClasses
-keepattributes Signature
-keepattributes Exceptions

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep class okio.** { *; }

# Kotlinx Serialization
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.neko.rewrite.**$$serializer { *; }
-keepclassmembers class com.neko.rewrite.** {
    *** Companion;
}
-keepclasseswithmembers class com.neko.rewrite.** {
    kotlinx.serialization.KSerializer serializer(...);
}
