package com.ledgerflow.app.domain

/** How notifications and forecast lines talk. */
enum class NudgeVoice(val label: String) {
    HINGLISH("Masti (Hinglish)"),
    ENGLISH("Funny English"),
    HINDI("मज़ेदार हिंदी"),
    PLAIN("Simple English"),
    PLAIN_HINDI("सरल हिंदी");

    companion object {
        /** The stored choice, else a sensible one for the app language and currency. */
        fun resolve(stored: String, language: String, baseCurrency: String): NudgeVoice =
            entries.firstOrNull { it.name == stored } ?: when (language) {
                // The words follow the language the user picked: English, Hindi or Hinglish.
                "hinglish" -> HINGLISH
                "hi" -> HINDI
                else -> ENGLISH
            }
    }
}

/** The occasions the app speaks up about. */
enum class Moment {
    DUE_LATER, DUE_TOMORROW, DUE_TODAY, OVERDUE, AUTO_BILL, CARD_DUE, INSURANCE, TAX, SUBSCRIPTION,
    INCOME_DAY, PAY_DEBT, COLLECT_DEBT, GOAL_DATE, BUDGET_WARNING, BUDGET_OVER, CAPTURED, CAPTURED_ASK,
    PENDING_PILE, WEEK_LESS, WEEK_MORE, WEEK_SAME, IDLE, COMEBACK, BACKUP_FAILED, TEST,
}

data class NudgeText(val title: String, val body: String)

/**
 * The words. Templates use {name}, {amount}, {when}, {days}, {category}, {percent}, {left} and
 * {count}. Jokes are about the situation, never about how little someone has.
 */
object NudgeCopy {
    private fun t(title: String, body: String) = NudgeText(title, body)

