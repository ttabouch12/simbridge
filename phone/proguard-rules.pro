# The Play edition compiles against these but never calls them.
-dontwarn okhttp3.**
-dontwarn okio.**

# Called from the C++ translation engine by name.
-keepclasseswithmembernames class io.github.simbridge.NativeTranslate { native <methods>; }
