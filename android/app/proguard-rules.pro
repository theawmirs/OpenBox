# Keep sing-box libbox JNI callbacks when libbox.aar is bundled
-keep class io.nekohasekai.libbox.** { *; }
-keep class go.** { *; }
-dontwarn io.nekohasekai.libbox.**

# Keep Gson serialized models and fields
-keep class io.openbox.vpn.data.** { *; }
-keep class io.openbox.vpn.core.** { *; }
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses
-dontwarn com.google.gson.**
-keep class com.google.gson.** { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# ZXing
-dontwarn com.google.zxing.**
