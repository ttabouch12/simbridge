package io.github.simbridge

import io.github.sparkcyf.voicesipagent.voice.PhoneNumbers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * One SIM of the SIM phone as this phone remembers it, so its name is known before the SIM phone
 * answers. [goneAt]: when it stopped being reported (0 = it is there).
 */
data class SimCard(val slot: Int, val name: String, val carrier: String, val number: String = "", val goneAt: Long = 0)

/** A name the user typed, with the card it belongs to. */
data class SimAlias(val card: SimCard, val name: String)

/** How a SIM is called, everywhere. No Android in here, so it can be tested on a computer. */
object SimNames {
    const val MAX = 20
    /** Default names end with it: in the Phone app's list it tells these SIMs from the phone's own. */
    const val SUFFIX = " SB"
    /** A SIM missing from the status keeps its calling account this long (see [remember]). */
    const val GRACE_MS = 30 * 60_000L
    /** The plain account in [accountOf]; the others are SIM slots. */
    const val PLAIN = 0

    /** What Android and phone makers call a SIM by default, without digits, spaces and punctuation. */
    private val GENERIC = setOf("", "sim", "simcard", "cardsim", "card", "esim", "uim", "usim", "slot", "simslot", "sub", "subscription",
        "kart", "simkart", "simkartı", "simkarti", "karte", "simkarte", "carte", "cartesim", "tarjeta", "tarjetasim", "unknown", "null")

    private fun fold(s: String) = s.trim().lowercase(Locale.ROOT).replace("\u0307", "")   // "SİM" lowercases to an i with an extra dot

    /** One line of at most [MAX] characters, without control characters (also the ones that turn the text direction). */
    fun clean(raw: String): String {
        val s = raw.map { c -> if (c.isWhitespace()) ' ' else c }
            .filterNot { it.isISOControl() || it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\uFEFF' }
            .joinToString("").replace(Regex(" +"), " ").trim()
        // Never cut an emoji in half.
        val end = if (s.length > MAX && s[MAX - 1].isHighSurrogate()) MAX - 1 else MAX
        return s.take(end).trim()
    }

    /** "SIM 1", "CARD 2", an empty name or just the carrier again say nothing about the SIM. */
    fun meaningful(name: String, carrier: String): Boolean =
        fold(name).filter { it.isLetter() } !in GENERIC && fold(name) != fold(carrier)

    private fun base(c: SimCard): String =
        (if (meaningful(c.name, c.carrier)) clean(c.name) else "").ifEmpty { clean(c.carrier) }.ifEmpty { "SIM ${c.slot}" }

    /**
     * The name of every SIM by slot: the user's own name as typed, else the SIM's name or its carrier
     * and " SB". Two that would read the same get the end of their number, or their slot.
     */
    fun labels(cards: List<SimCard>, aliases: List<SimAlias> = emptyList()): Map<Int, String> {
        val parts = cards.associate { c -> c.slot to (aliasOf(c, aliases)?.let { it.name to "" } ?: (base(c) to SUFFIX)) }
        fun full(slot: Int) = parts.getValue(slot).let { it.first + it.second }
        fun end(c: SimCard) = c.number.filter(Char::isDigit).takeLast(2)
        return cards.associate { c ->
            val twins = cards.filter { it.slot != c.slot && fold(full(it.slot)) == fold(full(c.slot)) }
            val (name, suffix) = parts.getValue(c.slot)
            c.slot to when {
                twins.isEmpty() -> name + suffix
                end(c).length == 2 && twins.none { end(it) == end(c) } -> "$name …${end(c)}$suffix"
                else -> "$name ${c.slot}$suffix"
            }
        }
    }

    /**
     * The same card? By number when both are known, wherever it sits. Without one: same slot, and the
     * carrier or the SIM's name didn't change. A SIM abroad or without service can't be told by its carrier.
     */
    fun same(a: SimCard, b: SimCard, roaming: Boolean = false): Boolean = when {
        a.number.isNotBlank() && b.number.isNotBlank() -> PhoneNumbers.same(a.number, b.number)
        a.slot != b.slot -> false
        roaming || a.carrier.isBlank() || b.carrier.isBlank() || fold(a.carrier) == fold(b.carrier) -> true
        else -> meaningful(b.name, b.carrier) && fold(a.name) == fold(b.name)
    }

    fun aliasOf(c: SimCard, aliases: List<SimAlias>): SimAlias? = aliases.firstOrNull { same(it.card, c) }

    /**
     * The cards to remember after the SIM phone reported [now]. An empty report is no news: right after
     * a restart the SIM phone doesn't see its SIMs yet. For the same reason one of two SIMs that goes
     * missing stays for a while, as removing its calling account makes Android forget it was turned on.
     */
    fun remember(old: List<SimCard>, now: List<SimInfo>, at: Long): List<SimCard> {
        if (now.isEmpty()) return old
        val here = now.map { s ->
            val c = SimCard(s.slot, s.name, s.carrier, s.number)
            val was = old.firstOrNull { same(it, c, s.roaming) } ?: return@map c
            // Abroad the carrier is the foreign network, and without service there is none: keep the SIM's own.
            c.copy(carrier = if (was.carrier.isNotBlank() && (s.roaming || s.carrier.isBlank())) was.carrier else s.carrier,
                number = s.number.ifBlank { was.number })
        }
        val gone = if (old.size < 2) emptyList() else old
            .filter { o -> here.none { it.slot == o.slot || same(o, it) } }
            .map { if (it.goneAt == 0L) it.copy(goneAt = at) else it }
            .filter { at - it.goneAt < GRACE_MS }
        return (here + gone).sortedBy { it.slot }
    }

    /**
     * The calling account for the SIM in [slot]: the plain one for the first SIM, one with the slot's
     * number for the others. So the account the user turned on long ago goes on working when a second
     * SIM appears, and there is never a "SimBridge" entry beside the two SIMs.
     */
    fun accountOf(slot: Int, slots: List<Int>): Int = if (slots.size < 2 || slot !in slots || slot == slots.min()) PLAIN else slot
}

/** The SIM phone's SIMs with their names, kept on this phone. */
class SimCards(private val prefs: Prefs) {
    data class Named(val card: SimCard, val label: String, val custom: Boolean) { val slot get() = card.slot }

