# JNA + UniFFI bindings (core/API.md §9)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.orbit_core.** { *; }
-dontwarn java.awt.**
-dontwarn java.lang.ref.Cleaner*

# ML Kit (QR pairing scanner) discovers its registrars reflectively via the manifest; R8 strips
# their no-arg constructors otherwise ("Could not instantiate ...CommonComponentRegistrar").
-keep class * implements com.google.firebase.components.ComponentRegistrar { public <init>(); }
