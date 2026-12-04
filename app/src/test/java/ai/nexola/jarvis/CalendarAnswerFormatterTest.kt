package ai.nexola.jarvis

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CalendarAnswerFormatterTest {
    @Test fun formatsEventsAndCharacterAddress() {
        val answer = CalendarAnswerFormatter.format(
            CalendarReadRange.TODAY,
            listOf(CalendarEvent("Design review", 1_700_000_000_000L, 1_700_003_600_000L, "Office")),
            "सर",
            Locale.US
        )
        assertTrue(answer.startsWith("सर, आज का schedule"))
        assertTrue(answer.contains("Design review"))
        assertTrue(answer.contains("Office"))
        assertTrue(answer.contains("AM") || answer.contains("PM"))
    }

    @Test fun formatsEmptyDayWithoutInventingEvents() {
        val answer = CalendarAnswerFormatter.format(
            CalendarReadRange.TOMORROW,
            emptyList(),
            "बॉस",
            Locale.US
        )
        assertTrue(answer.contains("बॉस"))
        assertTrue(answer.contains("कल"))
        assertTrue(answer.contains("कोई meeting या event नहीं मिला"))
    }
}
