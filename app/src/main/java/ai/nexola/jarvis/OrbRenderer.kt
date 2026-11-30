package ai.nexola.jarvis

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

object OrbPalette {
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt()
        )
    }

    /** Mood tints the avatar's own base color. */
    fun color(a: Avatar, m: OrbMood): Int = when (m) {
        OrbMood.CALM -> a.baseColor
        OrbMood.HAPPY -> mix(a.baseColor, 0xFFFFC53D.toInt(), 0.6f)
        OrbMood.SERIOUS -> mix(a.baseColor, 0xFF6AA5FF.toInt(), 0.5f)
        OrbMood.WITTY -> mix(a.baseColor, 0xFFC084FC.toInt(), 0.55f)
        OrbMood.ALERT -> if (a == Avatar.ULTRON) 0xFFFFEBE6.toInt() else 0xFFFF5A5F.toInt()
        OrbMood.NIGHT -> mix(a.baseColor, Color.BLACK, 0.4f)
    }

    fun glow(m: OrbMood): Float = when (m) {
        OrbMood.CALM -> 0.9f
        OrbMood.HAPPY -> 1.1f
        OrbMood.SERIOUS -> 0.85f
        OrbMood.WITTY -> 1.0f
        OrbMood.ALERT -> 1.2f
        OrbMood.NIGHT -> 0.45f
    }

    fun speedMul(m: OrbMood): Float = when (m) {
        OrbMood.CALM -> 1f
        OrbMood.HAPPY -> 1.4f
        OrbMood.SERIOUS -> 0.65f
        OrbMood.WITTY -> 1.6f
        OrbMood.ALERT -> 2.0f
        OrbMood.NIGHT -> 0.45f
    }

    fun breathMul(m: OrbMood): Float = when (m) {
        OrbMood.CALM -> 1f
        OrbMood.HAPPY -> 0.6f
        OrbMood.SERIOUS -> 1.15f
        OrbMood.WITTY -> 0.55f
        OrbMood.ALERT -> 0.3f
        OrbMood.NIGHT -> 1.4f
    }
}

/** Draws the Arc Reactor orb. Pure Canvas, no libraries. Units are a 400x400 design box. */
class OrbRenderer {
    private var t = 0f
    private var rotA = 0f
    private var rotB = 0f
    private var rotC = 0f
    private var sweepDeg = 0f
    private var cR = 56f
    private var cG = 214f
    private var cB = 245f
    private var glow = 0.9f
    private var speed = 0.14f
    private var period = 4.6f
    private var level = 0f
    private var ripple = 0f
    private var think = 0f
    private var shown = 0f
    private var boot = 1f
    private var booting = false
    private var lastNonce = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val outer = RectF(-114f, -114f, 114f, 114f)
    private val inner = RectF(-80f, -80f, 80f, 80f)
    private val scanRect = RectF(-120f, -120f, 120f, 120f)
    private val dash = DashPathEffect(floatArrayOf(3f, 7f), 0f)

    fun isVisible(): Boolean = shown > 0.01f

    private fun deg(rad: Float): Float = rad * 57.29578f

