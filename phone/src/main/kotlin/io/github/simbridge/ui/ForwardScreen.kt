package io.github.simbridge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import org.json.JSONArray
import org.json.JSONObject

/** One field of a destination: JSON key, label, secret (hidden while typing), placeholder. */
private class Field(val key: String, val label: Int, val secret: Boolean = false, val hint: String? = null)

/** Destination types as the SIM phone knows them (SmsForward.TYPES), with their fields and help. */
private class Kind(val type: String, val label: Int, val help: Int, val fields: List<Field>)

private val KINDS = listOf(
    Kind("telegram", R.string.fwd_t_telegram, R.string.fwd_h_telegram, listOf(Field("token", R.string.fwd_f_bot_token, true), Field("chat", R.string.fwd_f_chat_id))),
    Kind("whatsapp", R.string.fwd_t_whatsapp, R.string.fwd_h_whatsapp, listOf(Field("phone", R.string.fwd_f_phone, hint = "+90…"), Field("key", R.string.fwd_f_apikey, true))),
    Kind("discord", R.string.fwd_t_discord, R.string.fwd_h_discord, listOf(Field("url", R.string.fwd_f_webhook_url, hint = "https://discord.com/api/webhooks/…"))),
    Kind("slack", R.string.fwd_t_slack, R.string.fwd_h_slack, listOf(Field("url", R.string.fwd_f_webhook_url, hint = "https://hooks.slack.com/services/…"))),
    Kind("ntfy", R.string.fwd_t_ntfy, R.string.fwd_h_ntfy, listOf(Field("server", R.string.fwd_f_server, hint = "https://ntfy.sh"), Field("topic", R.string.fwd_f_topic), Field("token", R.string.fwd_f_token_optional, true))),
    Kind("gotify", R.string.fwd_t_gotify, R.string.fwd_h_gotify, listOf(Field("server", R.string.fwd_f_server, hint = "https://"), Field("token", R.string.fwd_f_app_token, true))),
    Kind("pushbullet", R.string.fwd_t_pushbullet, R.string.fwd_h_pushbullet, listOf(Field("token", R.string.fwd_f_access_token, true))),
    Kind("matrix", R.string.fwd_t_matrix, R.string.fwd_h_matrix, listOf(Field("server", R.string.fwd_f_server, hint = "https://matrix.org"), Field("room", R.string.fwd_f_room, hint = "!abc:matrix.org"), Field("token", R.string.fwd_f_access_token, true))),
    Kind("webhook", R.string.fwd_t_webhook, R.string.fwd_h_webhook, listOf(Field("url", R.string.fwd_f_url, hint = "https://"), Field("secret", R.string.fwd_f_secret_optional, true))),
)

private fun kindOf(type: String) = KINDS.firstOrNull { it.type == type } ?: KINDS.last()

private fun targets(cfg: JSONObject): List<JSONObject> = cfg.optJSONArray("targets")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()

private fun withTargets(cfg: JSONObject, list: List<JSONObject>) = JSONObject(cfg.toString()).put("targets", JSONArray(list))

/**
 * Forwarding of received texts, done by the SIM phone: master switch, filters and a list of
 * destinations (Telegram, WhatsApp via CallMeBot, Discord, …) with a test button each.
 */
