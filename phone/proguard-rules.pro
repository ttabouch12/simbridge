# ONNX Runtime (voice filter): its native code finds these classes, fields and constructors by name.
-keep class ai.onnxruntime.** { *; }

# ML Kit (offline translation) creates these by name. Without their constructors the release build
# crashes (#35).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# The Play edition compiles against these but never calls them.
-dontwarn ai.onnxruntime.**
-dontwarn okhttp3.**
-dontwarn okio.**
