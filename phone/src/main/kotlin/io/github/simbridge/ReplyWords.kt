package io.github.simbridge

import io.github.simbridge.ReplyKind.*

/**
 * The words behind [SmartReplies], for the app's languages. Written normally; accents, capitals and
 * joined Persian forms are evened out when they are read (see [Phrases]).
 *
 * Replies avoid forms that depend on who is writing (désolé/désolée, sure/seguro/segura).
 */
internal object ReplyWords {
    class Lang(
        /** Common words that tell this language from the others. */
        words: String,
        val replies: Map<ReplyKind, List<String>>,
        /** Asks where someone is or when they arrive. */
        where: String,
        how: String,
        /** Questions a short reply can't answer: why, who, what are you doing. */
        skip: String,
        /** Question words: what, when, which. [whichFirst] only count at the start. */
        which: String, whichFirst: String = "",
        /** "Or": yes and no are both wrong answers. */
        either: String,
        /** Starts a question even without a question mark; [askAnywhere] anywhere in it. */
        ask: String = "", askAnywhere: String = "",
        /** One-word questions to answer with yes or no. */
        single: String = "",
        /** Suggests meeting or doing something, in a question; [plan] also without one. */
        propose: String, plan: String,
        no: String, time: String,
        sorry: String, thanks: String, congrats: String, wishes: String, coming: String,
        morning: String, night: String, hello: String, peace: String = "",
        /** No suggestions at all: bad news, danger, illness, money, companies, codes, "no thanks". */
        never: String,
        private val spaces: Boolean = true,
    ) {
        private fun p(s: String) = Phrases(s, spaces)
        val where = p(where); val how = p(how); val skip = p(skip); val which = p(which); val whichFirst = p(whichFirst)
        val either = p(either); val ask = p(ask); val askAnywhere = p(askAnywhere); val single = p(single)
        val propose = p(propose); val plan = p(plan); val no = p(no); val time = p(time)
        val sorry = p(sorry); val thanks = p(thanks); val congrats = p(congrats); val wishes = p(wishes); val coming = p(coming)
        val morning = p(morning); val night = p(night); val hello = p(hello); val peace = p(peace); val never = p(never)
        val known: Set<String> = Phrases(words.replace(' ', '|')).words.toSet() + listOf(this.where, this.how, this.which, this.whichFirst,
            this.ask, this.askAnywhere, this.single, this.propose, this.time, this.sorry, this.thanks, this.congrats, this.wishes,
            this.coming, this.morning, this.night, this.hello, this.peace).flatMap { it.words }

        // Lengths in words, or in characters for Chinese.
        val short = if (spaces) 5 else 9
        val long = if (spaces) 16 else 30
        val phrase = if (spaces) 3 else 4
        val slack = if (spaces) 1 else 2

        fun text(folded: String) = if (spaces) folded else folded.replace(" ", "")
        fun size(t: String) = if (spaces) t.trim().split(' ').size else t.length
    }

    /** Signs of a company's text in any language. */
    val EVERYWHERE = Phrases("http|https|www|otp|sms|iban|bank|banka|code|kod|pin|com")

    const val TRADITIONAL = "嗎們這個說謝對時間來東車學門問見話還沒會過"
    const val NOT_RUSSIAN = "іїєґўјљњћђџѓќқғүұәөһң"
    val BULGARIAN = setOf("кога", "къде", "какво", "ще", "съм", "си", "благодаря", "здравеи", "добре", "много")
    const val URDU = "ٹڈڑںےہھ"
    val OTHER_LATIN = ("ich und nicht das ist wie geht dir kannst kommst danke bist wo der auf guten morgen hallo du wir " +
        "ciao grazie come stai sei dove non sono che domani obrigado obrigada voce esta onde tudo bem nao oi bom dia para " +
        "dank je bent waar hoe gaat het tack hej jag salam apa kabar terima kasih saya dziekuje jestes ce faci buna multumesc").split(' ').toSet()

