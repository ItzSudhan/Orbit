# JNA + UniFFI bindings (core/API.md §9)
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.orbit_core.** { *; }
-dontwarn java.awt.**
-dontwarn java.lang.ref.Cleaner*
