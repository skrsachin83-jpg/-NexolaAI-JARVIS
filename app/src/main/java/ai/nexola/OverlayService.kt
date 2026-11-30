package ai.nexola

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Small Arc Reactor overlay for other apps.
 *
 * The overlay never takes focus. Only the orb rectangle is touchable; tapping it
 * opens Nexula, while the rest of the underlying app remains usable. Microphone
 * ownership and conversation handling stay in WakeWordService/MainActivity.
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_ENABLE = "ai.nexola.overlay.ENABLE"
        const val ACTION_SHOW = "ai.nexola.overlay.SHOW"
        const val ACTION_HIDE = "ai.nexola.overlay.HIDE"
        const val ACTION_STOP = "ai.nexola.overlay.STOP"
        private const val HIDE_DELAY_MS = 2_000L

        fun enable(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).setAction(ACTION_ENABLE))
        }

        fun show(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).setAction(ACTION_SHOW))
        }

        fun hide(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).setAction(ACTION_HIDE))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlay: FrameLayout? = null
    private var receiverRegistered = false
    private val hideRunnable = Runnable { removeOverlay() }

    private val wakeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WakeWordService.BROADCAST_WAKE) showOverlay()
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val filter = IntentFilter(WakeWordService.BROADCAST_WAKE)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(wakeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(wakeReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Exception) {
            receiverRegistered = false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ENABLE -> { /* Register for wake broadcasts without showing the orb yet. */ }
            ACTION_SHOW -> showOverlay()
            ACTION_HIDE -> {
                handler.removeCallbacks(hideRunnable)
                handler.postDelayed(hideRunnable, HIDE_DELAY_MS)
            }
            ACTION_STOP -> {
                removeOverlay()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        handler.removeCallbacks(hideRunnable)
        if (overlay == null) {
            val density = resources.displayMetrics.density
            val size = (184f * density).toInt()
            val container = FrameLayout(this).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                alpha = 0f
            }
            val orb = OrbView(this).apply {
                setState(OrbView.OrbState.LISTENING)
                contentDescription = "Nexula is active"
            }
            container.addView(
                orb,
                FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            )
            val label = TextView(this).apply {
                text = "NEXULA ACTIVE"
                textSize = 9f
                letterSpacing = 0.14f
                setTextColor(android.graphics.Color.rgb(56, 214, 245))
                gravity = Gravity.CENTER
                setShadowLayer(8f, 0f, 0f, android.graphics.Color.CYAN)
            }
            val labelParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                (20f * density).toInt(),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
            container.addView(label, labelParams)

            val type = if (Build.VERSION.SDK_INT >= 26) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                size,
                size + (20f * density).toInt(),
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = (72f * density).toInt()
            }
            container.setOnClickListener {
                val launch = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                try { startActivity(launch) } catch (_: Exception) {}
            }
            try {
                windowManager?.addView(container, params)
                overlay = container
                container.animate().alpha(1f).setDuration(220L).start()
            } catch (_: Exception) {
                overlay = null
            }
        }
    }

    private fun removeOverlay() {
        val current = overlay ?: return
        overlay = null
        try {
            current.animate().cancel()
            windowManager?.removeView(current)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        removeOverlay()
        if (receiverRegistered) {
            try { unregisterReceiver(wakeReceiver) } catch (_: Exception) {}
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