    fun draw(c: Canvas, w: Int, h: Int, dtIn: Float, s: OrbSnapshot, animate: Boolean) {
        val sd = dtIn.coerceIn(0f, 0.1f)
        val md = if (animate) sd else 0f
        t += md
        val k = 1f - 0.03f.pow(sd)

        val tc = OrbPalette.color(s.avatar, s.mood)
        cR += (Color.red(tc) - cR) * k
        cG += (Color.green(tc) - cG) * k
        cB += (Color.blue(tc) - cB) * k
        glow += (OrbPalette.glow(s.mood) - glow) * k

        var targetSpeed = s.avatar.rotation * OrbPalette.speedMul(s.mood)
        targetSpeed *= when (s.state) {
            OrbState.THINKING -> 2.2f
            OrbState.SPEAKING -> 1.3f
            else -> 1f
        }
        speed += (targetSpeed - speed) * k
        period += (s.avatar.breathSeconds * OrbPalette.breathMul(s.mood) - period) * k
        think += ((if (s.state == OrbState.THINKING) 1f else 0f) - think) * k
        ripple += ((if (s.state == OrbState.SPEAKING) 1f else 0f) - ripple) * k

        var target = s.level
        if (s.state == OrbState.SPEAKING && target < 0.05f) {
            target = (0.5f + 0.5f * sin(t * 7f)) * (0.45f + 0.55f * abs(sin(t * 2.3f + 1f)))
        }
        level += (target - level) * (1f - 0.001f.pow(sd))
        shown += ((if (s.state != OrbState.IDLE) 1f else 0f) - shown) * (1f - 0.02f.pow(sd))

        if (s.bootNonce != lastNonce) {
            lastNonce = s.bootNonce
            boot = 0f
            booting = true
        }
        if (booting) {
            boot += sd / 4.5f
            if (boot >= 1f) {
                boot = 1f
                booting = false
            }
        }
        if (shown < 0.01f) return

        val spin = 1f + (if (booting) 3f * (1f - boot) else 0f)
        rotA += speed * spin * md
        rotB -= speed * 0.7f * spin * md
        rotC += speed * 0.4f * spin * md
        sweepDeg += 70f * md

        val breath = 1f + 0.045f * sin(t * 2f * PI.toFloat() / period)
        val flick = 0.97f + 0.03f * sin(t * 9.1f)
        val gl = glow * breath * flick * (1f + level * 0.4f)

        fun col(a: Float): Int =
            Color.argb((a.coerceIn(0f, 1f) * shown * 255f).toInt(), cR.toInt(), cG.toInt(), cB.toInt())

        fun steel(rgb: Int, a: Float): Int =
            Color.argb((a.coerceIn(0f, 1f) * shown * 255f).toInt(), Color.red(rgb), Color.green(rgb), Color.blue(rgb))

        fun ly(start: Float): Float = ((boot - start) / 0.2f).coerceIn(0f, 1f)

        fun fresh(style: Paint.Style, width: Float) {
            paint.reset()
            paint.isAntiAlias = true
            paint.style = style
            paint.strokeWidth = width
        }

        c.save()
        val sc = min(w, h) / 400f
        c.translate(w / 2f, h / 2f)
        c.scale(sc, sc)

        // background glow
        fresh(Paint.Style.FILL, 0f)
        paint.shader = RadialGradient(
            0f, 0f, 200f,
            intArrayOf(col(0.30f * gl * ly(0.6f)), col(0.08f * gl * ly(0.6f)), col(0f)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(0f, 0f, 200f, paint)

        // steel housing
        val a0 = ly(0f)
        fresh(Paint.Style.STROKE, 18f)
        paint.shader = LinearGradient(
            -170f, -170f, 170f, 170f,
            intArrayOf(steel(0x5B7184, a0), steel(0x1D2A38, a0), steel(0x0D141D, a0), steel(0x6C8398, a0)),
            floatArrayOf(0f, 0.35f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(0f, 0f, 160f, paint)
        fresh(Paint.Style.STROKE, 1.2f)
        paint.color = col(0.35f * gl * a0)
        c.drawCircle(0f, 0f, 169.5f, paint)
        paint.color = col(0.25f * gl * a0)
        c.drawCircle(0f, 0f, 150.5f, paint)

        // tick ring
        c.save()
        c.rotate(deg(rotC))
        for (i in 0 until 72) {
            val a = i / 72f * 2f * PI.toFloat()
            val long = i % 6 == 0
            val r2 = if (long) 126f else 131f
            fresh(Paint.Style.STROKE, if (long) 1.6f else 0.9f)
            paint.color = col((if (long) 0.7f else 0.35f) * gl * ly(0.2f))
            c.drawLine(cos(a) * 137f, sin(a) * 137f, cos(a) * r2, sin(a) * r2, paint)
        }
        c.restore()

        // thinking sweep
        if (think > 0.02f) {
            for (j in 0 until 30) {
                val f = j / 30f
                fresh(Paint.Style.STROKE, 3f)
                paint.color = col(0.75f * (1f - f) * think)
                c.drawArc(scanRect, sweepDeg - f * 80f, 3f, false, paint)
            }
        }

        // 10 coil segments
        val gap = 9.7f
        val span = 36f - gap
        c.save()
        c.rotate(deg(rotA))
        for (n in 0 until 10) {
            val start = n * 36f + gap / 2f
            path.reset()
            path.arcTo(outer, start, span)
            path.arcTo(inner, start + span, -span)
            path.close()
            fresh(Paint.Style.FILL, 0f)
            paint.color = OrbPalette.mix(
                Color.rgb(0x16, 0x22, 0x2F), Color.rgb(cR.toInt(), cG.toInt(), cB.toInt()),
                (0.38f * gl).coerceIn(0f, 1f)
            )
            paint.alpha = (ly(0.4f) * shown * 255f).toInt()
            c.drawPath(path, paint)
            fresh(Paint.Style.STROKE, 1.2f)
            paint.color = col(0.55f * gl * ly(0.4f))
            c.drawPath(path, paint)
        }
        c.restore()

        // glowing inner ring
        val a6 = ly(0.6f)
        fresh(Paint.Style.STROKE, 14f)
        paint.color = col(0.18f * gl * a6)
        c.drawCircle(0f, 0f, 70f, paint)
        fresh(Paint.Style.STROKE, 5f)
        paint.color = col(0.9f * gl * a6)
        c.drawCircle(0f, 0f, 70f, paint)

        // dashed ring, or sharp star ring for spiky avatars (Ultron)
        c.save()
        c.rotate(deg(rotB))
        if (s.avatar.spiky) {
            path.reset()
            for (i in 0 until 24) {
                val a = i / 24f * 2f * PI.toFloat()
                val rr = if (i % 2 == 0) 56f else 44f
                val x = cos(a) * rr
                val y = sin(a) * rr
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            fresh(Paint.Style.STROKE, 1.6f)
            paint.color = col(0.9f * gl * a6)
            c.drawPath(path, paint)
        } else {
            fresh(Paint.Style.STROKE, 1.4f)
            paint.pathEffect = dash
            paint.color = col(0.75f * gl * a6)
            c.drawCircle(0f, 0f, 58f, paint)
        }
        c.restore()

        // core
        val a8 = ly(0.8f)
        val cr = 46f * (1f + level * 0.35f) * breath
        fresh(Paint.Style.FILL, 0f)
        paint.shader = RadialGradient(
            0f, 0f, cr,
            intArrayOf(
                steel(0xFFFFFF, a8), steel(0xF0FCFF, a8 * 0.97f),
                col(0.65f * a8), col(0f)
            ),
            floatArrayOf(0f, 0.28f, 0.62f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(0f, 0f, cr, paint)
        fresh(Paint.Style.FILL, 0f)
        paint.shader = RadialGradient(
            0f, 0f, cr * 2.3f,
            intArrayOf(col(0.35f * gl * a8), col(0.35f * gl * a8), col(0f)),
            floatArrayOf(0f, 0.43f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(0f, 0f, cr * 2.3f, paint)

        // speaking ripples
        if (ripple > 0.02f) {
            for (q in 0 until 3) {
                val ph = ((t / 3.6f) + q / 3f) % 1f
                fresh(Paint.Style.STROKE, 1.5f)
                paint.color = col(0.5f * (1f - ph) * ripple)
                c.drawCircle(0f, 0f, 62f + ph * 100f, paint)
            }
        }
        c.restore()
    }
}
