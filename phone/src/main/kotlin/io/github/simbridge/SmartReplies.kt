package io.github.simbridge

import java.text.Normalizer

/**
 * Up to 3 short replies to the last text, made on this phone from fixed rules (see [ReplyWords]).
 * It would rather suggest nothing than something that doesn't fit: one tap sends the reply.
 */
object SmartReplies {
    /** Call off the main thread. [history]: oldest first. */
    fun suggest(history: List<Msg>): List<String> {
        val last = history.lastOrNull() ?: return emptyList()
        if (last.outgoing || last.gatewayAlert != null || !person(last.address)) return emptyList()
        return replies(last.body)
    }

    /** One person's number: no names ("MYBANK"), short codes, email senders or groups. */
    private fun person(address: String) = address.none { it.isLetter() || it == ';' || it == '@' } && address.count { it.isDigit() } >= 7

    internal fun replies(body: String): List<String> {
        if (body.isBlank() || body.length > 200 || automatic(body)) return emptyList()
        val lang = language(body) ?: return emptyList()
        val kind = kind(lang, body) ?: return emptyList()
        return lang.replies[kind].orEmpty().take(3)
    }

    /** Codes, links, amounts and long numbers: from a machine, or nothing to answer in two words. */
    private fun automatic(body: String): Boolean {
        val digits = body.count { it.isDigit() }
        return digits > 8 || LONG_NUMBER.containsMatchIn(fold(body)) || body.any { it in "\u20ac$\u00a3\u20ba\u00a5\u20bd\ufdfc\u20b9%\u3010" } ||
            Otp.find(body) != null || ReplyWords.EVERYWHERE.inside(fold(body))
    }

    private val LONG_NUMBER = Regex("[0-9]{5}")
    private val HOUR = Regex("(^|[^0-9])0?([1-9]|1[0-9]|2[0-4])([^0-9]|$)")

