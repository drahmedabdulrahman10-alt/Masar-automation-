# Project-specific R8/ProGuard rules for Masar (مسار)

# Preserve stack trace metadata and reflection/annotation metadata
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,*Annotation*

# ----- Kotlinx Serialization -----
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Serializers and models for domain, backup, and type-safe Navigation routes
-keep,includedescriptorclasses class com.example.domain.model.**$$serializer { *; }
-keep,includedescriptorclasses class com.example.data.backup.**$$serializer { *; }
-keep,includedescriptorclasses class com.example.ui.navigation.**$$serializer { *; }
-keepclassmembers class com.example.domain.model.** {
    *** Companion;
}
-keepclassmembers class com.example.data.backup.** {
    *** Companion;
}
-keepclassmembers class com.example.ui.navigation.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.example.data.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.example.ui.navigation.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.example.** { *; }
-keep enum com.example.domain.model.** { *; }

# ----- Room Database -----
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.example.data.local.*_Impl { *; }
-keep @androidx.room.Entity class com.example.data.local.** { *; }
-dontwarn androidx.room.paging.**

# ----- Shizuku (reflection call to Shizuku.newProcess) -----
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# ----- Jetpack Glance AppWidget -----
-keep class com.example.widget.** { *; }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }

# ----- WorkManager -----
-keep class com.example.triggers.TriggerExecutionWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ----- OkHttp / Coroutines / Third-party warnings -----
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
