package io.github.simbridge.ui

import android.content.Context
import io.github.simbridge.BuildConfig
import io.github.simbridge.R

/** Where a search result leads. */
internal sealed interface Go {
    data class Section(val section: Int) : Go
    data class Page(val tool: Tool) : Go
    data object Blocked : Go
    data object Recorded : Go
}

/** Something that can be found: its name, the page it is on, and other words people may look for (not translated). */
internal class Found(val title: Int, val where: Int, val go: Go, val words: String = "", val full: Boolean = true)

internal object SettingsSearch {
    private fun s(title: Int, section: Int, words: String = "", full: Boolean = true) = Found(title,
        if (title != Sections.title(section)) Sections.title(section) else Sections.parent(section)?.let(Sections::title) ?: R.string.tab_settings, Go.Section(section), words, full)
    /** The page's own name says nothing about where it is: then the page above it. */
    private fun t(title: Int, tool: Tool, words: String = "") = Found(title, if (title != tool.title) tool.title else tool.parent?.title
        ?: if (tool.settings) R.string.tab_settings else R.string.tab_sim_phone, Go.Page(tool), words)

    private val ALL = listOf(
        s(R.string.set_pair, Sections.CONNECTION, "QR scan pair", full = false), s(R.string.unpair, Sections.CONNECTION, full = false),
        s(R.string.phones_title, Sections.CONNECTION, "tablet", full = false),
        s(R.string.direct_title, Sections.LINKS, "Wi-Fi Direct"), s(R.string.bt_backup, Sections.LINKS, "Bluetooth"),
        s(R.string.set_remote, Sections.AWAY, "VPN Tailscale WireGuard Headscale NetBird ZeroTier", full = false), s(R.string.vpn_only, Sections.AWAY, "VPN", full = false),
        s(R.string.fwd_cmd_title, Sections.COMMANDS, "SMS"),
        t(R.string.vm_title, Tool.CALLS, "voicemail"), t(R.string.vm_screen, Tool.CALLS, "spam"), t(R.string.vm_greeting, Tool.CALLS),
        s(R.string.set_translate, Sections.TRANSLATE, "captions Groq"), s(R.string.set_tr_engine, Sections.TRANSLATE_MORE, "Groq Cerebras Gemini API"),
        s(R.string.set_tr_voice, Sections.TRANSLATE_MORE, "Gemini TTS"), s(R.string.set_tr_filter, Sections.TRANSLATE_MORE),
        Found(R.string.blocked_title, R.string.set_tab_calls, Go.Blocked, "spam", full = false), Found(R.string.recordings, R.string.tab_calls, Go.Recorded),
        Found(R.string.tx_title, R.string.tab_calls, Go.Recorded), s(R.string.set_record_all, Sections.CALLS), s(R.string.tx_save, Sections.CALLS),
        s(R.string.sim_name, Sections.SIMS, "dual SIM", full = false), s(R.string.sim_calls_from, Sections.SIMS, "dual SIM", full = false),
        s(R.string.set_calls, Sections.RING, "Telecom", full = false), s(R.string.own_calls_title, Sections.RING, "tablet", full = false),
        s(R.string.set_sms, Sections.MESSAGES, "SMS", full = false), s(R.string.set_mirror, Sections.MESSAGES, "Google Messages RCS"),
        s(R.string.set_web_title, Sections.MESSAGES, "browser PC web"), t(R.string.fwd_title, Tool.FORWARD, "Telegram WhatsApp Discord Slack ntfy Gotify Pushbullet Matrix webhook"),
        s(R.string.rules_title, Sections.RULES, "spam", full = false), s(R.string.set_otp_switch, Sections.MESSAGES, "OTP 2FA", full = false),
        s(R.string.set_swipe, Sections.MESSAGES, full = false),
        s(R.string.quiet_title, Sections.QUIET, "VIP", full = false), s(R.string.lock_preview, Sections.NOTIFICATIONS, full = false),
        t(R.string.notif_title, Tool.APPS), s(R.string.alerts_title, Sections.ALERTS, "Shizuku", full = false), s(R.string.dash_report, Sections.ALERTS),
        s(R.string.lock_card, Sections.LOCK, "PIN fingerprint", full = false), s(R.string.hide_switch, Sections.LOCK, full = false), s(R.string.recents_switch, Sections.LOCK, full = false),
        s(R.string.guard_switch, Sections.LOCK), s(R.string.priv_title, Sections.PRIVACY), s(R.string.auto_title, Sections.OLD, full = false),
        s(R.string.msg_keep_title, Sections.OLD, full = false), s(R.string.set_share_contacts, Sections.PRIVACY, full = false),
        s(R.string.wipe_title, Sections.WIPE, "PIN", full = false), s(R.string.audit_title, Sections.PRIVACY),
        s(R.string.set_display_title, Sections.APP, "AMOLED dark light", full = false), s(R.string.set_backup, Sections.APP, full = false),
        s(R.string.set_updates, Sections.UPDATES, "GitHub"), s(R.string.upd_beta, Sections.UPDATES), s(R.string.wa_title, Sections.APP, "WhatsApp"),
        s(R.string.about_title, Sections.ABOUT, "GitHub", full = false), s(R.string.about_support_title, Sections.ABOUT, if (io.github.simbridge.BuildConfig.PLAY) "" else "Ko-fi Binance Monero"),
        t(R.string.smart_on, Tool.HOTSPOT), t(R.string.places_title, Tool.HOTSPOT), t(R.string.dash_hotspot_clients, Tool.HOTSPOT),
        t(R.string.hs_band, Tool.HOTSPOT_MORE, "5 GHz 2.4 GHz"), t(R.string.hs_offload, Tool.HOTSPOT_MORE), t(R.string.proxy_on, Tool.HOTSPOT_MORE, "proxy"),
        t(R.string.dash_network_mode, Tool.NETWORK, "5G 4G 3G 2G LTE"), t(R.string.net_no2g, Tool.NETWORK, "2G"), t(R.string.dash_text_sim, Tool.NETWORK),
        t(R.string.dash_data, Tool.NETWORK), t(R.string.limit_title, Tool.NETWORK), t(R.string.dash_apn, Tool.NETWORK_MORE, "APN MMS"),
        t(R.string.home_saver, Tool.BATTERY), t(R.string.night_title, Tool.BATTERY), t(R.string.dash_charge_limit, Tool.BATTERY), t(R.string.smart_net, Tool.BATTERY, "4G 5G"),
        t(R.string.dash_locate, Tool.LOCATE, "GPS map"), t(R.string.dash_ussd, Tool.MORE, "USSD *100#"), t(R.string.dl_title, Tool.DOWNLOADS, "torrent magnet"),
        t(R.string.ab_title, Tool.ADBLOCK, "Pi-hole DNS"), t(R.string.ab_own_pihole, Tool.PIHOLE, "Pi-hole DNS"),
        Found(R.string.chk_title, R.string.tab_sim_phone, Go.Page(Tool.CHECK), "Shizuku", full = false), t(R.string.speed_title, Tool.CHECK, "ping"),
        t(R.string.testcall_title, Tool.CHECK), t(R.string.chk_mic, Tool.CHECK), t(R.string.dash_restart, Tool.CHECK),
    )

    /** Every word of [query] is somewhere in [text]. */
    fun matches(query: String, text: String): Boolean {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return words.isNotEmpty() && words.all { text.contains(it, ignoreCase = true) }
    }

    /** The name without the placeholders some titles have, such as a count. */
    fun name(ctx: Context, title: Int): String = ctx.resources.getText(title).toString().replace(Regex("\\s*\\(?%(\\d\\$)?[sd]\\)?"), "")

    fun find(ctx: Context, query: String): List<Found> = ALL.filter { (!BuildConfig.PLAY || !it.full) &&
        matches(query, name(ctx, it.title) + " " + name(ctx, it.where) + " " + it.words) }
        // Names that match come before pages that match.
        .sortedBy { if (matches(query, name(ctx, it.title))) 0 else 1 }.take(20)
}
