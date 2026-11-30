package ai.nexola

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * A lightweight, Canvas-drawn Arc Reactor for Nexula.
 * It uses no image assets or third-party libraries.
 */
class OrbView @JvmOverloads constructor(
    context: Context,
    attrs: android.util.AttributeSet? = null
) : View(context, attrs) {

    enum class OrbState {
        LISTENING,
        THINKING,
        SPEAKING
    }

    private val steel = Color.rgb(91, 113, 132)       // #5B7184
    private val darkSteel = Color.rgb(22, 34, 47)     // #16222F
    private val cyan = Color.rgb(56, 214, 245)        // #38D6F5
    private val lightCyan = Color.rgb(214, 248, 255)  // #D6F8FF
    private val white = Color.WHITE

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ringRect = RectF(-96.5f, -96.5f, 96.5f, 96.5f)
    private val innerRect = RectF(-67f, -67f, 67f, 67f)
    private val choreographer = Choreographer.getInstance()

    private var orbState = OrbState.LISTENING
    private var fromMode = 0f
    private var targetMode = 0f
    private var transitionStartedAt = 0L
    private val transitionDurationMs = 720f

    private var coilRotation = 0f
    private var tickRotation = 0f
    private var animationSeconds = 0f
    private var lastFrameNanos = 0L
    private var frameScheduled = false

    private var targetLevel = 0f
    private var smoothedLevel = 0f

    private data class MoodVisual(
        val color: Int, val glow: Float, val rotationSpeed: Float, val breathingPeriod: Float
    )
    private var targetMood = OrbMood.CALM
    private var fromMoodVisual = moodVisual(OrbMood.CALM)
    private var moodTransitionStartedAt = 0L
    private val moodTransitionDurationMs = 950f
    private var frameMoodColor = OrbMood.CALM.color
    private var frameLightMoodColor = Color.rgb(214, 248, 255)
    private var frameGlow = OrbMood.CALM.glow
    private var frameBreathingPeriod = OrbMood.CALM.breathingPeriod
    private var bootStartedAt = 0L
    private var bootCompletion: (() -> Unit)? = null
    private val bootDurationMs = 4500L

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameScheduled = false
            if (!canAnimate()) {
                lastFrameNanos = 0L
                return
            }

            if (lastFrameNanos != 0L) {
                val delta = ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f)
                    .coerceIn(0f, 0.05f)
                animationSeconds += delta
                val now = SystemClock.uptimeMillis()
                val mood = moodAt(now)
                coilRotation += delta * mood.rotationSpeed
                tickRotation -= delta * mood.rotationSpeed * 0.16f
                val blend = (1f - exp(-delta * 7f)).coerceIn(0f, 1f)
                smoothedLevel += (targetLevel - smoothedLevel) * blend
            }
            lastFrameNanos = frameTimeNanos
            if (bootStartedAt != 0L && SystemClock.uptimeMillis() - bootStartedAt >= bootDurationMs) {
                bootStartedAt = 0L
                val completed = bootCompletion
                bootCompletion = null
                completed?.invoke()
            }
            invalidate()
            scheduleFrame()
        }
    }

    init {
        contentDescription = "Nexula Arc Reactor"
        setWillNotDraw(false)
    }

    /** Change the reactor state. Visual values ease smoothly over 720 ms. */
    fun setState(state: OrbState) {
        if (orbState == state) return

        val now = SystemClock.uptimeMillis()
        fromMode = modeAt(now)
        targetMode = modeFor(state)
        orbState = state

        if (ValueAnimator.areAnimatorsEnabled()) {
            transitionStartedAt = now
        } else {
            fromMode = targetMode
            transitionStartedAt = 0L
        }
        invalidate()
        updateFrameLoop()
    }

    /** Smoothly change the orb's color, glow, rotation speed and breathing rhythm. */
    fun setMood(mood: OrbMood) {
        if (targetMood == mood && moodTransitionStartedAt == 0L) return
        val now = SystemClock.uptimeMillis()
        fromMoodVisual = moodAt(now)
        targetMood = mood
        moodTransitionStartedAt = if (ValueAnimator.areAnimatorsEnabled()) now else 0L
        if (moodTransitionStartedAt == 0L) fromMoodVisual = moodVisual(mood)
        updateFrameLoop()
        invalidate()
    }

    /** Play the 4.5-second staged reactor boot sequence. */
    fun startBootSequence(onComplete: (() -> Unit)? = null) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            bootStartedAt = 0L
            bootCompletion = null
            invalidate()
            onComplete?.invoke()
            return
        }
        bootStartedAt = SystemClock.uptimeMillis()
        bootCompletion = onComplete
        updateFrameLoop()
        invalidate()
    }

    fun cancelBootSequence() {
        bootStartedAt = 0L
        bootCompletion = null
        invalidate()
    }

    /** Optional voice/microphone level, clamped to 0..1. */
    fun setLevel(level: Float) {
        targetLevel = level.coerceIn(0f, 1f)
        updateFrameLoop()
        invalidate()
    }

    private fun moodVisual(mood: OrbMood) = MoodVisual(
        mood.color, mood.glow, mood.rotationSpeed, mood.breathingPeriod
    )

    private fun moodAt(now: Long): MoodVisual {
        if (moodTransitionStartedAt == 0L) return moodVisual(targetMood)
        val progress = ((now - moodTransitionStartedAt) / moodTransitionDurationMs).coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        val target = moodVisual(targetMood)
        val value = MoodVisual(
            blendColor(fromMoodVisual.color, target.color, eased),
            fromMoodVisual.glow + (target.glow - fromMoodVisual.glow) * eased,
            fromMoodVisual.rotationSpeed + (target.rotationSpeed - fromMoodVisual.rotationSpeed) * eased,
            fromMoodVisual.breathingPeriod + (target.breathingPeriod - fromMoodVisual.breathingPeriod) * eased
        )
        if (progress >= 1f) {
            fromMoodVisual = target
            moodTransitionStartedAt = 0L
        }
        return value
    }

    private fun blendColor(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return Color.argb(
            (Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * t).toInt(),
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt()
        )
    }

    private fun moodColorWithAlpha(alpha: Int): Int {
        val voiceGlow = (frameGlow + smoothedLevel * 0.38f).coerceIn(0f, 1.5f)
        return Color.argb(
            (alpha * voiceGlow).toInt().coerceIn(0, 255),
            Color.red(frameMoodColor), Color.green(frameMoodColor), Color.blue(frameMoodColor)
        )
    }

    private fun bootStageAlpha(progress: Float, start: Float, end: Float): Int {
        val amount = ((progress - start) / (end - start)).coerceIn(0f, 1f)
        return ((amount * amount * (3f - 2f * amount)) * 255f).toInt()
    }

    private fun drawBootLayer(canvas: Canvas, alpha: Int, draw: () -> Unit) {
        if (alpha <= 0) return
        val save = canvas.saveLayerAlpha(-130f, -130f, 130f, 130f, alpha)
        draw()
        canvas.restoreToCount(save)
    }

    private fun modeFor(state: OrbState): Float = when (state) {
        OrbState.LISTENING -> 0f
        OrbState.THINKING -> 1f
        OrbState.SPEAKING -> 2f
    }

    private fun modeAt(now: Long): Float {
        if (transitionStartedAt == 0L) return targetMode
        val progress = ((now - transitionStartedAt) / transitionDurationMs).coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)
        val value = fromMode + (targetMode - fromMode) * eased
        if (progress >= 1f) {
            fromMode = targetMode
            transitionStartedAt = 0L
        }
        return value
    }

    private fun coilSpeed(mode: Float): Float {
        return when {
            mode <= 1f -> 0.09f + (0.24f - 0.09f) * mode
            else -> 0.24f + (0.13f - 0.24f) * (mode - 1f)
        }
    }

    private fun canAnimate(): Boolean {
        return isAttachedToWindow &&
            isShown &&
            windowVisibility == VISIBLE &&
            ValueAnimator.areAnimatorsEnabled()
    }

    private fun updateFrameLoop() {
        if (canAnimate()) {
            scheduleFrame()
        } else {
            stopFrameLoop()
        }
    }

    private fun scheduleFrame() {
        if (!frameScheduled && canAnimate()) {
            frameScheduled = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun stopFrameLoop() {
        if (frameScheduled) {
            choreographer.removeFrameCallback(frameCallback)
            frameScheduled = false
        }
        lastFrameNanos = 0L
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateFrameLoop()
    }

    override fun onDetachedFromWindow() {
        stopFrameLoop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateFrameLoop()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateFrameLoop()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val scale = min(width, height) / 250f
        val save = canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)

        val now = SystemClock.uptimeMillis()
        val mode = modeAt(now)
        val mood = moodAt(now)
        frameMoodColor = mood.color
        frameLightMoodColor = blendColor(mood.color, Color.WHITE, 0.48f)
        frameGlow = mood.glow
        frameBreathingPeriod = mood.breathingPeriod
        val thinkingWeight = (1f - abs(mode - 1f)).coerceIn(0f, 1f)
        val speakingWeight = (mode - 1f).coerceIn(0f, 1f)

        if (bootStartedAt == 0L) {
            drawHousing(canvas)
            drawTicks(canvas)
            drawCoils(canvas)
            drawInnerRings(canvas, thinkingWeight)
            drawThinkingSweep(canvas, thinkingWeight)
            drawSpeakingRipples(canvas, speakingWeight)
            drawCore(canvas, mode, speakingWeight)
        } else {
            val progress = ((now - bootStartedAt).toFloat() / bootDurationMs).coerceIn(0f, 1f)
            drawBootLayer(canvas, bootStageAlpha(progress, 0f, 0.22f)) { drawHousing(canvas) }
            drawBootLayer(canvas, bootStageAlpha(progress, 0.14f, 0.40f)) { drawTicks(canvas) }
            drawBootLayer(canvas, bootStageAlpha(progress, 0.32f, 0.62f)) { drawCoils(canvas) }
            drawBootLayer(canvas, bootStageAlpha(progress, 0.55f, 0.82f)) {
                drawInnerRings(canvas, thinkingWeight)
                drawThinkingSweep(canvas, thinkingWeight)
            }
            drawBootLayer(canvas, bootStageAlpha(progress, 0.76f, 1f)) {
                drawSpeakingRipples(canvas, speakingWeight)
                drawCore(canvas, mode, speakingWeight)
            }
        }

        canvas.restoreToCount(save)
    }

    private fun drawHousing(canvas: Canvas) {
        paint.shader = null
        paint.pathEffect = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f
        paint.color = darkSteel
        canvas.drawCircle(0f, 0f, 116f, paint)

        paint.strokeWidth = 2.2f
        paint.color = steel
        canvas.drawCircle(0f, 0f, 119f, paint)

        paint.strokeWidth = 1.1f
        paint.color = moodColorWithAlpha(190)
        canvas.drawCircle(0f, 0f, 114f, paint)

        paint.strokeWidth = 1.2f
        paint.color = moodColorWithAlpha(155)
        canvas.drawCircle(0f, 0f, 80f, paint)
    }

    private fun drawTicks(canvas: Canvas) {
        paint.shader = null
        paint.pathEffect = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.35f

        val save = canvas.save()
        canvas.rotate(Math.toDegrees(tickRotation.toDouble()).toFloat())
        for (i in 0 until 72) {
            val angle = (i * 5f) * (PI.toFloat() / 180f)
            val longTick = i % 6 == 0
            val inner = if (longTick) 119f else 121.5f
            val outer = 124f
            val x1 = kotlin.math.cos(angle) * inner
            val y1 = kotlin.math.sin(angle) * inner
            val x2 = kotlin.math.cos(angle) * outer
            val y2 = kotlin.math.sin(angle) * outer
            paint.color = if (longTick) {
                moodColorWithAlpha(225)
            } else {
                Color.argb(125, 91, 113, 132)
            }
            paint.strokeWidth = if (longTick) 1.8f else 1.0f
            canvas.drawLine(x1, y1, x2, y2, paint)
        }
        canvas.restoreToCount(save)
    }

    private fun drawCoils(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        paint.pathEffect = null
        paint.strokeCap = Paint.Cap.BUTT
        paint.strokeWidth = 29f
        paint.shader = SweepGradient(
            0f,
            0f,
            intArrayOf(darkSteel, steel, frameLightMoodColor, steel, darkSteel),
            floatArrayOf(0f, 0.24f, 0.5f, 0.76f, 1f)
        )

        val save = canvas.save()
        canvas.rotate(Math.toDegrees(coilRotation.toDouble()).toFloat())
        for (i in 0 until 10) {
            val start = i * 36f + 4f
            canvas.drawArc(ringRect, start, 28f, false, paint)
        }
        canvas.restoreToCount(save)
        paint.shader = null
        paint.strokeCap = Paint.Cap.ROUND

        paint.strokeWidth = 1.5f
        paint.color = moodColorWithAlpha(220)
        canvas.drawCircle(0f, 0f, 81.5f, paint)
        paint.color = moodColorWithAlpha(190)
        canvas.drawCircle(0f, 0f, 111f, paint)

        paint.strokeWidth = 0.8f
        paint.color = Color.argb(115, 214, 248, 255)
        canvas.drawCircle(0f, 0f, 96.5f, paint)
    }

    private fun drawInnerRings(canvas: Canvas, thinkingWeight: Float) {
        paint.style = Paint.Style.STROKE
        paint.shader = null
        paint.pathEffect = DashPathEffect(floatArrayOf(2.5f, 5f), animationSeconds * 1.5f)
        paint.strokeWidth = 1.15f
        paint.color = Color.argb(150, 91, 113, 132)
        canvas.drawCircle(0f, 0f, 65f, paint)
        paint.pathEffect = null

        paint.strokeWidth = 2.2f
        paint.color = moodColorWithAlpha(170)
        canvas.drawCircle(0f, 0f, 51f, paint)

        paint.strokeWidth = 0.9f
        paint.color = Color.argb(110, Color.red(frameLightMoodColor), Color.green(frameLightMoodColor), Color.blue(frameLightMoodColor))
        canvas.drawCircle(0f, 0f, 44f, paint)

        if (thinkingWeight > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.8f
            paint.color = Color.argb((65f * thinkingWeight).toInt(), 214, 248, 255)
            canvas.drawCircle(0f, 0f, 72f, paint)
        }
    }

    private fun drawThinkingSweep(canvas: Canvas, weight: Float) {
        if (weight <= 0.01f) return
        paint.style = Paint.Style.STROKE
        paint.pathEffect = null
        paint.strokeWidth = 3.2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.shader = SweepGradient(
            0f,
            0f,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, frameLightMoodColor, frameMoodColor),
            floatArrayOf(0f, 0.62f, 0.88f, 1f)
        )
        val save = canvas.save()
        canvas.rotate((animationSeconds * 22f) % 360f)
        canvas.drawArc(innerRect, 0f, 74f, false, paint)
        canvas.restoreToCount(save)
        paint.shader = null
        paint.color = Color.WHITE
        paint.strokeCap = Paint.Cap.ROUND
    }

    private fun drawSpeakingRipples(canvas: Canvas, weight: Float) {
        if (weight <= 0.01f) return
        paint.shader = null
        paint.pathEffect = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f

        for (i in 0 until 3) {
            val phase = ((animationSeconds / 4.8f) + i / 3f) % 1f
            val radius = 34f + phase * 43f
            val fade = ((1f - phase) * 115f * weight).toInt().coerceIn(0, 115)
            paint.color = moodColorWithAlpha(fade)
            canvas.drawCircle(0f, 0f, radius, paint)
        }
    }

    private fun drawCore(canvas: Canvas, mode: Float, speakingWeight: Float) {
        val breathPeriod = frameBreathingPeriod
        val breath = sin((2f * PI.toFloat() * animationSeconds) / breathPeriod)
        val calmScale = 1f + 0.045f * breath

        val pseudoVoice = 0.22f + 0.18f * (0.5f + 0.5f * sin(animationSeconds * 4.7f))
        val voiceAmount = (if (speakingWeight > 0.1f) pseudoVoice else smoothedLevel * 0.9f)
            .coerceIn(0f, 0.65f)
        val voiceScale = 1f + (0.018f + voiceAmount * 0.045f) *
            sin(animationSeconds * 5.3f)
        val voiceReactiveWeight = if (speakingWeight > 0.1f) {
            speakingWeight
        } else {
            smoothedLevel.coerceIn(0f, 1f)
        }
        val coreScale = calmScale + (voiceScale - calmScale) * voiceReactiveWeight

        paint.style = Paint.Style.FILL
        paint.pathEffect = null
        paint.shader = RadialGradient(
            0f,
            0f,
            49f,
            intArrayOf(
                moodColorWithAlpha(85),
                moodColorWithAlpha(42),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(0f, 0f, 49f, paint)

        paint.shader = RadialGradient(
            -5f,
            -7f,
            34f,
            intArrayOf(white, frameLightMoodColor, frameMoodColor, Color.argb(0, Color.red(frameMoodColor), Color.green(frameMoodColor), Color.blue(frameMoodColor))),
            floatArrayOf(0f, 0.28f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.save()
        canvas.scale(coreScale, coreScale)
        canvas.drawCircle(0f, 0f, 31f, paint)
        paint.shader = null

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(225, 255, 255, 255)
        canvas.drawCircle(-5f, -7f, 7.5f, paint)
        canvas.restore()
        paint.shader = null
    }
}