    /**
     * Lower case without accents, with one space around each word: the way people type varies a lot.
     * Also joins Arabic and Persian spellings of the same letter, and turns their digits into 0-9.
     */
    internal fun fold(s: String): String {
        val b = StringBuilder(" ")
        for (c in Normalizer.normalize(s.lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD)) {
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt() || c == '\u0640') continue
            when {
                c.isDigit() -> b.append('0' + Character.digit(c, 10))
                c.isLetter() -> b.append(when (c) {
                    '\u0131' -> 'i'                 // dotless i
                    '\u0649', '\u06cc' -> '\u064a'  // yeh
                    '\u06a9' -> '\u0643'            // kaf
                    '\u0629' -> '\u0647'            // teh marbuta
                    '\u0671' -> '\u0627'            // alef wasla
                    else -> c
                })
                b.last() != ' ' -> b.append(' ')
            }
        }
        if (b.last() != ' ') b.append(' ')
        return b.toString()
    }

    /** The language of a text by its script and common words, or null when it isn't clear or not one of ours. */
    internal fun language(body: String): ReplyWords.Lang? {
        var latin = 0; var cyrillic = 0; var arabic = 0; var han = 0
        for (c in body) if (c.isLetter()) when (Character.UnicodeScript.of(c.code)) {
            Character.UnicodeScript.LATIN -> latin++
            Character.UnicodeScript.CYRILLIC -> cyrillic++
            Character.UnicodeScript.ARABIC -> arabic++
            Character.UnicodeScript.HAN -> han++
            Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED -> Unit
            else -> return null
        }
        val all = latin + cyrillic + arabic + han
        // Two scripts in one text: which one to answer in is a guess.
        if (all == 0 || maxOf(latin, cyrillic, arabic, han) < all * 0.7) return null
        val low = body.lowercase(java.util.Locale.ROOT)
        val words = fold(body).trim().split(' ')
        fun score(l: ReplyWords.Lang) = words.count { it in l.known }
        return when (maxOf(latin, cyrillic, arabic, han)) {
            // Traditional characters: our replies are in simplified ones.
            han -> ReplyWords.ZH.takeIf { low.none { it in ReplyWords.TRADITIONAL } }
            // Letters or words of other Cyrillic languages.
            cyrillic -> ReplyWords.RU.takeIf { low.none { it in ReplyWords.NOT_RUSSIAN } && words.none { it in ReplyWords.BULGARIAN } }
            arabic -> {
                if (low.any { it in ReplyWords.URDU }) return null
                // Letters only one of them has, or that its keyboard types differently. A plain "salam" is Persian first.
                val fa = score(ReplyWords.FA) + (if (low.any { it in "\u067e\u0686\u0698\u06af\u06a9\u06cc" }) 2 else 0) +
                    if ("\u0633\u0644\u0627\u0645" in words) 1 else 0
                val ar = score(ReplyWords.AR) + if (low.any { it in "\u0629\u0649\u0623\u0625\u064a\u0643" }) 2 else 0
                if (fa == ar) null else if (fa > ar) ReplyWords.FA else ReplyWords.AR
            }
            else -> {
                val points = mapOf(
                    ReplyWords.EN to score(ReplyWords.EN),
                    ReplyWords.FR to score(ReplyWords.FR) + if ('\u0153' in low) 2 else 0,
                    ReplyWords.ES to score(ReplyWords.ES) + if (low.any { it in "\u00f1\u00bf\u00a1" }) 2 else 0,
                    ReplyWords.TR to score(ReplyWords.TR) + if (low.any { it in "\u011f\u015f\u0131" }) 2 else 0)
                val other = words.count { it in ReplyWords.OTHER_LATIN } + if (low.any { it in "\u00e3\u00f5\u00df\u00e4\u00e5\u00f8" }) 2 else 0
                val best = points.maxBy { it.value }
                best.key.takeIf { best.value > other && points.values.count { it == best.value } == 1 }
            }
        }
    }

    private class Part(val text: String, val asked: Boolean)

    /** Sentences, each with whether it ends in a question mark. A dot inside a time ("7.30") doesn't split. */
    private fun parts(l: ReplyWords.Lang, body: String): List<Part> {
        val out = ArrayList<Part>()
        var from = 0
        var i = 0
        while (i <= body.length) {
            val end = i == body.length || body[i] in ENDS &&
                !(body[i] == '.' && i > 0 && body[i - 1].isDigit() && body.getOrNull(i + 1)?.isDigit() == true)
            if (!end) { i++; continue }
            val start = i
            while (i < body.length && body[i] in ENDS) i++
            val t = l.text(fold(body.substring(from, start)))
            if (t.isNotBlank()) out += Part(t, body.substring(start, i).any { it in "?\u061f\uff1f" })
            from = i
            if (i == body.length) break
        }
        return out
    }

    private const val ENDS = ".!?\n;\u061f\u061b\u3002\uff1f\uff01\uff1b\u2026\u00bf\u00a1"

    private fun kind(l: ReplyWords.Lang, body: String): ReplyKind? {
        val all = l.text(fold(body))
        if (l.never.inside(all)) return null
        val parts = parts(l, body)
        val asked = parts.mapNotNull { question(l, it) }.distinct()
        if (asked.isNotEmpty()) {
            // "How are you? Are you coming?": the second one wants the answer. Otherwise only one kind of question.
            val main = asked.filter { it != ReplyKind.HOW }.ifEmpty { asked }
            return main.singleOrNull()?.takeIf { it != ReplyKind.UNSURE }
        }
        return statement(l, all)
    }

    private fun hasTime(l: ReplyWords.Lang, t: String) = l.time.inside(t) || HOUR.containsMatchIn(t)

    /** Null: not a question. [ReplyKind.UNSURE]: one that none of the replies would fit. */
    private fun question(l: ReplyWords.Lang, p: Part): ReplyKind? {
        val t = p.text
        val size = l.size(t)
        val where = l.where.inside(t) && !l.time.inside(t)
        if (!p.asked && !l.ask.starts(t, l.hello) && !l.askAnywhere.inside(t)) return when {
            l.skip.inside(t) -> null
            where && size <= l.short -> ReplyKind.WHERE
            l.how.rest(t, l.hello, wholeOnly = true) == 0 -> ReplyKind.HOW
            // With a name in between: "Hi Sam, how are you".
            size <= l.short + 1 && l.hello.begins(t) && l.how.rest(t, l.hello) == 0 -> ReplyKind.HOW
            else -> null
        }
        return when {
            l.skip.inside(t) -> ReplyKind.UNSURE
            where -> ReplyKind.WHERE
            l.either.inside(t) -> ReplyKind.UNSURE
            hasTime(l, t) && l.propose.inside(t) && !l.no.inside(t) && !l.which.inside(l.propose.without(t)) -> ReplyKind.TIME
            l.how.inside(t) -> if (l.how.rest(t, l.hello) <= l.slack) ReplyKind.HOW else ReplyKind.UNSURE
            l.which.inside(t) || l.whichFirst.starts(t, l.hello) -> if (size >= l.phrase) ReplyKind.OPEN else ReplyKind.UNSURE
            size > l.long -> ReplyKind.UNSURE
            // One word can also be "Really?" or a name.
            size < 2 && !l.single.inside(t) -> ReplyKind.UNSURE
            else -> ReplyKind.YES_NO
        }
    }

    private fun statement(l: ReplyWords.Lang, t: String): ReplyKind? {
        val size = l.size(t)
        val no = l.no.inside(t)
        return when {
            !no && l.plan.inside(t) && hasTime(l, t) && !l.either.inside(t) && !l.which.inside(l.plan.without(t)) -> ReplyKind.TIME
            l.sorry.inside(t) -> ReplyKind.SORRY.takeIf { size <= l.long }
            l.wishes.inside(t) -> ReplyKind.WISHES
            l.congrats.inside(t) -> ReplyKind.CONGRATS
            l.thanks.inside(t) -> ReplyKind.THANKS.takeIf { size <= l.long }
            l.coming.inside(t) -> ReplyKind.COMING.takeIf { !no && size <= l.long }
            // A greeting followed by news isn't answered with a greeting.
            size > l.short -> null
            l.night.inside(t) -> ReplyKind.NIGHT
            l.morning.inside(t) -> ReplyKind.MORNING
            l.peace.inside(t) -> ReplyKind.PEACE
            l.hello.inside(t) -> ReplyKind.HELLO
            else -> null
        }
    }
}

