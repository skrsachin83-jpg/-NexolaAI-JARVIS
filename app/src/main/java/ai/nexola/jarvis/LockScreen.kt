package ai.nexola.jarvis

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout

/** Full-screen lock-screen HUD; no branding or controls, only the active avatar name. */
class VoiceLockActivity : Activity(), OrbStateHolder.StateListener {
    private val main = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { if (OrbStateHolder.snap.state == OrbState.IDLE) finish() }

    override fun onOrbStateChanged(state: OrbState) {
        main.removeCallbacks(hideTask)
        if (state == OrbState.IDLE) main.postDelayed(hideTask, OrbBehaviorPolicy.ORB_HIDE_DELAY_MS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!OrbBehaviorPolicy.shouldDraw(OrbStateHolder.snap.state)) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.isHapticFeedbackEnabled = false

        val root = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.TRANSPARENT) }
        root.addView(AmbientHudView(this), FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val side = (minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 0.84f).toInt()
        root.addView(OrbView(this).apply { animationSpeed = 1.15f; maxFps = 30 },
            FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        setContentView(root)
        OrbStateHolder.addStateListener(this)
        if (OrbStateHolder.snap.state == OrbState.IDLE) onOrbStateChanged(OrbState.IDLE)
    }

    override fun onDestroy() {
        OrbStateHolder.removeStateListener(this)
        main.removeCallbacks(hideTask)
        super.onDestroy()
    }
}

/** Android may require a full-screen-intent notification to show over the keyguard. */
object LockScreenLauncher {
    private const val CHANNEL = "nexola_lock"
    private const val ID = 7711

    fun launch(ctx: Context) {
        if (!OrbBehaviorPolicy.shouldDraw(OrbStateHolder.snap.state)) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Nexola lock screen", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)
            ch.enableVibration(false)
            nm.createNotificationChannel(ch)
        }
        val intent = Intent(ctx, VoiceLockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        val pi = PendingIntent.getActivity(ctx, 1, intent, flags)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, CHANNEL)
            else Notification.Builder(ctx)
        val n = builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nexola")
            .setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .setAutoCancel(true)
            .build()
        nm.notify(ID, n)
        Handler(Looper.getMainLooper()).postDelayed({ nm.cancel(ID) }, 4000)
    }

    fun close(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ID)
    }
}
