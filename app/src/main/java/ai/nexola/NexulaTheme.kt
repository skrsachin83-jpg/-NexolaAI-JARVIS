
package ai.nexola

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView

/**
 * N·E·X·U·L·A
 * CLASSIC TONY STARK JARVIS THEME
 *
 * Cinematic holographic navy environment.
 * Android Views implementation.
 */
object NexulaTheme {

    // =========================================================
    // 1. CINEMATIC COLOR PALETTE
    // =========================================================

    const val BACKGROUND = 0xFF081A2D.toInt()
    const val BACKGROUND_TOP = 0xFF102D49.toInt()
    const val BACKGROUND_BOTTOM = 0xFF061222.toInt()

    const val PANEL = 0xCC102B45.toInt()
    const val PANEL_LIGHT = 0xDD173B5A.toInt()
    const val PANEL_ACTIVE = 0xEE14527A.toInt()

    const val CYAN = 0xFF00D9FF.toInt()
    const val CYAN_BRIGHT = 0xFF83F1FF.toInt()
    const val BLUE = 0xFF168BFF.toInt()
    const val BLUE_LIGHT = 0xFF3FA9FF.toInt()
    const val BLUE_DARK = 0xFF07518B.toInt()

    const val PURPLE = 0xFF805BFF.toInt()

    const val TEXT_PRIMARY = 0xFFEAF9FF.toInt()
    const val TEXT_SECONDARY = 0xFFACCCE0.toInt()
    const val TEXT_MUTED = 0xFF7195AF.toInt()

    const val ONLINE = 0xFF38E6A0.toInt()
    const val OFFLINE = 0xFFFF5268.toInt()
    const val WARNING = 0xFFFFC45C.toInt()

    const val HUD_BORDER = 0xFF287DA5.toInt()
    const val HUD_BORDER_ACTIVE = 0xFF00D9FF.toInt()

    // =========================================================
    // 2. BRANDING
    // =========================================================

    const val BRAND_NAME = "N·E·X·U·L·A"
    const val BRAND_SUBTITLE = "PERSONAL ARTIFICIAL INTELLIGENCE"
    const val SYSTEM_NAME = "J.A.R.V.I.S. INTERFACE"

    const val WAKE_PHRASE = "Nexula"

    // =========================================================
    // 3. HOME SCREEN SPECIFICATION
    // =========================================================

    object Home {

        const val SHOW_BRAND = true
        const val SHOW_ONLINE_STATUS = true
        const val SHOW_SYSTEM_INFO = true

        const val SHOW_HOLOGRAPHIC_CORE = true
        const val ORB_SIZE_DP = 220

        const val SHOW_MAIN_ACTIONS = true
        const val MAIN_ACTION_COLUMNS = 2

        const val ACTION_CHAT = "AI CHAT"
        const val ACTION_VOICE = "LIVE VOICE"
        const val ACTION_VISION = "VISION"
        const val ACTION_PHONE = "PHONE CONTROL"

        const val SHOW_WAKE_WORD_CONTROL = true
        const val WAKE_WORD_DEFAULT_ON = false

        val NAV_ITEMS = listOf(
            "HOME",
            "CHAT",
            "VOICE",
            "TOOLS",
            "MORE"
        )
    }

    // =========================================================
    // 4. CHAT SPECIFICATION
    // =========================================================

    object Chat {

        const val INPUT_HINT = "Ask N·E·X·U·L·A..."
        const val SEND_LABEL = "SEND"

        const val SHOW_NEW_CHAT = true
        const val SHOW_HISTORY = true
        const val SHOW_COPY = true
        const val SHOW_LISTEN = true
        const val SHOW_REGENERATE = true
        const val SHOW_STOP = true
    }

    // =========================================================
    // 5. VOICE SPECIFICATION
    // =========================================================

    object Voice {

        const val SHOW_ORB = true
        const val SHOW_WAVEFORM = true
        const val SHOW_MICROPHONE_CONTROL = true
        const val SHOW_WAKE_WORD_STATUS = true

