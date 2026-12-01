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
import android.widget.TextView

/**
 * Full-display cinematic HUD. All overlay windows are non-focusable and non-touchable:
 * taps, swipes and gestures continue to the app underneath.
 */
class OrbOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var hideTask: Runnable? = null
    private var monitor: Runnable? = null

    fun canShow(): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    fun showAmbient() {
        main.post {
            hideTask?.let(main::removeCallbacks)
            hideTask = null
            if (root != null || !canShow()) return@post

            val density = ctx.resources.displayMetrics.density
            val side = (minOf(ctx.resources.displayMetrics.widthPixels,
                ctx.resources.displayMetrics.heightPixels) / density * 0.84f * density).toInt()
            val frame = FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isClickable = false
                isFocusable = false
            }
            frame.addView(AmbientHudView(ctx), FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            frame.addView(OrbView(ctx).apply {
                alpha = 1f
                maxFps = 30
                animationSpeed = 1.15f
            }, FrameLayout.LayoutParams(side, side, Gravity.CENTER))

            val label = TextView(ctx).apply {
                text = OrbStateHolder.snap.avatar.displayName.uppercase()
                textSize = 17f
                letterSpacing = 0.22f
                gravity = Gravity.CENTER
                setTextColor(OrbStateHolder.snap.avatar.baseColor)
                setShadowLayer(18f, 0f, 0f, OrbStateHolder.snap.avatar.baseColor)
                setPadding(0, 0, 0, (ctx.resources.displayMetrics.heightPixels * 0.12f).toInt())
            }
            frame.addView(label, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = (ctx.resources.displayMetrics.heightPixels * 0.11f).toInt()
            })

            val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else WindowManager.LayoutParams.TYPE_PHONE
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }

            try {
                wm.addView(frame, lp)
                root = frame
                frame.alpha = 0f
                frame.animate().alpha(1f).setDuration(360).start()
                monitorState()
            } catch (_: Exception) {
                root = null
            }
        }
    }

    private fun monitorState() {
        monitor?.let(main::removeCallbacks)
        val task = object : Runnable {
            override fun run() {
                val v = root ?: return
                if (OrbStateHolder.snap.state == OrbState.IDLE) {
                    hide(0)
                } else {
                    main.postDelayed(this, 180)
                }
            }
        }
        monitor = task
        main.postDelayed(task, 180)
    }

    fun show() = showAmbient()

    fun hide(delayMs: Long = 0L) {
        main.post {
            hideTask?.let(main::removeCallbacks)
            monitor?.let(main::removeCallbacks)
            val task = Runnable {
                val v = root ?: return@Runnable
                v.animate().alpha(0f).setDuration(320).withEndAction {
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
