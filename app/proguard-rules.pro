# Rules for every edition; proguard-github.pro has those of the parts only the GitHub edition ships.
# The Play edition compiles against libtorrent4j but never calls it.
-dontwarn org.libtorrent4j.**
