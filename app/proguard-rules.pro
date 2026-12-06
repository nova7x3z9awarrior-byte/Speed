# Preserve JNI entry points called from native musicspeed_dsp library
-keepclasseswithmembernames class com.example.musicspeed.dsp.NativeAudioEngine {
    *;
}
-keepclassmembers class com.example.musicspeed.dsp.NativeAudioEngine {
    native <methods>;
}

# Preserve kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.example.musicspeed.domain.model.** { *; }
-keepclassmembers class com.example.musicspeed.data.datastore.** { *; }
-keepclassmembers class com.example.musicspeed.feature.** { *; }
