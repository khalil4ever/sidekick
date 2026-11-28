# Keep Skill implementations loaded via ServiceLoader
-keep class * implements com.sidekick.app.skills.Skill {
    public <init>();
}

# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.sidekick.app.ai.**$$serializer { *; }
-keepclassmembers class com.sidekick.app.ai.** {
    *** Companion;
}
