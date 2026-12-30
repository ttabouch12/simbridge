package io.github.sparkcyf.voicesipagent.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.Build
import android.os.PowerManager
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the process and SIP registration alive while takeover is on, with a status notification.
 * When takeover is off, keeps a reminder visible while this app still holds the dialer role.
 */
class GatewayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var statusJob: Job? = null
    private var foreground = false
    // Held while the gateway runs in the foreground, so Doze on an aggressive OEM (ZTE/Nubia,
    // Xiaomi, Transsion…) cannot suspend the SIP reader thread.  Without it the socket backs up
    // and the softphone's registration silently drops until the phone next wakes — the battery
    // allowlist does not help, because it lifts network/alarm limits but does not keep the CPU
    // scheduled.  The gateway sits on a charger in this role, so keeping the CPU awake is the
    // intended trade-off.
    private var wakeLock: PowerManager.WakeLock? = null
    private val runtimeToken = Any()
    private val roleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            GatewayRuntime.get(this@GatewayService).refreshCallAccess()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val runtime = GatewayRuntime.get(this)
        runtime.start()
        runtime.onServiceCreated(runtimeToken)
        ContextCompat.registerReceiver(this, roleReceiver,
            IntentFilter(TelecomManager.ACTION_DEFAULT_DIALER_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        runtime.refreshCallAccess()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val runtime = GatewayRuntime.get(this)
        if (!runtime.health.value.needsForegroundService) {
            stopGateway(startId)
            return START_NOT_STICKY
        }
        // Recheck at each start, including sticky restarts and rapid off/on transitions.
        if (!foreground) {
            try {
                promote(runtime.health.value)
            } catch (e: Exception) {
                AppLog.w("could not promote gateway service", e)
                stopGateway(startId)
                return START_NOT_STICKY
            }
        }
        runtime.onForegroundStarted(runtimeToken)
        if (statusJob == null) {
            val nm = getSystemService(NotificationManager::class.java)
            statusJob = scope.launch {
                runtime.health.map { it.needsForegroundService to summary(it) }.distinctUntilChanged().collect { (needed, text) ->
                    if (needed) nm.notify(NOTIFICATION_ID, build(text)) else stopGateway()
                }
            }
            // Battery: keep the CPU awake only while something needs it. Incoming calls, texts and
            // network packets (the main phone, the hotspot) wake the phone by themselves.
            scope.launch {
                while (true) {
                    val h = runtime.health.value
                    val busy = !BatteryMode.sleepBetweenCalls(this@GatewayService) || h.session != null ||
                        !BuildConfig.PLAY && io.github.sparkcyf.voicesipagent.app.router.AdblockRouter.state != io.github.sparkcyf.voicesipagent.app.router.AdblockRouter.State.OFF
                    if (busy && foreground) acquireWakeLock() else if (!busy) releaseWakeLock()
                    kotlinx.coroutines.delay(if (busy) 5_000 else 2_000)
                }
            }
        }
        return START_STICKY
    }

    private fun promote(health: HealthState) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_status), NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, build(summary(health)), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, build(summary(health)))
        }
        foreground = true
        if (!BatteryMode.sleepBetweenCalls(this)) acquireWakeLock()
    }

    private fun stopGateway(startId: Int? = null) {
        statusJob?.cancel()
        statusJob = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        releaseWakeLock()
        if (startId == null) stopSelf() else stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        GatewayRuntime.get(this).onForegroundStopped(runtimeToken)
        unregisterReceiver(roleReceiver)
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "voicesipagent:gateway").apply {
            setReferenceCounted(false)
            acquire()
        }
        AppLog.i("gateway: keeping the CPU awake")
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) AppLog.i("gateway: CPU may sleep until the next call")
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    private fun summary(h: HealthState): String = when {
        h.session != null -> getString(R.string.notification_in_call, h.session)
        !h.takeover && h.holdsDialer -> getString(R.string.notification_dialer_still_default)
        !h.takeover -> getString(R.string.notification_takeover_off)
        h.loopbackTest -> getString(R.string.notification_loopback)
        !h.privilegedReady -> getString(R.string.notification_needs_setup, h.shizuku.name.lowercase())
        !h.sip.ready -> getString(R.string.notification_sip, h.sip.detail)
        else -> getString(R.string.notification_ready, h.sip.detail)
    }

    private fun build(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_gateway)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        private const val CHANNEL = "gateway"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            val runtime = GatewayRuntime.get(context)
            runtime.start()
            sync(context, runtime.health.value)
        }

        private fun restrictedInBackground(context: Context): Boolean {
            val am = context.getSystemService(android.app.ActivityManager::class.java) ?: return false
            if (!am.isBackgroundRestricted) return false
            val me = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(me)
            return me.importance > android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }

        private fun restrictedNotice(context: Context) = runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("restricted", context.getString(R.string.restricted_channel), NotificationManager.IMPORTANCE_HIGH))
            val open = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            nm.notify(79, android.app.Notification.Builder(context, "restricted").setSmallIcon(R.drawable.ic_gateway)
                .setContentTitle(context.getString(R.string.restricted_title))
                .setContentText(context.getString(R.string.restricted_text))
                .setStyle(android.app.Notification.BigTextStyle().bigText(context.getString(R.string.restricted_text)))
                .setContentIntent(android.app.PendingIntent.getActivity(context, 79, open, android.app.PendingIntent.FLAG_IMMUTABLE))
                .setOnlyAlertOnce(true).build())
        }

        /** Used for both explicit launches and runtime switch/role changes. */
        internal fun sync(context: Context, health: HealthState): Boolean {
            if (!health.needsForegroundService) {
                context.stopService(Intent(context, GatewayService::class.java))
                return true
            }
            // Battery use "Restricted": Android refuses the foreground service from the background,
            // and starting it anyway crashes the app over and over (seen on Evolution X). Ask the
            // user to lift it instead; opening the app still starts everything.
            if (restrictedInBackground(context)) {
                AppLog.w("battery use is Restricted: not starting the gateway service from the background")
                restrictedNotice(context)
                return false
            }
            try {
                context.startForegroundService(Intent(context, GatewayService::class.java))
                return true
            } catch (e: Exception) {
                // Background-start restrictions; the activity or boot receiver will retry.
                AppLog.w("could not start foreground service", e)
                return false
            }
        }
    }
}
