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

# Room & WorkManager (AGP 9 R8 full mode strips <init>() when room-runtime's
# consumer rule only keeps the class name without declaring <init>();)
-keep class androidx.room.RoomDatabase {
    <init>();
}
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class uk.mahiro.hrt.sync.AutoBackupWorker { *; }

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