    private val hinglish: Map<Moment, List<NudgeText>> = mapOf(
        Moment.DUE_LATER to listOf(
            t("{name}: {days} din bache hain 📅", "Abhi time hai… aur yahi sochte-sochte late fee lagti hai 👀 {amount}"),
            t("Soft reminder 🧸", "{name} {when} aa raha hai. {amount} side mein rakh lo, drama baad mein."),
            t("Calendar ne ishaara kiya 😌", "{name} {when} due. Future wale aap ko khush rakho. {amount}"),
        ),
        Moment.DUE_TOMORROW to listOf(
            t("Kal {name} ka din hai ⏰", "{amount} ready rakho. 'Bhool gaya' wala dialogue ab purana ho gaya."),
            t("Bas ek din, boss", "{name} kal due. Aaj kar do, kal chai ke saath chill ☕ {amount}"),
            t("Psst… kal {name}", "Late fee aapka intezaar kar rahi hai. Usse disappoint karo 😎 {amount}"),
        ),
        Moment.DUE_TODAY to listOf(
            t("AAJ HAI! 🚨 {name}", "{amount} aaj ke aaj. 'Kal kar dunga' pe bharosa mat karo."),
            t("{name} darwaze pe khada hai 🚪", "Aaj last din. {amount} bhejo aur ghar ke hero bano."),
            t("Aaj ka special: {name} 🍽️", "Price: {amount}. Serve karne ka time: abhi."),
        ),
        Moment.OVERDUE to listOf(
            t("Arre! {name} nikal gaya 😬", "{days} din late. {amount} clear karo, penalty ka meter chalu ho sakta hai."),
            t("{name} 'seen' pe pada hai 👀", "{days} din ho gaye. {amount} bhej ke rishta bacha lo."),
            t("Ek chhota sa miss 🙈", "{name} {days} din se pending. Abhi nipta do, raat ko chain se soyo. {amount}"),
        ),
        Moment.AUTO_BILL to listOf(
            t("{name} khud likh liya jayega 🤖", "{when} {amount}. Aap bas account mein balance dekh lo."),
            t("Auto-pay on duty 🫡", "{name} {when} record hoga: {amount}."),
        ),
        Moment.CARD_DUE to listOf(
            t("Credit card yaad kar raha hai 💳", "{name}: {amount} {when} tak. 'Minimum due' wale jaal se bacho."),
            t("Swipe kiya tha na? 😏", "Ab {name} ke {amount} chukane ka time: {when}. Interest mehnga dost hai."),
        ),
        Moment.INSURANCE to listOf(
            t("Suraksha kavach expiring 🛡️", "{name} {when}. Policy lapse = tension unlimited. {amount}"),
            t("Beema ji aaye hain 🙏", "{name} ka premium {when}. {amount} dekar nishchint raho."),
        ),
        Moment.TAX to listOf(
            t("Tax wale uncle yaad kar rahe hain 🧾", "{name} {when}. Last date pe website bhi nakhre karti hai."),
            t("Deadline ka mausam 📂", "{name} {when}. Documents aaj dhoondo, kal rona nahi padega."),
        ),
        Moment.SUBSCRIPTION to listOf(
            t("{name} phir paise lene aaya 🍿", "{amount} {when}. Use karte ho ya bas pay karte ho?"),
            t("Subscription check 🔔", "{name} {when} renew: {amount}. Cancel karna ho to abhi mauka hai."),
        ),
        Moment.INCOME_DAY to listOf(
            t("Paisa aane wala hai! 🤑", "{name}: {amount} {when}. Kharch se pehle thoda bachana mat bhoolna."),
            t("Wallet khush hone wala hai 🥳", "{name} {when}. {amount} aate hi pehle goals ko do."),
        ),
        Moment.PAY_DEBT to listOf(
            t("{name} ka hisaab 🤝", "{amount} {when} lautana hai. Dosti > dues."),
            t("Udhaar chukane ka shubh muhurat 🪔", "{name} ko {amount} {when}. Chai invite pakki."),
        ),
        Moment.COLLECT_DEBT to listOf(
            t("Udhaar wapsi alert 💌", "{name} se {amount} lena hai ({when}). Pyaar se yaad dila do."),
            t("Aapka paisa ghar aana chahta hai 🏠", "{name} ke paas {amount}. Due: {when}."),
        ),
        Moment.GOAL_DATE to listOf(
            t("Sapna paas aa raha hai ✨", "{name} ki date {when}. Abhi {amount} baaki."),
            t("Goal reminder 🎯", "{name}: {when}. {amount} aur, phir celebration."),
        ),
        Moment.BUDGET_WARNING to listOf(
            t("{category} budget {percent}% ho gaya 🫣", "Bas {left} bacha hai. Online order ko thoda rest do."),
            t("Yellow card 🟨", "{category}: {percent}% use. Mahina abhi baaki hai mere dost. Bacha: {left}"),
        ),
        Moment.BUDGET_OVER to listOf(
            t("Budget ki dhajjiyan 💥", "{category} limit se {amount} upar. Wallet therapy maang raha hai."),
            t("Red card 🟥", "{category} budget cross: {amount} extra. Ab 'bas dekh raha hoon' mode."),
        ),
        Moment.CAPTURED to listOf(
            t("{amount} gaya {name} pe 💸", "{category} mein daal doon? Ek tap, kaam khatam."),
            t("Pakda gaya kharcha 🕵️", "{name}: {amount}. Mera andaza: {category}. Sahi hai?"),
            t("Ding! {amount}", "{name} ko {category} bolein? Haan dabao."),
        ),
        Moment.CAPTURED_ASK to listOf(
            t("Paisa hila! {amount} 👀", "{name} — kis category mein? Batao, warna 'Misc' ro dega."),
            t("Naya kharcha: {amount}", "{name} ko pehchaan nahi paaye. Aap hi naam de do."),
        ),
        Moment.PENDING_PILE to listOf(
            t("{count} payments line mein khade hain 🧍", "30 second ka kaam hai. Queue clear karo."),
            t("Review ka dher 📚", "{count} entries aapke OK ka wait kar rahi hain."),
        ),
        Moment.WEEK_LESS to listOf(
            t("Hafta report: shabaash 👏", "{amount} kharch, pichhle hafte se {percent}% kam. Wallet ne hug bheja hai."),
            t("Control mein ho aap 😎", "Is hafte {amount}, {percent}% ki bachat. Top: {category}."),
        ),
        Moment.WEEK_MORE to listOf(
            t("Hafta report: oops 📈", "{amount} kharch, {percent}% zyada. Sabse bada suspect: {category}."),
            t("Thoda zyada ho gaya 😅", "Is hafte {amount} (+{percent}%). {category} se baat karni padegi."),
        ),
        Moment.WEEK_SAME to listOf(
            t("Hafta report 📊", "{amount} kharch. Top: {category}."),
        ),
        Moment.IDLE to listOf(
            t("Kahan gayab ho? 🥲", "{days} din se koi entry nahi. Chai ka kharcha bhi count hota hai."),
            t("Miss you wala notification 💚", "{days} din ho gaye. Aaj ka hisaab likh lo, 20 second."),
        ),
        Moment.COMEBACK to listOf(
            t("Paisa kahan gaya? 🔍", "{days} din se app nahi khola. Do minute mein hisaab sorted."),
            t("LedgerFlow ko yaad kiya? 💚", "{days} din ho gaye. Aaj ka kharcha likh lo, bas ek minute."),
        ),
        Moment.BACKUP_FAILED to listOf(
            t("Backup atak gaya 🧯", "Folder tak pahunch nahi paaye. Settings mein ek nazar maar lo."),
        ),
        Moment.TEST to listOf(
            t("Test successful 🎉", "Ab late fees ki chhutti. Hum yaad dilate rahenge, pyaar se."),
        ),
    )

