package com.example.callrecordings

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One call recording, parsed from a Samsung file name like "Call Christelle Wifey_261201_200413.m4a". */
class Recording private constructor(
    val file: File,
    val name: String,
    val timestamp: Long
) {
    @Volatile
    var durationMs: Long = -1L

    val cacheKey: String = file.name + "|" + file.length()
    val dateText: String
    val timeText: String
    val monthTitle: String
    val searchText: String

    init {
        val date = Date(timestamp)
        val locale = Locale.getDefault()
        dateText = SimpleDateFormat("EEE d MMM yyyy", locale).format(date)
        timeText = SimpleDateFormat("HH:mm", locale).format(date)
        monthTitle = SimpleDateFormat("MMMM yyyy", locale).format(date)
        val numericDate = SimpleDateFormat("yyyy-MM-dd dd/MM/yyyy", locale).format(date)
        searchText = "$name $dateText $timeText $monthTitle $numericDate".lowercase(locale)
    }

    companion object {
        private val NAME_RE =
            Regex("""^(?:Call )?(.+?)_(\d{6})_(\d{6})(?: ?\(\d+\))?\.[A-Za-z0-9]+$""")

        fun from(file: File): Recording {
            val m = NAME_RE.matchEntire(file.name)
            if (m != null) {
                val who = m.groupValues[1].trim()
                val parser = SimpleDateFormat("yyMMddHHmmss", Locale.US)
                parser.isLenient = false
                val ts = try {
                    parser.parse(m.groupValues[2] + m.groupValues[3])?.time
                } catch (e: Exception) {
                    null
                }
                return Recording(file, who, ts ?: file.lastModified())
            }
            return Recording(file, file.nameWithoutExtension, file.lastModified())
        }
    }
}
