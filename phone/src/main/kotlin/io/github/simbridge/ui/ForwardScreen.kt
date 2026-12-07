package io.github.simbridge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.simbridge.LinkCore
import io.github.simbridge.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Green = Color(0xFF2E7D32)
private val TYPES = listOf("telegram", "whatsapp", "discord", "slack", "ntfy", "gotify", "pushbullet", "matrix", "webhook")
private val LABELS = mapOf("telegram" to R.string.fwd_t_telegram, "whatsapp" to R.string.fwd_t_whatsapp,
    "discord" to R.string.fwd_t_discord, "slack" to R.string.fwd_t_slack, "ntfy" to R.string.fwd_t_ntfy,
    "gotify" to R.string.fwd_t_gotify, "pushbullet" to R.string.fwd_t_pushbullet, "matrix" to R.string.fwd_t_matrix,
    "webhook" to R.string.fwd_t_webhook)
private val HELPS = mapOf("telegram" to R.string.fwd_h_telegram, "whatsapp" to R.string.fwd_h_whatsapp,
    "discord" to R.string.fwd_h_discord, "slack" to R.string.fwd_h_slack, "ntfy" to R.string.fwd_h_ntfy,
    "gotify" to R.string.fwd_h_gotify, "pushbullet" to R.string.fwd_h_pushbullet, "matrix" to R.string.fwd_h_matrix,
    "webhook" to R.string.fwd_h_webhook)

@Composable
internal fun ForwardScreen(core: LinkCore) {
    val cfg by core.control.forward.collectAsState()
    val test by core.control.forwardTest.collectAsState()
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { core.control.loadForward() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (cfg == null) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            Text(stringResource(R.string.fwd_loading), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally))
            return@Column
        }
        val c = cfg!!
        var on by remember { mutableStateOf(c.optBoolean("on", false)) }
        var from by remember { mutableStateOf(c.optString("from", "")) }
        var contains by remember { mutableStateOf(c.optString("contains", "")) }
        var sim by remember { mutableStateOf(c.optBoolean("sim", false)) }
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.fwd_intro), style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(on, { on = it })
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.fwd_enable), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.fwd_filters), fontWeight = FontWeight.Medium)
                OutlinedTextField(from, { from = it }, stringResource(R.string.fwd_filter_from),
                    supportingText = { Text(stringResource(R.string.fwd_filter_hint)) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(contains, { contains = it }, stringResource(R.string.fwd_filter_contains),
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(sim, { sim = it })
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.fwd_show_sim), style = MaterialTheme.typography.bodyMedium)
                }
                Button({
                    val copy = JSONObject(c.toString())
                    copy.put("on", on).put("from", from).put("contains", contains).put("sim", sim)
                    core.control.setForward(copy)
                }) { Text(stringResource(R.string.fwd_save)) }
            }
        }
        Text(stringResource(R.string.fwd_destinations), fontWeight = FontWeight.Medium)
        val targets = c.optJSONArray("targets") ?: JSONArray()
        if (targets.length() == 0) {
            Text(stringResource(R.string.fwd_none), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (i in 0 until targets.length()) {
            val t = targets.getJSONObject(i)
            val id = t.optString("id", "")
            val type = t.optString("type", "")
            val name = t.optString("name", "")
            val tOn = t.optBoolean("on", true)
            var tOnState by remember(id) { mutableStateOf(tOn) }
            val tLabel = ctx.getString(LABELS[type] ?: R.string.fwd_t_webhook)
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name.ifBlank { tLabel }, fontWeight = FontWeight.Medium)
                            Text(tLabel, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(tOnState, {
                            tOnState = it
                            val copy = JSONObject(c.toString())
                            val ta = copy.optJSONArray("targets") ?: JSONArray()
                            for (j in 0 until ta.length()) {
                                if (ta.getJSONObject(j).optString("id") == id) { ta.getJSONObject(j).put("on", it); break }
                            }
                            copy.put("targets", ta); core.control.setForward(copy)
                        })
                        IconButton({ core.control.testForward(t) }) {
                            Icon(Icons.Default.Edit, stringResource(R.string.fwd_test))
                        }
                        IconButton({
                            val copy = JSONObject(c.toString())
                            val ta = copy.optJSONArray("targets") ?: JSONArray()
                            val n = JSONArray()
                            for (j in 0 until ta.length()) {
                                if (ta.getJSONObject(j).optString("id") != id) n.put(ta.getJSONObject(j))
                            }
                            copy.put("targets", n); core.control.setForward(copy)
                        }) { Icon(Icons.Default.Delete, stringResource(R.string.fwd_delete)) }
                    }
                    if (test != null && test.optString("id") == id) {
                        val ok = test.optBoolean("ok", false)
                        Text(if (ok) stringResource(R.string.fwd_test_ok) else test.optString("error", ""),
                            color = if (ok) Green else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Button({ showAdd = null to null }) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.fwd_add))
        }
    }
    showAdd?.let { (editId, editType) ->
        EditDialog(cfg, ctx, editId, editType, onSave = { newTarget ->
            val copy = JSONObject(c.toString())
            val ta = copy.optJSONArray("targets") ?: JSONArray()
            if (editId != null) {
                for (j in 0 until ta.length()) {
                    if (ta.getJSONObject(j).optString("id") == editId) { ta.put(j, newTarget); break }
                }
            } else { ta.put(newTarget) }
            copy.put("targets", ta); core.control.setForward(copy)
            showAdd = null
        }, onDismiss = { showAdd = null })
    }
}

