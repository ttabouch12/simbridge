package io.github.simbridge.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Voicemail
import androidx.compose.material.icons.filled.Notifications
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.automirrored.filled.Forward
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.Settings
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.simbridge.BuildConfig
import io.github.simbridge.Demo
import io.github.simbridge.GatewayStatus
import io.github.simbridge.LinkCore
import io.github.simbridge.LinkState
import io.github.simbridge.R
import kotlinx.coroutines.delay

/** The pages of the SIM phone. Some are opened from the settings, where people look for them. */
enum class Tool(val title: Int) {
    NETWORK(R.string.sim_cards_data), NETWORK_MORE(R.string.advanced), HOTSPOT(R.string.tool_hotspot), HOTSPOT_MORE(R.string.advanced),
    BATTERY(R.string.tool_battery), MORE(R.string.more), LOCATE(R.string.dash_locate), ADBLOCK(R.string.ab_title), PIHOLE(R.string.ab_own_pihole),
    DOWNLOADS(R.string.dl_title), CHECK(R.string.chk_title),
    APPS(R.string.notif_title), CALLS(R.string.tool_calls), FORWARD(R.string.fwd_title);

    /** The page that opens this one; null: a tab. */
    val parent: Tool? get() = when (this) {
        NETWORK_MORE -> NETWORK; HOTSPOT_MORE -> HOTSPOT; LOCATE, ADBLOCK, PIHOLE, DOWNLOADS -> MORE; else -> null
    }
    /** Belongs to the settings. */
    val settings: Boolean get() = this == APPS || this == CALLS || this == FORWARD
}

