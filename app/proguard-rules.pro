# kotlinx.serialization: keep generated serializers for protocol messages.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class io.github.amruthwo.slackr.**$$serializer { *; }
-keepclassmembers class io.github.amruthwo.slackr.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.amruthwo.slackr.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# BouncyCastle: we use the lightweight API directly (no JCA provider), but it has optional references.
-dontwarn org.bouncycastle.**
