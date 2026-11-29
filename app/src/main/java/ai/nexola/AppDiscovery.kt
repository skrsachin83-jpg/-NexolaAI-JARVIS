
package ai.nexola

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

class AppDiscovery(private val context: Context) {

    data class InstalledApp(
        val name: String,
        val packageName: String
    )

    private val packageManager: PackageManager =
        context.packageManager

    /**
     * Returns apps that have a launcher activity.
     * System apps without a launcher icon are not included.
     */
    fun getInstalledApps(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val activities = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(
                    PackageManager.MATCH_DEFAULT_ONLY.toLong()
                )
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(
                intent,
                PackageManager.MATCH_DEFAULT_ONLY
            )
        }

        return activities
            .mapNotNull { resolveInfo ->
                val activityInfo = resolveInfo.activityInfo
                    ?: return@mapNotNull null

                val appName = resolveInfo.loadLabel(packageManager)
                    ?.toString()
                    ?.trim()
                    .orEmpty()

                if (appName.isBlank()) {
                    return@mapNotNull null
                }

                InstalledApp(
                    name = appName,
                    packageName = activityInfo.packageName
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.name.lowercase() }
    }

    /**
     * Finds an app by its visible name or package name.
     */
    fun findApp(query: String): InstalledApp? {
        val search = query.trim()

        if (search.isEmpty()) return null

        val apps = getInstalledApps()

        return apps.firstOrNull {
            it.name.equals(search, ignoreCase = true) ||
            it.packageName.equals(search, ignoreCase = true)
        } ?: apps.firstOrNull {
            it.name.contains(search, ignoreCase = true)
        }
    }

    /**
     * Opens an installed app by name or package name.
     */
    fun launchApp(query: String): Boolean {
        val app = findApp(query) ?: return false

        return launchPackage(app.packageName)
    }

    /**
     * Opens an app using its package name.
     */
    fun launchPackage(packageName: String): Boolean {
        return try {
            val launchIntent =
                packageManager.getLaunchIntentForPackage(packageName)
                    ?: return false

            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)

            true
        } catch (exception: Exception) {
            false
        }
    }

    /**
     * Checks whether an app can be launched.
     */
    fun isAppAvailable(query: String): Boolean {
        return findApp(query) != null
    }
}
