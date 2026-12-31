package com.ruttilat.studio.data

import android.icu.util.IslamicCalendar
import android.icu.util.ULocale
import android.os.Build
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** A day of the Hijri year. The first month is 1. */
internal data class HijriDay(val year: Int, val month: Int, val day: Int) {
    /** Its place among the days of any year. */
    val inYear: Int get() = month * 100 + day

    companion object {
        /** The day by the calendar of Umm al-Qura, and before Android 7, which has none, by the reckoning of thirty years, which may be a day away from it. */
        fun of(epochDay: Long): HijriDay {
            if (Build.VERSION.SDK_INT >= 24) runCatching {
                val noon = epochDay * 86_400_000L + 43_200_000L
                val calendar = IslamicCalendar(ULocale("ar_SA@calendar=islamic-umalqura")).apply { calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA; time = Date(noon - TimeZone.getDefault().getOffset(noon)) }
                return HijriDay(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH))
            }
            return reckoned(epochDay)
        }

        internal fun reckoned(epochDay: Long): HijriDay {
            // Whole days since the first of Muharram of the year 1.
            val day = epochDay + 492_148
            val year = ((30 * day + 10_646) / 10_631).toInt()
            var left = (day - ((year - 1) * 354L + (3 + 11 * year) / 30)).toInt()
            var month = 1
            while (month < 12 && left >= (if (month % 2 == 1) 30 else 29)) { left -= if (month % 2 == 1) 30 else 29; month++ }
            return HijriDay(year, month, left + 1)
        }
    }
}