@Composable
internal fun ForwardScreen(core: LinkCore) {
    val cfg by core.control.forward.collectAsState()
    val test by core.control.forwardTest.collectAsState()
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var testing by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { core.control.loadForward() }
    LaunchedEffect(test) { if (test != null) testing = null }

    val c = cfg
    if (c == null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.fwd_loading))
        }
        return
    }
    val save: (JSONObject) -> Unit = { core.control.setForward(it) }

    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fwd_enable), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(c.optBoolean("on"), { save(JSONObject(c.toString()).put("on", it)) })
            }
            Text(stringResource(R.string.fwd_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    ElevatedCard(Modifier.fillMaxWidth()) {
        var from by remember(c) { mutableStateOf(c.optString("from")) }
        var contains by remember(c) { mutableStateOf(c.optString("contains")) }
        val changed = from != c.optString("from") || contains != c.optString("contains")
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.fwd_filters), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(from, { from = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.fwd_filter_from)) }, supportingText = { Text(stringResource(R.string.fwd_filter_hint)) })
            OutlinedTextField(contains, { contains = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.fwd_filter_contains)) }, supportingText = { Text(stringResource(R.string.fwd_filter_hint)) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fwd_show_sim), Modifier.weight(1f))
                Switch(c.optBoolean("sim", true), { save(JSONObject(c.toString()).put("sim", it)) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fwd_missed_calls), Modifier.weight(1f))
                Switch(c.optBoolean("calls"), { save(JSONObject(c.toString()).put("calls", it)) })
            }
            AnimatedVisibility(changed) {
                Button({ save(JSONObject(c.toString()).put("from", from.trim()).put("contains", contains.trim())) }) { Text(stringResource(R.string.fwd_save)) }
            }
        }
    }

    GroupLabel(stringResource(R.string.fwd_destinations))
    val list = targets(c)
    if (list.isEmpty()) Text(stringResource(R.string.fwd_none), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    list.forEach { t ->
        val id = t.optString("id")
        val kind = kindOf(t.optString("type"))
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.optString("name").ifBlank { stringResource(kind.label) }, fontWeight = FontWeight.Medium)
                        Text(stringResource(kind.label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(t.optBoolean("on", true), { on ->
                        save(withTargets(c, list.map { x -> if (x.optString("id") == id) JSONObject(x.toString()).put("on", on) else x }))
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ testing = id; core.control.testForward(t) }, enabled = testing == null) {
                        Text(stringResource(R.string.fwd_test))
                    }
                    if (testing == id) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.weight(1f))
                    IconButton({ editing = t }) { Icon(Icons.Filled.Edit, stringResource(R.string.fwd_edit)) }
                    IconButton({ save(withTargets(c, list.filter { it.optString("id") != id })) }) { Icon(Icons.Filled.Delete, stringResource(R.string.fwd_delete)) }
                }
                val r = test
                if (r != null && r.optString("id") == id) {
                    val ok = r.optBoolean("ok")
                    Text(if (ok) stringResource(R.string.fwd_test_ok) else r.optString("error"), style = MaterialTheme.typography.bodySmall,
                        color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
                }
            }
        }
    }
    OutlinedButton({ editing = JSONObject() }, enabled = list.size < 12) {
        Icon(Icons.Filled.Add, null)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.fwd_add))
    }

    CommandsCard(c, save)

    editing?.let { t ->
        EditDestination(t, onDismiss = { editing = null }) { saved ->
            val id = saved.optString("id")
            save(withTargets(c, if (list.any { it.optString("id") == id }) list.map { if (it.optString("id") == id) saved else it } else list + saved))
            editing = null
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditDestination(t: JSONObject, onDismiss: () -> Unit, onSave: (JSONObject) -> Unit) {
    val isNew = !t.has("id")
    var type by remember { mutableStateOf(t.optString("type").ifBlank { "telegram" }) }
    var name by remember { mutableStateOf(t.optString("name")) }
    val values = remember { mutableStateMapOf<String, String>().apply { t.keys().forEach { k -> put(k, t.optString(k)) } } }
    val kind = kindOf(type)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.fwd_add_title else R.string.fwd_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isNew) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KINDS.forEach { k -> FilterChip(type == k.type, { type = k.type }, label = { Text(stringResource(k.label)) }) }
                }
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.fwd_f_name)) })
                kind.fields.forEach { f ->
                    OutlinedTextField(values[f.key].orEmpty(), { values[f.key] = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(f.label)) }, placeholder = f.hint?.let { h -> { Text(h) } },
                        visualTransformation = if (f.secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
                }
                Text(stringResource(kind.help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button({
                val o = JSONObject().put("id", t.optString("id").ifBlank { java.util.UUID.randomUUID().toString().take(8) })
                    .put("type", type).put("name", name.trim()).put("on", t.optBoolean("on", true))
                kind.fields.forEach { f -> values[f.key]?.trim()?.takeIf { it.isNotEmpty() }?.let { o.put(f.key, it) } }
                onSave(o)
            }) { Text(stringResource(R.string.fwd_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** "SB <PIN> <command>" texts to the SIM phone: on/off, PIN and allowed numbers. */
@Composable
private fun CommandsCard(c: JSONObject, save: (JSONObject) -> Unit) {
    val cmd = c.optJSONObject("commands") ?: JSONObject()
    var pin by remember(c) { mutableStateOf(cmd.optString("pin")) }
    var numbers by remember(c) { mutableStateOf(cmd.optString("numbers")) }
    fun store(on: Boolean = cmd.optBoolean("on")) =
        save(JSONObject(c.toString()).put("commands", JSONObject().put("on", on).put("pin", pin).put("numbers", numbers.trim())))
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.fwd_cmd_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(cmd.optBoolean("on"), { store(it) }, enabled = pin.length >= 4)
            }
            Text(stringResource(R.string.fwd_cmd_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(8) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.fwd_cmd_pin)) }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword))
            OutlinedTextField(numbers, { numbers = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.fwd_cmd_numbers)) }, supportingText = { Text(stringResource(R.string.fwd_filter_hint)) })
            AnimatedVisibility(pin != cmd.optString("pin") || numbers != cmd.optString("numbers")) {
                Button({ store() }, enabled = pin.length >= 4) { Text(stringResource(R.string.fwd_save)) }
            }
        }
    }
}