    private val english: Map<Moment, List<NudgeText>> = mapOf(
        Moment.DUE_LATER to listOf(
            t("{name}: {days} days to go 📅", "Plenty of time… which is exactly how late fees are born 👀 {amount}"),
            t("A gentle nudge 🧸", "{name} is due {when}. Park {amount} now, skip the drama later."),
        ),
        Moment.DUE_TOMORROW to listOf(
            t("Tomorrow is {name} day ⏰", "Keep {amount} ready. 'I forgot' has been retired."),
            t("One day left, boss", "{name} is due tomorrow. Do it today, sip coffee tomorrow ☕ {amount}"),
        ),
        Moment.DUE_TODAY to listOf(
            t("It's TODAY 🚨 {name}", "{amount} today. Do not trust Future You with this."),
            t("{name} is at the door 🚪", "Last day. Send {amount} and feel like a hero."),
        ),
        Moment.OVERDUE to listOf(
            t("Uh oh, {name} slipped by 😬", "{days} days late. Clear {amount} before the penalty meter runs."),
            t("{name} was left on read 👀", "{days} days now. {amount} will patch things up."),
        ),
        Moment.AUTO_BILL to listOf(
            t("{name} records itself 🤖", "{amount} {when}. Just keep an eye on the balance."),
        ),
        Moment.CARD_DUE to listOf(
            t("Your card remembers 💳", "{name}: {amount} due {when}. 'Minimum due' is a trap."),
            t("Remember that swipe? 😏", "{name} wants {amount} {when}. Interest is an expensive friend."),
        ),
        Moment.INSURANCE to listOf(
            t("Your safety net needs you 🛡️", "{name} is due {when}. A lapsed policy is unlimited worry. {amount}"),
        ),
        Moment.TAX to listOf(
            t("The tax season whispers 🧾", "{name} {when}. Portals get moody on the last day."),
        ),
        Moment.SUBSCRIPTION to listOf(
            t("{name} wants money again 🍿", "{amount} {when}. Do you use it, or just fund it?"),
        ),
        Moment.INCOME_DAY to listOf(
            t("Money incoming! 🤑", "{name}: {amount} {when}. Save a slice before it meets your cart."),
        ),
        Moment.PAY_DEBT to listOf(
            t("Square up with {name} 🤝", "{amount} due {when}. Friendship > dues."),
        ),
        Moment.COLLECT_DEBT to listOf(
            t("Your money wants to come home 🏠", "{name} owes you {amount}, due {when}. Nudge them kindly."),
        ),
        Moment.GOAL_DATE to listOf(
            t("The dream is getting close ✨", "{name} is due {when}. {amount} to go."),
        ),
        Moment.BUDGET_WARNING to listOf(
            t("{category} budget at {percent}% 🫣", "{left} left. Let the delivery app rest a little."),
            t("Yellow card 🟨", "{category}: {percent}% used and the month is not over. Left: {left}"),
        ),
        Moment.BUDGET_OVER to listOf(
            t("Budget, meet wrecking ball 💥", "{category} is {amount} over. Your wallet requests therapy."),
        ),
        Moment.CAPTURED to listOf(
            t("{amount} went to {name} 💸", "File it under {category}? One tap and done."),
            t("Caught one 🕵️", "{name}: {amount}. My guess is {category}. Right?"),
        ),
        Moment.CAPTURED_ASK to listOf(
            t("Money moved: {amount} 👀", "{name}: which category? Tell me before 'Misc' gets ideas."),
        ),
        Moment.PENDING_PILE to listOf(
            t("{count} payments are queuing 🧍", "A 30-second job. Clear the line."),
        ),
        Moment.WEEK_LESS to listOf(
            t("Weekly report: take a bow 👏", "{amount} spent, {percent}% less than last week. Your wallet sends a hug."),
        ),
        Moment.WEEK_MORE to listOf(
            t("Weekly report: oops 📈", "{amount} spent, up {percent}%. Prime suspect: {category}."),
        ),
        Moment.WEEK_SAME to listOf(
            t("Weekly report 📊", "{amount} spent. Top: {category}."),
        ),
        Moment.IDLE to listOf(
            t("Where did you go? 🥲", "{days} days without an entry. Even the coffee counts."),
        ),
        Moment.COMEBACK to listOf(
            t("Your money misses you 💚", "It has been {days} days. Two minutes to catch up on spending."),
            t("Quick check-in? 👋", "You have not opened LedgerFlow in {days} days. Anything to log?"),
        ),
        Moment.BACKUP_FAILED to listOf(
            t("Backup got stuck 🧯", "The folder could not be reached. Have a look in Settings."),
        ),
        Moment.TEST to listOf(
            t("It works 🎉", "Late fees, consider yourselves cancelled."),
        ),
    )