    val EN = Lang(
        words = "the is are you i me my we it and for at in on of that this can could will would do does did have has be was " +
            "just see get got come home here there need please about if but know think call today with not",
        replies = mapOf(
            WHERE to listOf("On my way", "Almost there", "I'll be a bit late"),
            HOW to listOf("I'm good, and you?", "All good, thanks"),
            TIME to listOf("Works for me", "Can we do it later?", "I can't then"),
            YES_NO to listOf("Yes", "No", "Let me check"),
            OPEN to listOf("Let me check", "I don't know yet", "I'll tell you later"),
            SORRY to listOf("No problem", "Don't worry about it", "It's OK"),
            THANKS to listOf("You're welcome", "No problem", "Anytime"),
            CONGRATS to listOf("Thank you!", "Thanks a lot!"),
            WISHES to listOf("Thank you, same to you!", "You too!"),
            COMING to listOf("OK", "See you soon", "Take your time"),
            MORNING to listOf("Good morning!", "Good morning, how are you?"),
            NIGHT to listOf("Good night!", "Sleep well"),
            HELLO to listOf("Hi!", "Hi, how are you?")),
        where = "where are you|where r u|where are u|where you at|where u at|how far are you|when will you be here|when will you arrive|" +
            "when are you coming|when do you arrive|what time are you coming|are you on your way|are you on the way|are you close|" +
            "are you almost here|how long will you be|what s your eta",
        how = "how are you|how r u|how are u|how s it going|hows it going|how is it going|how are things|how have you been|what s up|" +
            "whats up|sup|how are you doing|how you doing|how s everything",
        skip = "why|who|whose|whom|where are you from|where are you going|where do you live|your name|how old|how come|what do you mean|" +
            "what s wrong|what happened|are you doing what|what are you doing|what r u doing|how are you feeling|how are you getting|" +
            "how are you going|how are you coming|what about you|how about you|and you|are you ok|are you okay|are you alright|" +
            "are you mad|are you angry|do you love|do you miss|are you serious",
        which = "what|when|where|which|how", either = "or",
        ask = "are you|can you|could you|do you|did you|will you|would you|have you|shall we|should we|can we|can i|could i|is it|is there",
        single = "coming|ready|home|free|awake|busy",
        propose = "shall we|should we|can we|could we|let s|lets|how about|what about|want to|wanna|would you like to|are you free|" +
            "are you available|does that work|work for you|works for you|ok for you|ok with you|meet",
        plan = "let s|lets|how about|what about|shall we",
        no = "not|can t|cant|cannot|won t|don t|dont|didn t|isn t|no|never|cancel*",
        time = "tomorrow|tonight|today|monday|tuesday|wednesday|thursday|friday|saturday|sunday|noon|weekend|next week",
        sorry = "sorry|i apologize|i apologise|my apologies|apologies|my bad|forgive me",
        thanks = "thanks|thank you|thank u|thx|tysm|much appreciated",
        congrats = "congratulations|congrats|happy birthday|happy anniversary|well done",
        wishes = "happy new year|merry christmas|happy holidays|happy easter|eid mubarak|have a nice day|have a good day|have a great day|" +
            "have a nice weekend|have a good weekend|have a great weekend|have a nice evening",
        coming = "on my way|omw|i m coming|im coming|almost there|nearly there|be there in|be there soon|leaving now|i m here|" +
            "just arrived|minutes away|min away|mins away|running late|i ll be late",
        morning = "good morning|morning", night = "good night|goodnight|sweet dreams|sleep well",
        hello = "hi|hey|hello|hiya|good evening|good afternoon",
        never = "die|died|dies|dying|dead|death*|passed away|funeral*|hospital*|emergenc*|ambulance|accident*|crash*|police|fire|cancer|" +
            "surger*|stroke|heart attack|sick|ill|illness|disease|covid|pain|bleeding|blood|injur*|hurt|suicid*|kill*|murder*|weapon|gun|" +
            "attack*|help|911|999|112|rest in peace|rip|condolence*|loss|lost|miscarriage|pregnan*|overdose|unconscious|missing|stolen|" +
            "robbed|arrest*|jail|divorce*|abus*|rape*|violen*|threat*|scared|afraid|depress*|doctor*|clinic|diagnos*|chemo|tumor|" +
            "earthquake|sorry to hear|sorry for your|sorry about your|" +
            "account*|transaction*|balance|card|payment*|invoice*|refund*|transfer*|password*|passcode|verif*|login|log in|parcel*|package*|" +
            "courier|deliver*|tracking|shipment*|order|appointment*|reservation*|booking*|unsubscribe|reply stop|text stop|stop to|reply yes|" +
            "do not reply|offer*|discount*|promo*|coupon*|winner|you won|you have won|prize|claim|lottery|click|link|subscription*|expire*|" +
            "bill|loan|insurance|tax|money|pay|paid|owe|no thanks|no thank you|thanks in advance|thanks anyway|thanks but|thanks for nothing",
    )

