# Keep sing-box libbox JNI callbacks when libbox.aar is bundled
-keep class io.nekohasekai.libbox.** { *; }
-keep class go.** { *; }
-dontwarn io.nekohasekai.libbox.**

# Gson models
-keepclassmembers class io.openbox.vpn.data.** { *; }
-keepclassmembers class io.openbox.vpn.core.** { *; }
