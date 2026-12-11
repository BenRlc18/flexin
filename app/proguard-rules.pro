# Décodeur FFmpeg chargé par réflexion par DefaultRenderersFactory
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keepclassmembers class * { native <methods>; }
# Modèles JSON (kotlinx.serialization)
-keepattributes *Annotation*, InnerClasses, Signature
-keep,includedescriptorclasses class fr.benplex.flexin.data.**$$serializer { *; }
-keepclassmembers class fr.benplex.flexin.data.** { *** Companion; kotlinx.serialization.KSerializer serializer(...); }
-dontwarn org.slf4j.**
