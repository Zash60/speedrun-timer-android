# Add project specific ProGuard rules here.
# These rules are appended to the ones from proguard-android-optimize.txt.

-keepattributes SourceFile,LineNumberTable
-keepattributes Signature
-keepattributes Exceptions
-keepattributes *Annotation*
-renamesourcefileattribute SourceFile
-ignorewarnings

-keep class il.ronmad.speedruntimer.** { *; }
-keepclassmembers enum * { *; }
-keep class kotlin.jvm.functions.**
-keep class kotlin.jvm.internal.**

# Gson reflects over the src models and the @SerializedName annotations.
-keep class com.google.gson.**
-keep class il.ronmad.speedruntimer.web.** { *; }

# Retrofit
-dontnote retrofit2.Platform
-dontnote okhttp3.internal.platform.**
-dontwarn retrofit2.**
-dontwarn retrofit2.Platform$Java8
-dontwarn okio.**
-dontwarn javax.annotation.**

# Realm is only kept for the one-shot read of the legacy database.
-keep class io.realm.**
-dontwarn javax.**

# ColorPicker
-keep class com.jaredrummler.**

# Lifecycle
-dontnote android.arch.lifecycle.**