package ai.nexola.jarvis

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Small ambient Arc Reactor shown only while user-enabled Wake Word is listening
 * and the app is in the background. The window is non-focusable and non-touchable:
 * every tap/swipe is delivered to the app underneath.
 */
class OrbOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var hideTask: Runnable? = null

    fun canShow(): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    /** Ambient mode: compact orb at the right edge, never a full-screen overlay. */
    fun showAmbient() {
        main.post {
            hideTask?.let { main.removeCallbacks(it) }
            hideTask = null
            if (root != null || !canShow()) return@post

            val density = ctx.resources.displayMetrics.density
            val side = (76f * density).toInt()
            val frame = FrameLayout(ctx)
            frame.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            val orb = OrbView(ctx).apply { alpha = 0.78f; maxFps = 24 }
            frame.addView(orb, FrameLayout.LayoutParams(side, side, Gravity.CENTER))

            val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
            val lp = WindowManager.LayoutParams(
                side, side, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
                x = (4f * density).toInt()
                y = 0
            }
            try {
                wm.addView(frame, lp)
                root = frame
                frame.alpha = 0f
                frame.animate().alpha(1f).setDuration(280).start()
            } catch (_: Exception) {
                root = null
            }
        }
    }

    /** Kept as a compatibility alias for wake-triggered calls. */
    fun show() = showAmbient()

    fun hide(delayMs: Long = 0L) {
        main.post {
            hideTask?.let { main.removeCallbacks(it) }
            val task = Runnable {
                val v = root ?: return@Runnable
                v.animate().alpha(0f).setDuration(220).withEndAction {
                    try { wm.removeView(v) } catch (_: Exception) {}
                    if (root === v) root = null
                }.start()
            }
            hideTask = task
            main.postDelayed(task, delayMs)
        }
    }

    companion object {
        fun permissionIntent(ctx: Context): Intent =
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