    private var cards = emptyList<SimCard>()
    private var aliases = emptyList<SimAlias>()
    private val _all = MutableStateFlow(emptyList<Named>())
    val all: StateFlow<List<Named>> = _all

    init { load() }

    /** Reads the saved names again (after a backup was brought back). */
    @Synchronized fun load() {
        cards = array(prefs.simCards).map(::card)
        aliases = array(prefs.simNames).map { SimAlias(card(it), SimNames.clean(it.optString("alias"))) }.filter { it.name.isNotEmpty() }
        name()
    }

    /** A status arrived from the SIM phone. */
    @Synchronized fun seen(now: List<SimInfo>) {
        val new = SimNames.remember(cards, now, System.currentTimeMillis())
        if (new == cards) return
        cards = new
        // A number that is known now finds the name again in another slot.
        val known = aliases.map { a -> cards.firstOrNull { SimNames.same(a.card, it) }?.let { a.copy(card = it.copy(goneAt = 0)) } ?: a }
        if (known != aliases) { aliases = known; saveAliases() }
        prefs.simCards = JSONArray(cards.map(::json)).toString()
        name()
    }

    /** Names the SIM in [slot]; blank or the default name goes back to the default. */
    @Synchronized fun rename(slot: Int, text: String) {
        val c = cards.firstOrNull { it.slot == slot } ?: return
        val others = aliases.filterNot { SimNames.same(it.card, c) }
        val name = SimNames.clean(text)
        aliases = if (name.isEmpty() || name == SimNames.labels(cards, others)[slot]) others
            else (listOf(SimAlias(c.copy(goneAt = 0), name)) + others).take(8)   // names of SIMs taken out are kept for a while
        saveAliases()
        name()
    }

    fun label(slot: Int): String = _all.value.firstOrNull { it.slot == slot }?.label ?: "SIM $slot"

    /** The SIM's name where it matters which one it is: only when there are two. */
    fun tag(slot: Int): String? = if (slot > 0 && _all.value.size > 1) label(slot) else null

    private fun name() {
        val labels = SimNames.labels(cards, aliases)
        _all.value = cards.map { Named(it, labels.getValue(it.slot), SimNames.aliasOf(it, aliases) != null) }
    }

    private fun saveAliases() { prefs.simNames = JSONArray(aliases.map { json(it.card).put("alias", it.name) }).toString() }

    private fun array(s: String): List<JSONObject> = runCatching { JSONArray(s).let { a -> (0 until a.length()).map(a::getJSONObject) } }.getOrDefault(emptyList())
    private fun card(o: JSONObject) = SimCard(o.optInt("slot"), o.optString("name"), o.optString("carrier"), o.optString("number"), o.optLong("gone"))
    private fun json(c: SimCard) = JSONObject().put("slot", c.slot).put("name", c.name).put("carrier", c.carrier).put("number", c.number).put("gone", c.goneAt)
}
