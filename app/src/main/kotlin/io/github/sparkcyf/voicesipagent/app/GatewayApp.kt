package io.github.sparkcyf.voicesipagent.app

import android.app.Application

class GatewayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // Started for the locked-boot alert (after a restart, before the first unlock): only the
        // device-protected storage exists, so wait for the unlock before starting anything else.
        if (getSystemService(android.os.UserManager::class.java)?.isUserUnlocked == false) {
            registerReceiver(object : android.content.BroadcastReceiver() {
                override fun onReceive(c: android.content.Context, i: android.content.Intent) {
                    runCatching { unregisterReceiver(this) }
                    startAll()
                }
            }, android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED))
            return
        }
        startAll()
    }

    private fun startAll() {
        AppLog.init(this)
        GatewayLock.install(this)
        installWatchdog()
        // Telecom may start our process just to bind the InCallService, so the runtime (and with
        // it the CellularEndpoint) must exist before any activity or service runs.
        GatewayRuntime.get(this).start()
        GatewayService.start(this)
    }

    /**
     * On a crash, ask the system to start us again in 5 s and note it, so the main phone is told.
     * Samsung's battery manager can also kill the process; the foreground service and the boot
     * receiver bring it back, and [GatewayWatchdog] checks every 15 minutes.
     */
    companion object {
        /** For texts outside Compose: [tr] reads resources in the app's language through it. */
        lateinit var instance: GatewayApp
            private set
    }

    private fun installWatchdog() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                getSharedPreferences("control", MODE_PRIVATE).edit().putBoolean("crashed", true).commit()
                val pi = android.app.PendingIntent.getService(this, 7, android.content.Intent(this, GatewayService::class.java),
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                getSystemService(android.app.AlarmManager::class.java)
                    .set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 5000, pi)
            }
            previous?.uncaughtException(t, e)
        }
        GatewayWatchdog.schedule(this)
    }
}

/**
 * Runs before the first unlock after a restart (Samsung's and Google's 72-hour inactivity restart
 * does this to a phone left in a drawer). SimBridge can't work until someone unlocks the phone, so
 * tell the user through their forwarding destinations (Telegram, ntfy...) while we still can.
 */
class LockedBootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: android.content.Context, i: android.content.Intent) {
        if (i.action != android.content.Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        val de = c.createDeviceProtectedStorageContext()
        de.getSharedPreferences("boot", android.content.Context.MODE_PRIVATE).edit().putLong("locked_at", System.currentTimeMillis()).commit()
        val pending = goAsync()
        Thread {
            try {
                val cm = c.getSystemService(android.net.ConnectivityManager::class.java)
                val until = System.currentTimeMillis() + 180_000
                while (System.currentTimeMillis() < until) {
                    val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                    if (caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) break
                    Thread.sleep(5000)
                }
                if (!BuildConfig.PLAY) SmsForward.lockedAlert(de)
            } catch (_: Throwable) {
            } finally { pending.finish() }
        }.start()
    }
}

/** Every 15 minutes (even in Doze, with an inexact alarm) makes sure the gateway service runs. */
class GatewayWatchdog : android.content.BroadcastReceiver() {
    override fun onReceive(c: android.content.Context, i: android.content.Intent) {
        GatewayService.start(c)
        schedule(c)
    }

    companion object {
        fun schedule(c: android.content.Context) {
            val pi = android.app.PendingIntent.getBroadcast(c, 8, android.content.Intent(c, GatewayWatchdog::class.java),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            c.getSystemService(android.app.AlarmManager::class.java).setAndAllowWhileIdle(
                android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, android.os.SystemClock.elapsedRealtime() + 15 * 60_000L, pi)
        }
    }
}
