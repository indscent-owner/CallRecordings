package com.example.callrecordings

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Formats milliseconds as m:ss (or h:mm:ss for long recordings). */
fun formatDuration(ms: Long): String {
    val totalSeconds = (ms + 500) / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * One call recording, parsed from a Samsung file name such as
 * "Call Christelle Wifey_261201_200413.m4a" or the older
 * "Call recording Christelle Wifey_261201_200413.m4a".
 */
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
        // Leading "Call " or "Call recording " is ignored; what is left is the contact name.
        private val PREFIX_RE = Regex("""^Call(?:\s+recording)?\s+""", RegexOption.IGNORE_CASE)

        private val NAME_RE =
            Regex("""^(.+?)_(\d{6})_(\d{6})(?: ?\(\d+\))?\.[A-Za-z0-9]+$""")

        fun from(file: File): Recording {
            val m = NAME_RE.matchEntire(file.name)
            if (m != null) {
                val who = cleanName(m.groupValues[1])
                val parser = SimpleDateFormat("yyMMddHHmmss", Locale.US)
                parser.isLenient = false
                val ts = try {
                    parser.parse(m.groupValues[2] + m.groupValues[3])?.time
                } catch (e: Exception) {
                    null
                }
                return Recording(file, who, ts ?: file.lastModified())
            }
            return Recording(file, cleanName(file.nameWithoutExtension), file.lastModified())
        }

        private fun cleanName(raw: String): String {
            val stripped = raw.trim().replace(PREFIX_RE, "").trim()
            return if (stripped.isEmpty()) raw.trim() else stripped
        }
    }
}
