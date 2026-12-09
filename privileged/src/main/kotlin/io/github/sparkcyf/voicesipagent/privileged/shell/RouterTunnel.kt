package io.github.sparkcyf.voicesipagent.privileged.shell

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.util.Log
import java.lang.reflect.Proxy
import java.net.InetAddress
import java.util.concurrent.Executor

/**
 * Makes the phone's Wi-Fi hotspot use a network SimBridge owns, so every DNS lookup from hotspot
 * devices reaches the app's ad blocker, with nothing set up on those devices and no root.
 *
 * How: the shell user may create a "test network" (a TUN interface the caller reads and writes)
 * and may tell the tethering service to prefer test networks as the hotspot's upstream (a hook
 * Android keeps for its own tests). The hotspot then relays its DNS to the test network's DNS
 * server, and all its traffic to the TUN, which the app forwards to the real internet.
 *
 * Fail-safe: if this process or the app dies, the test network disappears and the hotspot falls
 * back to the normal mobile connection by itself.
 */
internal object RouterTunnel {
    private const val TAG = "VsaRouter"
    const val ADDRESS = "10.77.0.1"
    const val DNS = "10.77.0.53"
    private const val TRANSPORT_TEST = 7

    private var pfd: ParcelFileDescriptor? = null
    private var iface: String? = null
    private var token: Binder? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var cm: ConnectivityManager? = null
    private var netId = -1
    private var lifeline: IBinder? = null
    @Volatile private var lost = false
    private var prefer = false
    private val death = IBinder.DeathRecipient { Log.i(TAG, "app died, closing"); close() }

