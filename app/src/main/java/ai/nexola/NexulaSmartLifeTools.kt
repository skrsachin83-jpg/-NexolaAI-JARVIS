package ai.nexola

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.content.ContentUris
import java.util.Calendar
import ai.nexola.jarvis.CalendarAnswerFormatter
import ai.nexola.jarvis.CalendarEvent
import ai.nexola.jarvis.CalendarReadRange
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import org.json.JSONObject
import kotlin.concurrent.thread

/** Permission-light weather, calendar and driving-navigation bridge. */
class NexulaSmartLifeTools(private val activity: Activity) {
    companion object { private const val REQUEST_LOCATION = 706; private const val REQUEST_CALENDAR = 707 }
    private var pendingLocationReply: ((String) -> Unit)? = null
    private var pendingCalendarReply: ((String) -> Unit)? = null
    private var pendingCalendarRange: CalendarReadRange? = null
    private var pendingCalendarAddress: String = "Sir"

    fun onPermissionResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode == REQUEST_CALENDAR) {
            val callback = pendingCalendarReply ?: return true
            val range = pendingCalendarRange ?: CalendarReadRange.TODAY
            pendingCalendarReply = null
            pendingCalendarRange = null
            val address = pendingCalendarAddress
            pendingCalendarAddress = "Sir"
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                readCalendarEvents(range, pendingCalendarAddress, callback)
            } else {
                callback("$address, Calendar permission नहीं मिली। आपकी meetings नहीं पढ़ी गईं। Android Settings में Nexula के लिए Calendar अनुमति दे सकते हैं।")
            }
            return true
        }
        if (requestCode != REQUEST_LOCATION) return false
        val callback = pendingLocationReply ?: return true
        pendingLocationReply = null
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) locate(callback)
        else callback("लोकेशन अनुमति नहीं मिली। Android Settings में Nexula के लिए Location अनुमति दें।")
        return true
    }

    private fun requestLocation(reply: (String) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            activity.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locate(reply)
        } else {
            pendingLocationReply = reply
            activity.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
        }
    }

    @Suppress("MissingPermission")
    private fun locate(reply: (String) -> Unit) {
        val manager = activity.getSystemService(Activity.LOCATION_SERVICE) as LocationManager
        val provider = when {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (provider == null) { reply("फोन की Location बंद है। कृपया Location चालू करके फिर पूछिए।"); return }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.getCurrentLocation(provider, CancellationSignal(), activity.mainExecutor) { location ->
                if (location == null) reply("अभी लोकेशन नहीं मिल पाई। GPS चालू करके खुले स्थान पर दोबारा कोशिश करें।")
                else reply(formatLocation(location))
            }
        } else {
            val last = manager.getLastKnownLocation(provider)
            if (last != null) reply(formatLocation(last))
            else {
                val listener = object : android.location.LocationListener {
                    override fun onLocationChanged(location: Location) {
                        try { manager.removeUpdates(this) } catch (_: Exception) {}
                        reply(formatLocation(location))
                    }
                    @Deprecated("Deprecated by Android")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                try { manager.requestSingleUpdate(provider, listener, Looper.getMainLooper()) }
                catch (_: Exception) { reply("फोन से लोकेशन प्राप्त नहीं हो सकी।") }
            }
        }
    }

    private fun formatLocation(location: Location): String {
        val place = try {
            @Suppress("DEPRECATION")
            val found = android.location.Geocoder(activity, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)
            found?.firstOrNull()?.let { listOfNotNull(it.subLocality, it.locality, it.subAdminArea, it.adminArea, it.countryName).distinct().joinToString(", ") }
        } catch (_: Exception) { null }
        return "आपकी वर्तमान लोकेशन" + (if (!place.isNullOrBlank()) " $place" else "") +
            " है। Latitude: %.5f, Longitude: %.5f".format(Locale.ROOT, location.latitude, location.longitude)
    }

    /** Read events only from the on-device CalendarContract provider. No OAuth or writes. */
    fun readCalendar(range: CalendarReadRange, address: String, reply: (String) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            readCalendarEvents(range, address, reply)
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Calendar access")
            .setMessage("Nexula को आपके फोन के Calendar में आज, कल या अगला event पढ़ने के लिए केवल READ access चाहिए। कोई event बनाया, बदला या हटाया नहीं जाएगा और Google sign-in की जरूरत नहीं है।")
            .setNegativeButton("अभी नहीं") { _, _ ->
                reply("$address, Calendar permission नहीं दी गई, इसलिए मैं आपका schedule नहीं पढ़ सकती।")
            }
            .setPositiveButton("अनुमति दें") { _, _ ->
                pendingCalendarReply = reply
                pendingCalendarRange = range
                pendingCalendarAddress = address
                activity.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQUEST_CALENDAR)
            }
            .show()
    }

    private fun readCalendarEvents(range: CalendarReadRange, address: String, reply: (String) -> Unit) {
        thread {
            val answer = try {
                val start = Calendar.getInstance()
                when (range) {
                    CalendarReadRange.TODAY -> Unit
                    CalendarReadRange.TOMORROW -> start.add(Calendar.DAY_OF_YEAR, 1)
                    CalendarReadRange.NEXT_EVENT -> Unit
                }
                if (range != CalendarReadRange.NEXT_EVENT) {
                    start.set(Calendar.HOUR_OF_DAY, 0)
                    start.set(Calendar.MINUTE, 0)
                    start.set(Calendar.SECOND, 0)
                    start.set(Calendar.MILLISECOND, 0)
                }
                val begin = start.timeInMillis
                val end = Calendar.getInstance().apply {
                    timeInMillis = begin
                    if (range == CalendarReadRange.NEXT_EVENT) add(Calendar.DAY_OF_YEAR, 90)
                    else add(Calendar.DAY_OF_YEAR, 1)
                }.timeInMillis
                val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                    .appendPath(begin.toString()).appendPath(end.toString()).build()
                val projection = arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.EVENT_LOCATION,
                    CalendarContract.Instances.ALL_DAY
                )
                val events = mutableListOf<CalendarEvent>()
                activity.contentResolver.query(uri, projection, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { cursor ->
                    val titleIndex = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                    val beginIndex = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                    val endIndex = cursor.getColumnIndex(CalendarContract.Instances.END)
                    val locationIndex = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                    val allDayIndex = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                    while (cursor.moveToNext() && events.size < 30) {
                        val eventStart = cursor.getLong(beginIndex)
                        if (range == CalendarReadRange.NEXT_EVENT && eventStart < System.currentTimeMillis()) continue
                        events += CalendarEvent(
                            title = if (titleIndex >= 0) cursor.getString(titleIndex).orEmpty() else "",
                            beginMillis = eventStart,
                            endMillis = if (endIndex >= 0) cursor.getLong(endIndex) else eventStart,
                            location = if (locationIndex >= 0) cursor.getString(locationIndex) else null,
                            allDay = allDayIndex >= 0 && cursor.getInt(allDayIndex) == 1
                        )
                    }
                }
                CalendarAnswerFormatter.format(range, events, address)
            } catch (error: SecurityException) {
                "$address, Calendar access उपलब्ध नहीं है। कृपया permission दोबारा जाँचें।"
            } catch (error: Exception) {
                "$address, Calendar पढ़ते समय समस्या आई: ${error.message ?: "unknown error"}"
            }
            activity.runOnUiThread { reply(answer) }
        }
    }

    fun handle(command: String, reply: (String) -> Unit): Boolean {
        val raw = command.trim()
        val c = raw.lowercase(Locale.ROOT)

        if (listOf("where am i", "my location", "current location", "मेरी लोकेशन", "मेरा लोकेशन", "मैं कहाँ हूँ", "मैं कहां हूं", "अभी कहाँ हूँ", "अभी कहां हूं", "लोकेशन बताओ", "लोकेशन क्या है").any { c.contains(it) }) {
            requestLocation(reply)
            return true
        }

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
