# Orbit desktop: ProGuard rules for `./gradlew packageReleaseMsi` (shrinking only).

# Our code (small; keeps reflection-free entry points simple).
-keep class dev.orbit.desktop.** { *; }

# UniFFI bindings: JNA maps these by name / reflection (Structure fields, Callback interfaces, Library methods).
-keep class uniffi.** { *; }
-keepclassmembers class uniffi.** { *; }

# JNA
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { public *; }
-dontwarn com.sun.jna.**

# kotlinx.serialization (generated serializers for @Serializable settings)
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class dev.orbit.desktop.**$$serializer { *; }
-dontnote kotlinx.serialization.**

# Coroutines Swing dispatcher is loaded through ServiceLoader
-keep class kotlinx.coroutines.swing.** { *; }
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# ZXing
-dontwarn com.google.zxing.**

# Misc optional deps referenced by libraries
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn org.jetbrains.annotations.**