/**
 * The SIM phone: its state in one card, four switches as tiles, and four rows for the rest.
 * With [tool] set, shows that page instead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SimPhoneScreen(core: LinkCore, tool: Tool? = null, onTool: (Tool?) -> Unit = {}, onDial: (String) -> Unit = {}, onPair: () -> Unit = {}, onRemote: () -> Unit = {}) {
    val pending by core.control.pending.collectAsState()
    val ctx = LocalContext.current
    val s by core.control.status.collectAsState()
    val link by core.status.collectAsState()
    val online = link.state == LinkState.CONNECTED
    var confirm by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val guard = rememberGuard(core)
    // Only what can cut this phone off is asked about first.
    fun switch(action: String, on: Boolean, cuts: Boolean) { if (!on && cuts) confirm = action to false else guard { core.control.control(action, on) } }

    if (tool == null) PageScaffold(stringResource(R.string.tab_sim_phone), onBack = null, onRefresh = { refreshNow(core) }) {
        // Not set up yet: only the way in. A wall of dead switches explains nothing.
        var closed by remember { mutableIntStateOf(0) }
        val demo = BuildConfig.PLAY && remember(link) { Demo.on(core) }
        val guide = remember(closed, link) { core.prefs.paired == null && !Demo.on(core) || core.prefs.setupOpen }
        if (guide) { SetupGuide(core) { core.prefs.setupOpen = false; closed++ }; return@PageScaffold }
        if (demo) DemoCard(core)
        val moving by core.control.movingTo.collectAsState()
        StatusCard(core, s, link, moving?.takeIf { !online }, onPair) { onTool(Tool.CHECK) }
        if (BuildConfig.PLAY) { LinkHealth(core, s); return@PageScaffold }
        val data = pending["mobile-data"] as Boolean? ?: s?.dataOn == true
        val hotspot = pending["hotspot"] as Boolean? ?: s?.hotspot == true
        var ringing by remember { mutableStateOf(false) }
        LaunchedEffect(ringing) { if (ringing) { delay(60_000); ringing = false } }
        TileGrid(listOf(
            { m -> Tile(Icons.AutoMirrored.Filled.ScreenShare, stringResource(R.string.home_remote), stringResource(R.string.home_remote_sub), false, m,
                enabled = online) { guard(onRemote) } },
            { m -> Tile(Icons.Filled.NotificationsActive, stringResource(R.string.dash_ring), stringResource(if (ringing) R.string.ring_stop else R.string.home_ring_sub), ringing, m,
                busy = pending.containsKey("find"), enabled = online) { ringing = !ringing; core.control.control("find", ringing) } },
            { m -> Tile(Icons.Filled.SwapVert, stringResource(R.string.dash_mobile_data), onOff(data), data, m, busy = pending.containsKey("mobile-data"), enabled = online,
                onLongClick = { onTool(Tool.NETWORK) }) { switch("mobile-data", !data, cuts = true) } },
            { m -> Tile(Icons.Filled.WifiTethering, stringResource(R.string.hs_title),
                if (hotspot && (s?.clients?.size ?: 0) > 0) stringResource(R.string.home_clients, s!!.clients.size) else onOff(hotspot),
                hotspot, m, busy = pending.containsKey("hotspot"), enabled = online,
                onLongClick = { onTool(Tool.HOTSPOT) }) { switch("hotspot", !hotspot, cuts = core.onSimPhonesHotspot) } },
        ))
        VSpace(0.dp)
        Group(null, listOf(
            { GroupRow(Icons.Filled.WifiTethering, stringResource(R.string.tool_hotspot), when {
                    s?.smartHotspot == true -> stringResource(R.string.smart_on)
                    core.prefs.placesAuto && core.prefs.places.isNotEmpty() -> stringResource(R.string.places_title)
                    else -> stringResource(R.string.hs_row_sub)
                }, Tint.Blue, { onTool(Tool.HOTSPOT) }) },
            { GroupRow(Icons.Filled.SimCard, stringResource(R.string.sim_cards_data), s?.dataMonth?.let { stringResource(R.string.data_month, bytes(it)) }
                    ?: s?.sims?.joinToString(" · ") { core.sims.label(it.slot) }?.ifBlank { null }, Tint.Green, { onTool(Tool.NETWORK) }) },
            { GroupRow(Icons.Filled.BatteryChargingFull, stringResource(R.string.tool_battery), when {
                    s?.powerSaver == true -> stringResource(R.string.home_saver) + " · " + onOff(true)
                    s?.night?.on == true -> stringResource(R.string.night_title) + " · " + hm(s!!.night.start) + "–" + hm(s!!.night.end)
                    else -> stringResource(R.string.battery_row_sub)
                }, Tint.Teal, { onTool(Tool.BATTERY) }) },
            { GroupRow(Icons.Filled.MoreHoriz, stringResource(R.string.more), stringResource(R.string.more_sub), Tint.Purple, { onTool(Tool.MORE) }) },
        ))
    } else PageScaffold(stringResource(tool.title), onBack = { onTool(null) }, scroll = tool != Tool.ADBLOCK && tool != Tool.DOWNLOADS,
        onRefresh = if (tool == Tool.CHECK) ({ refreshNow(core) }) else null) {
        if (BuildConfig.PLAY) DiagnosticsPage(core, s, online)
        else when (tool) {
            Tool.NETWORK -> NetworkPage(core, s, online, pending) { onTool(Tool.NETWORK_MORE) }
            Tool.NETWORK_MORE -> ApnPage(core, online)
            Tool.HOTSPOT -> HotspotPage(core, s, online) { onTool(Tool.HOTSPOT_MORE) }
            Tool.HOTSPOT_MORE -> HotspotMore(core, s, online, guard)
            Tool.BATTERY -> BatteryPage(core, s, online, pending, guard)
            Tool.MORE -> Group(null, listOf(
                { GroupRow(Icons.Filled.LocationOn, stringResource(R.string.dash_locate), stringResource(R.string.dash_locate_sub), Tint.Blue, { onTool(Tool.LOCATE) }) },
                { GroupRow(Icons.Filled.Dialpad, stringResource(R.string.dash_ussd), stringResource(R.string.home_ussd_sub), Tint.Green, { onDial("*") }) },
                { GroupRow(Icons.Filled.Download, stringResource(R.string.dl_title), stringResource(R.string.dl_row_sub), Tint.Teal, { onTool(Tool.DOWNLOADS) }) },
                { GroupRow(Icons.Filled.Shield, stringResource(R.string.ab_title), stringResource(R.string.abd_row_sub), Tint.Amber, { onTool(Tool.ADBLOCK) }) },
                { GroupRow(Icons.Filled.Shield, stringResource(R.string.ab_own_pihole), core.prefs.piholeUrl.ifBlank { null }, Tint.Amber, { onTool(Tool.PIHOLE) }) },
            ))
            Tool.LOCATE -> LocatePage(core, online)
            Tool.ADBLOCK -> AdblockScreen(core)
            Tool.PIHOLE -> PiholeCard(core.prefs) { u -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
            Tool.DOWNLOADS -> DownloadsScreen(core)
            Tool.FORWARD -> ForwardScreen(core)
            Tool.CHECK -> DiagnosticsPage(core, s, online)
            Tool.APPS -> AppNotifSection(core, online)
            Tool.CALLS -> VoicemailPage(core, s, online)
        }
    }

    confirm?.let { (action, on) ->
        val name = stringResource(if (action == "hotspot") R.string.hs_title else R.string.dash_mobile_data)
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.dash_turn_off_q, name)) },
            text = { Text(stringResource(R.string.dash_turn_off_text)) },
            confirmButton = { TextButton({ guard { core.control.control(action, on) }; confirm = null }) { Text(stringResource(R.string.ok)) } },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}


/** Every SIM with its signal, name and network; then the data they used. */
@Composable
private fun NetworkPage(core: LinkCore, s: GatewayStatus?, online: Boolean, pending: Map<String, Any>, onMore: () -> Unit) {
    val names by core.sims.all.collectAsState()
    if (s == null) { Muted(stringResource(R.string.dash_waiting)); return }
    if (s.sims.isEmpty()) Muted(stringResource(R.string.dash_no_sim))
    s.sims.forEach { sim ->
        Group(null, listOfNotNull(
            {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Bars(sim.level)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        names.firstOrNull { it.slot == sim.slot }?.let { SimNameRow(core, it) }
                        Muted(listOf(sim.carrier.ifBlank { sim.name }, if (sim.number.isBlank()) "" else numberText(sim.number), sim.network, if (sim.dbm < 0) "${sim.dbm} dBm" else "", if (sim.esim) "eSIM" else "",
                            if (sim.roaming) stringResource(R.string.dash_roaming) else "").filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "—" })
                    }
                }
            },
            { GroupChoice(stringResource(R.string.dash_network_mode)) {
                ChipRow {
                    listOf("5g", "4g", "3g", "2g").forEach { m ->
                        val want = pending["net:${sim.slot}"]
                        FilterChip((want ?: sim.mode) == m, { core.control.networkMode(sim.slot, m) }, enabled = online,
                            label = { Text(m.uppercase()) },
                            trailingIcon = if (want == m) { { Spinner() } } else null)
                    }
                }
            } },
            sim.no2g?.let { now -> {
                var no2g by remember(sim.slot, now) { mutableStateOf(now) }
                GroupSwitch(stringResource(R.string.net_no2g), no2g, stringResource(R.string.net_no2g_sub), enabled = online) { no2g = it; core.control.no2g(sim.slot, it) }
            } },
        ))
    }
    Group(null, listOfNotNull(
        if (s.sims.size < 2) null else ({ GroupChoice(stringResource(R.string.dash_text_sim)) {
            var def by remember { mutableStateOf(core.prefs.outgoingSim) }
            ChipRow {
                FilterChip(def == 0, { def = 0; core.prefs.outgoingSim = 0 }, label = { Text(stringResource(R.string.dash_default)) })
                s.sims.forEach { sim -> FilterChip(def == sim.slot, { def = sim.slot; core.prefs.outgoingSim = sim.slot }, label = { Text(core.sims.label(sim.slot)) }) }
            }
        } }),
        { GroupChoice(stringResource(R.string.dash_data), if (s.dataToday == null) stringResource(R.string.dash_data_unknown) else null) {
            if (s.dataToday != null) {
                Row(Modifier.padding(top = 8.dp)) {
                    Stat(stringResource(R.string.dash_today), bytes(s.dataToday), Modifier.weight(1f))
                    Stat(stringResource(R.string.dash_month), bytes(s.dataMonth ?: 0), Modifier.weight(1f))
                }
                val detail by core.control.dataDetail.collectAsState()
                var open by remember { mutableStateOf(false) }
                TextButton({ open = !open; if (open) core.control.loadDataDetail() }, enabled = online) {
                    Text(stringResource(if (open) R.string.dash_data_hide else R.string.dash_data_details))
                }
                if (open) detail?.let { d -> DataChart(d) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        } },
        { DataLimit(core, s, online) },
    ))
    Group(null, listOf { GroupRow(Icons.Filled.Tune, stringResource(R.string.advanced), stringResource(R.string.dash_apn), Tint.Green, onMore) })
}

/** The access points for mobile data and picture messages. */
@Composable
private fun ApnPage(core: LinkCore, online: Boolean) {
    val apns by core.control.apns.collectAsState()
    var addApn by remember { mutableStateOf(false) }
    Group(null, listOf { GroupChoice(stringResource(R.string.dash_apn), stringResource(R.string.dash_apn_sub)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton({ core.control.loadApns() }, enabled = online) { Text(stringResource(R.string.dash_apn_load)) }
            TextButton({ addApn = true }, enabled = online) { Text(stringResource(R.string.dash_apn_add)) }
        }
        apns?.let { list ->
            if (list.isEmpty()) Muted(stringResource(R.string.dash_apn_none))
            list.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(a.preferred, { core.control.selectApn(a.id) }, enabled = online)
                    Column {
                        Text(a.name.ifBlank { a.apn }, style = MaterialTheme.typography.bodyLarge)
                        Muted("${a.apn} · ${a.type}")
                    }
                }
            }
        }
    } })
    if (addApn) ApnDialog({ addApn = false }) { n, a, mcc, mnc, u, p -> core.control.addApn(n, a, mcc, mnc, u, p); addApn = false }
}

