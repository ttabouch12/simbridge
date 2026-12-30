package io.github.simbridge

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock

/**
 * Keeps the link to the SIM phone alive while this phone sleeps.
 *
 * The SIP timers (keep-alive, registration refresh) run on a clock that stops while the CPU is
 * suspended, so after a long sleep the SIM phone could stop routing calls here. A light alarm
 * (about every 4 minutes; Android may stretch it to ~9 in deep Doze) and every screen-on wake
 * the phone just long enough to send the keep-alive and refresh the registration if it is due.
 */
object WakeKeeper {
    private const val INTERVAL_MS = 4 * 60_000L
    @Volatile private var screenReceiver: BroadcastReceiver? = null

    fun start(ctx: Context) {
        val app = ctx.applicationContext
        schedule(app)
        if (screenReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { LinkApp.core(c).ua?.wake() }
            }
            screenReceiver = r
            app.registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_ON))
        }
    }

    /**
     * Wakes the phone when the next scheduled text is due. Exact when Android allows it (battery use
     * set to Unrestricted), otherwise within Android's own margin.
     */
    fun scheduleTexts(ctx: Context, store: MessageStore) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 4402, Intent(ctx, WakeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Overdue texts (SIM phone out of reach) go out with the next connection or regular wake-up.
        val at = store.scheduled().firstOrNull { it.at > System.currentTimeMillis() }?.at ?: return am.cancel(pi)
        runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            .onFailure { runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } }
    }

    internal fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(ctx, 4401, Intent(ctx, WakeReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        runCatching { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + INTERVAL_MS, pi) }
    }
}

/** The alarm: wake the link, then hold the CPU a few seconds so the packets go out. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        WakeKeeper.schedule(context)
        val core = LinkApp.core(context)
        core.stayAwake(12_000)   // enough to notice a dead link and connect again
        core.kick()
        Thread {
            Thread.sleep(1000)   // let the link settle first
            runCatching { core.sendDueScheduled(); WakeKeeper.scheduleTexts(context, core.store) }
            if (!BuildConfig.PLAY) runCatching { Places.check(context, core) }
            Thread.sleep(3000); done.finish()
        }.start()
    }
}