    val TR = Lang(
        words = "ve bir bu ben sen biz siz için ama çok var evet hayır tamam değil şimdi sonra gibi daha ile de da bana sana beni seni " +
            "abi canım hadi gel geliyor geldi evde misin musun",
        replies = mapOf(
            WHERE to listOf("Yoldayım", "Geldim sayılır", "Biraz gecikeceğim"),
            HOW to listOf("İyiyim, teşekkürler", "İyiyim, sen nasılsın?"),
            TIME to listOf("Bana uyar", "Daha geç olur mu?", "O zaman uygun değilim"),
            YES_NO to listOf("Evet", "Hayır", "Bakıp haber vereyim"),
            OPEN to listOf("Bakıp haber vereyim", "Henüz bilmiyorum", "Sonra yazarım"),
            SORRY to listOf("Sorun değil", "Önemli değil", "Hiç dert etme"),
            THANKS to listOf("Rica ederim", "Ne demek", "Her zaman"),
            CONGRATS to listOf("Teşekkür ederim!", "Çok teşekkürler!"),
            WISHES to listOf("Teşekkürler, sana da!", "Teşekkür ederim, size de!"),
            COMING to listOf("Tamam", "Görüşürüz", "Acele etme"),
            MORNING to listOf("Günaydın!", "Günaydın, nasılsın?"),
            NIGHT to listOf("İyi geceler!", "Tatlı rüyalar"),
            PEACE to listOf("Aleyküm selam", "Aleyküm selam, nasılsın?"),
            HELLO to listOf("Merhaba!", "Selam, nasılsın?")),
        where = "neredesin|nerdesin|neredesiniz|nerdesiniz|nerede kaldın|nerde kaldın|nerelerdesin|ne zaman gelirsin|ne zaman geliyorsun|" +
            "ne zaman geleceksin|ne zaman varırsın|kaçta gelirsin|kaçta geliyorsun|yolda mısın|yola çıktın mı|geldin mi|yaklaştın mı",
        how = "nasılsın|nasılsınız|naber|ne haber|nasıl gidiyor|iyi misin|iyi misiniz|ne var ne yok",
        skip = "neden|niye|niçin|kim|kimin|kime|kimle|kiminle|ne yapıyorsun|napıyorsun|ne yaptın|adın ne|nerelisin|ne demek istiyorsun|" +
            "nereye gidiyorsun|ya sen|beni seviyor*|özledin mi|kaç yaşında*",
        which = "ne|nerede|nerde|nereye|nereden|hangi|hangisi|kaç|kaçta|kaça|nasıl", either = "veya|yoksa|ya da|yada",
        askAnywhere = "mı|mi|mu|mü|mıyım|miyim|muyum|müyüm|mıyız|miyiz|muyuz|müyüz|mıydı|miydi|muydu|müydü|*mısın|*misin|*musun|*müsün|" +
            "*mısınız|*misiniz|*musunuz|*müsünüz",
        single = "geliyormusun|evdemisin",
        propose = "buluşalım mı|görüşelim mi|görüşebilir miyiz|buluşabilir miyiz|uygun mu|olur mu|müsait misin|müsait misiniz|uyar mı|" +
            "gelebilir misin|gidelim mi|yapalım mı|yiyelim mi|içelim mi|çıkalım mı|ne dersin|nasıl olur",
        plan = "buluşalım|görüşelim|ne dersin",
        no = "değil|yok|olmaz|gelemem|gelemiyorum|gelemeyeceğim|iptal*|hayır",
        time = "yarın|bugün|akşam|öğlen|öğle|pazartesi|salı|çarşamba|perşembe|cuma|cumartesi|pazar|hafta sonu|haftaya|gece",
        sorry = "özür dilerim|özür dileriz|pardon|kusura bakma|kusura bakmayın|affet|affedersin|üzgünüm",
        thanks = "teşekkür|teşekkürler|teşekkür ederim|teşekkür ederiz|sağol|sağ ol|sağolun|sağ olun|saol|tşk|tşkler|eyvallah|mersi|" +
            "eline sağlık|ellerine sağlık",
        congrats = "tebrik*|tebrikler|kutlarım|kutlu olsun|iyi ki doğdun|nice yıllara|hayırlı olsun|mutlu yıllar",
        wishes = "iyi bayramlar|bayramın*|hayırlı bayramlar|mutlu bayramlar|yeni yılın*|yeni yılınız*|mutlu yeni yıl*|iyi seneler|" +
            "hayırlı cumalar|hayırlı ramazan*|iyi hafta sonları|iyi günler dilerim",
        coming = "yoldayım|yoldayız|geliyorum|geliyoruz|geldim|geldik|çıkıyorum|yola çıktım|az kaldı|geç kalacağım|gecikeceğim|geç kalıyorum",
        morning = "günaydın|hayırlı sabahlar", night = "iyi geceler|tatlı rüyalar|iyi uykular|hayırlı geceler",
        hello = "merhaba|merhabalar|selam|selamlar|slm|mrb|iyi akşamlar|iyi günler",
        peace = "selamün aleyküm|selamun aleyküm|selamın aleyküm|selamunaleyküm|selam aleyküm",
        // "öldü" (died) and "oldu" (happened) look the same without the dots, so both are left alone.
        never = "öldü|öldüm|ölmüş|vefat*|ölüm*|ölen|ölecek*|cenaze*|hastane*|hasta|hastayım|hastalık*|hastalan*|acil*|ambulans*|polis*|" +
            "jandarma|itfaiye|yangın*|deprem*|kaza|kazası|kanser*|ameliyat*|yoğun bakım*|doktor*|kalp krizi|felç|kan|yaralı*|yaralan*|" +
            "intihar*|öldür*|silah*|imdat|yardım*|başınız sağ*|başın sağ*|rahmet*|kaybettik|geçmiş olsun|gözaltı*|hapis*|tecavüz*|şiddet*|" +
            "tehdit*|boşan*|hamile*|covid|korona|ağrı*|112|155|" +
            "banka*|hesap|hesab*|bakiye*|kart*|kredi*|ödeme*|fatura*|borç*|borc*|eft|havale*|para|tutar*|tl|lira|şifre*|parola*|kodu*|" +
            "doğrulama*|onay*|kargo*|teslim*|sipariş*|paket*|takip no*|randevu*|rezervasyon*|iptal için|ret yaz*|kampanya*|indirim*|" +
            "fırsat*|kazandınız|çekiliş*|hediye*|tıkla*|link*|mersis*|abonelik*|vergi*|sigorta*|hayır teşekkür*|şimdiden teşekkür*",
    )

