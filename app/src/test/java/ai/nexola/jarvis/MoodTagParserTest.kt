package ai.nexola.jarvis

import org.junit.Assert.assertEquals
import org.junit.Test

class MoodTagParserTest {
    @Test fun tagAtStartIsRemovedAndParsed() {
        assertEquals(MoodTaggedText(OrbMood.CALM, "Hello Sir."), MoodTagParser.parse("[mood:calm] Hello Sir."))
    }

    @Test fun tagInMiddleIsRemovedAndParsed() {
        assertEquals(MoodTaggedText(OrbMood.HAPPY, "Good news for you."), MoodTagParser.parse("Good [mood:happy] news for you."))
    }

    @Test fun upperCaseAndWhitespaceAreTolerated() {
        assertEquals(MoodTaggedText(OrbMood.SERIOUS, "Warning."), MoodTagParser.parse(" [ MOOD : SERIOUS ] Warning. "))
    }

    @Test fun unknownMoodIsRemovedButNotReturned() {
        assertEquals(MoodTaggedText(null, "Hello."), MoodTagParser.parse("[mood:confused] Hello."))
    }

    @Test fun noTagLeavesTextUnchanged() {
        assertEquals(MoodTaggedText(null, "Plain reply."), MoodTagParser.parse("Plain reply."))
    }

    @Test fun emptyInputReturnsEmptyText() {
        assertEquals(MoodTaggedText(null, ""), MoodTagParser.parse(""))
    }

    @Test fun everyStrayTagIsRemoved() {
        assertEquals(MoodTaggedText(OrbMood.WITTY, "One two three."), MoodTagParser.parse("[mood:witty] One [mood:unknown] two [MOOD:alert] three."))
    }
}
