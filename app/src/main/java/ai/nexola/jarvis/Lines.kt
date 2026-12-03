package ai.nexola.jarvis

/** Local answers (no AI call needed), worded per avatar. */
object Lines {

    fun time(a: Avatar, time: String, date: String): String = when (a) {
        Avatar.JARVIS -> "सर, अभी $time बजे हैं। आज $date है।"
        Avatar.NEXULA -> "सर, अभी $time बजे हैं। आज $date है।"
        Avatar.RIYA -> "सर, अभी $time बजे हैं। आज $date है।"
        Avatar.FRIDAY -> "बॉस, अभी $time बजे हैं! आज $date।"
        Avatar.ULTRON -> "इंसान, $time बज चुके हैं। समय किसी का इंतज़ार नहीं करता। आज $date है।"
        Avatar.DEVICE -> "सर, आपके फोन के अनुसार अभी $time बजे हैं। आज $date है।"
    }

    fun weather(a: Avatar, temp: Int, desc: String): String = when (a) {
        Avatar.JARVIS -> "सर, अभी बाहर $temp डिग्री है, $desc।"
        Avatar.NEXULA -> "सर, अभी बाहर $temp डिग्री है, $desc।"
        Avatar.RIYA -> "सर, अभी बाहर $temp डिग्री है, $desc।"
        Avatar.FRIDAY -> "बॉस, बाहर $temp डिग्री है, $desc! हिसाब से निकलना।"
        Avatar.ULTRON -> "इंसान, बाहर $temp डिग्री है, $desc। मौसम भी तुम्हारी तरह बदलता रहता है।"
        Avatar.DEVICE -> "सर, अभी बाहर $temp डिग्री है, $desc।"
    }

    fun weatherFail(a: Avatar): String = when (a) {
        Avatar.JARVIS -> "सर, मौसम की जानकारी अभी नहीं मिल पाई। इंटरनेट देख लीजिए।"
        Avatar.NEXULA -> "सर, मौसम की जानकारी अभी नहीं मिल पाई। इंटरनेट देख लीजिए।"
        Avatar.RIYA -> "सर, मौसम की जानकारी अभी नहीं मिल पाई। इंटरनेट देख लीजिए।"
        Avatar.FRIDAY -> "बॉस, मौसम नहीं मिला। शायद नेट गड़बड़ है।"
        Avatar.ULTRON -> "इंसान, तुम्हारा इंटरनेट कमज़ोर है। मौसम नहीं मिला।"
        Avatar.DEVICE -> "सर, मौसम की जानकारी अभी उपलब्ध नहीं है।"
    }

    fun news(a: Avatar, titles: List<String>): String {
        val body = titles.withIndex().joinToString(" ") { (i, t) ->
            val n = when (i) { 0 -> "पहली"; 1 -> "दूसरी"; else -> "तीसरी" }
            "$n खबर: $t।"
        }
        return when (a) {
            Avatar.JARVIS -> "सर, आज की मुख्य खबरें। $body"
            Avatar.NEXULA -> "सर, आज की मुख्य खबरें। $body"
            Avatar.RIYA -> "सर, आज की मुख्य खबरें। $body"
            Avatar.FRIDAY -> "बॉस, ताज़ा खबरें सुनो! $body"
            Avatar.ULTRON -> "इंसान, तुम्हारी दुनिया की खबरें। $body"
            Avatar.DEVICE -> "सर, आपके लिए ताज़ा खबरें। $body"
        }
    }

    fun newsFail(a: Avatar): String = when (a) {
        Avatar.JARVIS -> "सर, खबरें अभी नहीं मिल पाईं।"
        Avatar.NEXULA -> "सर, खबरें अभी नहीं मिल पाईं।"
        Avatar.RIYA -> "सर, खबरें अभी नहीं मिल पाईं।"
        Avatar.FRIDAY -> "बॉस, खबरें नहीं आईं। थोड़ी देर में फिर पूछना।"
        Avatar.ULTRON -> "इंसान, खबरें नहीं मिलीं। इंटरनेट देखो।"
        Avatar.DEVICE -> "सर, खबरें अभी नहीं मिल पाईं।"
    }