    val FR = Lang(
        words = "je tu il elle nous vous est es suis pas le la les un une des du de et mais avec pour dans ce cette ça moi toi oui bien " +
            "très aussi chez viens venir rentre peux veux",
        replies = mapOf(
            WHERE to listOf("J'arrive", "Je suis presque là", "J'aurai un peu de retard"),
            HOW to listOf("Ça va bien, et toi ?", "Très bien, merci"),
            TIME to listOf("Ça me va", "Plus tard, c'est possible ?", "Je ne peux pas à ce moment-là"),
            YES_NO to listOf("Oui", "Non", "Je vérifie et je te dis"),
            OPEN to listOf("Je vérifie et je te dis", "Je ne sais pas encore", "Je te dis plus tard"),
            SORRY to listOf("Pas de problème", "Ce n'est pas grave", "Ne t'en fais pas"),
            THANKS to listOf("De rien", "Avec plaisir", "Pas de souci"),
            CONGRATS to listOf("Merci !", "Merci beaucoup !"),
            WISHES to listOf("Merci, toi aussi !", "Merci, vous aussi !"),
            COMING to listOf("D'accord", "À tout de suite", "Prends ton temps"),
            NIGHT to listOf("Bonne nuit !", "Dors bien"),
            HELLO to listOf("Bonjour !", "Salut, ça va ?")),
        where = "tu es où|t es où|où es tu|où t es|vous êtes où|où êtes vous|tu arrives quand|quand est ce que tu arrives|quand arrives tu|" +
            "tu arrives bientôt|tu arrives dans combien|tu es en route|t es en route|tu es bientôt là|à quelle heure tu arrives|tu viens quand",
        how = "ça va|comment ça va|comment vas tu|comment allez vous|comment tu vas|tu vas bien|vous allez bien|quoi de neuf",
        skip = "pourquoi|qui|d où|tu fais quoi|que fais tu|qu est ce que tu fais|tu vas où|où vas tu|et toi|et vous|t appelles|quel âge|" +
            "ça va être|ça va aller|ça va marcher|ça va mieux|tu m aimes|tu es sérieux|t es sérieux|où es tu né|où es tu née",
        // "où" and "ou" are often typed the same: where it isn't one of the phrases above, no guess.
        which = "quoi|quand|comment|combien|quel|quelle|quels|quelles|qu est ce que", either = "ou",
        ask = "est ce que|peux tu|veux tu|viens tu|pouvez vous|voulez vous|avez vous|as tu|es tu",
        single = "dispo|prêt|prête",
        propose = "on se voit|on se retrouve|on se rejoint|on mange|on déjeune|on dîne|on y va|on peut se voir|ça te va|ça vous va|ça te dit|" +
            "ça vous dit|tu es libre|t es libre|tu es dispo|t es dispo|vous êtes libre|vous êtes disponible|dispo|ça marche pour toi",
        plan = "on se voit|on se retrouve|on se rejoint|disons",
        no = "pas|non|jamais|annul*|impossible",
        time = "demain|ce soir|aujourd hui|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|midi|week end|weekend|la semaine prochaine|après midi",
        sorry = "désolé|désolée|pardon|excuse moi|excusez moi|je m excuse|mes excuses|navré|navrée",
        thanks = "merci|mille mercis|je te remercie|je vous remercie",
        congrats = "félicitations|bravo|joyeux anniversaire|bon anniversaire|bien joué",
        wishes = "bonne année|joyeux noël|joyeuses fêtes|bonnes fêtes|aïd moubarak|bon week end|bon weekend|bonne journée|bonne soirée",
        coming = "j arrive|je suis en route|en route|je suis là|je pars|je suis en chemin|je suis bientôt là|je serai en retard|" +
            "je vais être en retard|je suis arrivé|je suis arrivée|j y suis presque",
        morning = "", night = "bonne nuit|dors bien|fais de beaux rêves",
        hello = "bonjour|salut|coucou|bonsoir|slt|bjr",
        never = "mort|morte|morts|mourir|meurt|décès|décéd*|obsèques|enterrement*|hôpital|hôpitaux|hospital*|urgence*|urgent*|ambulance*|" +
            "samu|pompier*|police*|gendarm*|accident*|incendie*|feu|cancer*|opération*|opéré*|chirurg*|malade*|maladie*|médecin*|docteur*|" +
            "clinique*|infarctus|avc|sang|saign*|bless*|suicid*|tuer|tué|meurtr*|arme|agress*|viol|violen*|menac*|aide*|secours|" +
            "condoléances|grossesse*|enceinte|divorc*|disparu*|volé|prison|covid|douleur*|j ai mal|a mal|peur|112|" +
            "banque*|bancaire*|compte|solde|soldes|carte|paiement*|facture*|virement*|rembours*|mot de passe|vérif*|confirm*|colis|livraison*|" +
            "commande*|réservation*|rendez vous|rdv|stop au|répondez|promo*|offre*|remise*|gagné*|cadeau*|cliquez|lien|abonnement*|expire*|" +
            "assurance*|impôt*|argent|euros|payer|payé|non merci|merci d avance|merci de",
    )

    val ES = Lang(
        words = "yo tú él ella nosotros usted ustedes que de la los las una pero con por si es está estoy estás eres soy muy bien vienes " +
            "puedes quieres tienes hay mi me te lo se al del casa ya",
        replies = mapOf(
            WHERE to listOf("Voy en camino", "Ya casi llego", "Llegaré un poco tarde"),
            HOW to listOf("Bien, ¿y tú?", "Todo bien, gracias"),
            TIME to listOf("Me va bien", "¿Puede ser más tarde?", "A esa hora no puedo"),
            YES_NO to listOf("Sí", "No", "Lo miro y te digo"),
            OPEN to listOf("Lo miro y te digo", "Todavía no lo sé", "Te digo luego"),
            SORRY to listOf("No pasa nada", "No te preocupes", "Está bien"),
            THANKS to listOf("De nada", "No hay de qué", "Un placer"),
            CONGRATS to listOf("¡Gracias!", "¡Muchas gracias!"),
            WISHES to listOf("¡Gracias, igualmente!", "¡Igualmente!"),
            COMING to listOf("OK", "Nos vemos ahora", "Sin prisa"),
            MORNING to listOf("¡Buenos días!", "Buenos días, ¿qué tal?"),
            NIGHT to listOf("¡Buenas noches!", "Que descanses"),
            HELLO to listOf("¡Hola!", "Hola, ¿qué tal?")),
        where = "dónde estás|dónde andas|cuándo llegas|cuándo vienes|a qué hora llegas|a qué hora vienes|ya llegas|ya llegaste|" +
            "estás en camino|vienes en camino|ya vienes|ya estás cerca|cuánto te falta|te falta mucho|por dónde vas|por dónde vienes",
        how = "cómo estás|cómo está usted|cómo están|qué tal|cómo te va|cómo va todo|cómo andas|qué onda|cómo vas|todo bien",
        skip = "por qué|quién|quiénes|de dónde|de quién|qué haces|qué estás haciendo|a dónde vas|adónde vas|dónde vives|cómo te llamas|" +
            "cuántos años|y tú|y usted|qué pasó|qué te pasa|me quieres|me amas|me extrañas|estás bien|en serio",
        which = "cuándo|dónde|cómo|cuánto|cuánta|cuántos|cuántas|cuál|cuáles|qué hora", whichFirst = "qué", either = "o|u",
        ask = "puedes|podrías|me puedes|me podrías|quieres|tienes",
        single = "vienes|puedes|listo|lista|estás|quieres",
        propose = "nos vemos|quedamos|te parece|le parece|te viene bien|le viene bien|te va bien|estás libre|tienes tiempo|podemos|vamos|" +
            "comemos|cenamos|te apetece|qué tal si|qué tal a las|qué tal mañana|qué tal el|te queda bien|nos juntamos",
        plan = "nos vemos a las|quedamos a las|quedamos el|quedamos mañana",
        no = "no|nunca|cancel*|imposible",
        time = "mañana|hoy|esta noche|esta tarde|lunes|martes|miércoles|jueves|viernes|sábado|domingo|mediodía|fin de semana|la semana que viene",
        sorry = "perdón|perdona|perdóname|lo siento|disculpa|disculpe|discúlpame|disculpas",
        thanks = "gracias|muchas gracias|mil gracias|te lo agradezco|se lo agradezco",
        congrats = "felicidades|felicitaciones|enhorabuena|feliz cumpleaños|feliz cumple|feliz aniversario|bien hecho",
        wishes = "feliz año|feliz navidad|felices fiestas|buen fin de semana|que tengas un buen día|que tengas buen día",
        coming = "estoy en camino|voy en camino|en camino|ya voy|estoy llegando|ya llego|llego en|voy para allá|ya estoy aquí|ya llegué|" +
            "llegaré tarde|llego tarde|voy tarde|ya salgo|salgo ya",
        morning = "buenos días|buen día", night = "buenas noches|que descanses|dulces sueños",
        hello = "hola|buenas|buenas tardes",
        never = "muerto|muerta|murió|morir|muerte*|muriendo|fallec*|funeral*|entierro*|velorio*|hospital*|emergencia*|urgencia*|urgente*|" +
            "ambulancia*|accidente*|choque|policía*|bomberos|incendio*|fuego|cáncer*|cirugía*|operación*|operar*|enferm*|médico*|doctor*|" +
            "clínica*|infarto*|sangre|sangra*|herid*|suicid*|matar*|mató|asesin*|arma|violación|violencia*|amenaz*|ayuda*|auxilio|socorro|" +
            "pésame|condolencia*|embaraz*|divorci*|desaparec*|robo|robaron|cárcel|covid|dolor*|miedo|911|112|en paz descanse|siento mucho|" +
            "siento tu|sentido pésame|terremoto|" +
            "banco*|bancari*|cuenta|saldo|tarjeta*|pago|pagos|pagar|factura*|transferencia*|reembolso*|contraseña*|clave|código*|verific*|" +
            "paquete*|envío*|entrega*|pedido*|cita|reserva*|responde|promo*|oferta*|descuento*|ganaste|ganado|ganador*|premio*|regalo*|clic|" +
            "enlace|suscrip*|vence*|vencimiento|seguro|impuesto*|dinero|euros|pesos|no gracias|gracias de antemano|gracias pero",
    )

