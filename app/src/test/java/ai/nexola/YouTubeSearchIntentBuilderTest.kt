package ai.nexola

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeSearchIntentBuilderTest {
    @Test fun trimsQueryAndTargetsOfficialApp() {
        val target = YouTubeSearchIntentBuilder.build("  Arijit Singh  ")!!
        assertEquals("com.google.android.youtube", target.packageName)
        assertEquals("Arijit Singh", target.query)
    }

    @Test fun createsEncodedOfficialResultsFallback() {
        val target = YouTubeSearchIntentBuilder.build("Bhojpuri hits & classics")!!
        assertEquals(
            "https://www.youtube.com/results?search_query=Bhojpuri+hits+%26+classics",
            target.fallbackUrl
        )
    }

    @Test fun rejectsBlankQuery() {
        assertNull(YouTubeSearchIntentBuilder.build("  "))
    }
}
