package io.github.simbridge

import io.github.simbridge.ReplyKind.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRepliesTest {
    private val phone = "+905321234567"

    private fun msg(body: String, from: String = phone, mine: Boolean = false) =
        Msg(1, from, from, body, 0, mine, if (mine) Msg.SENT else Msg.RECEIVED, true)

    /** Every text in [cases] gets the replies [l] has for its kind; null: no suggestion. */
    private fun check(l: ReplyWords.Lang, vararg cases: Pair<String, ReplyKind?>) {
        val wrong = cases.mapNotNull { (text, kind) ->
            val want = if (kind == null) emptyList() else l.replies.getValue(kind).take(3)
            val got = SmartReplies.suggest(listOf(msg(text)))
            if (got == want) null else "\"$text\" wanted $kind, got $got"
        }
        assertTrue(wrong.joinToString("\n", "\n"), wrong.isEmpty())
    }

    @Test
    fun english() = check(ReplyWords.EN,
        "Where are you?" to WHERE, "hey where r u" to WHERE, "How are you?" to HOW, "Hi Sam, how's it going" to HOW,
        "Can we meet at 7?" to TIME, "Shall we have lunch tomorrow?" to TIME, "How about Friday at 18:30?" to TIME, "Let's meet at 7pm" to TIME,
        "Are you coming tonight?" to YES_NO, "Hi! Can you call me later" to YES_NO, "Did you eat?" to YES_NO, "Ready?" to YES_NO,
        "What time does the film start?" to OPEN, "Which bus do we take?" to OPEN,
        "Sorry, I missed your call" to SORRY, "My bad!!" to SORRY, "Thanks a lot \uD83D\uDE4F" to THANKS, "Thank you for dinner, it was great" to THANKS,
        "Congratulations on the new job!" to CONGRATS, "Happy birthday!!" to CONGRATS, "Happy new year to you and your family" to WISHES,
        "On my way, 10 min" to COMING, "I'm running late" to COMING, "Good morning" to MORNING, "Good night \uD83D\uDE34" to NIGHT, "Heyyy" to null, "Hello" to HELLO,
        "Hi Sam, how are you" to HOW, "Thanks, how about 6 tomorrow?" to TIME, "See you tomorrow" to null, "I don't know how are you doing that" to null,
        // Not sure what fits.
        "Why didn't you come?" to null, "Tea or coffee?" to null, "Really?" to null, "Where are you from?" to null,
        "Hi, the meeting moved to the other building" to null, "I will be at the office" to null, "ok" to null,
        "I'm not coming" to null, "Are you coming? What time does it start?" to null,
        // Bad news, danger, illness, money.
        "Dad is in hospital, can you come?" to null, "Grandma passed away this morning" to null, "I had an accident" to null,
        "Help me please" to null, "I'm so sorry for your loss" to null, "Are you sick?" to null, "Can you lend me some money?" to null,
        // From a machine.
        "Your code is 482913" to null, "Your verification code: 4821. Do not share it" to null, "Your parcel is on the way" to null,
        "Congratulations! You have won a prize" to null, "Thank you for your payment of $25" to null, "Thanks! See https://example.com" to null,
        "No thanks" to null)

    @Test
    fun turkish() = check(ReplyWords.TR,
        "Neredesin?" to WHERE, "nerdesin" to WHERE, "Ne zaman gelirsin?" to WHERE, "Nasılsın?" to HOW, "naber" to HOW, "Selam nasilsin" to HOW,
        "Yarın saat 7'de buluşalım mı?" to TIME, "Cuma akşamı müsait misin?" to TIME, "Yarın 18:30 uygun mu" to TIME,
        "Bu akşam geliyor musun?" to YES_NO, "Eve geldin mi canım" to WHERE, "Ekmek aldın mı" to YES_NO, "Beni arar mısın" to YES_NO,
        "Film saat kaçta başlıyor?" to OPEN, "Hangi otobüse binelim?" to OPEN,
        "Kusura bakma geç kaldım" to SORRY, "Özür dilerim" to SORRY, "Teşekkür ederim abi" to THANKS, "cok tesekkurler" to THANKS, "Sağ ol" to THANKS,
        "Tebrikler!" to CONGRATS, "İyi ki doğdun" to CONGRATS, "İYİ BAYRAMLAR" to WISHES, "Yeni yılın kutlu olsun" to WISHES,
        "Yoldayım 10 dakikaya oradayım" to COMING, "Günaydın" to MORNING, "İyi geceler" to NIGHT, "Merhaba" to HELLO,
        "Selamün aleyküm" to PEACE,
        "Neden gelmedin?" to null, "Çay mı kahve mi yoksa su mu?" to null, "Kim geliyor?" to null, "Yarın gelemem" to null,
        "Merhaba yarın toplantı ikinci katta olacak" to null,
        "Dedem vefat etti" to null, "Hastaneye gelir misin?" to null, "Başınız sağ olsun" to null, "Kaza yaptım" to null, "Deprem oldu iyi misin" to null,
        "Hasta mısın?" to null, "Doğrulama kodunuz 482913" to null, "Kargonuz yola çıktı, teşekkürler" to null,
        "Hesabınıza 500 TL geldi" to null, "Bana biraz borç verir misin?" to null)

    @Test
    fun french() = check(ReplyWords.FR,
        "Tu es où ?" to WHERE, "t'es ou" to WHERE, "Tu arrives quand ?" to WHERE, "Salut, ça va ?" to HOW, "Comment vas-tu ?" to HOW,
        "On se voit demain à 19h ?" to TIME, "Tu es dispo samedi ?" to TIME, "On mange ensemble à midi ?" to TIME,
        "Tu viens ce soir ?" to YES_NO, "Est-ce que tu peux m'appeler" to YES_NO, "Quand commence le film ?" to OPEN, "Quel bus on prend ?" to OPEN,
        "Désolé, j'ai raté ton appel" to SORRY, "Excuse-moi" to SORRY, "Merci beaucoup !" to THANKS, "Félicitations !" to CONGRATS,
        "Joyeux anniversaire Paul" to CONGRATS, "Bonne année à toute la famille" to WISHES, "J'arrive dans 5 min" to COMING,
        "Bonne nuit" to NIGHT, "Bonjour" to HELLO, "Coucou !" to HELLO,
        "Pourquoi tu n'es pas venu ?" to null, "Thé ou café ?" to null, "Qui vient ce soir ?" to null, "Ça va être long ?" to null,
        "J'arrive pas à dormir" to null, "Mamie est à l'hôpital" to null, "Mon père est mort" to null, "J'ai eu un accident" to null,
        "Tu es malade ?" to null, "Toutes mes condoléances" to null, "Votre code est 482913" to null, "Votre colis est en route" to null, "Merci de confirmer" to null,
        "Non merci" to null)

    @Test
    fun spanish() = check(ReplyWords.ES,
        "¿Dónde estás?" to WHERE, "donde estas" to WHERE, "¿Cuándo llegas?" to WHERE, "Hola, ¿cómo estás?" to HOW, "Hola que tal" to HOW,
        "¿Quedamos mañana a las 7?" to TIME, "¿Te viene bien el viernes?" to TIME, "¿Qué tal mañana a las 5?" to TIME,
        "¿Vienes esta noche?" to YES_NO, "¿Vienes?" to YES_NO, "¿Puedes llamarme luego?" to YES_NO, "¿Qué película vemos?" to OPEN, "¿A qué hora empieza?" to OPEN,
        "Perdón, no vi tu llamada" to SORRY, "Lo siento, llego tarde" to SORRY, "Muchas gracias" to THANKS, "¡Felicidades!" to CONGRATS,
        "Feliz cumpleaños Ana" to CONGRATS, "Feliz año nuevo" to WISHES, "Ya voy, 5 minutos" to COMING, "Buenos días" to MORNING,
        "Buenas noches" to NIGHT, "Hola" to HELLO,
        "¿Por qué no viniste?" to null, "¿Té o café?" to null, "¿Quién viene?" to null, "¿Cómo está tu madre esta semana?" to OPEN,
        "Hola, la reunión es en el otro edificio" to null, "Mi abuelo murió anoche" to null, "Estoy en el hospital" to null,
        "¿Estás enferma?" to null, "Ayuda por favor" to null, "Tu código es 482913" to null, "Su paquete está en camino" to null, "No, gracias" to null)

    @Test
    fun russian() = check(ReplyWords.RU,
        "Ты где?" to WHERE, "где ты" to WHERE, "Когда будешь?" to WHERE, "Привет, как дела?" to HOW, "Как ты?" to HOW,
        "Давай встретимся завтра в 7" to TIME, "Встретимся в пятницу?" to TIME, "Тебе удобно завтра в 18:30?" to TIME,
        "Ты придёшь сегодня?" to YES_NO, "Придешь?" to YES_NO, "Можешь позвонить мне" to YES_NO, "Во сколько начинается фильм?" to OPEN,
        "Извини, не слышал звонок" to SORRY, "Простите" to SORRY, "Спасибо большое!" to THANKS, "Поздравляю!" to CONGRATS,
        "С днём рождения!" to CONGRATS, "С Новым годом!" to WISHES, "Уже еду, буду через 10 минут" to COMING, "Доброе утро" to MORNING,
        "Спокойной ночи" to NIGHT, "Привет" to HELLO,
        "Почему ты не пришёл?" to null, "Чай или кофе?" to null, "Кто придёт?" to null, "Где ты живёшь?" to null, "Я не еду" to null,
        "Привет, встреча теперь в другом здании на пятом этаже" to null, "Дедушка умер" to null, "Я в больнице" to null, "Ты заболел?" to null,
        "Помогите" to null, "Ваш код 482913" to null, "Ваша посылка в пути" to null, "Переведи мне деньги, можешь?" to null,
        "Привіт, ти де?" to null)

    @Test
    fun arabic() = check(ReplyWords.AR,
        "وينك؟" to WHERE, "أين أنت" to WHERE, "متى توصل؟" to WHERE, "كيف حالك؟" to HOW, "مرحبا كيفك" to HOW,
        "نلتقي غداً الساعة 7؟" to TIME, "ما رأيك أن نلتقي يوم الجمعة؟" to TIME, "نتغدى بكرا الساعة ٢؟" to TIME,
        "هل ستأتي الليلة؟" to YES_NO, "هل أنت في البيت" to YES_NO, "متى يبدأ الفيلم الجديد؟" to OPEN,
        "آسف لم أسمع الهاتف" to SORRY, "أنا آسفة" to SORRY, "شكراً جزيلاً" to THANKS, "يعطيك العافية" to THANKS, "ألف مبروك" to CONGRATS,
        "عيد مبارك" to WISHES, "كل عام وأنتم بخير" to WISHES, "أنا في الطريق" to COMING, "صباح الخير" to MORNING, "تصبح على خير" to NIGHT,
        "مرحبا" to HELLO, "السلام عليكم ورحمة الله" to PEACE, "سلام عليكم" to PEACE,
        "لماذا لم تأتِ؟" to null, "شاي أو قهوة؟" to null, "مين جاي اليوم؟" to null, "جدي توفي أمس" to null, "أنا في المستشفى" to null,
        "هل أنت مريض؟" to null, "ساعدني" to null, "إنا لله وإنا إليه راجعون" to null, "رمز التحقق 482913" to null, "رمزك هو ٤٨٢٩١٣" to null,
        "شحنتك في الطريق إليك من شركة التوصيل" to null, "لا شكراً" to null)

    @Test
    fun persian() = check(ReplyWords.FA,
        "کجایی؟" to WHERE, "کی می‌رسی؟" to WHERE, "سلام خوبی؟" to HOW, "چطوری" to HOW, "سلام چه خبر؟" to HOW,
        "فردا ساعت ۷ همدیگه رو ببینیم؟" to TIME, "جمعه وقت داری؟" to TIME, "امشب میای خونه؟" to YES_NO, "میای؟" to YES_NO,
        "فیلم ساعت چند شروع میشه؟" to OPEN, "ببخشید نشنیدم" to SORRY, "خیلی ممنون" to THANKS, "دستت درد نکنه" to THANKS,
        "تولدت مبارک" to CONGRATS, "عیدت مبارک" to WISHES, "سال نو مبارک" to WISHES, "تو راهم" to COMING, "صبح بخیر" to MORNING, "شب بخیر" to NIGHT,
        "سلام" to HELLO, "سلام علیکم" to HELLO,
        "چرا نیومدی؟" to null, "چای یا قهوه؟" to null, "پدربزرگم فوت کرد" to null, "بیمارستانم" to null, "مریض شدی؟" to null, "تسلیت می‌گم" to null,
        "کمک کن" to null, "رمز شما ۴۸۲۹۱۳" to null, "مرسوله شما ارسال شد، ممنون" to null, "یه کم پول داری؟" to null)

    @Test
    fun chinese() = check(ReplyWords.ZH,
        "你在哪？" to WHERE, "你什么时候到？" to WHERE, "你好吗？" to HOW, "最近怎么样" to HOW,
        "明天7点见面可以吗？" to TIME, "周五晚上一起吃饭？" to TIME, "明天一起吃饭吧" to TIME, "你今晚来吗" to YES_NO, "你能不能给我打电话" to YES_NO,
        "电影几点开始？" to OPEN, "对不起，没接到你电话" to SORRY, "不好意思" to SORRY, "谢谢你！" to THANKS, "恭喜恭喜" to CONGRATS, "生日快乐！" to CONGRATS,
        "新年快乐" to WISHES, "恭喜发财" to WISHES, "我在路上，10分钟到" to COMING, "早上好" to MORNING, "晚安" to NIGHT, "你好" to HELLO,
        "你为什么没来？" to null, "茶还是咖啡？" to null, "谁来？" to null, "你呢？" to null, "爷爷去世了" to null, "我在医院" to null, "你生病了吗？" to null,
        "救命" to null, "您的验证码是482913" to null, "【淘宝】您的包裹已到，谢谢" to null, "能借我点钱吗？" to null, "謝謝你的晚餐" to null)

    @Test
    fun otherLanguagesGetNothing() {
        for (t in listOf("Wo bist du?", "Danke dir", "Come stai?", "Grazie mille", "Onde você está?", "Obrigado", "Hoe gaat het?", "Hej",
            "Къде си?", "آپ کہاں ہیں؟", "ありがとう", "안녕하세요", "Πού είσαι;", "איפה אתה?", "\uD83D\uDC4D", "...", "123"))
            assertEquals(t, emptyList<String>(), SmartReplies.suggest(listOf(msg(t))))
    }

    @Test
    fun onlyForAPersonsLastText() {
        val hi = SmartReplies.suggest(listOf(msg("Hello")))
        assertEquals(ReplyWords.EN.replies[HELLO], hi)
        assertEquals("mine is last", emptyList<String>(), SmartReplies.suggest(listOf(msg("Where are you?"), msg("Hello", mine = true))))
        assertEquals("only the last one counts", hi, SmartReplies.suggest(listOf(msg("Where are you?"), msg("Hello"))))
        for (from in listOf("MYBANK", "TURKTELEKOM", "Info2", "4455", "112", "a@example.com", "+905321234567;+905329876543", GATEWAY_CONVERSATION))
            assertEquals(from, emptyList<String>(), SmartReplies.suggest(listOf(msg("Hello", from))))
        assertEquals(emptyList<String>(), SmartReplies.suggest(emptyList()))
        assertEquals("picture without text", emptyList<String>(), SmartReplies.suggest(listOf(msg(""))))
        assertEquals("long", emptyList<String>(), SmartReplies.suggest(listOf(msg("Thanks! " + "The garden looks great. ".repeat(12)))))
    }

    @Test
    fun repliesAreShortAndAtMostThree() {
        for (l in listOf(ReplyWords.EN, ReplyWords.TR, ReplyWords.FR, ReplyWords.ES, ReplyWords.RU, ReplyWords.AR, ReplyWords.FA, ReplyWords.ZH))
            for ((kind, list) in l.replies) {
                assertTrue("$kind", list.size in 1..3 && list.toSet().size == list.size)
                assertTrue("$kind $list", list.all { it.length <= 32 })
            }
    }
}