    val RU = Lang(
        words = "",
        replies = mapOf(
            WHERE to listOf("Уже еду", "Почти на месте", "Немного опоздаю"),
            HOW to listOf("Всё хорошо, спасибо", "Нормально, а у тебя?"),
            TIME to listOf("Мне подходит", "Можно попозже?", "В это время не могу"),
            YES_NO to listOf("Да", "Нет", "Посмотрю и напишу"),
            OPEN to listOf("Посмотрю и напишу", "Пока не знаю", "Напишу позже"),
            SORRY to listOf("Ничего страшного", "Всё в порядке", "Не переживай"),
            THANKS to listOf("Пожалуйста", "Не за что", "Обращайся"),
            CONGRATS to listOf("Спасибо!", "Большое спасибо!"),
            WISHES to listOf("Спасибо, взаимно!", "Спасибо!"),
            COMING to listOf("Хорошо", "До встречи", "Не спеши"),
            MORNING to listOf("Доброе утро!", "Доброе утро, как дела?"),
            NIGHT to listOf("Спокойной ночи!", "Сладких снов"),
            HELLO to listOf("Привет!", "Привет, как дела?", "Здравствуйте!")),
        where = "ты где|где ты|вы где|где вы|когда будешь|когда приедешь|когда придёшь|во сколько будешь|скоро будешь|ты скоро|ты едешь|" +
            "ты в пути|далеко ещё|через сколько будешь|ты уже едешь",
        how = "как дела|как ты|как вы|как поживаешь|как жизнь|как сам|как сама|что нового|как настроение",
        skip = "почему|зачем|кто|кого|кому|с кем|чей|откуда|куда ты|что делаешь|что ты делаешь|чем занимаешься|тебя зовут|тебе лет|а ты|а вы|" +
            "что случилось|что с тобой|любишь меня|ты в порядке|всё в порядке|всё хорошо|серьёзно|живёшь|живёте|работаешь|учишься|" +
            "где ты был|где ты была|где вы были|как ты дума*|как вы дума*|как ты себя|как самочувствие|как ты доб*|как ты это",
        which = "что|когда|где|куда|какой|какая|какое|какие|какую|сколько|как", either = "или|либо",
        askAnywhere = "ли", ask = "можешь|сможешь|можно",
        single = "придёшь|приедешь|сможешь|можешь|едешь|идёшь|дома|готов|готова",
        propose = "давай|давайте|встретимся|увидимся|сможешь|можешь|удобно|свободен|свободна|свободны|пойдём|сходим|подойдёт|подходит|устроит",
        plan = "давай|давайте|встретимся",
        no = "не|нет|никогда|отмен*|до завтра",
        time = "завтра|сегодня|вечером|утром|понедельник|вторник|среду|четверг|пятницу|субботу|воскресенье|выходные|выходных|послезавтра|в обед",
        sorry = "извини|извините|прости|простите|прошу прощения|сорри|виноват|виновата",
        thanks = "спасибо|спс|пасиб|спасибки|благодарю",
        congrats = "поздравля*|с днём рождения|с др|с юбилеем|молодец",
        wishes = "с новым годом|с рождеством|с праздником|с наступающим|хорошего дня|хорошего вечера|хороших выходных|с 8 марта",
        coming = "еду|иду|в пути|скоро буду|буду через|подъезжаю|подхожу|выезжаю|выхожу|уже на месте|я на месте|опаздываю|задерживаюсь|" +
            "буду позже|я тут|я здесь|приехал|приехала",
        morning = "доброе утро|с добрым утром", night = "спокойной ночи|доброй ночи|сладких снов",
        hello = "привет|приветик|здравствуй|здравствуйте|добрый день|добрый вечер|салют",
        never = "умер|умерла|умерли|умира*|смерт*|погиб*|похорон*|скончал*|больниц*|скорую|скорая|реанимац*|авари*|дтп|полици*|пожар*|рак|" +
            "операци*|болезн*|болен|больна|болею|заболел*|болит|боль|врач*|доктор*|инфаркт*|инсульт*|кровь|крови|ранен*|самоубийств*|убил*|" +
            "убить|убий*|оруж*|нападен*|напал*|насили*|изнасил*|угрож*|угроз*|помоги*|помощь|спасите|соболезн*|царство небесное|" +
            "светлая память|беремен*|развод*|развел*|пропал*|украли|тюрьм*|ковид|страшно|экстренн*|срочно|взрыв*|112|103|102|" +
            "банк*|сбербанк*|счёт|счета|баланс*|карта|карты|карту|оплат*|платёж*|перевод*|перевел*|покупка|списан*|зачислен*|кредит*|долг*|" +
            "пароль|код|кода|подтвержд*|посылк*|доставк*|доставлен*|заказ*|отправлен*|бронь|бронирован*|отпис*|акци*|скидк*|выигра*|приз|" +
            "подарок|подарк*|перейдите|ссылк*|подписк*|страхов*|налог*|деньги|денег|руб|рублей|нет спасибо|спасибо не надо|не надо спасибо|" +
            "заранее спасибо|спасибо заранее",
    )

