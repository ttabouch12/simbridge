package io.github.sparkcyf.voicesipagent.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock

/**
 * The SIM phone may sleep between calls (BatteryMode), and timers stop while it sleeps. This
 * alarm wakes it about every 5 minutes (Android may stretch that in deep Doze) to run the
 * housekeeping: Wi-Fi / hotspot handover, internet check, updates.
 */
object GatewayWake {
    private const val INTERVAL_MS = 5 * 60_000L

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 5501, Intent(ctx, GatewayWakeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + INTERVAL_MS, pi) }
    }
}

class GatewayWakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GatewayWake.schedule(context)
        val wl = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "simbridge:housekeeping").apply { acquire(30_000) }
        runCatching { GatewayRuntime.get(context).control.housekeepingNow() }
        // The work runs on the gateway's worker thread; the timed wake lock covers it (scan ~5 s).
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (wl.isHeld) wl.release() }, 20_000)
    }
}
