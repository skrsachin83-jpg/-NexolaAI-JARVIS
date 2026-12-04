
package ai.nexola

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings

class PhoneControl(private val context: Context) {

    private val appDiscovery = AppDiscovery(context)

    private fun launchIntent(intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            if (intent.resolveActivity(context.packageManager) == null) {
                return false
            }

            context.startActivity(intent)
            true
        } catch (exception: Exception) {
            false
        }
    }

    /**
     * Opens the phone dialer.
     * It does not place a call automatically.
     */
    fun openDialer(phoneNumber: String? = null): Boolean {
        val intent = Intent(Intent.ACTION_DIAL)

        if (!phoneNumber.isNullOrBlank()) {
            intent.data = Uri.parse("tel:${Uri.encode(phoneNumber)}")
        }

        return launchIntent(intent)
    }

    /**
     * Opens the default camera application.
     */
    fun openCamera(): Boolean {
        return launchIntent(
            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        )
    }

    /**
     * Opens Android device settings.
     */
    fun openSettings(): Boolean {
        return launchIntent(
            Intent(Settings.ACTION_SETTINGS)
        )
    }

    /**
     * Opens the app-specific settings page.
     */
    fun openAppSettings(): Boolean {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )

        return launchIntent(intent)
    }

    /** Opens the official YouTube app's search results; browser search is the only fallback. */
    fun openYouTubeSearch(query: String): Boolean {
        val clean = query.trim()
        if (clean.isBlank()) return false
        val appIntent = Intent(Intent.ACTION_SEARCH).apply {
            setPackage("com.google.android.youtube")
            putExtra("query", clean)
        }
        if (launchIntent(appIntent)) return true
        val fallback = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(clean))
        )
        return launchIntent(fallback)
    }

    /**
     * Opens a web search using an available search handler.
     */
    fun openWebSearch(query: String): Boolean {
        if (query.isBlank()) return false

        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra("query", query.trim())
        }

        if (launchIntent(intent)) return true

        return openBrowserSearch(query)
    }

    private fun openBrowserSearch(query: String): Boolean {
        val url = Uri.parse(
            "https://www.google.com/search?q=" +
                Uri.encode(query.trim())
        )

        return launchIntent(
            Intent(Intent.ACTION_VIEW, url)
        )
    }

    /**
     * Opens the Android document picker.
     */
    fun openFilePicker(): Boolean {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

        return launchIntent(intent)
    }

    /**
     * Opens an installed application by its visible name.
     */
    fun openApp(appName: String): Boolean {
        return appDiscovery.launchApp(appName)
    }

    /**
     * Opens an installed application by package name.
     */
    fun openPackage(packageName: String): Boolean {
        return appDiscovery.launchPackage(packageName)
    }

    /**
     * Checks whether an app is available on this device.
     */
    fun isAppAvailable(appName: String): Boolean {
        return appDiscovery.isAppAvailable(appName)
    }
}
