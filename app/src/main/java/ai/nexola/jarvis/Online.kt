package ai.nexola.jarvis

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class WeatherInfo(val tempC: Int, val desc: String)

/** Free, key-less sources: Open-Meteo for weather, Google News RSS (Hindi) for headlines. */
object Online {

    /** Used when location permission is not granted. CHANGE THESE to your city. */
    var defaultLat = 28.6139
    var defaultLon = 77.2090

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun weather(ctx: Context, cb: (WeatherInfo?) -> Unit) {
        val loc = lastLocation(ctx)
        val lat = loc?.latitude ?: defaultLat
        val lon = loc?.longitude ?: defaultLon
        io.execute {
            val w = try {
                val j = JSONObject(
                    get(
                        "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                            "&current=temperature_2m,weather_code&timezone=auto"
                    )
                )
                val cur = j.getJSONObject("current")
                WeatherInfo(cur.getDouble("temperature_2m").roundToInt(), describe(cur.getInt("weather_code")))
            } catch (e: Exception) {
                null
            }
            main.post { cb(w) }
        }
    }

    fun news(cb: (List<String>) -> Unit) {
        io.execute {
            val titles = try {
                parseTitles(get("https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi"))
            } catch (e: Exception) {
                emptyList()
            }
            main.post { cb(titles) }
        }
    }

    private fun parseTitles(xml: String): List<String> {
        val p = XmlPullParserFactory.newInstance().newPullParser()
        p.setInput(StringReader(xml))
        val out = ArrayList<String>()
        var inItem = false
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT && out.size < 3) {
            if (ev == XmlPullParser.START_TAG) {
                if (p.name == "item") inItem = true
                else if (inItem && p.name == "title") {
                    val raw = p.nextText().trim()
                    out.add(raw.substringBeforeLast(" - ").ifEmpty { raw })
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "item") {
                inItem = false
            }
            ev = p.next()
        }
        return out
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "NexolaAI")
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastLocation(ctx: Context): Location? {
        val ok = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { p ->
                try {
                    lm.getLastKnownLocation(p)
                } catch (e: Exception) {
                    null
                }
            }
            .maxByOrNull { it.time }
    }

    private fun describe(code: Int): String = when (code) {
        0 -> "साफ़ आसमान"
        1, 2 -> "हल्के बादल"
        3 -> "बादल छाए हैं"
        45, 48 -> "कोहरा"
        in 51..57 -> "हल्की बूँदाबाँदी"
        in 61..67 -> "बारिश"
        in 71..77 -> "बर्फ़बारी"
        in 80..82 -> "बौछारें"
        in 95..99 -> "आँधी-तूफ़ान"
        else -> "मौसम सामान्य"
    }
}
