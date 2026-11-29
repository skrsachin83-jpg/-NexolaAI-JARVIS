
package ai.nexola

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class JarvisVisionView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onChooseImage()
        fun onCameraRequested()
        fun onAnalyzeImage(imageUri: Uri, question: String)
        fun onGenerateImage(prompt: String)
        fun onSaveGeneratedImage(uri: Uri)
    }

    var listener: Listener? = null

    private val navy = Color.rgb(7, 22, 40)
    private val panel = Color.rgb(15, 43, 68)
    private val cyan = Color.rgb(0, 220, 255)
    private val white = Color.rgb(225, 243, 255)
    private val muted = Color.rgb(135, 174, 200)

    private lateinit var preview: ImageView
    private lateinit var placeholder: TextView
    private lateinit var questionInput: EditText
    private lateinit var analyzeButton: Button
    private lateinit var generateButton: Button
    private lateinit var saveButton: Button
    private var generatedImageUri: Uri? = null
    private lateinit var resultText: TextView

    private var selectedImageUri: Uri? = null

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        setBackgroundColor(navy)

        createHeader()
        createImagePreview()
        createImageControls()
        createQuestionInput()
        createAnalyzeButton()
    }

    private fun createHeader() {
        val title = TextView(context).apply {
            text = NexulaTheme.BRAND_NAME
            textSize = 24f
            letterSpacing = 0.14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(context).apply {
            text = "J.A.R.V.I.S. VISION SYSTEM"
            textSize = 10f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(20))
        }

        addView(title)
        addView(subtitle)
    }

    private fun createImagePreview() {
        val previewContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            background = roundedBackground(panel, 18)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val frame = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = roundedBackground(navy, 12)
        }

        val imageArea = LinearLayout(context).apply {
            gravity = Gravity.CENTER
        }

        val imageStack = android.widget.FrameLayout(context)

        preview = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            adjustViewBounds = true
        }

        placeholder = TextView(context).apply {
            text = "N\n\nIMAGE INPUT REQUIRED"
            textSize = 14f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(35), dp(12), dp(35))
        }

        imageStack.addView(
            preview,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        imageStack.addView(
            placeholder,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        imageArea.addView(
            imageStack,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(230)
            )
        )

        frame.addView(
            imageArea,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT
            )
        )

        previewContainer.addView(
            frame,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(250)
            )
        )

        val caption = TextView(context).apply {
            text = "VISION INPUT PREVIEW"
            textSize = 9f
            letterSpacing = 0.12f
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(4))
        }

        previewContainer.addView(caption)

        addView(
            previewContainer,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createImageControls() {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }

        val galleryButton = createButton("GALLERY") {
            listener?.onChooseImage()
        }

        val cameraButton = createButton("CAMERA") {
            listener?.onCameraRequested()
        }

        row.addView(
            galleryButton,
            LayoutParams(0, dp(48), 1f).apply {
                rightMargin = dp(5)
            }
        )

        row.addView(
            cameraButton,
            LayoutParams(0, dp(48), 1f).apply {
                leftMargin = dp(5)
            }
        )

        addView(
            row,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        )
    }

    private fun createQuestionInput() {
        val label = TextView(context).apply {
            text = "ASK NEXULA ABOUT THIS IMAGE"
            textSize = 10f
            letterSpacing = 0.10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            setPadding(dp(3), dp(20), dp(3), dp(8))
        }

        addView(label)

        questionInput = EditText(context).apply {
            hint = "Describe this image, read text, identify objects..."
            textSize = 13f
            setTextColor(white)
            setHintTextColor(muted)
            gravity = Gravity.TOP
            minLines = 3
            maxLines = 5
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = roundedBackground(panel, 12)
        }

        addView(
            questionInput,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun createAnalyzeButton() {
        analyzeButton = createButton("ANALYZE IMAGE") {
            val uri = selectedImageUri ?: return@createButton

            listener?.onAnalyzeImage(
                uri,
                questionInput.text.toString().trim()
            )
        }

        analyzeButton.isEnabled = false
        analyzeButton.alpha = 0.45f

        addView(
            analyzeButton,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(54)
            ).apply {
                topMargin = dp(16)
            }
        )

        generateButton = createButton("GENERATE NEW IMAGE") {
            val prompt = questionInput.text.toString().trim()
            if (prompt.isBlank()) {
                setAnalysisResult("Sir, पहले बताइए कैसी image बनानी है।")
            } else {
                listener?.onGenerateImage(prompt)
            }
        }
        addView(generateButton, LayoutParams(LayoutParams.MATCH_PARENT, dp(54)).apply {
            topMargin = dp(10)
        })

        saveButton = createButton("SAVE GENERATED IMAGE") {
            generatedImageUri?.let { listener?.onSaveGeneratedImage(it) }
        }
        saveButton.visibility = View.GONE
        addView(saveButton, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)).apply {
            topMargin = dp(8)
        })

        resultText = TextView(context).apply {
            text = "NEXULA VISION RESULT WILL APPEAR HERE"
            textSize = 13f
            setTextColor(white)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundedBackground(panel, 12)
            setTextIsSelectable(true)
        }
        addView(resultText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
    }

    private fun createButton(
        label: String,
        action: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cyan)
            background = roundedBackground(panel, 12)
            stateListAnimator = null
            setOnClickListener { action() }
        }
    }

    fun setImageUri(uri: Uri?) {
        generatedImageUri = null
        if (::saveButton.isInitialized) saveButton.visibility = View.GONE
        selectedImageUri = uri

        if (uri == null) {
            preview.setImageDrawable(null)
            preview.visibility = View.GONE
            placeholder.visibility = View.VISIBLE
            analyzeButton.isEnabled = false
            analyzeButton.alpha = 0.45f
            return
        }

        try {
            preview.setImageURI(uri)
            preview.visibility = View.VISIBLE
            placeholder.visibility = View.GONE
            analyzeButton.isEnabled = true
            analyzeButton.alpha = 1f
        } catch (error: Exception) {
            selectedImageUri = null
            preview.visibility = View.GONE
            placeholder.visibility = View.VISIBLE
            analyzeButton.isEnabled = false
            analyzeButton.alpha = 0.45f
        }
    }

    fun setGeneratedImageUri(uri: Uri) {
        setImageUri(uri)
        generatedImageUri = uri
        saveButton.visibility = View.VISIBLE
    }

    fun setGenerationEnabled(enabled: Boolean) {
        generateButton.isEnabled = enabled
        generateButton.alpha = if (enabled) 1f else 0.45f
    }

    fun setAnalysisEnabled(enabled: Boolean) {
        analyzeButton.isEnabled = enabled
        analyzeButton.alpha = if (enabled) 1f else 0.45f
    }

    fun setAnalysisResult(result: String) {
        resultText.text = result
        setAnalysisEnabled(selectedImageUri != null)
    }

    fun setQuestion(question: String) {
        questionInput.setText(question)
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(1), Color.argb(75, 0, 220, 255))
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
