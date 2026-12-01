package ai.nexola.jarvis

import android.content.Context
import android.graphics.Canvas
import android.provider.Settings
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View

/**
 * The orb. Invisible and idle (no drawing, almost no CPU) until the controller moves the
 * state away from IDLE. Reads [OrbStateHolder.snap] every frame.
 */
class OrbView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {

    private val renderer = OrbRenderer()

    /** 30 is enough for a calm orb and saves battery. */
    var maxFps = 30

    /** Multiplies animation time without changing the artwork or frame smoothness. */
    var animationSpeed = 1f

    private var running = false
    private var lastNs = 0L
    private var dt = 0f
    private var animate = true

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val snap = OrbStateHolder.snap
            if (snap.state == OrbState.IDLE && !renderer.isVisible()) {
                lastNs = 0L
                Choreographer.getInstance().postFrameCallbackDelayed(this, 250)
                return
            }
            if (lastNs == 0L) lastNs = frameTimeNanos
            val gap = frameTimeNanos - lastNs
            if (gap >= 1_000_000_000L / maxFps.coerceAtLeast(1)) {
                dt = (gap / 1_000_000_000f) * animationSpeed.coerceIn(0.1f, 2f)
                lastNs = frameTimeNanos
                invalidate()
            }
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun start() {
        if (running) return
        running = true
        lastNs = 0L
        Choreographer.getInstance().postFrameCallback(callback)
    }

    private fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(callback)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animate = Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) != 0f
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        renderer.draw(canvas, width, height, dt, OrbStateHolder.snap, animate)
        dt = 0f
    }
}
