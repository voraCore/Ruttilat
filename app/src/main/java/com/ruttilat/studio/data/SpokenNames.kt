package com.ruttilat.studio.data

import android.content.Context
import com.ruttilat.studio.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Reciters and what is said of their recordings, in the language of the interface. The app keeps and compares the Arabic names and
 * descriptions publishers give; these are only what the screen shows of them.
 */
internal object SpokenNames {
    private const val TABLE = "reciters/names.tsv"
    private var application: Context? = null
    private val written = ConcurrentHashMap<String, String>()
    private var table: Pair<AppLanguage, Map<String, String>>? = null

    fun attach(context: Context) { application = context.applicationContext }

    /**
     * One person under every spelling publishers use. Where the app's table knows one of them, the others are read the same way;
     * otherwise the publishers' own Latin spelling serves.
     */
    fun learn(name: String, spellings: Iterable<String>) {
        val language = InterfaceText.language
        if (language == AppLanguage.ARABIC) return
        val key = publishedReciterNameKey(name)
        if (key in known(language) || written.containsKey(key)) return
        val (arabic, latin) = spellings.map { quranReciterBaseName(it).substringBefore(" - ").substringBefore(" (").trim() }.filter(String::isNotEmpty).partition(reciterArabicLetters::containsMatchIn)
        val usual = latin.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        (arabic.firstNotNullOfOrNull { known(language)[publishedReciterNameKey(it)] } ?: usual)?.let { spoken -> (arabic + name).forEach { written.putIfAbsent(publishedReciterNameKey(it), spoken) } }
    }

    fun of(name: String): String {
        val language = InterfaceText.language
        if (language == AppLanguage.ARABIC || !reciterArabicLetters.containsMatchIn(name)) return name
        val key = publishedReciterNameKey(name)
        return known(language)[key] ?: written[key] ?: name
    }

    private fun known(language: AppLanguage): Map<String, String> = synchronized(this) {
        table?.takeIf { it.first == language }?.second ?: read(language).also { table = language to it; written.clear() }
    }

    private fun read(language: AppLanguage): Map<String, String> {
        val context = application ?: return emptyMap()
        return context.assets.open(TABLE).bufferedReader().useLines { lines ->
            lines.map { it.split('\t') }.filter { it.size == AppLanguage.entries.size }.associate { publishedReciterNameKey(it[0]) to it[language.ordinal] }
        }
    }
}

/** The reciter's name as this reader reads it. */
internal fun spokenName(name: String): String = SpokenNames.of(name)

private val spokenKinds = mapOf(
    "مرتل" to R.string.murattal, "مجود" to R.string.mujawwad, "معلّم" to R.string.muallim, "ترديد الأطفال" to R.string.children_repeating, "بث مباشر" to R.string.live_broadcast,
    "حفص عن عاصم" to R.string.hafs_from_asim, "ورش عن نافع" to R.string.warsh_from_nafi, "قالون عن نافع" to R.string.qalun_from_nafi, "خلف عن حمزة" to R.string.khalaf_from_hamzah,
    "البزي عن ابن كثير" to R.string.bazzi_from_ibn_kathir, "قنبل عن ابن كثير" to R.string.qunbul_from_ibn_kathir, "البزي وقنبل عن ابن كثير" to R.string.bazzi_qunbul_from_ibn_kathir,
    "السوسي عن أبي عمرو" to R.string.susi_from_abu_amr, "الدوري عن أبي عمرو" to R.string.duri_from_abu_amr, "الدوري عن الكسائي" to R.string.duri_from_kisai,
    "شعبة عن عاصم" to R.string.shubah_from_asim, "ابن ذكوان عن ابن عامر" to R.string.ibn_dhakwan_from_ibn_amir, "هشام عن ابن عامر" to R.string.hisham_from_ibn_amir,
    "ابن جماز عن أبي جعفر" to R.string.ibn_jammaz_from_abu_jafar, "ورش عن نافع من طريق الأزرق" to R.string.warsh_from_nafi_azraq,
    "ورش عن نافع من طريق أبي بكر الأصبهاني" to R.string.warsh_from_nafi_asbahani, "قالون عن نافع من طريق أبي نشيط" to R.string.qalun_from_nafi_abu_nashit,
    "قراءة يعقوب الحضرمي بروايتي رويس وروح" to R.string.yaqub_ruways_rawh, "تسجيل مستقل من المصدر" to R.string.separate_recording, "تجريبي — وسم من Quran.com" to R.string.marked_experimental,
    "يُحفظ ترديد المصدر؛ تُعرض الآية كاملة عند غياب توقيت كلمات صالح" to R.string.repetition_kept, "تراويح الحرمين" to R.string.haram_taraweeh,
    "روايات غير حفص" to R.string.riwayat_other_than_hafs, "تلاوة مع ترجمة صوتية" to R.string.recitation_with_spoken_translation,
    "خلاد عن حمزة" to R.string.khallad_from_hamzah, "أبو الحارث عن الكسائي" to R.string.abu_al_harith_from_kisai, "ابن وردان عن أبي جعفر" to R.string.ibn_wardan_from_abu_jafar,
    "رويس عن يعقوب" to R.string.ruways_from_yaqub, "روح عن يعقوب" to R.string.rawh_from_yaqub, "إسحاق عن خلف العاشر" to R.string.ishaq_from_khalaf, "إدريس عن خلف العاشر" to R.string.idris_from_khalaf,
    "مصحف كامل" to R.string.complete_mushaf, "من الصلاة" to R.string.from_prayer, "تهجد" to R.string.tahajjud, "قيام الليل" to R.string.qiyam, "ليالي رمضان" to R.string.ramadan_nights, "حدر" to R.string.hadr_pace, "مقسّم صفحات" to R.string.divided_by_pages, "مقسّم أجزاء" to R.string.divided_by_juz,
    "مقسّم أرباعًا" to R.string.divided_by_quarters, "مقسّم أحزابًا" to R.string.divided_by_hizbs, "مقسّم آيات" to R.string.divided_by_verses,
    "تراويح" to R.string.taraweeh, "التسجيل الثاني" to R.string.second_recording,
)
private val spaces = Regex("\\s+")

/** A publisher's description of an edition. Known words are said in the reader's language; the rest stays as published. */
internal fun spokenKind(published: String): String = if (InterfaceText.language == AppLanguage.ARABIC) published
    else recitationKind(published).split(" · ").joinToString(" · ") { piece -> spokenKinds[piece.replace(spaces, " ")]?.let { say(it) } ?: piece }
