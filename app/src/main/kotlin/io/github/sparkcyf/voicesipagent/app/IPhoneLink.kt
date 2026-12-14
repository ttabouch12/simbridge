package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

/**
 * iPhone support without an iPhone app: the SIM phone also signs in to a free SIP account
 * (sip.linphone.org by default) and rings the user's iPhone, which runs the free Linphone app.
 * Linphone's own server wakes the iPhone with a push, so it rings even when the app is closed,
 * at home or away. Calls from the iPhone go out through the SIM ("X-VSA-Dial" header).
 */
object IPhoneLink {
    data class Config(
        val on: Boolean, val server: String, val port: Int,
        /** The SIM phone's own account. */
        val user: String, val password: String,
        /** The iPhone's account name on the same server. */
        val iphone: String,
        /** Also send received texts to the iPhone as Linphone chat messages. */
        val texts: Boolean,
    ) {
        val ready get() = on && user.isNotBlank() && password.isNotBlank() && iphone.isNotBlank() && server.isNotBlank()
    }

    private fun prefs(c: Context) = c.getSharedPreferences("iphone", Context.MODE_PRIVATE)

    fun config(c: Context) = prefs(c).let {
        Config(it.getBoolean("on", false), it.getString("server", "sip.linphone.org")!!, it.getInt("port", 5061),
            it.getString("user", "")!!, it.getString("password", "")!!, it.getString("iphone", "")!!, it.getBoolean("texts", true))
    }

    fun save(c: Context, x: Config) {
        prefs(c).edit().putBoolean("on", x.on).putString("server", x.server.trim()).putInt("port", x.port)
            .putString("user", x.user.trim()).putString("password", x.password).putString("iphone", x.iphone.trim().removePrefix("sip:").substringBefore('@'))
            .putBoolean("texts", x.texts).apply()
    }
}

/** Setup dialog on the SIM phone's home screen. Saving restarts the SIP side. */
@Composable
fun IPhoneDialog(rt: GatewayRuntime, onDone: () -> Unit) {
    val ctx = rt.app
    val cur = remember { IPhoneLink.config(ctx) }
    var on by remember { mutableStateOf(cur.on) }
    var user by remember { mutableStateOf(cur.user) }
    var pw by remember { mutableStateOf(cur.password) }
    var iphone by remember { mutableStateOf(cur.iphone) }
    var texts by remember { mutableStateOf(cur.texts) }
    var server by remember { mutableStateOf(cur.server) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.iphone_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.iphone_how), style = MaterialTheme.typography.bodyMedium)
                rt.iphoneStatus?.let { Text(stringResource(R.string.iphone_status, it.detail), style = MaterialTheme.typography.bodySmall) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.iphone_on), Modifier.weight(1f)); Switch(on, { on = it })
                }
                OutlinedTextField(user, { user = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.iphone_user)) })
                OutlinedTextField(pw, { pw = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(R.string.iphone_password)) })
                OutlinedTextField(iphone, { iphone = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.iphone_account)) })
                OutlinedTextField(server, { server = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.iphone_server)) })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.iphone_texts), Modifier.weight(1f)); Switch(texts, { texts = it })
                }
                Text(stringResource(R.string.iphone_dial_how, user.ifBlank { "simphone" }, server.ifBlank { "sip.linphone.org" }),
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton({
                IPhoneLink.save(ctx, IPhoneLink.Config(on, server.ifBlank { "sip.linphone.org" }, cur.port, user, pw, iphone, texts))
                rt.restartSip()
                onDone()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDone) { Text(stringResource(R.string.cancel)) } },
    )
}