    private fun testNetworkBinder(): IBinder {
        val cb = serviceBinder("connectivity")
        val ics = Class.forName("android.net.IConnectivityManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, cb)!!
        return ics.javaClass.getMethod("startOrGetTestNetworkService").invoke(ics) as IBinder
    }

    private fun serviceBinder(name: String) = Class.forName("android.os.ServiceManager")
        .getMethod("getService", String::class.java).invoke(null, name) as IBinder

    private fun shellContext(ctx: Context): Context = object : ContextWrapper(ctx) {
        override fun getOpPackageName() = "com.android.shell"
        override fun getPackageName() = "com.android.shell"
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
        @android.annotation.SuppressLint("NewApi")
        override fun getAttributionSource(): android.content.AttributionSource =
            android.content.AttributionSource.Builder(2000).setPackageName("com.android.shell").build()
    }

    private fun connectivity(ctx: Context): ConnectivityManager {
        val ics = Class.forName("android.net.IConnectivityManager\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, serviceBinder("connectivity"))
        val k = ConnectivityManager::class.java.getDeclaredConstructor(Context::class.java, Class.forName("android.net.IConnectivityManager"))
        k.isAccessible = true
        return k.newInstance(shellContext(ctx), ics) as ConnectivityManager
    }

    private fun preferTestNetworks(on: Boolean) {
        val tc = Class.forName("android.net.ITetheringConnector\$Stub").getMethod("asInterface", IBinder::class.java)
            .invoke(null, serviceBinder("tethering"))!!
        // A do-nothing result listener: older tethering code calls it without a null check.
        val lt = Class.forName("android.net.IIntResultListener")
        val stub = Binder()
        val listener = Proxy.newProxyInstance(lt.classLoader, arrayOf(lt)) { _, m, _ -> if (m.name == "asBinder") stub else null }
        tc.javaClass.methods.first { it.name == "setPreferTestNetworks" }.invoke(tc, on, listener)
    }

    private fun neu(cls: String, types: Array<Class<*>>, vararg args: Any?): Any =
        Class.forName(cls).getDeclaredConstructor(*types).apply { isAccessible = true }.newInstance(*args)

    private fun call(o: Any, name: String, types: Array<Class<*>>, vararg args: Any?) =
        o.javaClass.getMethod(name, *types).invoke(o, *args)

    @Synchronized
    fun open(ctx: Context, appLifeline: IBinder): ParcelFileDescriptor {
        close()
        // The raw binder layouts below match Android 14 and newer.
        check(android.os.Build.VERSION.SDK_INT >= 34) { "ad blocking needs Android 14 or newer on the SIM phone" }
        try { return openInner(ctx, appLifeline) } catch (t: Throwable) { close(); throw t }
    }

    private fun openInner(ctx: Context, appLifeline: IBinder): ParcelFileDescriptor {
        val tb = testNetworkBinder()
        val desc = tb.interfaceDescriptor ?: "android.net.ITestNetworkManager"
        val la = Class.forName("android.net.LinkAddress")
        val addr = neu("android.net.LinkAddress", arrayOf(String::class.java), "$ADDRESS/24")
        val arr = java.lang.reflect.Array.newInstance(la, 1).also { java.lang.reflect.Array.set(it, 0, addr) }

        // createInterface(isTun, hasCarrier, bringUp, disableIpv6ProvisioningDelay, addrs, iface)
        var d = Parcel.obtain(); var r = Parcel.obtain()
        val name: String
        val fd: ParcelFileDescriptor
        try {
            d.writeInterfaceToken(desc)
            d.writeInt(1); d.writeInt(1); d.writeInt(1); d.writeInt(1)
            @Suppress("UNCHECKED_CAST")
            d.writeTypedArray(arr as Array<Parcelable>, 0)
            d.writeString(null)
            tb.transact(1, d, r, 0)
            r.readException()
            check(r.readInt() != 0) { "no interface" }
            fd = r.readParcelable(ParcelFileDescriptor::class.java.classLoader)!!
            name = r.readString()!!
        } finally { d.recycle(); r.recycle() }
        pfd = fd; iface = name; lost = false

        val lp = neu("android.net.LinkProperties", arrayOf())
        call(lp, "setInterfaceName", arrayOf(String::class.java), name)
        call(lp, "addLinkAddress", arrayOf(la), addr)
        val ipp = Class.forName("android.net.IpPrefix")
        val def = neu("android.net.IpPrefix", arrayOf(InetAddress::class.java, Int::class.javaPrimitiveType!!), InetAddress.getByName("0.0.0.0"), 0)
        val route = neu("android.net.RouteInfo", arrayOf(ipp, InetAddress::class.java, String::class.java), def, null, name)
        call(lp, "addRoute", arrayOf(Class.forName("android.net.RouteInfo")), route)
        call(lp, "addDnsServer", arrayOf(InetAddress::class.java), InetAddress.getByName(DNS))
        runCatching { call(lp, "setMtu", arrayOf(Int::class.javaPrimitiveType!!), 1500) }

        // setupTestNetwork(iface, lp, isMetered, administratorUids, binder)
        val tok = Binder()
        d = Parcel.obtain(); r = Parcel.obtain()
        try {
            d.writeInterfaceToken(desc)
            d.writeString(name)
            d.writeInt(1); (lp as Parcelable).writeToParcel(d, 0)
            d.writeInt(0)
            d.writeIntArray(IntArray(0))
            d.writeStrongBinder(tok)
            tb.transact(3, d, r, 0)
            r.readException()
        } finally { d.recycle(); r.recycle() }
        token = tok

        // Unrequested networks are torn down after a few seconds: keep a request on it.
        val manager = connectivity(ctx)
        val req = NetworkRequest.Builder().apply {
            runCatching { javaClass.getMethod("clearCapabilities").invoke(this) }
            addTransportType(TRANSPORT_TEST)
        }.build()
        val ncb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { netId = network.toString().toIntOrNull() ?: -1; Log.i(TAG, "test network $network up") }
            override fun onLost(network: Network) { Log.w(TAG, "test network $network lost"); lost = true }
        }
        cm = manager
        manager.requestNetwork(req, ncb)
        callback = ncb
        preferTestNetworks(true)
        prefer = true

        appLifeline.linkToDeath(death, 0)
        lifeline = appLifeline
        Log.i(TAG, "open $name")
        return fd.dup()
    }

    @Synchronized
    fun close() {
        if (pfd == null && callback == null && !prefer) return
        runCatching { preferTestNetworks(false); prefer = false }.onFailure { Log.w(TAG, "prefer off", it) }
        callback?.let { cb -> runCatching { cm?.unregisterNetworkCallback(cb) } }
        if (netId > 0) runCatching {
            val tb = testNetworkBinder()
            val d = Parcel.obtain(); val r = Parcel.obtain()
            try { d.writeInterfaceToken(tb.interfaceDescriptor!!); d.writeInt(netId); tb.transact(4, d, r, 0); r.readException() }
            finally { d.recycle(); r.recycle() }
        }
        runCatching { pfd?.close() }
        runCatching { lifeline?.unlinkToDeath(death, 0) }
        Log.i(TAG, "closed $iface")
        pfd = null; iface = null; token = null; callback = null; cm = null; netId = -1; lifeline = null
    }

    /** "open <iface>" or "closed", plus the hotspot's current upstream from the tethering log. */
    fun state(): String {
        val open = iface?.takeIf { !lost }?.let { "open $it" } ?: "closed"
        val dump = ShellEnv.run("dumpsys", "tethering").out
        val upstream = Regex("Found upstream interface\\(s\\): \\[([^\\]]*)]").findAll(dump).lastOrNull()?.groupValues?.get(1).orEmpty()
        val dns = Regex("SET DNS forwarders: network=\\d+ dnsServers=\\[([^\\]]*)]").findAll(dump).lastOrNull()?.groupValues?.get(1).orEmpty()
        val tethered = Regex("state=TETHERED").containsMatchIn(dump) && !dump.contains("Current upstream interface(s): null")
        return "$open\nupstream=$upstream\ndns=$dns\nhotspot=$tethered"
    }

    // ---- devices on the hotspot (DHCP view, with host names) ----
    private val clients = HashMap<String, String>()
    private var watching = false

    /** One line per device: mac, ip, hostname (tab separated). Starts watching on first call. */
    @Synchronized
    fun clients(ctx: Context, tethering: Any): String {
        if (!watching) runCatching {
            val cbType = Class.forName("android.net.TetheringManager\$TetheringEventCallback")
            val cb = Proxy.newProxyInstance(cbType.classLoader, arrayOf(cbType)) { _, m, args ->
                if (m.name == "onClientsChanged") onClients(args?.firstOrNull() as? Collection<*> ?: emptyList<Any>())
                null
            }
            tethering.javaClass.getMethod("registerTetheringEventCallback", Executor::class.java, cbType)
                .invoke(tethering, Executor { it.run() }, cb)
            watching = true
        }.onFailure { Log.w(TAG, "clients watch", it) }
        return clients.values.joinToString("\n")
    }

    @Synchronized
    private fun onClients(list: Collection<*>) {
        clients.clear()
        for (c in list) runCatching {
            val mac = c!!.javaClass.getMethod("getMacAddress").invoke(c).toString()
            val addrs = c.javaClass.getMethod("getAddresses").invoke(c) as List<*>
            val first = addrs.firstOrNull()
            val ip = first?.let { a -> a.javaClass.getMethod("getAddress").invoke(a).toString().substringBefore('/') }.orEmpty()
            val host = addrs.firstNotNullOfOrNull { a -> a!!.javaClass.getMethod("getHostname").invoke(a) as String? }.orEmpty()
            clients[mac] = "$mac\t$ip\t$host"
        }
    }
}
