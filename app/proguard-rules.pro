# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.bookkeeper.android.core.network.generated.models.**$$serializer { *; }
-keepclassmembers class dev.bookkeeper.android.core.network.generated.models.** {
    *** Companion;
}
-keepclasseswithmembers class dev.bookkeeper.android.core.network.generated.models.** {
    kotlinx.serialization.KSerializer serializer(...);
}
