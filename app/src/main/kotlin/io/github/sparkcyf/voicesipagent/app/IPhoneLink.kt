package io.github.sparkcyf.voicesipagent.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.sparkcyf.voicesipagent.app.ui.Hint
import io.github.sparkcyf.voicesipagent.app.ui.PageScaffold
import io.github.sparkcyf.voicesipagent.app.ui.Panel
import io.github.sparkcyf.voicesipagent.app.ui.SwitchLine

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

/** Main phones > iPhone. Saving restarts the SIP side. */
@Composable
fun IPhonePage(rt: GatewayRuntime, onBack: () -> Unit) {
    val ctx = rt.app
    val cur = remember { IPhoneLink.config(ctx) }
    var on by rememberSaveable { mutableStateOf(cur.on) }
    var user by rememberSaveable { mutableStateOf(cur.user) }
    var pw by remember { mutableStateOf(cur.password) }
    var iphone by rememberSaveable { mutableStateOf(cur.iphone) }
    var texts by rememberSaveable { mutableStateOf(cur.texts) }
    var server by rememberSaveable { mutableStateOf(cur.server) }
    PageScaffold(stringResource(R.string.iphone_title), onBack) {
        Panel {
            Text(stringResource(R.string.iphone_how), style = MaterialTheme.typography.bodyMedium)
            rt.iphoneStatus?.let { Text(stringResource(R.string.iphone_status, it.detail), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium) }
        }
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchLine(stringResource(R.string.iphone_on), on) { on = it }
                OutlinedTextField(user, { user = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.iphone_user)) })
                OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), label = { Text(stringResource(R.string.iphone_password)) })
                OutlinedTextField(iphone, { iphone = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.iphone_account)) })
                OutlinedTextField(server, { server = it.trim() }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.iphone_server)) })
                SwitchLine(stringResource(R.string.iphone_texts), texts) { texts = it }
            }
        }
        Hint(stringResource(R.string.iphone_dial_how, user.ifBlank { "simphone" }, server.ifBlank { "sip.linphone.org" }))
        Button({
            IPhoneLink.save(ctx, IPhoneLink.Config(on, server.ifBlank { "sip.linphone.org" }, cur.port, user, pw, iphone, texts))
            rt.restartSip()
            onBack()
        }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
    }
}
