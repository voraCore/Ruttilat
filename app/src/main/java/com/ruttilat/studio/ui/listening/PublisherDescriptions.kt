package com.ruttilat.studio.ui.listening

private val inside = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)

/** Publishers read from their own pages by [DescribedListeningSource]. Add one here and it is listed, searched, played and downloaded like the rest. */
internal val describedPublishers = listOf(
    PublisherDescription(
        ListeningProvider("assabile.com", "Assabile.com", "https://ar.assabile.com/", "س", "https://ar.assabile.com/apple-touch-icon.png"),
        people = { page -> "https://ar.assabile.com/quran" + if (page > 1) "?page=$page" else "" },
        lastPage = Regex("""href="/quran\?page=(\d+)""""),
        person = Repeated(Regex("""<div class="person">.*?</div>""", inside), id = Regex("""href="/([a-z0-9-]+)(?:/(?:quran|moshaf/[a-z0-9-]+))?""""), name = Regex("<b>(.*?)</b>", inside),
            more = Regex("""<img src="(/media/portraits/[^"]+)"""")),
        groups = mapOf("style/muallim" to "معلم", "style/mujawwad" to "مجود", "style/tarawih" to "تراويح", "style/translated" to "ترجمة", "riwaya/warsh" to "ورش", "riwaya/qalun" to "قالون",
            "riwaya/shuba" to "شعبة", "riwaya/bazzi" to "البزي", "riwaya/qunbul" to "قنبل", "riwaya/duri-abu-amr" to "الدوري", "riwaya/duri-kisai" to "الدوري", "riwaya/susi" to "السوسي",
            "riwaya/hisham" to "هشام عن", "riwaya/ibn-dhakwan" to "ابن ذكوان", "riwaya/khalaf-hamza" to "خلف عن", "riwaya/khallad" to "خلاد", "riwaya/abu-al-harith" to "أبو الحارث عن",
            "riwaya/ibn-wardan" to "ابن وردان", "riwaya/ibn-jammaz" to "ابن جماز", "riwaya/ruways" to "رويس", "riwaya/rawh" to "روح عن", "riwaya/ishaq" to "إسحاق عن", "riwaya/idris" to "إدريس عن",
        ).mapKeys { "https://ar.assabile.com/quran/${it.key}" },
        recordings = { person, edition -> "https://ar.assabile.com/$person/" + if (edition == null || edition == MAIN_EDITION) MAIN_EDITION else "moshaf/$edition" },
        edition = Repeated(Regex("""<a href="/[a-z0-9-]+/(?:quran|moshaf/[a-z0-9-]+)"[^>]*>\s*<b>.*?</a>""", inside), id = Regex("""href="/[a-z0-9-]+/(?:moshaf/)?([a-z0-9-]+)""""),
            name = Regex("<b>(.*?)</b>", inside), more = Regex("<small>[^<,]*,\\s*([^<]+)</small>")),
        onlyEdition = Regex("""<p class="mp3-intro">[^(]*\(برواية ([^،)]+، [^،)]+)"""),
        recording = Recorded(Regex("""data-track='\{.*?\}'""", inside), number = Regex("""-(\d{3})-[a-z]"""), title = Regex(""""title":"([^"]*)""""), file = Regex(""""src":"([^"]+)"""")),
        words = mapOf("حفص" to "حفص عن عاصم", "شعبة" to "شعبة عن عاصم", "ورش" to "ورش عن نافع", "قالون" to "قالون عن نافع", "البزي" to "البزي عن ابن كثير", "قنبل" to "قنبل عن ابن كثير",
            "البزي وقنبل" to "البزي وقنبل عن ابن كثير", "السوسي" to "السوسي عن أبي عمرو", "هشام" to "هشام عن ابن عامر", "ابن ذكوان" to "ابن ذكوان عن ابن عامر", "خلاد" to "خلاد عن حمزة",
            "أبو الحارث" to "أبو الحارث عن الكسائي", "ابن وردان" to "ابن وردان عن أبي جعفر", "ابن جماز" to "ابن جماز عن أبي جعفر", "رويس" to "رويس عن يعقوب", "روح" to "روح عن يعقوب",
            "إسحاق" to "إسحاق عن خلف العاشر", "إدريس" to "إدريس عن خلف العاشر",
            "ترتيل" to "مرتل", "تجويد" to "مجود", "المصحف المعلم" to "معلّم", "المصحف المترجم" to "تلاوة مع ترجمة صوتية", "تراويح" to "تراويح", "تلاوات أخرى" to ""),
        // Some of its recordings are kept on the servers of MP3Quran.
        pairs = Regex("معلّم"), filesElsewhere = Regex("""cdn\.mp3quran\.net"""), latinIds = true,
        // The first numbers are the recordings of Quran.com, which the app reads from there.
        timed = TimedRecordings("https://ar.assabile.com/read-quran/al-fatiha",
            Repeated(Regex("""<option value="c1\d{2,3}".*?</option>""", inside), id = Regex("""value="c(\d+)""""), name = Regex(">([^<]+)<"), more = Regex("""/portraits/(\d+)-""")),
            clocks = { recording, surah -> "https://ar.assabile.com/read-quran/timings/$recording/$surah" }, picture = Regex("""/portraits/(\d+)-""")),
    ),
    PublisherDescription(
        ListeningProvider("surahquran.com", "SurahQuran.com", "https://surahquran.com/Download-Quran-mp3.html", "SQ", "https://surahquran.com/img/icon/apple-touch-icon.png"),
        people = { "https://surahquran.com/Download-Quran-mp3.html" },
        moved = Regex("quran[^/]*mp3|mp3[^/]*quran", RegexOption.IGNORE_CASE),
        person = Repeated(Regex("""(?:<img [^>]*>\s*(?:</div>\s*)?)?<div[^>]*>\s*<h[34]>.*?</p>""", inside), id = Regex("""<h[34]><a href="[^"]*/mp3/([A-Za-z0-9_-]+)/?""""),
            name = Regex("<h[34]><a[^>]*>(.*?)</a>", inside), more = Regex("""<img [^>]*?\bsrc="([^"]+)"""", inside)),
        beside = Repeated(Regex("""<a href="[^"]*/mp3/[A-Za-z0-9_-]+/?">[^<]+</a>"""), id = Regex("""/mp3/([A-Za-z0-9_-]+)"""), name = Regex(""">(?:[^<]*برواية\s+|رواية\s+)?((?:حفص|ورش|قالون|الدوري|شعبة|السوسي|البزي|قنبل|مرتل|مجود|مصحف معلم|مصحف التراويح|ترتيل|تجويد)(?:\s+(?:عن|من)\s+[^<]+)?)</a>""")),
        recordings = { person, _ -> "https://surahquran.com/mp3/$person/" },
        recording = Recorded(Regex("""<li data-n="\d{1,3}">.*?</li>""", inside), number = Regex("""data-n="(\d+)""""), title = Regex("<b>(.*?)</b>", inside), file = Regex("""href="([^"]+\.html)""""),
            onItsPage = Regex(""""contentUrl"\s*:\s*"([^"]+\.mp3)"""", RegexOption.IGNORE_CASE)),
        words = mapOf("حفص" to "حفص عن عاصم", "ورش" to "ورش عن نافع", "قالون" to "قالون عن نافع", "شعبة" to "شعبة عن عاصم", "مصحف معلم" to "معلّم", "مصحف التراويح" to "تراويح", "ترتيل" to "مرتل", "تجويد" to "مجود"),
        filesElsewhere = Regex(".+"),
    ),
)
