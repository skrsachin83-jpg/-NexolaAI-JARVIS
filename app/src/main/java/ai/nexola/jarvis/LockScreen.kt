package ai.nexola.jarvis

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Shown on top of the lock screen when Jarvis is called while the phone is locked.
 * Closes by itself a few seconds after Jarvis goes idle.
 */
class VoiceLockActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())

    private val check = object : Runnable {
        override fun run() {
            val s = OrbStateHolder.snap
            if (s.state == OrbState.IDLE && System.currentTimeMillis() - s.idleSince > 4000) {
                finish()
            } else {
                main.postDelayed(this, 1000)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.argb(235, 5, 10, 18))
        val side = (resources.displayMetrics.widthPixels * 0.78f).toInt()
        root.addView(OrbView(this), FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        root.addView(
            HoloCardLayer(this),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        setContentView(root)
        main.postDelayed(check, 6000)
    }

    override fun onDestroy() {
        main.removeCallbacks(check)
        super.onDestroy()
    }
}

/**
 * Android 10+ blocks starting an activity from the background, so we start it with a silent
 * full screen intent notification. Needs the USE_FULL_SCREEN_INTENT permission in the manifest.
 */
object LockScreenLauncher {
    private const val CHANNEL = "nexola_lock"
    private const val ID = 7711

    fun launch(ctx: Context) {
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
        val n = builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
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
