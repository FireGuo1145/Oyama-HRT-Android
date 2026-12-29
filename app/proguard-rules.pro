# Keep serialization classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class uk.mahiro.hrt.**$$serializer { *; }
-keepclassmembers class uk.mahiro.hrt.** {
    *** Companion;
}
-keepclasseswithmembers class uk.mahiro.hrt.** {
    kotlinx.serialization.KSerializer serializer(...);
}