    val AR = Lang(
        words = "في على هل أنت أنا مع أن إلى هذا هذه عندك الله نعم لا يا ليش مش أنتم كنت سوف",
        replies = mapOf(
            WHERE to listOf("أنا في الطريق", "سأصل قريباً", "سأتأخر قليلاً"),
            HOW to listOf("بخير الحمد لله، وأنت؟", "بخير، شكراً"),
            TIME to listOf("يناسبني", "هل يمكن لاحقاً؟", "لا أستطيع في هذا الوقت"),
            YES_NO to listOf("نعم", "لا", "سأتأكد وأخبرك"),
            OPEN to listOf("سأتأكد وأخبرك", "لا أعرف بعد", "سأخبرك لاحقاً"),
            SORRY to listOf("لا مشكلة", "لا بأس", "ولا يهمك"),
            THANKS to listOf("عفواً", "على الرحب والسعة", "لا شكر على واجب"),
            CONGRATS to listOf("شكراً!", "شكراً جزيلاً!", "الله يبارك فيك"),
            WISHES to listOf("شكراً، ولك أيضاً!", "شكراً جزيلاً!"),
            COMING to listOf("حسناً", "أراك قريباً", "خذ وقتك"),
            MORNING to listOf("صباح النور!", "صباح النور، كيف حالك؟"),
            NIGHT to listOf("وأنت من أهل الخير", "ليلة سعيدة"),
            PEACE to listOf("وعليكم السلام", "وعليكم السلام، كيف حالك؟"),
            HELLO to listOf("أهلاً!", "أهلاً، كيف حالك؟")),
        where = "وينك|وينكم|أين أنت|أين أنتم|أنت وين|أنت فين|فينك|متى توصل|متى ستصل|متى تصل|متى تأتي|متى بتوصل|متى بتيجي|متى راح توصل|" +
            "امتى هتوصل|امتى هتيجي|هل أنت في الطريق|أنت بالطريق|قربت توصل",
        how = "كيف حالك|كيف الحال|كيفك|كيف حالكم|شلونك|شلونكم|أخبارك|شو أخبارك|كيف أخبارك|ازيك|عامل ايه|عاملة ايه|كيفكم",
        skip = "لماذا|ليش|ليه|لم لا|مين|من هو|من هي|من أنت|من معي|مع من|ماذا تفعل|شو بتعمل|وش تسوي|بتعمل ايه|أين تسكن|من أين|من وين|" +
            "ما اسمك|شو اسمك|كم عمرك|وأنت|ماذا حدث|شو صار|هل أنت بخير|أنت بخير|بتحبني|تحبني",
        which = "ماذا|متى|امتى|أين|وين|فين|كيف|كم|شو|ايش|وش|ايه|أي|قديش|بكم", whichFirst = "ما", either = "أو|أم|ولا",
        askAnywhere = "هل", single = "جاي|جاهز|جاهزة|موجود|موجودة|وصلت",
        propose = "نلتقي|نتقابل|نتلاقى|نشوفك|نجتمع|يناسبك|مناسب|فاضي|فاضية|متفرغ|ما رأيك|شو رأيك|ايش رأيك|ايه رأيك|رأيك|نطلع|نروح|" +
            "نتغدى|نتعشى|خلينا|تعال",
        plan = "خلينا|لنلتقي|دعنا نلتقي|ما رأيك",
        no = "لا|لن|لم|ليس|مش|مو|إلغاء",
        time = "غداً|غدا|بكرا|بكرة|اليوم|الليلة|مساء|الاثنين|الأحد|الثلاثاء|الأربعاء|الخميس|الجمعة|السبت|الساعة|الظهر|العصر|الأسبوع القادم",
        sorry = "آسف|آسفة|معذرة|أعتذر|سامحني|سامحيني|عذراً|المعذرة|حقك علي|متأسف|متأسفة",
        thanks = "شكراً|مشكور|مشكورة|تسلم|تسلمي|يسلمو|يعطيك العافية|جزاك الله خيراً|أشكرك|متشكر",
        congrats = "مبروك|ألف مبروك|مبارك|تهانينا|عيد ميلاد سعيد|أهنئك",
        wishes = "عيد مبارك|عيدكم مبارك|عيد سعيد|رمضان كريم|رمضان مبارك|جمعة مباركة|كل عام وأنتم بخير|كل عام وأنت بخير|كل سنة وأنت طيب|" +
            "سنة جديدة سعيدة|نهارك سعيد|يومك سعيد",
        coming = "في الطريق|بالطريق|قادم|قادمة|جاي|أنا جاي|وصلت|سأصل|راح أوصل|سأتأخر|رح أتأخر|هتأخر|طالع الآن",
        morning = "صباح الخير|صباح النور", night = "تصبح على خير|تصبحين على خير|تصبحون على خير|ليلة سعيدة",
        hello = "مرحبا|مرحباً|أهلا|أهلاً|أهلين|هلا|هاي|مساء الخير|هلو|يا هلا", peace = "السلام عليكم|سلام عليكم",
        never = "مات|ماتت|توفي|توفيت|وفاة|متوفى|موت|الموت|جنازة|الجنازة|عزاء|العزاء|تعازي*|البقاء لله|إنا لله|الله يرحم*|يرحمه|مستشفى|" +
            "المستشفى|بالمستشفى|طوارئ|الطوارئ|إسعاف|الإسعاف|حادث|الحادث|شرطة|الشرطة|حريق|الحريق|سرطان|السرطان|عملية|العملية|مريض|مريضة|" +
            "مرض|المرض|طبيب|الطبيب|دكتور|الدكتور|جلطة|دم|نزيف|جريح|مصاب|انتحار|انتحر|قتل|قتلوا|سلاح|هجوم|قصف|صاروخ|اغتصاب|عنف|تهديد|" +
            "ساعدني|ساعدوني|مساعدة|المساعدة|النجدة|الحقني|حامل|طلاق|مفقود|سرق|سرقوا|سجن|السجن|كورونا|ألم|وجع|خايف|خائف|عاجل|ضروري|سلامتك|زلزال|" +
            "بنك|البنك|مصرف*|حساب|حسابك|الحساب|رصيد|رصيدك|بطاقة|البطاقة|بطاقتك|دفع|الدفع|فاتورة|الفاتورة|تحويل|حوالة|مبلغ|فلوس|مال|دولار|" +
            "ريال|درهم|كلمة المرور|كلمة السر|رمز|الرمز|كود|الكود|تحقق|التحقق|تأكيد|شحنة|الشحنة|طرد|الطرد|توصيل|التوصيل|طلبك|الطلب|طلبية|" +
            "موعدك|حجز|الحجز|عرض|عروض|خصم|ربحت|فزت|جائزة|الجائزة|هدية|اضغط|الرابط|رابط|اشتراك*|ضريبة|تأمين|لا شكراً|شكراً مقدماً",
    )

