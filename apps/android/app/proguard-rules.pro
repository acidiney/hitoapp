-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class app.hito.**$$serializer { *; }
-keepclassmembers class app.hito.** {
    *** Companion;
}
-keepclasseswithmembers class app.hito.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep class androidx.media3.** { *; }
