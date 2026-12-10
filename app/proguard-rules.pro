# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.pixel.companion.**$$serializer { *; }
-keepclassmembers class com.pixel.companion.** {
    *** Companion;
}
-keepclasseswithmembers class com.pixel.companion.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep JNA / Vosk native bridge
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**
