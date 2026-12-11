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

# Link downloads (full build), as in AMBR: youtubedl-android maps yt-dlp's JSON with Jackson by reflection, and unpacks
# yt-dlp and Python with commons-compress, which registers zip extra-field classes by reflection.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepattributes Signature, EnclosingMethod
-dontwarn com.fasterxml.jackson.**
-dontwarn java.beans.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.slf4j.**
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
