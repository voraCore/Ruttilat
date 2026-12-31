package com.ruttilat.studio.data.mushaf

import com.ruttilat.studio.data.QuranStructure

/**
 * The text of Hafs with the signs of the printed Mushaf.
 *
 * Quran.com writes one sign where the print tells two apart: a tanwin read clearly and one that runs into the next letter, and a tanwin
 * under the small meem that replaces it. It also gives the sukun the sign the fonts keep for a letter that is not read. Drawn as it came,
 * a sukun looked like that ring and the small meem stood on the tanwin. Here every sign becomes the one the King Fahd Complex prints in
 * its place, word for word as in its own text of Hafs. This is for drawing only: what is stored, searched, copied or shared stays as
 * Quran.com publishes it.
 */
internal object HafsSpelling {
    /** Letters before which a tanwin is read clearly. Before any other it is drawn open. */
    private const val CLEAR = "ءأإآٱهعحغخ"
    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"
    /** A bit for every verse in order: the next verse of the surah opens a tanwin at its end. */
    private const val OPENS = "9KUpRb__h__l_r_l_xy_zVzVld-0hSVxVjx-xl_Vxs_qRhPVqnlb7_M_VTow_tt1x__-ol-gl_NfRbVVd_Vxzz_RRk0gt_uxs_FtVdV_TJCV_SVrV___Skxxt_zx__th_w" +
        "-pl_xl_l______s_FV-_jx_x___X-l_____tke_FF_l_U7l____-__U__x_ph6l1wVj__VFld_VTlTelzP5U_xTlu_tTyzE_xW3_zVVttxdpF___lV_oVMHR_U__h__z__" +
        "_ttV_UND___________l_l_xJvlJwT_O-_xtT-__Fx_V_lrPz-V_w_tgTFltFkTh3____z_h_ERzxcV7lts_x-ttzds_t7t_xwUztp_jV____xrstacl_____L__r-_vx-" +
        "jgrJ_VEnFU___d_-xs__z_tz___Rxzzzl_z___-wtkt_x7NtOU_xzSzpkV_tl3-_rsulV_xjzrt5ztTlzvVd_e-R_w_luV_txlBP_l____-t_xRN_lzxFhxDwlDz_c-sR_" +
        "TlpzzEWNVlIdt__tW_-hhst____V__rU__t-vV_h_lVq-_jxFb___zR--_HX_lzPD_PyTpdz__tT_wVdw_B______-yVNvhxAKxBz7N_x_JiVVOjTyv_yqt-yHxtp7__zx" +
        "_aMJt_ATlztxiTdFR-tRYkTD-kYB_8VVUFznt_zTjtR_r_lQra7jk-VVVz_pxyVlwj_dzxTNlhVU-h_ltfEy_wlwt__BJi_r_FnVVxzvN_-t-h_7QXkl_ygVUot-lrzRxT" +
        "jp-V___zxVUX_wa0Vi_HgRoN__oxh_xwxVvhq6-____z__x_xzFtV-_r_R-bAJtV_rDVYxvfOPd-_y7hszy_vxnVr7kcVnteG_ttHUlwHMVVz_lytx_zx_ydhqsN_t_r__" +
        "_oM7jX_lxzxtNt_N-zz-wO3Fx7My_tMPRRVZV-xhdy_hZ_E__9F__x__p_zR-tNtvVh_DFZ_v_vp1tqhrdlVL__VLms__jq-gV-xVtLU-jlG81zxo_lQV-VWyd9odsytgW"
    private val firstVerse = IntArray(115).also { starts -> for (surah in 2..114) starts[surah] = starts[surah - 1] + QuranStructure.ayahCount(surah - 1) }

    private val carrier = Regex("\u0640(?=[\u064E-\u0651]*\u0670)")
    private val joinedHamza = Regex("(\u0644[\u0651\u06E1\u064E-\u0650]*)\u0640(?:\u0654\u064E|\u064E\u0654)\u0627")
    private val lastHamza = Regex("([\u0626\u0624])([\u0650\u064D\u08F2])(?=\u06ED?[\u06D6-\u06DC]?(?:[ \u00A0]|$))")
    private val partedPause = Regex("[ \u00A0](?=[\u06D6-\u06DC])")

    private fun Char.isLetterOfText() = this in '\u0621'..'\u064A' && this != '\u0640' || this == '\u0671'
    /** The letter a tanwin before [text] meets. */
    fun firstLetter(text: CharSequence): Char? = text.firstOrNull { it.isLetterOfText() }
    /** The letter that follows a verse: any opening one where the next verse begins with such, none at the end of a surah. */
    fun after(ref: AyahRef): Char? {
        if (ref.surah !in 1..114 || ref.ayah !in 1..QuranStructure.ayahCount(ref.surah)) return null
        val at = firstVerse[ref.surah] + ref.ayah - 1
        return 'ب'.takeIf { DIGITS.indexOf(OPENS[at / 6]) shr (5 - at % 6) and 1 == 1 }
    }

    /** One word or several. [next] is the first letter of what follows. [own] is for the font of the Complex, which joins some letters its own way. */
    fun drawn(text: String, next: Char?, own: Boolean): String {
        val signs = StringBuilder(text)
        for (at in text.indices) when (val sign = text[at]) {
            '\u0652' -> signs[at] = '\u06E1'
            '\u06DF' -> signs[at] = '\u0652'
            in '\u064B'..'\u064D' -> {
                val meets = text.indexOf(' ', at).takeIf { it >= 0 }?.let { firstLetter(text.substring(it)) } ?: next
                if (text.getOrNull(at + 1).let { it == '\u06E2' || it == '\u06ED' }) signs[at] = sign + 3
                else if (meets != null && meets !in CLEAR) signs[at] = '\u08F0' + (sign - '\u064B')
            }
            '\u06EA' -> if (own) signs[at] = '\u065C'
            '\u06EB' -> if (own) signs[at] = '\u06EC'
        }
        if (!own) return signs.toString()
        return signs.replace(partedPause, "").replace(carrier, "").replace(joinedHamza, "$1\u0623\u0653")
            .replace(lastHamza) { (if (it.groupValues[1] == "\u0626") "\u064A" else "\u0648") + "\u0655" + it.groupValues[2] }.replace("\u0670\u0654", "\u0670\u0621")
    }

    /** Words that follow each other. [after] is the first letter of what comes behind the last of them. */
    fun words(words: List<String>, after: Char?, own: Boolean): List<String> =
        words.mapIndexed { at, word -> drawn(word, (at + 1..words.lastIndex).firstNotNullOfOrNull { firstLetter(words[it]) } ?: after, own) }

    fun verse(text: String, ref: AyahRef, own: Boolean): String = drawn(text, after(ref), own)
}