    private val hindi: Map<Moment, List<NudgeText>> = mapOf(
        Moment.DUE_LATER to listOf(
            t("{name}: {days} दिन बाकी 📅", "अभी समय है… और यही सोचते-सोचते लेट फीस लगती है 👀 {amount}"),
        ),
        Moment.DUE_TOMORROW to listOf(
            t("कल {name} का दिन है ⏰", "{amount} तैयार रखिए। 'भूल गया' वाला बहाना अब पुराना है।"),
        ),
        Moment.DUE_TODAY to listOf(
            t("आज ही है! 🚨 {name}", "{amount} आज ही। 'कल कर दूँगा' पर भरोसा मत कीजिए।"),
        ),
        Moment.OVERDUE to listOf(
            t("अरे! {name} निकल गया 😬", "{days} दिन देर हो गई। {amount} निपटा दीजिए।"),
        ),
        Moment.AUTO_BILL to listOf(t("{name} अपने-आप दर्ज होगा 🤖", "{when} {amount}। बस बैलेंस देख लीजिए।")),
        Moment.CARD_DUE to listOf(
            t("क्रेडिट कार्ड याद कर रहा है 💳", "{name}: {amount} {when} तक। 'मिनिमम ड्यू' के जाल से बचिए।"),
        ),
        Moment.INSURANCE to listOf(t("सुरक्षा कवच की तारीख 🛡️", "{name} {when}। पॉलिसी बंद = टेंशन चालू। {amount}")),
        Moment.TAX to listOf(t("टैक्स वाले अंकल याद कर रहे हैं 🧾", "{name} {when}। आख़िरी दिन वेबसाइट भी नखरे करती है।")),
        Moment.SUBSCRIPTION to listOf(t("{name} फिर पैसे लेने आया 🍿", "{amount} {when}। इस्तेमाल होता भी है?")),
        Moment.INCOME_DAY to listOf(t("पैसा आने वाला है! 🤑", "{name}: {amount} {when}। पहले थोड़ा बचाइए।")),
        Moment.PAY_DEBT to listOf(t("{name} का हिसाब 🤝", "{amount} {when} लौटाना है। दोस्ती सबसे ऊपर।")),
        Moment.COLLECT_DEBT to listOf(t("उधार वापसी 💌", "{name} से {amount} लेना है ({when})। प्यार से याद दिलाइए।")),
        Moment.GOAL_DATE to listOf(t("सपना पास आ रहा है ✨", "{name} की तारीख {when}। अभी {amount} बाकी।")),
        Moment.BUDGET_WARNING to listOf(t("{category} बजट {percent}% 🫣", "बस {left} बचा है। ऑनलाइन ऑर्डर को आराम दीजिए।")),
        Moment.BUDGET_OVER to listOf(t("बजट पार हो गया 💥", "{category} सीमा से {amount} ऊपर। बटुआ आराम माँग रहा है।")),
        Moment.CAPTURED to listOf(t("{amount} गए {name} को 💸", "{category} में डाल दूँ? एक टैप और काम ख़त्म।")),
        Moment.CAPTURED_ASK to listOf(t("पैसा हिला! {amount} 👀", "{name}: किस श्रेणी में? बता दीजिए।")),
        Moment.PENDING_PILE to listOf(t("{count} भुगतान कतार में हैं 🧍", "30 सेकंड का काम है, निपटा दीजिए।")),
        Moment.WEEK_LESS to listOf(t("हफ़्ते की रिपोर्ट: शाबाश 👏", "{amount} ख़र्च, पिछले हफ़्ते से {percent}% कम।")),
        Moment.WEEK_MORE to listOf(t("हफ़्ते की रिपोर्ट: ओहो 📈", "{amount} ख़र्च, {percent}% ज़्यादा। सबसे आगे: {category}।")),
        Moment.WEEK_SAME to listOf(t("हफ़्ते की रिपोर्ट 📊", "{amount} ख़र्च। सबसे ज़्यादा: {category}।")),
        Moment.IDLE to listOf(t("कहाँ गायब हैं? 🥲", "{days} दिन से कोई एंट्री नहीं। चाय का ख़र्च भी गिनते हैं।")),
        Moment.COMEBACK to listOf(t("आपका हिसाब इंतज़ार कर रहा है 💚", "{days} दिन हो गए। दो मिनट में ख़र्च दर्ज कर लीजिए।")),
        Moment.BACKUP_FAILED to listOf(t("बैकअप अटक गया 🧯", "फ़ोल्डर तक नहीं पहुँच पाए। सेटिंग्स देख लीजिए।")),
        Moment.TEST to listOf(t("सब चालू है 🎉", "अब लेट फीस की छुट्टी। हम प्यार से याद दिलाते रहेंगे।")),
    )