/** When the hotspot turns on and off by itself, the Wi-Fi networks both phones know, and who is on it. */
@Composable
private fun HotspotPage(core: LinkCore, s: GatewayStatus?, online: Boolean, onMore: () -> Unit) {
    Group(null, listOf { GroupSwitch(stringResource(R.string.smart_on), s?.smartHotspot, stringResource(R.string.smart_sub), enabled = online) { core.control.setSmartHotspot(it) } })
    PlacesSection(core, online)
    if (s?.hotspot == true) Group(stringResource(R.string.dash_hotspot_clients, s.clients.size),
        if (s.clients.isEmpty()) listOf { GroupRow(null, stringResource(R.string.dash_no_clients)) }
        else s.clients.map { c -> { GroupRow(Icons.Filled.Devices, c.ip, "…${c.mac}" + if (c.simbridge) " · SimBridge" else "", Tint.Blue) } })
    Group(null, listOf { GroupRow(Icons.Filled.Tune, stringResource(R.string.advanced), stringResource(R.string.hs_more_sub), Tint.Blue, onMore) })
}

/** The hotspot's radio, and browsing through the SIM phone for carriers that slow the hotspot down. */
@Composable
private fun HotspotMore(core: LinkCore, s: GatewayStatus?, online: Boolean, guard: (() -> Unit) -> Unit) {
    // 5 GHz is several times faster at phone distance; 2.4 GHz reaches further.
    Group(null, rows(
        { GroupChoice(stringResource(R.string.hs_band), stringResource(R.string.hs_band_sub) + (if ((s?.apChannel ?: 0) > 0) " · " + stringResource(R.string.hs_channel, s!!.apChannel) else "")) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf(5 to "5 GHz", 2 to "2.4 GHz", 0 to stringResource(R.string.hs_auto)).forEach { (b, label) ->
                    FilterChip(s?.apBand == b, { guard { core.control.setHotspotBand(b) } }, enabled = online, label = { Text(label) })
                }
            }
        } },
        { GroupSwitch(stringResource(R.string.hs_offload), s?.offload != false, stringResource(R.string.hs_offload_sub), enabled = online) { on -> guard { core.control.setTetherOffload(on) } } },
    ) + proxyRows(core, s, online))
}

