package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.R
import com.ruttilat.studio.data.QuranStructure
import com.ruttilat.studio.data.sayList

/** A canonical address. Ordering follows the Mushaf. */
data class AyahRef(val surah: Int, val ayah: Int) : Comparable<AyahRef> {
    override fun compareTo(other: AyahRef): Int = compareValuesBy(this, other, AyahRef::surah, AyahRef::ayah)
    val key: String get() = "$surah:$ayah"

    companion object {
        /** Reads back an address the app itself kept, in whichever count it was. */
        fun restore(value: String): AyahRef? = parse(value) ?: parse(value, Riwayah.WARSH)
        fun parse(value: String, riwayah: Riwayah = Riwayah.HAFS): AyahRef? {
            val parts = value.split(':').mapNotNull(String::toIntOrNull)
            if (parts.size != 2 || parts[0] !in 1..114 || parts[1] !in 1..QuranStructure.ayahCount(parts[0], riwayah)) return null
            return AyahRef(parts[0], parts[1])
        }
    }
}

/**
 * Boundaries of one print of the Mushaf: pages, quarters (rub el hizb), hizbs and juz.
 * Structure only. A quarter that opens inside a verse is counted from the start of that verse.
 */
class MushafStructure private constructor(val riwayah: Riwayah, /** Whether its printed verse numbers follow the Kufan count, whatever its narration. */ val kufan: Boolean, private val pageStarts: IntArray, private val quarterStarts: IntArray,
    /** Pages that open with the rest of a verse from the page before. */
    private val continued: IntArray, private val eighthStarts: IntArray?) {

    val pages: Int get() = pageStarts.size
    /** The place of the first word of a page within its verse, where a page opens with the rest of one. */
    private val opens: IntArray? = if (kufan && riwayah == Riwayah.WARSH) AzraqTables.openings else null
    fun opensAt(page: Int): Int = continued.binarySearch(page).let { if (it < 0) 1 else checkNotNull(opens)[it] }

    fun ayahCount(surah: Int): Int = QuranStructure.ayahCount(surah, riwayah)
    /** The verses of a surah as this print numbers them. */
    fun printedCount(surah: Int): Int = QuranStructure.ayahCount(surah, if (kufan) Riwayah.HAFS else riwayah)
    /** The numbers this print gives the words of a verse. */
    fun printed(ref: AyahRef): IntRange = if (kufan && riwayah == Riwayah.WARSH) VerseMap.toHafs(ref) else ref.ayah..ref.ayah
    val last: AyahRef = AyahRef(114, ayahCount(114))

    fun pageStart(page: Int): AyahRef = ref(pageStarts[page - 1])
    fun pageEnd(page: Int): AyahRef = when {
        page == pages -> last
        continues(page + 1) -> pageStart(page + 1)
        else -> before(pageStart(page + 1))
    }
    fun continues(page: Int): Boolean = continued.binarySearch(page) >= 0
    /** The first verse that begins on a page, by which the page is found again in another print. */
    fun anchor(page: Int): AyahRef = pageStart(page).let { start -> if (!continues(page)) start else after(start)?.takeIf { it <= pageEnd(page) } ?: start }
    /** The page on which a verse begins. */
    fun pageOf(ref: AyahRef): Int = lastPageOf(ref).let { if (continues(it) && pageStart(it) == ref) it - 1 else it }
    /** The page on which a verse ends. */
    fun lastPageOf(ref: AyahRef): Int = index(pageStarts, ref) + 1
    fun surahPage(surah: Int): Int = pageOf(AyahRef(surah, 1))

    /** Quarters are zero-based: quarter 0 opens the Mushaf and quarter 8 opens the second juz. */
    fun quarterStart(quarter: Int): AyahRef = ref(quarterStarts[quarter])
    fun quarterEnd(quarter: Int): AyahRef = if (quarter == QUARTERS - 1) last else before(quarterStart(quarter + 1))
    fun quarterOf(ref: AyahRef): Int = index(quarterStarts, ref)
    fun juzOf(ref: AyahRef): Int = quarterOf(ref) / QUARTERS_IN_JUZ + 1
    fun juzStart(juz: Int): AyahRef = quarterStart((juz - 1) * QUARTERS_IN_JUZ)
    fun juzEnd(juz: Int): AyahRef = quarterEnd(juz * QUARTERS_IN_JUZ - 1)

    /** Eighths of a hizb whose first verse is printed on this page, where the Mushaf divides the hizb so. */
    fun eighthsOpeningOn(page: Int): List<Int> = eighthStarts?.indices?.filter { pageOf(ref(eighthStarts[it])) == page }.orEmpty()

    /** The quarter whose first verse is printed on this page, when there is one. */
    fun quarterOpeningOn(page: Int): Int? {
        val quarter = quarterOf(pageEnd(page))
        return quarter.takeIf { pageOf(quarterStart(it)) == page }
    }

    fun before(ref: AyahRef): AyahRef = if (ref.ayah > 1) AyahRef(ref.surah, ref.ayah - 1)
        else AyahRef(ref.surah - 1, ayahCount(ref.surah - 1))
    fun after(ref: AyahRef): AyahRef? = when {
        ref.ayah < ayahCount(ref.surah) -> AyahRef(ref.surah, ref.ayah + 1)
        ref.surah < 114 -> AyahRef(ref.surah + 1, 1)
        else -> null
    }

    private fun ref(packed: Int) = AyahRef(packed / 1000, packed % 1000)
    private fun index(starts: IntArray, ref: AyahRef): Int {
        val found = starts.binarySearch(ref.surah * 1000 + ref.ayah)
        return if (found >= 0) found else -found - 2
    }

    companion object {
        /** The pages of the Madinah Mushaf. Another print has its own number. */
        const val PAGES = 604
        const val QUARTERS = 240
        const val JUZ = 30
        const val QUARTERS_IN_JUZ = 8

        /** The name of a surah in the language of the interface. */
        fun surahName(surah: Int): String = sayList(R.array.surah_names)[surah - 1]
        /** Its own name, as the Mushaf writes it and publishers list it. */
        fun arabicSurahName(surah: Int): String = names[surah - 1]
        fun isMadani(surah: Int): Boolean = surah in madani
        fun of(riwayah: Riwayah): MushafStructure = if (riwayah == Riwayah.WARSH) warsh else hafs

        /** The print of Warsh by the way of al-Azraq: other pages, eighths at a few other verses, and the Kufan numbers. */
        val azraq by lazy { MushafStructure(Riwayah.WARSH, true, AzraqTables.pageStarts, IntArray(QUARTERS) { AzraqTables.eighthStarts[it * 2] }, AzraqTables.continuedPages, AzraqTables.eighthStarts) }
        private val hafs by lazy { MushafStructure(Riwayah.HAFS, true, pageStarts, quarterStarts, IntArray(0), null) }
        private val warsh by lazy { MushafStructure(Riwayah.WARSH, false, WarshTables.pageStarts, IntArray(QUARTERS) { WarshTables.eighthStarts[it * 2] }, WarshTables.continuedPages, WarshTables.eighthStarts) }

        private val madani = setOf(2, 3, 4, 5, 8, 9, 13, 22, 24, 33, 47, 48, 49, 55, 57, 58, 59, 60, 61, 62, 63, 64, 65, 66, 76, 98, 99, 110)
        private val names = arrayOf(
            "الفاتحة", "البقرة", "آل عمران", "النساء", "المائدة", "الأنعام", "الأعراف", "الأنفال",
            "التوبة", "يونس", "هود", "يوسف", "الرعد", "إبراهيم", "الحجر", "النحل",
            "الإسراء", "الكهف", "مريم", "طه", "الأنبياء", "الحج", "المؤمنون", "النور",
            "الفرقان", "الشعراء", "النمل", "القصص", "العنكبوت", "الروم", "لقمان", "السجدة",
            "الأحزاب", "سبأ", "فاطر", "يس", "الصافات", "ص", "الزمر", "غافر",
            "فصلت", "الشورى", "الزخرف", "الدخان", "الجاثية", "الأحقاف", "محمد", "الفتح",
            "الحجرات", "ق", "الذاريات", "الطور", "النجم", "القمر", "الرحمن", "الواقعة",
            "الحديد", "المجادلة", "الحشر", "الممتحنة", "الصف", "الجمعة", "المنافقون", "التغابن",
            "الطلاق", "التحريم", "الملك", "القلم", "الحاقة", "المعارج", "نوح", "الجن",
            "المزمل", "المدثر", "القيامة", "الإنسان", "المرسلات", "النبأ", "النازعات", "عبس",
            "التكوير", "الانفطار", "المطففين", "الانشقاق", "البروج", "الطارق", "الأعلى", "الغاشية",
            "الفجر", "البلد", "الشمس", "الليل", "الضحى", "الشرح", "التين", "العلق",
            "القدر", "البينة", "الزلزلة", "العاديات", "القارعة", "التكاثر", "العصر", "الهمزة",
            "الفيل", "قريش", "الماعون", "الكوثر", "الكافرون", "النصر", "المسد", "الإخلاص",
            "الفلق", "الناس",
        )
        private val quarterStarts = intArrayOf(
            1001, 2026, 2044, 2060, 2075, 2092, 2106, 2124, 2142, 2158, 2177, 2189,
            2203, 2219, 2233, 2243, 2253, 2263, 2272, 2283, 3015, 3033, 3052, 3075,
            3093, 3113, 3133, 3153, 3171, 3186, 4001, 4012, 4024, 4036, 4058, 4074,
            4088, 4100, 4114, 4135, 4148, 4163, 5001, 5012, 5027, 5041, 5051, 5067,
            5082, 5097, 5109, 6013, 6036, 6059, 6074, 6095, 6111, 6127, 6141, 6151,
            7001, 7031, 7047, 7065, 7088, 7117, 7142, 7156, 7171, 7189, 8001, 8022,
            8041, 8061, 9001, 9019, 9034, 9046, 9060, 9075, 9093, 9111, 9122, 10011,
            10026, 10053, 10071, 10090, 11006, 11024, 11041, 11061, 11084, 11108, 12007, 12030,
            12053, 12077, 12101, 13005, 13019, 13035, 14010, 14028, 15001, 15049, 16001, 16030,
            16051, 16075, 16090, 16111, 17001, 17023, 17050, 17070, 17099, 18017, 18032, 18051,
            18075, 18099, 19022, 19059, 20001, 20055, 20083, 20111, 21001, 21029, 21051, 21083,
            22001, 22019, 22038, 22060, 23001, 23036, 23075, 24001, 24021, 24035, 24053, 25001,
            25021, 25053, 26001, 26052, 26111, 26181, 27001, 27027, 27056, 27082, 28012, 28029,
            28051, 28076, 29001, 29026, 29046, 30001, 30031, 30054, 31022, 32011, 33001, 33018,
            33031, 33051, 33060, 34010, 34024, 34046, 35015, 35041, 36028, 36060, 37022, 37083,
            37145, 38021, 38052, 39008, 39032, 39053, 40001, 40021, 40041, 40066, 41009, 41025,
            41047, 42013, 42027, 42051, 43024, 43057, 44017, 45012, 46001, 46021, 47010, 47033,
            48018, 49001, 49014, 50027, 51031, 52024, 53026, 54009, 55001, 56001, 56075, 57016,
            58001, 58014, 59011, 60007, 62001, 63004, 65001, 66001, 67001, 68001, 69001, 70019,
            72001, 73020, 75001, 76019, 78001, 80001, 82001, 84001, 87001, 90001, 94001, 100009,
        )
        private val pageStarts = intArrayOf(
            1001, 2001, 2006, 2017, 2025, 2030, 2038, 2049, 2058, 2062, 2070, 2077,
            2084, 2089, 2094, 2102, 2106, 2113, 2120, 2127, 2135, 2142, 2146, 2154,
            2164, 2170, 2177, 2182, 2187, 2191, 2197, 2203, 2211, 2216, 2220, 2225,
            2231, 2234, 2238, 2246, 2249, 2253, 2257, 2260, 2265, 2270, 2275, 2282,
            2283, 3001, 3010, 3016, 3023, 3030, 3038, 3046, 3053, 3062, 3071, 3078,
            3084, 3092, 3101, 3109, 3116, 3122, 3133, 3141, 3149, 3154, 3158, 3166,
            3174, 3181, 3187, 3195, 4001, 4007, 4012, 4015, 4020, 4024, 4027, 4034,
            4038, 4045, 4052, 4060, 4066, 4075, 4080, 4087, 4092, 4095, 4102, 4106,
            4114, 4122, 4128, 4135, 4141, 4148, 4155, 4163, 4171, 4176, 5003, 5006,
            5010, 5014, 5018, 5024, 5032, 5037, 5042, 5046, 5051, 5058, 5065, 5071,
            5077, 5083, 5090, 5096, 5104, 5109, 5114, 6001, 6009, 6019, 6028, 6036,
            6045, 6053, 6060, 6069, 6074, 6082, 6091, 6095, 6102, 6111, 6119, 6125,
            6132, 6138, 6143, 6147, 6152, 6158, 7001, 7012, 7023, 7031, 7038, 7044,
            7052, 7058, 7068, 7074, 7082, 7088, 7096, 7105, 7121, 7131, 7138, 7144,
            7150, 7156, 7160, 7164, 7171, 7179, 7188, 7196, 8001, 8009, 8017, 8026,
            8034, 8041, 8046, 8053, 8062, 8070, 9001, 9007, 9014, 9021, 9027, 9032,
            9037, 9041, 9048, 9055, 9062, 9069, 9073, 9080, 9087, 9094, 9100, 9107,
            9112, 9118, 9123, 10001, 10007, 10015, 10021, 10026, 10034, 10043, 10054, 10062,
            10071, 10079, 10089, 10098, 10107, 11006, 11013, 11020, 11029, 11038, 11046, 11054,
            11063, 11072, 11082, 11089, 11098, 11109, 11118, 12005, 12015, 12023, 12031, 12038,
            12044, 12053, 12064, 12070, 12079, 12087, 12096, 12104, 13001, 13006, 13014, 13019,
            13029, 13035, 13043, 14006, 14011, 14019, 14025, 14034, 14043, 15001, 15016, 15032,
            15052, 15071, 15091, 16007, 16015, 16027, 16035, 16043, 16055, 16065, 16073, 16080,
            16088, 16094, 16103, 16111, 16119, 17001, 17008, 17018, 17028, 17039, 17050, 17059,
            17067, 17076, 17087, 17097, 17105, 18005, 18016, 18021, 18028, 18035, 18046, 18054,
            18062, 18075, 18084, 18098, 19001, 19012, 19026, 19039, 19052, 19065, 19077, 19096,
            20013, 20038, 20052, 20065, 20077, 20088, 20099, 20114, 20126, 21001, 21011, 21025,
            21036, 21045, 21058, 21073, 21082, 21091, 21102, 22001, 22006, 22016, 22024, 22031,
            22039, 22047, 22056, 22065, 22073, 23001, 23018, 23028, 23043, 23060, 23075, 23090,
            23105, 24001, 24011, 24021, 24028, 24032, 24037, 24044, 24054, 24059, 24062, 25003,
            25012, 25021, 25033, 25044, 25056, 25068, 26001, 26020, 26040, 26061, 26084, 26112,
            26137, 26160, 26184, 26207, 27001, 27014, 27023, 27036, 27045, 27056, 27064, 27077,
            27089, 28006, 28014, 28022, 28029, 28036, 28044, 28051, 28060, 28071, 28078, 28085,
            29007, 29015, 29024, 29031, 29039, 29046, 29053, 29064, 30006, 30016, 30025, 30033,
            30042, 30051, 31001, 31012, 31020, 31029, 32001, 32012, 32021, 33001, 33007, 33016,
            33023, 33031, 33036, 33044, 33051, 33055, 33063, 34001, 34008, 34015, 34023, 34032,
            34040, 34049, 35004, 35012, 35019, 35031, 35039, 35045, 36013, 36028, 36041, 36055,
            36071, 37001, 37025, 37052, 37077, 37103, 37127, 37154, 38001, 38017, 38027, 38043,
            38062, 38084, 39006, 39011, 39022, 39032, 39041, 39048, 39057, 39068, 39075, 40008,
            40017, 40026, 40034, 40041, 40050, 40059, 40067, 40078, 41001, 41012, 41021, 41030,
            41039, 41047, 42001, 42011, 42016, 42023, 42032, 42045, 42052, 43011, 43023, 43034,
            43048, 43061, 43074, 44001, 44019, 44040, 45001, 45014, 45023, 45033, 46006, 46015,
            46021, 46029, 47001, 47012, 47020, 47030, 48001, 48010, 48016, 48024, 48029, 49005,
            49012, 50001, 50016, 50036, 51007, 51031, 51052, 52015, 52032, 53001, 53027, 53045,
            54007, 54028, 54050, 55017, 55041, 55068, 56017, 56051, 56077, 57004, 57012, 57019,
            57025, 58001, 58007, 58012, 58022, 59004, 59010, 59017, 60001, 60006, 60012, 61006,
            62001, 62009, 63005, 64001, 64010, 65001, 65006, 66001, 66008, 67001, 67013, 67027,
            68016, 68043, 69009, 69035, 70011, 70040, 71011, 72001, 72014, 73001, 73020, 74018,
            74048, 75020, 76006, 76026, 77020, 78001, 78031, 79016, 80001, 81001, 82001, 83007,
            83035, 85001, 86001, 87016, 89001, 89024, 91001, 92015, 95001, 97001, 98008, 100010,
            103001, 106001, 109001, 112001,
        )
    }
}