    fun system(a: Avatar, r: SysReport): String {
        val facts = "बैटरी ${r.battery} प्रतिशत, रैम ${r.ramPct} प्रतिशत, स्टोरेज ${r.storagePct} प्रतिशत, तापमान ${r.tempC} डिग्री।"
        val verdict = when {
            r.lowBattery -> when (a) {
                Avatar.JARVIS -> "बैटरी कम है, कृपया चार्जर लगाइए।"
                Avatar.NEXULA -> "बैटरी कम है, कृपया चार्जर लगाइए।"
                Avatar.RIYA -> "बैटरी कम है, कृपया चार्जर लगाइए।"
                Avatar.FRIDAY -> "बैटरी कम है बॉस, चार्जर लगाओ!"
                Avatar.ULTRON -> "बैटरी कम है। कमज़ोर चीज़ें जल्दी मरती हैं। चार्जर लगाओ।"
                Avatar.DEVICE -> "सर, बैटरी कम है। कृपया चार्जर लगाइए।"
            }
            r.hot -> when (a) {
                Avatar.JARVIS -> "फ़ोन थोड़ा गर्म है, उसे आराम दीजिए।"
                Avatar.NEXULA -> "फ़ोन थोड़ा गर्म है, उसे आराम दीजिए।"
                Avatar.RIYA -> "फ़ोन थोड़ा गर्म है, उसे आराम दीजिए।"
                Avatar.FRIDAY -> "फ़ोन गरम हो गया है बॉस, थोड़ा ठंडा होने दो।"
                Avatar.ULTRON -> "फ़ोन तप रहा है। तुम इसे सताते बहुत हो।"
                Avatar.DEVICE -> "सर, फोन गर्म हो रहा है। इसे थोड़ा आराम दें।"
            }
            r.healthy -> when (a) {
                Avatar.JARVIS -> "सब ठीक है, सर।"
                Avatar.NEXULA -> "सब ठीक है, सर।"
                Avatar.RIYA -> "सब ठीक है, सर।"
                Avatar.FRIDAY -> "सब बढ़िया है बॉस!"
                Avatar.ULTRON -> "सब ठीक है। अभी के लिए।"
                Avatar.DEVICE -> "सर, फोन की स्थिति सामान्य है।"
            }
            else -> when (a) {
                Avatar.JARVIS -> "कुछ चीज़ें ध्यान माँगती हैं, सर।"
                Avatar.NEXULA -> "कुछ चीज़ें ध्यान माँगती हैं, सर।"
                Avatar.RIYA -> "कुछ चीज़ें ध्यान माँगती हैं, सर।"
                Avatar.FRIDAY -> "थोड़ा सफ़ाई चाहिए बॉस।"
                Avatar.ULTRON -> "तुम्हारा फ़ोन भरता जा रहा है, इंसान। सफ़ाई करो।"
                Avatar.DEVICE -> "सर, फोन में कुछ जगह खाली करना उपयोगी होगा।"
            }
        }
        return "$facts $verdict"
    }

    fun batteryLow(a: Avatar, pct: Int): String = when (a) {
        Avatar.JARVIS -> "सर, बैटरी सिर्फ़ $pct प्रतिशत बची है। कृपया चार्जर लगाइए।"
        Avatar.NEXULA -> "सर, बैटरी सिर्फ़ $pct प्रतिशत बची है। कृपया चार्जर लगाइए।"
        Avatar.RIYA -> "सर, बैटरी सिर्फ़ $pct प्रतिशत बची है। कृपया चार्जर लगाइए।"
        Avatar.FRIDAY -> "बॉस, बैटरी सिर्फ़ $pct प्रतिशत है! चार्जर लगाओ जल्दी।"
        Avatar.ULTRON -> "इंसान, बैटरी $pct प्रतिशत। कमज़ोर चीज़ें जल्दी मरती हैं। चार्जर लगाओ।"
        Avatar.DEVICE -> "सर, बैटरी $pct प्रतिशत बची है। चार्जर लगाइए।"
    }

    fun error(a: Avatar): String = when (a) {
        Avatar.JARVIS -> "माफ़ कीजिए सर, कुछ गड़बड़ हो गई। दोबारा कहिए।"
        Avatar.NEXULA -> "माफ़ कीजिए सर, कुछ गड़बड़ हो गई। दोबारा कहिए।"
        Avatar.RIYA -> "माफ़ कीजिए सर, कुछ गड़बड़ हो गई। दोबारा कहिए।"
        Avatar.FRIDAY -> "ओह बॉस, कुछ गड़बड़ हो गई। फिर से बोलो।"
        Avatar.ULTRON -> "कुछ गड़बड़ हुई। मेरी नहीं, तुम्हारे नेटवर्क की। फिर से बोलो।"
        Avatar.DEVICE -> "सर, कुछ गड़बड़ हुई है। कृपया फिर कोशिश करें।"
    }

    fun greeting(a: Avatar, hour: Int): String = when {
        hour < 5 || hour >= 21 -> "देर हो गई है ${a.address}, बताइए।"
        hour < 12 -> "गुड मॉर्निंग ${a.address}।"
        hour < 17 -> "नमस्कार ${a.address}।"
        else -> "शुभ संध्या ${a.address}।"
    }
}
