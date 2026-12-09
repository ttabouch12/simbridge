package io.github.sparkcyf.voicesipagent.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** UI language. Pure presentation; stored as "ru"/"en" in settings. */
enum class UiLang { RU, EN, ZH;
    companion object { fun of(s: String?) = if (s == "en") EN else RU }
}

/**
 * Current UI language. A plain top-level value (not a CompositionLocal) so that [t] can be called
 * from ordinary lambdas too (e.g. a Choice's option-name lambda or a Toggle's detail lambda), not
 * only from @Composable scope. [Screen] keeps it in sync with the saved setting on every
 * recomposition, and a language change re-emits settings → recomposes → updates this before the
 * subtree reads it.
 */
@Volatile
var currentUiLang: UiLang = UiLang.RU

/**
 * A text from string resources, in the app's language (the phone's language, or the one picked for
 * SimBridge Gateway in Android's per-app language settings). Safe to call anywhere.
 */
fun tr(@androidx.annotation.StringRes id: Int, vararg args: Any?): String =
    GatewayApp.instance.resources.let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }

/** Opens Android's language setting for this app (per-app language on Android 13+). */
fun openLanguageSettings(ctx: android.content.Context) {
    val i = if (android.os.Build.VERSION.SDK_INT >= 33)
        android.content.Intent(android.provider.Settings.ACTION_APP_LOCALE_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null))
    else android.content.Intent(android.provider.Settings.ACTION_LOCALE_SETTINGS)
    runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Pick the string for the current UI language. Safe to call anywhere. */
fun t(ru: String, en: String, zh: String): String = when (currentUiLang) {
    UiLang.RU -> ru
    UiLang.EN -> en
    UiLang.ZH -> zh
}

/**
 * A small "ⓘ" affordance next to a label. Tapping it opens a dialog that explains, in the current
 * language, what the setting is, why it matters and (where relevant) where to get what it needs.
 * [key] selects the text from [helpText]; unknown keys render nothing.
 */
@Composable
fun InfoButton(key: String) {
    val lang = currentUiLang
    val entry = helpText(key, lang) ?: return
    var open by remember { mutableStateOf(false) }
    Text(
        "  ⓘ",
        color = MaterialTheme.colorScheme.primary,
        fontSize = 16.sp,
        modifier = Modifier.clickable { open = true }.padding(2.dp),
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text(tr(R.string.gw_got_it)) } },
            title = { Text(entry.first, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.second, fontSize = 14.sp, lineHeight = 20.sp)
                }
            },
        )
    }
}

/** A label line that carries an inline info button. */
@Composable
fun LabelWithInfo(label: String, infoKey: String?, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = style)
        if (infoKey != null) InfoButton(infoKey)
    }
}

/**
 * Help / info text per key, returned as (title, body) already localized.
 * Keep bodies self-contained and practical: what it is, why, and where to get anything it needs.
 */
fun helpText(key: String, lang: UiLang): Pair<String, String>? {
    val (title, body) = when (key) {
        "takeover" -> R.string.help_takeover_title to R.string.help_takeover_body
        "server_mode" -> R.string.help_server_mode_title to R.string.help_server_mode_body
        "local_port" -> R.string.help_local_port_title to R.string.help_local_port_body
        "lease" -> R.string.help_lease_title to R.string.help_lease_body
        "pbx" -> R.string.help_pbx_title to R.string.help_pbx_body
        "inbound_target" -> R.string.help_inbound_target_title to R.string.help_inbound_target_body
        "prefixes" -> R.string.help_prefixes_title to R.string.help_prefixes_body
        "busy" -> R.string.help_busy_title to R.string.help_busy_body
        "call_access" -> R.string.help_call_access_title to R.string.help_call_access_body
        "keep_dialer" -> R.string.help_keep_dialer_title to R.string.help_keep_dialer_body
        "audio_method" -> R.string.help_audio_method_title to R.string.help_audio_method_body
        "mute_earpiece" -> R.string.help_mute_earpiece_title to R.string.help_mute_earpiece_body
        "loopback" -> R.string.help_loopback_title to R.string.help_loopback_body
        "debug_log" -> R.string.help_debug_log_title to R.string.help_debug_log_body
        "language" -> R.string.help_language_title to R.string.help_language_body
        else -> return null
    }
    return tr(title) to tr(body)
}

