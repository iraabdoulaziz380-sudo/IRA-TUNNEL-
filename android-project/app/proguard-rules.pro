# Conserver les liaisons JNI Go / gomobile pour libbox
-keep class io.nekohasekai.libbox.** { *; }
-dontwarn io.nekohasekai.libbox.**
-keep class go.** { *; }
-dontwarn go.**

# Conserver les modèles sérialisés Kotlinx
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.iratunnel.app.data.model.** {
    *;
}