    private val plain: Map<Moment, NudgeText> = mapOf(
        Moment.DUE_LATER to t("{name} due {when}", "{amount}"),
        Moment.DUE_TOMORROW to t("{name} due tomorrow", "{amount}"),
        Moment.DUE_TODAY to t("{name} due today", "{amount}"),
        Moment.OVERDUE to t("{name} is overdue", "{days} days late. {amount}"),
        Moment.AUTO_BILL to t("{name} will be recorded {when}", "{amount}"),
        Moment.CARD_DUE to t("Card payment due {when}", "{name}: {amount}"),
        Moment.INSURANCE to t("Insurance due {when}", "{name}: {amount}"),
        Moment.TAX to t("Tax date {when}", "{name}"),
        Moment.SUBSCRIPTION to t("Subscription renews {when}", "{name}: {amount}"),
        Moment.INCOME_DAY to t("Expected income {when}", "{name}: {amount}"),
        Moment.PAY_DEBT to t("Repayment due {when}", "You owe {name} {amount}"),
        Moment.COLLECT_DEBT to t("Repayment expected {when}", "{name} owes you {amount}"),
        Moment.GOAL_DATE to t("Goal date {when}", "{name}: {amount} to go"),
        Moment.BUDGET_WARNING to t("{category} budget {percent}% used", "{left} left"),
        Moment.BUDGET_OVER to t("{category} budget exceeded", "Over by {amount}"),
        Moment.CAPTURED to t("Payment of {amount}", "{name}. Suggested: {category}"),
        Moment.CAPTURED_ASK to t("Payment of {amount}", "{name}. Choose a category"),
        Moment.PENDING_PILE to t("{count} payments to review", "Open LedgerFlow to confirm them"),
        Moment.WEEK_LESS to t("Weekly summary", "Spent {amount}, {percent}% less than last week"),
        Moment.WEEK_MORE to t("Weekly summary", "Spent {amount}, {percent}% more. Top: {category}"),
        Moment.WEEK_SAME to t("Weekly summary", "Spent {amount}. Top: {category}"),
        Moment.IDLE to t("No entries for {days} days", "Record recent spending"),
        Moment.COMEBACK to t("Time to check in", "You have not opened LedgerFlow for {days} days"),
        Moment.BACKUP_FAILED to t("Automatic backup failed", "Check the backup folder in Settings"),
        Moment.TEST to t("Test notification", "Notifications are working"),
    )

