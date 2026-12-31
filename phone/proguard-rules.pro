# ONNX Runtime (voice filter): its native code finds these classes, fields and constructors by name.
-keep class ai.onnxruntime.** { *; }

# ML Kit (pairing scanner, offline translation, smart replies) creates these by name. Without their
# constructors the scan button crashed the release build (#35).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# The Play edition compiles against these but never calls them.
-dontwarn ai.onnxruntime.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Called from the C++ translation engine by name.
-keepclasseswithmembernames class io.github.simbridge.NativeTranslate { native <methods>; }
