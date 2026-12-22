# Keep Kotlin serialization metadata if minification is enabled in the future
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.grabbit.downloader.**$$serializer { *; }
-keepclassmembers class com.grabbit.downloader.** {
    *** Companion;
}

# Keep youtubedl-android and Jackson models for yt-dlp JSON parsing
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
