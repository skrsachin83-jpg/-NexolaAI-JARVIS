package ai.nexola.jarvis

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CalendarReadRange { TODAY, TOMORROW, NEXT_EVENT }

data class CalendarEvent(
    val title: String,
    val beginMillis: Long,
    val endMillis: Long,
    val location: String? = null,
    val allDay: Boolean = false
)

/** Pure formatter so calendar speech can be verified without a device Calendar provider. */
object CalendarAnswerFormatter {
    fun format(
        range: CalendarReadRange,
        events: List<CalendarEvent>,
        address: String,
        locale: Locale = Locale.getDefault()
    ): String {
        val prefix = address.ifBlank { "Sir" }
        if (events.isEmpty()) {
            return when (range) {
                CalendarReadRange.TODAY -> "$" + "prefix, आज आपके Calendar में कोई meeting या event नहीं मिला।"
                CalendarReadRange.TOMORROW -> "$" + "prefix, कल आपके Calendar में कोई meeting या event नहीं मिला।"
                CalendarReadRange.NEXT_EVENT -> "$" + "prefix, आपके Calendar में अभी कोई अगला event नहीं मिला।"
            }
        }
        val timeFormat = SimpleDateFormat("h:mm a", locale)
        val dateFormat = SimpleDateFormat("EEE, d MMM", locale)
        val lines = events.take(8).mapIndexed { index, event ->
            val timing = if (event.allDay) {
                "पूरे दिन"
            } else {
                val date = if (range == CalendarReadRange.NEXT_EVENT) dateFormat.format(Date(event.beginMillis)) + ", " else ""
                date + timeFormat.format(Date(event.beginMillis))
            }
            val place = event.location?.takeIf { it.isNotBlank() }?.let { ", जगह $it" } ?: ""
            "$" + "{index + 1}. $" + "{event.title.ifBlank { "बिना शीर्षक का event" }}, $" + "timing$" + "place"
        }
        val heading = when (range) {
            CalendarReadRange.TODAY -> "आज का schedule"
            CalendarReadRange.TOMORROW -> "कल का schedule"
            CalendarReadRange.NEXT_EVENT -> "आपका अगला schedule"
        }
        return "$" + "prefix, $" + "heading यह है:\n" + lines.joinToString("\n")
    }
}