private var showAdd by mutableStateOf<Pair<String?, String?>?>(null)

@Composable
private fun EditDialog(cfg: JSONObject, ctx: android.content.Context, editId: String?, editType: String?,
                       onSave: (JSONObject) -> Unit, onDismiss: () -> Unit) {
    val isEdit = editId != null
    var type by remember { mutableStateOf(editType ?: "telegram") }
    var name by remember { mutableStateOf("") }
    var fields by remember { mutableStateOf(JSONObject()) }
    LaunchedEffect(isEdit, editId) {
        if (isEdit && editId != null) {
            val ta = cfg.optJSONArray("targets") ?: JSONArray()
            for (j in 0 until ta.length()) {
                val t = ta.getJSONObject(j)
                if (t.optString("id") == editId) {
                    type = t.optString("type", "telegram")
                    name = t.optString("name", "")
                    fields = JSONObject(t.toString())
                    fields.remove("id"); fields.remove("type"); fields.remove("name"); fields.remove("on")
                    break
                }
            }
        }
    }
    AlertDialog(onDismissRequest = { /* prevent dismiss */ }, title = {
        Text(if (isEdit) ctx.getString(R.string.fwd_edit) else ctx.getString(R.string.fwd_add_title))
    }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isEdit) {
                androidx.compose.foundation.layout.FlowRow(maxItemsInEachRow = 2,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TYPES.forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t },
                            label = { Text(ctx.getString(LABELS[t]!!)) })
                    }
                }
            }
            OutlinedTextField(name, { name = it }, ctx.getString(R.string.fwd_f_name),
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            when (type) {
                "telegram" -> {
                    SecField(ctx, R.string.fwd_f_bot_token, fields.optString("token", "")) { fields.put("token", it) }
                    OutlinedTextField(fields.optString("chat_id", ""), { fields.put("chat_id", it) },
                        ctx.getString(R.string.fwd_f_chat_id), modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                "whatsapp" -> {
                    OutlinedTextField(fields.optString("phone", ""), { fields.put("phone", it) },
                        ctx.getString(R.string.fwd_f_phone), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    SecField(ctx, R.string.fwd_f_apikey, fields.optString("key", "")) { fields.put("key", it) }
                }
                "discord", "slack" -> {
                    OutlinedTextField(fields.optString("url", ""), { fields.put("url", it) },
                        ctx.getString(R.string.fwd_f_webhook_url), modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                "ntfy" -> {
                    OutlinedTextField(fields.optString("server", ""), { fields.put("server", it) },
                        ctx.getString(R.string.fwd_f_server), placeholder = { Text("https://ntfy.sh") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(fields.optString("topic", ""), { fields.put("topic", it) },
                        ctx.getString(R.string.fwd_f_topic), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    SecField(ctx, R.string.fwd_f_token_optional, fields.optString("token", "")) { fields.put("token", it) }
                }
                "gotify" -> {
                    OutlinedTextField(fields.optString("server", ""), { fields.put("server", it) },
                        ctx.getString(R.string.fwd_f_server), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    SecField(ctx, R.string.fwd_f_app_token, fields.optString("token", "")) { fields.put("token", it) }
                }
                "pushbullet" -> {
                    SecField(ctx, R.string.fwd_f_access_token, fields.optString("access_token", "")) { fields.put("access_token", it) }
                }
                "matrix" -> {
                    OutlinedTextField(fields.optString("server", ""), { fields.put("server", it) },
                        ctx.getString(R.string.fwd_f_server), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(fields.optString("room", ""), { fields.put("room", it) },
                        ctx.getString(R.string.fwd_f_room), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    SecField(ctx, R.string.fwd_f_access_token, fields.optString("token", "")) { fields.put("token", it) }
                }
                "webhook" -> {
                    OutlinedTextField(fields.optString("url", ""), { fields.put("url", it) },
                        ctx.getString(R.string.fwd_f_url), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    SecField(ctx, R.string.fwd_f_secret_optional, fields.optString("secret", "")) { fields.put("secret", it) }
                }
            }
            Text(ctx.getString(HELPS[type] ?: R.string.fwd_h_webhook),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = {
        Button(onClick = {
            val obj = JSONObject()
            obj.put("id", editId ?: UUID.randomUUID().toString().take(8))
            obj.put("type", type)
            obj.put("name", name.trim())
            var onVal = true
            if (isEdit) {
                val ta = cfg.optJSONArray("targets") ?: JSONArray()
                for (j in 0 until ta.length()) {
                    val t = ta.getJSONObject(j)
                    if (t.optString("id") == editId) { onVal = t.optBoolean("on", true); break }
                }
            }
            obj.put("on", onVal)
            for (key in fields.keys()) obj.put(key, fields.optString(key, "").trim())
            onSave(obj)
        }) { Text(ctx.getString(R.string.fwd_save)) }
    }, dismissButton = {
        TextButton(onClick = onDismiss) { Text(ctx.getString(R.string.cancel)) }
    })
}

@Composable
private fun SecField(ctx: android.content.Context, labelRes: Int, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it) }, ctx.getString(labelRes),
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(), singleLine = true)
}
