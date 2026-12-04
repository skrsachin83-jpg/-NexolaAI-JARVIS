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
 * Full-display cinematic HUD. All overlay windows are non-focusable and non-touchable:
 * taps, swipes and gestures continue to the app underneath.
 */
class OrbOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var hideTask: Runnable? = null

    fun canShow(): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    fun showAmbient() {
        main.post {
            if (!OrbBehaviorPolicy.shouldDraw(OrbStateHolder.snap.state)) return@post
            hideTask?.let(main::removeCallbacks)
            hideTask = null
            if (!canShow()) {
                CallDebugLog.record(ctx, "Overlay permission missing")
                CallFallbackNotifier.post(ctx, OrbStateHolder.snap.avatar.name)
                return@post
            }
            val existing = root
            if (existing != null) {
                existing.animate().cancel()
                existing.alpha = 1f
                return@post
            }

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
                frame.alpha = 1f
            } catch (e: Exception) {
                root = null
                CallDebugLog.record(ctx, "Overlay addView failed: " + e.javaClass.simpleName)
                CallFallbackNotifier.post(ctx, OrbStateHolder.snap.avatar.name)
            }
        }
    }

    fun show() = showAmbient()

    fun hide(delayMs: Long = OrbBehaviorPolicy.ORB_HIDE_DELAY_MS) {
        main.post {
            hideTask?.let(main::removeCallbacks)
            val task = Runnable {
                val v = root ?: return@Runnable
                try { wm.removeView(v) } catch (_: Exception) {
                    try { wm.removeViewImmediate(v) } catch (_: Exception) {}
                }
                if (root === v) root = null
                hideTask = null
            }
            hideTask = task
            if (delayMs <= 0L) task.run() else main.postDelayed(task, delayMs)
        }
    }

    companion object {
        fun permissionIntent(ctx: Context): Intent =
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
