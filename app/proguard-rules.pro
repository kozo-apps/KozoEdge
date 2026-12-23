# ==============================================================================
# KozoEdge R8 / ProGuard Rules
# ==============================================================================

# Keep line numbers & source filenames for readable crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ------------------------------------------------------------------------------
# Kotlin Serialization
# ------------------------------------------------------------------------------
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.kozo.kozoedge.**$$serializer { *; }
-keepclassmembers class com.kozo.kozoedge.** {
    *** Companion;
}
-keepclasseswithmembers class com.kozo.kozoedge.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# Room Persistence Library (entities, DAOs, database impl)
# ------------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.kozo.kozoedge.data.db.** { *; }
-keep class androidx.sqlite.driver.bundled.** { *; }

# ------------------------------------------------------------------------------
# WorkManager Workers
# ------------------------------------------------------------------------------
-keep class com.kozo.kozoedge.download.ModelDownloadWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ------------------------------------------------------------------------------
# Google AI Edge LiteRT-LM & JNI / Reflective Callbacks
# ------------------------------------------------------------------------------
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keepclassmembers class * {
    native <methods>;
}
-keepclassmembers class com.google.ai.edge.litertlm.** {
    *;
}
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.ai.edge.litert.**

# Gson (used internally by LiteRT-LM Kotlin SDK for JSON marshaling)
-keepattributes Signature
-keep class com.google.gson.** { *; }
-keep class com.google.ai.edge.litertlm.Message { *; }
-keep class com.google.ai.edge.litertlm.Content { *; }
-keep class com.google.ai.edge.litertlm.Contents { *; }
-keep class com.google.ai.edge.litertlm.ToolCall { *; }