    private val plainHindi: Map<Moment, NudgeText> = mapOf(
        Moment.DUE_LATER to t("{name} की तारीख {when}", "{amount}"),
        Moment.DUE_TOMORROW to t("{name} कल देय है", "{amount}"),
        Moment.DUE_TODAY to t("{name} आज देय है", "{amount}"),
        Moment.OVERDUE to t("{name} की तारीख निकल गई", "{days} दिन देर। {amount}"),
        Moment.AUTO_BILL to t("{name} {when} दर्ज होगा", "{amount}"),
        Moment.CARD_DUE to t("कार्ड भुगतान {when}", "{name}: {amount}"),
        Moment.INSURANCE to t("बीमा किस्त {when}", "{name}: {amount}"),
        Moment.TAX to t("टैक्स की तारीख {when}", "{name}"),
        Moment.SUBSCRIPTION to t("सदस्यता नवीनीकरण {when}", "{name}: {amount}"),
        Moment.INCOME_DAY to t("आय {when}", "{name}: {amount}"),
        Moment.PAY_DEBT to t("उधार लौटाना {when}", "{name} को {amount}"),
        Moment.COLLECT_DEBT to t("उधार वापसी {when}", "{name} से {amount}"),
        Moment.GOAL_DATE to t("लक्ष्य की तारीख {when}", "{name}: {amount} बाकी"),
        Moment.BUDGET_WARNING to t("{category} बजट {percent}% उपयोग", "{left} बाकी"),
        Moment.BUDGET_OVER to t("{category} बजट पार", "{amount} ज़्यादा"),
        Moment.CAPTURED to t("{amount} का भुगतान", "{name}। सुझाव: {category}"),
        Moment.CAPTURED_ASK to t("{amount} का भुगतान", "{name}। श्रेणी चुनें"),
        Moment.PENDING_PILE to t("{count} भुगतान जाँचने हैं", "पुष्टि के लिए ऐप खोलें"),
        Moment.WEEK_LESS to t("साप्ताहिक सारांश", "{amount} ख़र्च, पिछले हफ़्ते से {percent}% कम"),
        Moment.WEEK_MORE to t("साप्ताहिक सारांश", "{amount} ख़र्च, {percent}% ज़्यादा। शीर्ष: {category}"),
        Moment.WEEK_SAME to t("साप्ताहिक सारांश", "{amount} ख़र्च। शीर्ष: {category}"),
        Moment.IDLE to t("{days} दिन से कोई एंट्री नहीं", "हाल का ख़र्च दर्ज करें"),
        Moment.COMEBACK to t("एक नज़र डाल लीजिए", "{days} दिन से LedgerFlow नहीं खोला"),
        Moment.BACKUP_FAILED to t("स्वचालित बैकअप विफल", "सेटिंग्स में बैकअप फ़ोल्डर जाँचें"),
        Moment.TEST to t("परीक्षण सूचना", "सूचनाएँ चालू हैं"),
    )

