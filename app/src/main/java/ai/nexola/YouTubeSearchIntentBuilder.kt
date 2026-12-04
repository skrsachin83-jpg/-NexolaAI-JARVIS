package ai.nexola

import java.net.URLEncoder

data class YouTubeSearchTarget(
    val packageName: String,
    val query: String,
    val fallbackUrl: String
)

object YouTubeSearchIntentBuilder {
    const val OFFICIAL_PACKAGE = "com.google.android.youtube"

    fun build(query: String): YouTubeSearchTarget? {
        val clean = query.trim()
        if (clean.isBlank()) return null
        val encoded = URLEncoder.encode(clean, "UTF-8")
        return YouTubeSearchTarget(
            packageName = OFFICIAL_PACKAGE,
            query = clean,
            fallbackUrl = "https://www.youtube.com/results?search_query=$" + "encoded"
        )
    }
}
