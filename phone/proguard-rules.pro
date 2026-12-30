# ONNX Runtime (voice filter): its native code finds these classes, fields and constructors by name.
-keep class ai.onnxruntime.** { *; }

# ML Kit (pairing scanner, offline translation, smart replies) creates these by name. Without their
# constructors the scan button crashed the release build (#35).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
