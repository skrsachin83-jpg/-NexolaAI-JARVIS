package ai.nexola

import android.graphics.Color

/**
 * Visual personality of the Arc Reactor. All values are interpolated by OrbView,
 * so changing mood never causes an abrupt color, glow, speed or breathing jump.
 */
enum class OrbMood(
    val color: Int,
    val glow: Float,
    val rotationSpeed: Float,
    val breathingPeriod: Float
) {
    CALM(Color.rgb(56, 214, 245), 0.95f, 0.09f, 4.6f),
    HAPPY(Color.rgb(255, 197, 61), 1.08f, 0.14f, 2.8f),
    SERIOUS(Color.rgb(106, 165, 255), 0.88f, 0.06f, 5.2f),
    WITTY(Color.rgb(192, 132, 252), 1.12f, 0.16f, 2.2f),
    ALERT(Color.rgb(255, 90, 95), 1.25f, 0.22f, 1.2f),
    NIGHT(Color.rgb(42, 143, 165), 0.28f, 0.04f, 6.5f)
}
