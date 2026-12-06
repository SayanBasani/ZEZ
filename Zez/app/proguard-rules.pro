# Preserve Gson / OkHttp / model reflection fields under R8 minification
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-keep class com.zez.manager.model.** { *; }
-keep class com.zez.manager.util.ApiClient$* { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
