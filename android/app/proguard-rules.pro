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