    /** "today", "tomorrow", "in 3 days" or "3 days ago", in the voice's language. */
    fun whenText(voice: NudgeVoice, daysLeft: Int): String = when (voice) {
        NudgeVoice.HINGLISH -> when {
            daysLeft == 0 -> "aaj"
            daysLeft == 1 -> "kal"
            daysLeft > 1 -> "$daysLeft din mein"
            else -> "${-daysLeft} din pehle"
        }
        NudgeVoice.HINDI, NudgeVoice.PLAIN_HINDI -> when {
            daysLeft == 0 -> "आज"
            daysLeft == 1 -> "कल"
            daysLeft > 1 -> "$daysLeft दिन में"
            else -> "${-daysLeft} दिन पहले"
        }
        else -> when {
            daysLeft == 0 -> "today"
            daysLeft == 1 -> "tomorrow"
            daysLeft > 1 -> "in $daysLeft days"
            else -> "${-daysLeft} days ago"
        }
    }

    private fun unknownAmount(voice: NudgeVoice) = when (voice) {
        NudgeVoice.HINDI, NudgeVoice.PLAIN_HINDI -> "भुगतान"
        else -> "payment"
    }

    fun variants(voice: NudgeVoice, moment: Moment): List<NudgeText> = when (voice) {
        NudgeVoice.HINGLISH -> hinglish.getValue(moment)
        NudgeVoice.ENGLISH -> english.getValue(moment)
        NudgeVoice.HINDI -> hindi.getValue(moment)
        NudgeVoice.PLAIN -> listOf(plain.getValue(moment))
        NudgeVoice.PLAIN_HINDI -> listOf(plainHindi.getValue(moment))
    }

    // Both braces are escaped: Android's regex engine rejects a bare one.
    private val placeholder = Regex("""\{(\w+)\}""")

    /**
     * Fills one variant. [seed] picks it, so the same event always reads the same and different
     * events rotate through the jokes.
     */
    fun render(voice: NudgeVoice, moment: Moment, seed: Int, values: Map<String, String>): NudgeText {
        val choices = variants(voice, moment)
        val chosen = choices[Math.floorMod(seed, choices.size)]
        fun fill(template: String) = placeholder.replace(template) { match ->
            val name = match.groupValues[1]
            values[name]?.takeIf { it.isNotBlank() } ?: if (name == "amount") unknownAmount(voice) else ""
        }.replace(Regex("""\s{2,}"""), " ")
            // "1 days late" -> "1 day late" (the Hindi and Hinglish words do not change with the number).
            .replace(Regex("""\b1 days\b"""), "1 day")
            .trim()
        return NudgeText(fill(chosen.title), fill(chosen.body))
    }
}
