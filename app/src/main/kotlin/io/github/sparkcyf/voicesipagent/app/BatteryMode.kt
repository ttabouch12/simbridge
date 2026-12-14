package io.github.sparkcyf.voicesipagent.app

import android.content.Context

/**
 * Battery settings of the SIM phone. "Sleep between calls" (on by default) lets the CPU sleep
 * when there is no call, ad blocking or download; the gateway used to keep it awake all the time.
 * Turn it off if a phone model misses calls while asleep.
 */
object BatteryMode {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("battery", Context.MODE_PRIVATE)
    fun sleepBetweenCalls(ctx: Context) = prefs(ctx).getBoolean("sleep", true)
    fun setSleepBetweenCalls(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("sleep", on).apply()
}
