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
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Shows the orb over the home screen and over other apps, centered, semi transparent.
 * It only exists while Jarvis is active. All touches pass through to whatever is underneath
 * (FLAG_NOT_TOUCHABLE), so apps stay fully usable.
 * Needs the "Display over other apps" permission. It cannot draw over the lock screen,
 * the lock screen uses [VoiceLockActivity] instead.
 */
class OrbOverlay(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var hideTask: Runnable? = null

    fun canShow(): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    fun show() {
        main.post {
            hideTask?.let { main.removeCallbacks(it) }
            hideTask = null
            if (root != null || !canShow()) return@post

            val dm = ctx.resources.displayMetrics
            val side = (dm.widthPixels * 0.70f).toInt()
            val frame = FrameLayout(ctx)
            val orb = OrbView(ctx)
            orb.alpha = 0.6f
            frame.addView(orb, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
            frame.addView(
                HoloCardLayer(ctx),
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            frame.alpha = 0f

            val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            try {
                wm.addView(frame, lp)
                root = frame
                frame.animate().alpha(1f).setDuration(500).start()
            } catch (e: Exception) {
                root = null
            }
        }
    }

    fun hide(delayMs: Long = 0L) {
        main.post {
            hideTask?.let { main.removeCallbacks(it) }
            val task = Runnable {
                val v = root ?: return@Runnable
                v.animate().alpha(0f).setDuration(500).withEndAction {
                    try {
                        wm.removeView(v)
                    } catch (e: Exception) {
                    }
                    if (root === v) root = null
                }.start()
            }
            hideTask = task
            main.postDelayed(task, delayMs)
        }
    }

    companion object {
        /** Opens the system screen where the user allows "Display over other apps". */
        fun permissionIntent(ctx: Context): Intent =
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