/** What a text is about, as far as a short reply needs to know. */
internal enum class ReplyKind { WHERE, HOW, TIME, YES_NO, OPEN, SORRY, THANKS, CONGRATS, WISHES, COMING, MORNING, NIGHT, PEACE, HELLO, UNSURE }

/**
 * Phrases to look for in a folded text, written as "are you|can you|hospital*": a star stands for any
 * other letters at that end of the word. Without [spaces] (Chinese) a phrase can be anywhere.
 */
internal class Phrases(spec: String, private val spaces: Boolean = true) {
    private val list = spec.split('|').filter { it.isNotBlank() }.map { p ->
        val f = SmartReplies.fold(p)
        if (!spaces) f.replace(" ", "")
        else (if (p.startsWith('*')) f.drop(1) else f).let { if (p.endsWith('*')) it.dropLast(1) else it }
    }
    /** The whole words in here, to recognise the language by. */
    val words: List<String> = spec.split('|').filter { '*' !in it }.flatMap { SmartReplies.fold(it).trim().split(' ') }.filter { it.isNotEmpty() }

    fun inside(t: String) = list.any { it in t }

    fun begins(t: String) = list.any { t.startsWith(it) }

    /** [t] begins with a phrase, maybe after a greeting ("hi, can you ..."). */
    fun starts(t: String, greeting: Phrases) = begins(greeting.skipped(t))

    fun without(t: String) = list.fold(t) { s, p -> s.replace(p, if (spaces) " " else "") }

    /** Words (Chinese: characters) after the phrase; 99 if it isn't there. [wholeOnly]: nothing may come before it but a greeting. */
    fun rest(t: String, greeting: Phrases, wholeOnly: Boolean = false): Int {
        val s = if (wholeOnly) greeting.skipped(t) else t
        return list.filter { if (wholeOnly) s.startsWith(it) else it in s }.minOfOrNull { p ->
            val after = s.substring(s.lastIndexOf(p) + p.length).trim()
            if (after.isEmpty()) 0 else if (spaces) after.split(' ').size else after.length
        } ?: 99
    }

    private fun skipped(t: String): String {
        var s = t
        while (true) {
            val p = list.filter { s.startsWith(it) }.maxByOrNull { it.length } ?: return s
            s = if (spaces) " " + s.substring(p.length) else s.substring(p.length)
            if (s.isBlank()) return t
        }
    }
}