        const val IDLE = "SYSTEM STANDBY"
        const val LISTENING = "LISTENING"
        const val THINKING = "PROCESSING"
        const val SPEAKING = "SPEAKING"
    }

    // =========================================================
    // 6. MORE MENU
    // =========================================================

    val MORE_ITEMS = listOf(
        "Settings",
        "Chat History",
        "Memory",
        "Voice Settings",
        "Wake Word Settings",
        "AI Provider Status",
        "Privacy & Permissions",
        "About N·E·X·U·L·A"
    )

    // =========================================================
    // 7. DP HELPER
    // =========================================================

    fun dp(context: Context, value: Float): Int {
        return (
            value *
            context.resources.displayMetrics.density
        ).toInt()
    }

    // =========================================================
    // 8. MAIN CINEMATIC BACKGROUND
    // =========================================================

    fun screenBackground(): GradientDrawable {

        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                BACKGROUND_TOP,
                0xFF0B2540.toInt(),
                BACKGROUND,
                BACKGROUND_BOTTOM
            )
        )
    }

    // =========================================================
    // 9. HOLOGRAPHIC GRID
    // Apply as an optional background overlay.
    // =========================================================

    class HolographicGridView(
        context: Context
    ) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x263CB9E8
            strokeWidth = dp(context, 0.7f).toFloat()
            style = Paint.Style.STROKE
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            val spacing = dp(context, 28f).toFloat()

            var x = 0f
            while (x <= width) {
                canvas.drawLine(
                    x, 0f, x, height.toFloat(), paint
                )
                x += spacing
            }

            var y = 0f
            while (y <= height) {
                canvas.drawLine(
                    0f, y, width.toFloat(), y, paint
                )
                y += spacing
            }
        }
    }

    // =========================================================
    // 10. HUD PANEL
    // =========================================================

    fun panelBackground(
        context: Context,
        active: Boolean = false
    ): GradientDrawable {

        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                if (active) PANEL_ACTIVE else PANEL_LIGHT,
                PANEL,
                0xBB0A1B30.toInt()
            )
        ).apply {

            cornerRadius = dp(context, 14f).toFloat()

            setStroke(
                dp(context, if (active) 1.5f else 1f),
                if (active) HUD_BORDER_ACTIVE else HUD_BORDER
            )
        }
    }

    // =========================================================
    // 11. ACTION BUTTON
    // =========================================================

    fun actionButtonBackground(
        context: Context,
        active: Boolean = false
    ): GradientDrawable {

        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                if (active) 0xFF145B82.toInt()
                else 0xCC173B5A.toInt(),
                0xCC0C2037.toInt()
            )
        ).apply {

            cornerRadius = dp(context, 13f).toFloat()

            setStroke(
                dp(context, 1f),
                if (active) CYAN_BRIGHT else HUD_BORDER
            )
        }
    }

    // =========================================================
    // 12. PRIMARY COMMAND BUTTON
    // =========================================================

    fun primaryButtonBackground(
        context: Context
    ): GradientDrawable {

        return GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                BLUE_DARK,
                BLUE,
                0xFF087CA8.toInt()
            )
        ).apply {

            cornerRadius = dp(context, 14f).toFloat()

            setStroke(
                dp(context, 1f),
                CYAN_BRIGHT
            )
        }
    }

    // =========================================================
    // 13. SECONDARY BUTTON
    // =========================================================

    fun secondaryButtonBackground(
        context: Context
    ): GradientDrawable {

        return GradientDrawable().apply {

            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 12f).toFloat()
            setColor(PANEL)

            setStroke(
                dp(context, 1f),
                HUD_BORDER
            )
        }
    }

    // =========================================================
    // 14. REACTOR CORE BASE
    // =========================================================

    fun orbBackground(
        context: Context
    ): GradientDrawable {

        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                0xFF55E9FF.toInt(),
                0xFF087EBB.toInt(),
                0xFF123B78.toInt(),
                0xFF101C55.toInt()
            )
        ).apply {

            shape = GradientDrawable.OVAL

            setStroke(
                dp(context, 2f),
                CYAN_BRIGHT
            )
        }
    }

    // =========================================================
    // 15. HUD RINGS
    // =========================================================

    fun hudRingBackground(
        context: Context,
        active: Boolean = false
    ): GradientDrawable {

        return GradientDrawable().apply {

            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)

            setStroke(
                dp(context, if (active) 2f else 1f),
                if (active) CYAN_BRIGHT else HUD_BORDER
            )
        }
    }

    // =========================================================
    // 16. CHAT BUBBLES
    // =========================================================

    fun chatBubble(
        context: Context,
        isUser: Boolean
    ): GradientDrawable {

        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (isUser) {
                intArrayOf(
                    0xFF14527A.toInt(),
                    0xFF0C3153.toInt()
                )
            } else {
                intArrayOf(
                    0xCC153650.toInt(),
                    0xCC0A1B30.toInt()
                )
            }
        ).apply {

            cornerRadius = dp(context, 16f).toFloat()

            setStroke(
                dp(context, 1f),
                if (isUser) BLUE else HUD_BORDER
            )
        }
    }

    // =========================================================
    // 17. CHAT INPUT
    // =========================================================

    fun inputBackground(
        context: Context
    ): GradientDrawable {

        return GradientDrawable().apply {

            cornerRadius = dp(context, 24f).toFloat()
            setColor(PANEL)

            setStroke(
                dp(context, 1f),
                CYAN
            )
        }
    }

    // =========================================================
    // 18. STATUS INDICATOR
    // =========================================================

    fun statusBackground(
        context: Context,
        color: Int = ONLINE
    ): GradientDrawable {

        return GradientDrawable().apply {

            shape = GradientDrawable.OVAL
            setColor(color)

            setStroke(
                dp(context, 1f),
                CYAN_BRIGHT
            )
        }
    }

    // =========================================================
    // 19. BRAND TYPOGRAPHY
    // =========================================================

    fun styleBrand(view: TextView) {

        view.text = BRAND_NAME
        view.textSize = 25f
        view.setTextColor(CYAN_BRIGHT)

        view.typeface = Typeface.create(
            "sans-serif-light",
            Typeface.BOLD
        )

        view.letterSpacing = 0.12f
    }

    fun styleHudTitle(view: TextView) {

        view.textSize = 20f
        view.setTextColor(CYAN_BRIGHT)

        view.typeface = Typeface.create(
            "sans-serif-medium",
            Typeface.BOLD
        )

        view.letterSpacing = 0.08f
    }

    fun styleText(
        view: TextView,
        sizeSp: Float = 16f,
        color: Int = TEXT_PRIMARY,
        bold: Boolean = false
    ) {

        view.textSize = sizeSp
        view.setTextColor(color)

        view.typeface = if (bold) {
            Typeface.create(
                "sans-serif-medium",
                Typeface.BOLD
            )
        } else {
            Typeface.create(
                "sans-serif",
                Typeface.NORMAL
            )
        }
    }

    fun styleSystemLabel(view: TextView) {

        view.textSize = 11f
        view.setTextColor(TEXT_SECONDARY)
        view.letterSpacing = 0.10f

        view.typeface = Typeface.create(
            "sans-serif-medium",
            Typeface.NORMAL
        )
    }

    // =========================================================
    // 20. APPLY THEME TO ACTIVITY
    // =========================================================

    fun applyTo(activity: Activity) {

        activity.window.statusBarColor = BACKGROUND_BOTTOM
        activity.window.navigationBarColor = BACKGROUND_BOTTOM

        @Suppress("DEPRECATION")
        activity.window.decorView.systemUiVisibility = 0
    }

    // =========================================================
    // 21. APPLY BACKGROUND
    // =========================================================

    fun applyScreenBackground(view: View) {
        view.background = screenBackground()
    }

    // =========================================================
    // 22. APPLY HUD PANEL
    // =========================================================

    fun applyPanel(
        view: View,
        active: Boolean = false
    ) {

        view.background = panelBackground(
            view.context,
            active
        )
    }
}