/** FAQ / help content, as a list of (question, answer) pairs in the current language. */
fun faqEntries(lang: UiLang): List<Pair<String, String>> {
    fun e(qRu: String, aRu: String, qEn: String, aEn: String, qZh: String, aZh: String) =
        when (lang) {
            UiLang.RU -> qRu to aRu
            UiLang.EN -> qEn to aEn
            UiLang.ZH -> qZh to aZh
        }
    return listOf(
        e(
            "Что это вообще такое?",
            "Старый телефон с SIM лежит дома на зарядке и Wi-Fi. Входящие звонки и SMS на его номер он сам отдаёт через интернет на твой второй телефон (софтфон), где бы ты ни был. Ни ПК, ни внешнего сервера не нужно — SIP-сервер встроен в это приложение.",
            "What is this, exactly?",
            "An old phone with a SIM sits at home on a charger and Wi-Fi. Incoming calls and SMS to its number are bridged over the internet to your second phone (a softphone), wherever you are. No PC and no external server — the SIP server is built into this app.",
            "这是什么应用？",
            "将一台插 SIM 卡的旧手机留在家中，连接电源和 Wi-Fi。发往该号码的蜂窝来电和短信会通过网络转接到你的另一台手机或软电话。无需电脑或外部服务器，应用内置 SIP 服务器。",
        ),
        e(
            "Какой софтфон ставить на ДАЛЬНИЙ телефон (Android)?",
            "Рекомендуем baresip — бесплатный, открытый, работает в фоне и умеет page-mode SMS. Где взять: F-Droid (пакет com.tutpro.baresip). После установки: выключи оптимизацию батареи для baresip и разреши фоновую работу/автозапуск, иначе регистрация будет слетать.\n\nНастройка аккаунта: меню ⋮ → «Профили» → поле «SIP URI или Новый аккаунт» → «sip:s23@<IP телефона-шлюза>:<порт регистратора>» → «+». Порт в адресе обязателен. В редакторе аккаунта: «Пароль аутентификации» — тот же пароль, что на шлюзе (пусто только для локальной сети), транспорт UDP, включи тумблер «Регистрация». И обязательно выдай baresip доступ к микрофону.",
            "Which softphone for the FIELD phone (Android)?",
            "We recommend baresip — free, open-source, runs in the background, and does page-mode SMS. Where to get it: F-Droid (package com.tutpro.baresip). After installing: turn off battery optimization for baresip and allow background/autostart, otherwise the registration will keep dropping.\n\nAccount setup: menu ⋮ → «Accounts» → «SIP URI or New account» field → «sip:s23@<gateway phone IP>:<registrar port>» → «+». The port in the address is required. In the account editor: «Auth password» — the same password set on the gateway (empty only for a local network), transport UDP, enable the «Registration» toggle. And do grant baresip microphone access.",
            "另一台 Android 手机可以用什么软电话？",
            "推荐免费的开源应用 baresip。它支持后台运行及 SIP 即时消息，可从 F-Droid 安装（包名 com.tutpro.baresip）。安装后请关闭 baresip 的电池优化，并允许其后台运行和自启动，否则注册可能频繁断开。\n\n配置账户：进入「⋮ → 账户」，在「SIP URI 或新账户」中输入「sip:s23@<网关手机 IP>:<注册服务器端口>」并点按「+」。地址必须包含端口。在账户编辑界面填入网关的认证密码（仅在局域网内可留空），选用 UDP，启用「注册」，并允许 baresip 使用麦克风。",
        ),
        e(
            "А на iPhone (iOS)?",
            "Честно: iOS выгружает приложения из фона, поэтому надёжный приём звонков при «своём» сервере без push-уведомлений не гарантирован — приложение должно быть открыто. Push на iOS умеют платные клиенты (Groundwire, Bria), но их push идёт через их облако, а не через наш встроенный сервер. Практичнее в роли дальнего телефона держать Android (baresip); iPhone хорошо подойдёт для исходящих и при открытом приложении.",
            "What about iPhone (iOS)?",
            "Honestly: iOS suspends backgrounded apps, so reliable incoming-call delivery with a self-hosted, push-less server is not guaranteed — the app must be in the foreground. Paid iOS clients (Groundwire, Bria) do support push, but their push goes through their cloud, not our built-in server. It's more practical to use an Android phone as the field device (baresip); an iPhone works well for outbound and while the app is open.",
            "iPhone（iOS）可以用吗？",
            "iOS 会挂起后台应用。使用自托管服务器且没有推送时，只有应用在前台，来电才有保障。Groundwire、Bria 等付费客户端支持通过各自的云服务推送。接收来电时，使用带 baresip 的 Android 手机更合适。iPhone 可用于外拨，也可在应用打开时接听。",
        ),
        e(
            "Почему протухает регистрация SIP?",
            "Софтфон должен периодически «напоминать о себе» (re-REGISTER). Если телефон с софтфоном засыпает в фоне, напоминания прекращаются. Что сделать: 1) выключить оптимизацию батареи у софтфона и разрешить фон/автозапуск; 2) здесь увеличить «Аренду регистрации» (например до 1200 с); 3) держать телефон-шлюз живым (оптимизацию батареи у ЭТОГО приложения и Shizuku тоже выключить, особенно на ZTE/Nubia/Xiaomi). Этот шлюз держит последний адрес ещё около двух сроков аренды, так что короткие пропуски не страшны.",
            "Why does the SIP registration keep expiring?",
            "The softphone must periodically re-REGISTER. If the phone running the softphone sleeps in the background, those refreshes stop. What to do: 1) disable battery optimization for the softphone and allow background/autostart; 2) raise «Registration lease» here (e.g. to 1200 s); 3) keep the gateway phone alive (also disable battery optimization for THIS app and Shizuku, especially on ZTE/Nubia/Xiaomi). This gateway holds the last contact for about two lease periods, so brief gaps are fine.",
            "为什么 SIP 注册频繁过期？",
            "软电话必须定期重新发起 REGISTER 请求。运行软电话的手机在后台休眠后，注册就停止刷新。可以这样处理：1）关闭软电话的电池优化，允许后台运行和自启动；2）提高此处的「注册有效期」，例如 1200 秒；3）让网关手机在线，同样关闭本应用与 Shizuku 的电池优化，尤其是中兴、努比亚和小米手机。网关会将最后一个联系地址保留约两个有效期，短暂断开通常不影响连接。",
        ),
        e(
            "Что такое Shizuku и где его взять?",
            "Shizuku даёт приложению права уровня отладки без root — через него работает перехват звука. Для MediaTek/Xiaomi/Android 16 нужна пропатченная сборка (обычная падает). Бери её из материалов проекта (файл shizuku-patched-…apk). Shizuku нужно запускать заново после каждой перезагрузки телефона (по USB или через беспроводную отладку).",
            "What is Shizuku and where do I get it?",
            "Shizuku grants the app ADB-level permissions without root — the audio interception works through it. On MediaTek/Xiaomi/Android 16 a patched build is required (the stock one crashes). Use the one from the project materials (shizuku-patched-….apk). Shizuku must be started again after every reboot of the phone (over USB or via wireless debugging).",
            "Shizuku 是什么，在哪里获取？",
            "Shizuku 为应用提供 ADB 级权限，无需 Root。本应用借此访问通话音频。部分联发科或小米设备及 Android 16 上需要使用修订版，因为原版可能崩溃。可从项目资料中获取 shizuku-patched-….apk。手机重启后，需要通过 USB 或无线调试再次启动 Shizuku。",
        ),
        e(
            "Звонок соединился, но никого не слышно",
            "Почти всегда это «Способ захвата звука» (см. ⓘ у этого пункта в Advanced). Переключи между «Direct telephony» и «Call redirection» и позвони снова. Если не слышат именно тебя — проверь, выдан ли софтфону доступ к микрофону.",
            "The call connects but nobody is heard",
            "Almost always the «Cellular audio method» (see the ⓘ on that item under Advanced). Switch between «Direct telephony» and «Call redirection» and call again. If only you can't be heard — check that the softphone has microphone access.",
            "电话已接通，但双方听不到声音",
            "常见原因是「蜂窝通话音频方式」不合适。进入高级设置，点按该选项旁的 ⓘ 查看说明。切换「直接访问通话音频」和「重定向通话音频」后再拨打。如果只是对方听不到你，请检查软电话的麦克风权限。",
        ),
        e(
            "Софтфон виснет на «подключении»",
            "1) Оба телефона в одной сети, в роутере нет «изоляции клиентов». 2) Верные IP:порт и транспорт UDP. 3) Правильный пароль регистратора в софтфоне — тот же, что задан на шлюзе.",
            "Softphone hangs on «connecting»",
            "1) Both phones on the same network, no «client isolation» on the router. 2) Correct IP:port and UDP transport. 3) Correct registrar password in the softphone — the same one set on the gateway.",
            "软电话一直显示「正在连接」",
            "1）确认两台手机连接到同一网络，路由器未启用客户端隔离。2）核对 IP 地址和端口，并使用 UDP。3）确认软电话与网关使用相同的注册密码。",
        ),
        e(
            "Как работать не в одной Wi-Fi (в поездке)?",
            "Либо белый IP дома и проброс порта регистратора (UDP) на роутере, либо Tailscale на обоих телефонах (бесплатно, без белого IP): в софтфоне укажи Tailscale-адрес шлюза. Регистратор запоминает адрес по факту регистрации, так что роуминг он переживёт.",
            "How to use it outside one Wi-Fi (while travelling)?",
            "Either a public IP at home with the registrar port (UDP) forwarded on the router, or Tailscale on both phones (free, no public IP needed): point the softphone at the gateway's Tailscale address. The registrar learns the address from the registration, so roaming is fine.",
            "出门后不在同一 Wi-Fi 下，怎么连接？",
            "可以在家使用公网 IP，并在路由器上转发注册服务器的 UDP 端口。也可以在两台手机上使用 Tailscale（免费，无需公网 IP），并在软电话里填写网关的 Tailscale 地址。注册服务器会根据注册请求记下联系地址，可适应网络切换。",
        ),
    )
}
