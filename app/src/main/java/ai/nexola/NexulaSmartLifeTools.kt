package ai.nexola

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONObject
import kotlin.concurrent.thread

/** Permission-light weather, calendar and driving-navigation bridge. */
class NexulaSmartLifeTools(private val activity: Activity) {
    fun handle(command: String, reply: (String) -> Unit): Boolean {
        val raw = command.trim()
        val c = raw.lowercase(Locale.ROOT)

        if (listOf("weather", "मौसम", "तापमान", "बारिश होगी", "बारिश का").any { c.contains(it) }) {
            val city = Regex("""(?:weather|मौसम|तापमान)(?:\s+(?:in|at|for|का|की|में))?\s+(.+)$""", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            if (city == null) {
                reply("मौसम बताने के लिए शहर का नाम बोलिए, जैसे: मौसम Katni में कैसा है?")
                return true
            }
            thread {
                val answer = fetchWeather(city)
                activity.runOnUiThread { reply(answer) }
            }
            return true
        }

        if (listOf("navigate to", "navigation to", "directions to", "drive to", "रास्ता बताओ", "नेविगेशन", "चलकर जाना", "ड्राइव करके").any { c.contains(it) }) {
            val destination = Regex("""(?:navigate to|navigation to|directions to|drive to|रास्ता बताओ|नेविगेशन|ड्राइव करके|चलकर जाना)\s*(.+)$""", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
            if (destination == null) {
                reply("कहाँ जाना है, Sir? जगह का नाम बताइए।")
                return true
            }
            try {
                val uri = Uri.parse("google.navigation:q=" + Uri.encode(destination) + "&mode=d")
                activity.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps"))
                reply("Google Maps में $destination के लिए ड्राइविंग नेविगेशन खोल दिया है। सड़क पर ध्यान रखिए; निर्देश Maps से सुनिए।")
            } catch (_: Exception) {
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(destination) + "&travelmode=driving")))
                    reply("Maps में $destination का रास्ता खोल दिया है।")
                } catch (_: Exception) { reply("Sir, इस फोन में Maps नहीं खुल पाया।") }
            }
            return true
        }

        if (listOf("open calendar", "show calendar", "calendar खोल", "कैलेंडर खोल", "मेरा कैलेंडर").any { c.contains(it) }) {
            try {
                activity.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR))
                reply("आपका Calendar खोल दिया है।")
            } catch (_: Exception) { reply("इस फोन में Calendar app नहीं मिली।") }
            return true
        }

        if (listOf("add event", "create event", "schedule meeting", "calendar event", "इवेंट जोड़", "मीटिंग जोड़", "कैलेंडर में").any { c.contains(it) }) {
            val title = raw.replace(Regex("(?i)^(please\\s+)?(add|create|schedule)\\s+(an?\\s+)?(event|meeting)\\s*"), "")
                .replace(Regex("^(कैलेंडर में|इवेंट जोड़ो|मीटिंग जोड़ो)\\s*"), "")
                .trim().ifBlank { "New event" }
            try {
                val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE, title)
                    .putExtra(CalendarContract.Events.DESCRIPTION, "Created with Nexula")
                activity.startActivity(intent)
                reply("Calendar में “$title” का event draft खोल दिया है। तारीख और समय जाँचकर Save दबाइए।")
            } catch (_: Exception) { reply("Calendar event बनाने के लिए कोई Calendar app उपलब्ध नहीं है।") }
            return true
        }
        return false
    }

    private fun fetchWeather(city: String): String {
        try {
            val encoded = URLEncoder.encode(city, "UTF-8")
            val geo = requestJson("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json")
            val results = geo.optJSONArray("results") ?: return "$city का स्थान नहीं मिला। शहर का नाम दोबारा बताइए।"
            if (results.length() == 0) return "$city का स्थान नहीं मिला।"
            val place = results.getJSONObject(0)
            val lat = place.getDouble("latitude")
            val lon = place.getDouble("longitude")
            val name = place.optString("name", city)
            val country = place.optString("country", "")
            val forecast = requestJson("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m&timezone=auto")
            val current = forecast.optJSONObject("current") ?: return "मौसम सेवा से अभी डेटा नहीं मिला।"
            val temp = current.optDouble("temperature_2m")
            val feels = current.optDouble("apparent_temperature")
            val humidity = current.optInt("relative_humidity_2m")
            val wind = current.optDouble("wind_speed_10m")
            val rain = current.optDouble("precipitation")
            val code = current.optInt("weather_code")
            return name + (if (country.isNotBlank()) ", " + country else "") + " में अभी " + String.format(Locale.ROOT, "%.1f", temp) + "°C है; महसूस " + String.format(Locale.ROOT, "%.1f", feels) + "°C जैसा हो रहा है। " + weatherDescription(code) + " नमी " + humidity + "% और हवा " + String.format(Locale.ROOT, "%.0f", wind) + " km/h है; वर्षा " + String.format(Locale.ROOT, "%.1f", rain) + " mm।"
        } catch (e: Exception) {
            return "मौसम की जानकारी अभी नहीं मिल पाई: " + (e.message ?: "network error")
        }
    }

    private fun requestJson(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent", "NexulaAndroid/1.0")
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: error("HTTP $code")
            if (code !in 200..299) error("HTTP $code")
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    private fun weatherDescription(code: Int): String = when (code) {
        0 -> "आसमान साफ है"
        1, 2 -> "आंशिक बादल हैं"
        3 -> "बादल छाए हैं"
        45, 48 -> "कोहरा है"
        51, 53, 55, 56, 57 -> "हल्की बूंदाबांदी है"
        61, 63, 65, 66, 67 -> "बारिश हो रही है"
        71, 73, 75, 77 -> "बर्फबारी है"
        80, 81, 82 -> "बारिश की बौछारें हैं"
        85, 86 -> "बर्फ की बौछारें हैं"
        95, 96, 99 -> "गरज-चमक के साथ तूफान है"
        else -> "मौसम की स्थिति सामान्य है"
    }
}
