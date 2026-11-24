# Keep Kotlinx Serialization models & annotations
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.libre.metabolic.**$$serializer { *; }
-keepclassmembers class com.libre.metabolic.** {
    *** Companion;
}
-keepclasseswithmembers class com.libre.metabolic.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room & Hilt
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# OkHttp / Retrofit
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# ML Kit Barcode Scanning & CameraX (prevent R8 stripping JNI/vision classes in release builds)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-keep class androidx.camera.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn androidx.camera.**

# Health Connect & Android Auto Car App
-keep class androidx.health.connect.** { *; }
-keep class androidx.car.app.** { *; }
-dontwarn androidx.health.connect.**
-dontwarn androidx.car.app.**