/** What saves the SIM phone's battery. */
@Composable
private fun BatteryPage(core: LinkCore, s: GatewayStatus?, online: Boolean, pending: Map<String, Any>, guard: (() -> Unit) -> Unit) {
    Group(null, listOf(
        { GroupSwitch(stringResource(R.string.home_saver), pending["power-saver"] as Boolean? ?: s?.powerSaver, enabled = online, busy = pending.containsKey("power-saver")) { on ->
            guard { core.control.control("power-saver", on) } } },
        { GroupSwitch(stringResource(R.string.smart_net), s?.smartNet, stringResource(R.string.smart_net_sub), enabled = online) { core.control.setSmartNet(it) } },
        // Samsung battery protection: stop charging at a level, for a phone that is always plugged in.
        { GroupChoice(stringResource(R.string.dash_charge_limit), stringResource(R.string.dash_charge_limit_sub)) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf("off", "80", "85", "90", "95").forEach { v ->
                    FilterChip(s?.chargeLimit == v, { guard { core.control.setChargeLimit(v) } }, enabled = online,
                        label = { Text(if (v == "off") stringResource(R.string.off) else "$v %") })
                }
            }
        } },
    ))
    NightModeCard(core, s, online)
}

@Composable
private fun LocatePage(core: LinkCore, online: Boolean) {
    val ctx = LocalContext.current
    val loc by core.control.location.collectAsState()
    var locating by remember { mutableStateOf(false) }
    LaunchedEffect(loc) { if (loc != null) locating = false }
    Panel {
        Muted(stringResource(R.string.dash_locate_sub))
        Spacer(Modifier.height(8.dp))
        Button({ locating = core.control.locate() }, enabled = online && !locating) { Text(stringResource(R.string.dash_locate_now)) }
        if (locating) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        loc?.let { l ->
            Spacer(Modifier.height(8.dp))
            if (!l.ok) Text(stringResource(R.string.dash_locate_failed), color = MaterialTheme.colorScheme.error)
            else {
                if (!core.prefs.privateMode) OsmMap(l.lat, l.lon, l.accuracy)
                Spacer(Modifier.height(6.dp))
                Text("%.5f, %.5f  ±%.0f m".format(l.lat, l.lon, l.accuracy), style = MaterialTheme.typography.bodyLarge)
                TextButton({
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${l.lat},${l.lon}?q=${l.lat},${l.lon}(SIM phone)"))) }
                }) { Text(stringResource(R.string.dash_open_map)) }
            }
        }
    }
}

