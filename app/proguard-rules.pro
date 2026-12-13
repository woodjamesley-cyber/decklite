# kotlinx.serialization keeps generated serializers through its own rules.
# Keep the generated serializers of our model classes in release builds.
-keepclassmembers class dev.decklite.core.config.model.** {
    *** Companion;
}
-keepclasseswithmembers class dev.decklite.core.config.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
