# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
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

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# JSch (SFTP) - dynamically loads crypto / kex / cipher classes by name
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**

# Apache Commons Net (FTP / FTPS)
-keep class org.apache.commons.net.** { *; }
-dontwarn org.apache.commons.net.**

# WorkManager Worker
-keep class uk.mahiro.hrt.sync.AutoBackupWorker { *; }

# Mochi Compose shaders & reflection safety
-keep class ui.feice.mochi.** { *; }
-dontwarn ui.feice.mochi.**
