# JNI: hev-socks5-tunnel registers natives on this class by name.
-keep class io.github.sparkcyf.voicesipagent.app.router.TProxy { *; }

# libtorrent4j: native code calls these classes by name (SWIG).
-keep class org.libtorrent4j.swig.** { *; }
-keep class org.libtorrent4j.** { *; }