/** What happens to calls nobody answers, and who is asked for a name first. Runs on the SIM phone. */
@Composable
private fun VoicemailPage(core: LinkCore, s: GatewayStatus?, online: Boolean) {
    var edit by remember { mutableStateOf(false) }
    val sec = s?.noAnswerSec ?: 0
    // The two settings behind it depend on each other: SimBridge's voicemail answers after 25 s when no time is set.
    val now = when { s == null -> -1; s.vmOn -> 2; sec > 0 -> 1; else -> 0 }
    fun pick(i: Int) {
        if (i == 0) core.control.setNoAnswer(0) else if (sec == 0) core.control.setNoAnswer(25)
        core.control.setMachine(voicemail = i == 2)
        core.control.refresh()
    }
    Group(stringResource(R.string.vm_when), listOfNotNull(
        { Choice(now == 0, stringResource(R.string.vm_ring_on), null, online) { pick(0) } },
        { Choice(now == 1, stringResource(R.string.home_vm_off), null, online) { pick(1) } },
        { Choice(now == 2, stringResource(R.string.vm_title), stringResource(R.string.vm_sub), online) { pick(2) } },
        if (now < 1) null else ({ GroupChoice(stringResource(R.string.vm_after)) { ChipRow {
            listOf(15, 25, 40).forEach { t -> FilterChip((if (sec == 0) 25 else sec) == t, { core.control.setNoAnswer(t); core.control.refresh() }, enabled = online, label = { Text("$t s") }) }
        } } }),
    ))
    Group(null, listOf(
        { GroupChoice(stringResource(R.string.vm_screen), stringResource(R.string.screen_sub)) {
            ChipRow(Modifier.padding(top = 8.dp)) {
                listOf(0 to R.string.off, 1 to R.string.screen_unknown, 2 to R.string.screen_hidden).forEach { (m, label) ->
                    FilterChip(s?.screenMode == m, { core.control.setMachine(screen = m) }, enabled = online, label = { Text(stringResource(label)) })
                }
            }
        } },
        { GroupRow(null, stringResource(R.string.vm_edit), onClick = { edit = true }, enabled = online && s != null) },
    ))
    if (edit && s != null) {
        var g by remember { mutableStateOf(s.greeting) }
        var q by remember { mutableStateOf(s.screenPrompt) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text(stringResource(R.string.vm_edit)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(g, { g = it.take(300) }, label = { Text(stringResource(R.string.vm_greeting)) })
                    OutlinedTextField(q, { q = it.take(300) }, label = { Text(stringResource(R.string.screen_prompt)) })
                }
            },
            confirmButton = { TextButton({ core.control.setMachine(greeting = g, screenPrompt = q); edit = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton({ edit = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** One of several choices, as a row with a round button. */
@Composable
internal fun Choice(selected: Boolean, title: String, summary: String?, enabled: Boolean = true, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null, enabled = enabled)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable
private fun ApnDialog(onDismiss: () -> Unit, onAdd: (String, String, String, String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }; var apn by remember { mutableStateOf("") }
    var mcc by remember { mutableStateOf("") }; var mnc by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dash_apn_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.apn_name)) }, singleLine = true)
                OutlinedTextField(apn, { apn = it }, label = { Text("APN") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(mcc, { mcc = it.filter(Char::isDigit).take(3) }, label = { Text("MCC") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(mnc, { mnc = it.filter(Char::isDigit).take(3) }, label = { Text("MNC") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.apn_user)) }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text(stringResource(R.string.apn_password)) }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ onAdd(name, apn, mcc, mnc, user, pass) }, enabled = apn.isNotBlank() && mcc.length == 3 && mnc.length >= 2) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun bytes(b: Long): String = when {
    b >= 1L shl 30 -> "%.2f GB".format(b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> "%.0f MB".format(b / (1L shl 20).toDouble())
    else -> "${b / 1024} KB"
}

internal fun uptime(min: Long) = when {
    min < 60 -> "${min}m"
    min < 48 * 60 -> "${min / 60}h ${min % 60}m"
    else -> "${min / 1440}d"
}

@Composable
internal fun Muted(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Muted(label)
    }
}

/** The topics' colours: connection, calls, messages, privacy, battery. [TintedIcon] softens them for the theme. */
internal object Tint {
    val Blue = Color(0xFF1A73E8); val Green = Color(0xFF1E8E3E); val Orange = Color(0xFFE8710A); val Amber = Color(0xFFB26A00)
    val Purple = Color(0xFF9334E6); val Teal = Color(0xFF12B5CB); val Red = Color(0xFFD93025)

    fun hue(c: Color): Float? = when (c) {
        Blue -> Hues.BLUE; Green -> Hues.GREEN; Purple -> Hues.VIOLET; Amber, Orange -> Hues.AMBER; Teal -> Hues.TEAL; else -> null
    }
}

@Composable
internal fun Spinner(color: Color = MaterialTheme.colorScheme.primary) =
    androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = color, strokeWidth = 2.dp)

/** A card with a heading. [title] null when the page already says it. */
@Composable
internal fun Section(icon: ImageVector, title: String?, tint: Color = Tint.Blue, content: @Composable () -> Unit) = Panel {
    if (title != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(icon, tint)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
    }
    content()
}

/** Last 30 days as bars, then the apps that used most. */
@Composable
private fun DataChart(d: io.github.simbridge.DataDetail) {
    val max = (d.days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    val bar = Tint.Purple
    Spacer(Modifier.height(8.dp))
    Muted(stringResource(R.string.dash_data_30))
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val n = d.days.size.coerceAtLeast(1)
        val w = size.width / n
        d.days.forEachIndexed { i, (_, b) ->
            val h = size.height * b / max
            drawRoundRect(bar, Offset(i * w + w * 0.15f, size.height - h), Size(w * 0.7f, h), CornerRadius(3f))
        }
    }
    Spacer(Modifier.height(8.dp))
    d.apps.take(8).forEach { (name, b) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text(bytes(b), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** "2 d 4 h", "14 h 20 min" or "35 min". */
internal fun duration(minutes: Int): String = when {
    minutes >= 48 * 60 -> "${minutes / 1440} d ${minutes % 1440 / 60} h"
    minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} h"
    minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
    else -> "$minutes min"
}

@Composable
private fun onOff(on: Boolean?): String = stringResource(if (on == true) R.string.on else R.string.off)