    val FA = Lang(
        words = "تو ما شما این آن که با از به در را رو هست است نیست هم بله نه آره خوب الان برای باش ام خونه کار فردا امروز میای",
        replies = mapOf(
            WHERE to listOf("تو راهم", "نزدیکم", "کمی دیر می‌رسم"),
            HOW to listOf("خوبم، ممنون", "خوبم، تو چطوری؟"),
            TIME to listOf("برای من خوبه", "میشه دیرتر باشه؟", "اون موقع نمی‌تونم"),
            YES_NO to listOf("بله", "نه", "نگاه می‌کنم و خبر می‌دم"),
            OPEN to listOf("نگاه می‌کنم و خبر می‌دم", "هنوز نمی‌دونم", "بعداً می‌گم"),
            SORRY to listOf("اشکالی نداره", "مشکلی نیست", "نگران نباش"),
            THANKS to listOf("خواهش می‌کنم", "قابلی نداشت"),
            CONGRATS to listOf("ممنون!", "خیلی ممنون!"),
            WISHES to listOf("ممنون، همچنین!", "خیلی ممنون!"),
            COMING to listOf("باشه", "می‌بینمت", "عجله نکن"),
            MORNING to listOf("صبح بخیر!", "صبح بخیر، خوبی؟"),
            NIGHT to listOf("شب بخیر!", "خوب بخوابی"),
            HELLO to listOf("سلام!", "سلام، خوبی؟")),
        where = "کجایی|کجا هستی|کجایید|کجایین|کی میای|کی می‌آیی|کی می‌آی|کی میرسی|کی می‌رسی|تو راهی|راه افتادی|رسیدی|نزدیکی|کجا موندی",
        how = "خوبی|چطوری|حالت چطوره|حال شما چطوره|خوبین|چه خبر|چه خبرا|خوب هستید|خوب هستی|چطورید|حالت خوبه|چخبر",
        skip = "چرا|کیه|با کی|چه کسی|چیکار میکنی|چیکار می‌کنی|چه کار می‌کنی|کجا میری|کجا می‌ری|اهل کجایی|اسمت چیه|چند سالته|تو چی|شما چی|" +
            "تو چطور|چی شده|چی شد|دوستم داری|کجا زندگی",
        which = "چی|چه|کجا|کجاست|چطور|چجوری|چقدر|چند|چنده|کدوم|کدام|کی", either = "یا",
        askAnywhere = "آیا", single = "میای|میاین|هستی|خونه‌ای|آماده‌ای",
        propose = "موافقی|وقت داری|وقت دارید|خوبه|ببینیم|بریم|قرار بذاریم|میتونی|می‌تونی|نظرت چیه|چطوره|بیایم|بیام|اوکیه",
        plan = "نظرت چیه|چطوره|قرار بذاریم",
        no = "نه|نیست|نمیتونم|نمی‌تونم|نمیشه|نمی‌شه|نمیام|کنسل|لغو",
        time = "فردا|امروز|امشب|شنبه|یکشنبه|دوشنبه|سه‌شنبه|چهارشنبه|پنجشنبه|پنج‌شنبه|جمعه|ساعت|ظهر|عصر|پس‌فردا|آخر هفته",
        sorry = "ببخشید|ببخش|متأسفم|معذرت|معذرت می‌خوام|شرمنده|عذر می‌خوام|پوزش",
        thanks = "مرسی|ممنون|ممنونم|متشکرم|تشکر|سپاس|سپاسگزارم|دستت درد نکنه|دست شما درد نکنه|دمت گرم|خیلی ممنون|لطف کردی",
        congrats = "تبریک|مبارک|مبارکه|تولدت مبارک",
        wishes = "عید مبارک|عیدت مبارک|عیدتون مبارک|نوروز مبارک|سال نو مبارک|سال نو|روز خوبی داشته باشی|آخر هفته خوبی",
        coming = "تو راهم|در راهم|دارم میام|الان میام|رسیدم|میرسم|می‌رسم|راه افتادم|نزدیکم|دیر می‌کنم|اومدم",
        morning = "صبح بخیر|صبحت بخیر|صبح به خیر", night = "شب بخیر|شبت بخیر|شب به خیر|خوب بخوابی",
        hello = "سلام|درود|سلام علیکم|عصر بخیر|وقت بخیر|ظهر بخیر",
        never = "مرد|مرده|فوت|درگذشت*|مرگ|تسلیت|خاکسپاری|ختم|خدا بیامرز*|بیمارستان*|اورژانس|آمبولانس|تصادف*|پلیس|آتش|آتش‌سوزی|سرطان|عمل|" +
            "جراحی|مریض*|بیمار*|دکتر*|پزشک|سکته|خون|زخمی*|خودکشی|کشت|کشته|قتل|اسلحه|حمله|تجاوز|خشونت|تهدید*|کمک|کمکم|نجات|حامله|باردار|" +
            "طلاق|گم شده|گمشده|دزدید*|زندان|کرونا|درد دارم|درد می‌کنه|درد میکنه|می‌ترسم|میترسم|فوری|زلزله|جنگ|موشک|110|115|" +
            "بانک*|حساب|حسابت|موجودی|کارت|پرداخت*|واریز*|برداشت|قبض|فاکتور|انتقال|مبلغ|پول|تومان|تومن|ریال|رمز|کد|پسورد|تأیید|بسته|مرسوله|" +
            "ارسال|تحویل|سفارش*|نوبت|رزرو*|لغو11|تخفیف*|برنده|جایزه|هدیه|کلیک|لینک|اشتراک*|بیمه|مالیات|وام|نه مرسی|نه ممنون|پیشاپیش",
    )

