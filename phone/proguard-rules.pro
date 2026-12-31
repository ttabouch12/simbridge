# ML Kit (pairing scanner, offline translation, smart replies) creates these by name. Without their
# constructors the scan button crashed the release build (#35).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# The Play edition compiles against these but never calls them.
-dontwarn okhttp3.**
-dontwarn okio.**
