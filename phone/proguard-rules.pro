# ML Kit creates these by name.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# The Play edition compiles against these but never calls them.
-dontwarn okhttp3.**
-dontwarn okio.**
