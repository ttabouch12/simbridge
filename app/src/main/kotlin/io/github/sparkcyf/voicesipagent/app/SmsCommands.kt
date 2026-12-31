package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import android.telephony.SmsManager
import org.json.JSONObject

/**
 * Control the SIM phone by text message when the Wi-Fi link is down: send it
 * "SB <PIN> <command>" from any phone. Off by default; needs a PIN of 4-8 digits and can be
 * limited to some numbers. The command text never reaches the main phone.
 *
 * Commands: status, battery, hotspot on|off, data on|off, ring [off], where, restart, help.
 * Five wrong PINs lock commands for an hour. "SB <wipe PIN> wipe" is separate, see [Privacy].
 */
object SmsCommands {
    private const val PREFIX = "SB"
    private var failures = 0
    private var lockedUntil = 0L

    /** The "commands" part of the forwarding config: {on, pin, numbers}. */
    private fun settings(ctx: Context): JSONObject = SmsForward.config(ctx).optJSONObject("commands") ?: JSONObject()

    /** Returns true if [body] was a command (handled or refused); the text is then not relayed. */
    fun handle(ctx: Context, from: String?, body: String, control: GatewayControl): Boolean {
        val words = body.trim().split(Regex("\\s+"))
        if (words.size < 2 || !words[0].equals(PREFIX, ignoreCase = true)) return false
        if (words.size == 3 && words[2].equals("wipe", ignoreCase = true) && !from.isNullOrBlank() && Privacy.wipeByText(ctx)) {
            // Works with the wipe PIN only, from any number, also when the other commands are off.
            if (Privacy.isWipeText(ctx, words[1])) Privacy.wipe(ctx, control, replyTo = from)
            return true
        }
        val c = settings(ctx)
        val pin = c.optString("pin")
        if (!c.optBoolean("on") || pin.length < 4 || from.isNullOrBlank()) return false
        val allowed = c.optString("numbers").split(',').map { digits(it) }.filter { it.length >= 6 }
        if (allowed.isNotEmpty() && allowed.none { digits(from).endsWith(it.takeLast(9)) }) {
            AppLog.w("text command from a number that is not allowed: ignored")
            return true
        }
        val now = System.currentTimeMillis()
        if (now < lockedUntil) return true
        if (words[1] != pin) {
            if (++failures >= 5) { lockedUntil = now + 3_600_000L; failures = 0; AppLog.w("text commands locked for an hour (wrong PIN 5 times)") }
            return true
        }
        failures = 0
        val cmd = words.drop(2).joinToString(" ").lowercase()
        AppLog.i("text command: ${cmd.substringBefore(' ')}")
        val reply: String? = when {
            cmd == "" || cmd == "help" -> "SimBridge: status, battery, hotspot on|off, data on|off, ring, ring off, where, restart"
            cmd == "status" || cmd == "battery" -> control.statusLine()
            cmd == "hotspot on" || cmd == "hotspot off" -> { control.remoteSwitch("hotspot", cmd.endsWith("on")); "Hotspot ${cmd.substringAfter(' ')}" }
            cmd == "data on" || cmd == "data off" -> { control.remoteSwitch("mobile-data", cmd.endsWith("on")); "Mobile data ${cmd.substringAfter(' ')}" }
            cmd == "ring" -> { control.remoteSwitch("find", true); "Ringing" }
            cmd == "ring off" -> { control.remoteSwitch("find", false); "Stopped ringing" }
            cmd == "restart" -> { control.remoteSwitch("restart", true); "Restarting the link" }
            cmd == "where" -> { control.locateForText { send(ctx, from, it) }; null }
            else -> "Unknown command. Send: SB <PIN> help"
        }
        reply?.let { send(ctx, from, it) }
        return true
    }

    private fun digits(s: String) = s.filter { it.isDigit() }

    fun send(ctx: Context, to: String, text: String) = runCatching {
        val sm = smsManagerFor(ctx, null)!!
        sm.sendMultipartTextMessage(to, null, sm.divideMessage(text), null, null)
    }.onFailure { AppLog.w("text command reply failed: ${it.message}") }
}
