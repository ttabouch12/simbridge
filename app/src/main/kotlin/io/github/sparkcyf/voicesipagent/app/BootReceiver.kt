package io.github.sparkcyf.voicesipagent.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AppLog.i("boot/upgrade: ${intent.action}")
        GatewayService.start(context)
        if (!BuildConfig.PLAY && intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) runCatching { GatewayUpdater.afterReplace(context) }
    }
}