    val ZH = Lang(
        words = "", spaces = false,
        replies = mapOf(
            WHERE to listOf("在路上了", "快到了", "我会晚一点到"),
            HOW to listOf("挺好的，你呢？", "还不错，谢谢"),
            TIME to listOf("可以", "能晚一点吗？", "那个时间我不行"),
            YES_NO to listOf("是的", "不", "我看看再告诉你"),
            OPEN to listOf("我看看再告诉你", "还不知道", "晚点告诉你"),
            SORRY to listOf("没关系", "没事", "别放在心上"),
            THANKS to listOf("不客气", "不用谢"),
            CONGRATS to listOf("谢谢！", "太感谢了！"),
            WISHES to listOf("谢谢，你也是！", "谢谢！"),
            COMING to listOf("好的", "一会儿见", "不着急"),
            MORNING to listOf("早上好！", "早！"),
            NIGHT to listOf("晚安！", "好梦"),
            HELLO to listOf("你好！", "你好，最近怎么样？")),
        where = "你在哪|到哪了|到哪儿了|什么时候到|几点到|多久到|你到了吗|快到了吗|出发了吗|在路上了吗|还有多久",
        how = "你好吗|最近怎么样|最近好吗|最近如何|过得怎么样|你怎么样|还好吗",
        skip = "为什么|为啥|谁|干嘛|干什么|做什么|在干|哪里人|去哪|住哪|住在哪|叫什么|多大了|你呢|怎么了|爱我|想我|真的吗|工作|什么意思|在吗|在不在",
        which = "什么|几点|几个|几号|哪|怎么|多少|多久|如何", either = "还是|或者",
        askAnywhere = "吗|是不是|有没有|能不能|可不可以|要不要|好不好|行不行|会不会|去不去|来不来|方不方便",
        propose = "见面|一起|怎么样|可以吗|行吗|方便吗|有空|有时间|好吗|好不好|吃饭|碰面",
        plan = "见面吧|一起吃饭吧|一起去吧|碰面吧|见吧",
        no = "不能|没空|没时间|取消|来不了|去不了|没办法",
        time = "明天|后天|今天|今晚|周一|周二|周三|周四|周五|周六|周日|周末|星期|下周|中午|下午|晚上",
        sorry = "对不起|抱歉|不好意思|请原谅|我的错", thanks = "谢谢|多谢|感谢|谢了|谢啦|辛苦了",
        congrats = "恭喜|祝贺|生日快乐",
        wishes = "新年快乐|新春快乐|春节快乐|过年好|圣诞快乐|节日快乐|中秋快乐|国庆快乐|元旦快乐|周末愉快|恭喜发财|新年好",
        coming = "在路上|马上到|快到了|我到了|出发了|马上来|分钟到|我来了|要迟到|会晚点|晚点到|堵车",
        morning = "早上好|早安", night = "晚安|好梦|早点睡|早点休息",
        hello = "你好|您好|嗨|哈喽|晚上好|下午好|中午好",
        never = "死|去世|过世|逝世|葬礼|追悼|节哀|医院|急诊|急救|救护车|救命|车祸|事故|警察|报警|着火|火灾|癌|手术|生病|病了|病情|住院|医生|看病|" +
            "心脏病|中风|血|受伤|自杀|杀|枪|袭击|强奸|暴力|威胁|帮帮我|救我|怀孕|离婚|失踪|被偷|被抢|坐牢|新冠|疼|痛|害怕|紧急|地震|110|119|120|" +
            "银行|账户|账号|余额|信用卡|支付|付款|转账|汇款|账单|发票|退款|钱|万元|美元|密码|验证码|动态码|校验码|快递|包裹|取件|派送|签收|订单|" +
            "物流|预约|预订|退订|优惠|折扣|活动|中奖|奖品|礼品|点击|链接|订阅|到期|保险|贷款|税|不用了谢谢|不用谢谢|提前谢谢",
    )
}
