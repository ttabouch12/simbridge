package io.github.sparkcyf.voicesipagent.app.router

/**
 * hev-socks5-tunnel (native): reads IP packets from a TUN and hands every TCP connection and UDP
 * flow to a SOCKS5 server, here [Socks5Server] in this app. Natives are registered on this exact
 * class name (see app/src/main/jni/Application.mk).
 */
object TProxy {
    init { System.loadLibrary("hev-socks5-tunnel") }

    @JvmStatic external fun TProxyStartService(configPath: String, fd: Int): Boolean
    @JvmStatic external fun TProxyStopService(): Boolean
    @JvmStatic external fun TProxyIsRunning(): Boolean
    /** tx packets, tx bytes, rx packets, rx bytes. */
    @JvmStatic external fun TProxyGetStats(): LongArray?
}
