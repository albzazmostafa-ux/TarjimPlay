package tarjimplay.app.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import tarjimplay.app.R
import tarjimplay.app.remoteplay.HdmiInputs
import tarjimplay.app.settings.AppSettings

/**
 * Subtitle appearance, plus the image source (Remote Play or one of the TV's own HDMI inputs).
 * Only these keys are written here; registration data is never touched by this screen.
 *
 * Every control on this screen shares one visual language, so a person using the TV remote can
 * always tell apart two different things that used to look the same:
 * - FOCUS (styleOption): which row the D-pad is currently on, shown by a bold color fill —
 *   purely about navigation, not about any value being changed yet.
 * - ACTIVE (a checkmark, added/removed only when a choice is actually made with OK): which
 *   option is actually turned on or selected right now, independent of where focus happens to be.
 */
class SettingsActivity : Activity() {

    private lateinit var settings: AppSettings
    private lateinit var preview: TextView
    private val refreshers = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#050B14"))
            setPadding(dp(48), dp(28), dp(48), dp(28))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.title_settings)
            setTextColor(Color.parseColor("#1E90FF"))
            textSize = 28f
            setPadding(0, 0, 0, dp(12))
        })

        preview = TextView(this).apply {
            text = getString(R.string.settings_preview)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        root.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        addColors(root)
        addStepper(root, R.string.set_font_size, 16, 72, 2,
            { settings.subtitleFontSize }, { settings.subtitleFontSize = it })
        addStepper(root, R.string.set_bg_opacity, 0, 100, 5,
            { settings.subtitleBgOpacity }, { settings.subtitleBgOpacity = it })
        addStepper(root, R.string.set_width, 30, 100, 5,
            { settings.subtitleWidthPercent }, { settings.subtitleWidthPercent = it })
        addStepper(root, R.string.set_vertical, 5, 96, 2,
            { settings.subtitleVerticalPercent }, { settings.subtitleVerticalPercent = it })
        addPresets(root)
        addToggle(root, R.string.set_cover,
            { settings.subtitleCover }, { settings.subtitleCover = it })
        addToggle(root, R.string.set_stable_wait,
            { settings.stableWait }, { settings.stableWait = it })
        addToggle(root, R.string.set_roi,
            { settings.roiEnabled }, { settings.roiEnabled = it })

        addHdmiSelector(root)
        addToggle(root, R.string.set_projection,
            { settings.projectionEnabled }, { settings.projectionEnabled = it })

        root.addView(TextView(this).apply {
            text = getString(R.string.section_tts)
            setTextColor(Color.parseColor("#1E90FF"))
            textSize = 20f
            setPadding(0, dp(16), 0, dp(4))
        })
        addToggle(root, R.string.set_tts_enabled,
            { settings.ttsEnabled }, { settings.ttsEnabled = it })
        addStepper(root, R.string.set_tts_speed, 50, 200, 10,
            { (settings.ttsSpeed * 100).toInt() }, { settings.ttsSpeed = it / 100f })

        root.addView(Button(this).apply {
            text = getString(R.string.btn_back)
            isFocusable = true
            setOnClickListener { finish() }
        }.also { styleOption(it) }, LinearLayout.LayoutParams(dp(240), dp(52)).apply { topMargin = dp(16) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#050B14"))
            addView(root)
        })
        refresh()
    }

    private fun refresh() {
        preview.textSize = settings.subtitleFontSize.toFloat()
        preview.setTextColor(settings.subtitleColor)
        val percent = if (settings.subtitleCover) 100 else settings.subtitleBgOpacity
        preview.setBackgroundColor(Color.argb(percent.coerceIn(0, 100) * 255 / 100, 0, 0, 0))
        refreshers.forEach { it() }
    }

    private fun addColors(parent: LinearLayout) {
        parent.addView(TextView(this).apply {
            text = getString(R.string.set_color)
            setTextColor(Color.WHITE)
            textSize = 18f
            setPadding(0, dp(6), 0, dp(4))
        })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val colors = intArrayOf(
            Color.WHITE,
            Color.parseColor("#FFD400"),
            Color.parseColor("#00E5FF"),
            Color.parseColor("#39FF14"),
            Color.parseColor("#FF4FA3"),
        )
        for (color in colors) {
            // A color swatch's own background IS its content (the color being offered), so it
            // cannot be replaced by the shared dark/blue focus fill the way a normal button's
            // background can — doing so would hide the very thing the person is choosing
            // between. Focus and "this is the active color" are instead shown by a border and a
            // checkmark here, layered on top of the real color, keeping the same visual
            // language (bold border = focused, ✓ = active) without losing the color itself.
            val normalSwatch = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(8).toFloat()
            }
            val focusedSwatch = GradientDrawable().apply {
                setColor(color)
                setStroke(dp(3), Color.parseColor("#FFFFFF"))
                cornerRadius = dp(8).toFloat()
            }
            val swatch = Button(this).apply {
                isFocusable = true
                background = normalSwatch
                setOnClickListener {
                    settings.subtitleColor = color
                    refresh()
                }
                setOnFocusChangeListener { _, hasFocus ->
                    background = if (hasFocus) focusedSwatch else normalSwatch
                }
            }
            refreshers.add {
                swatch.text = if (settings.subtitleColor == color) "\u2713" else ""
                swatch.setTextColor(if (color == Color.WHITE || color == Color.parseColor("#FFD400")) Color.BLACK else Color.WHITE)
            }
            row.addView(swatch, LinearLayout.LayoutParams(dp(64), dp(44)).apply {
                setMargins(dp(4), 0, dp(4), 0)
            })
        }
        parent.addView(row)
    }

    private fun addStepper(
        parent: LinearLayout,
        label: Int,
        min: Int,
        max: Int,
        step: Int,
        get: () -> Int,
        set: (Int) -> Unit,
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(TextView(this).apply {
            text = getString(label)
            setTextColor(Color.WHITE)
            textSize = 18f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val value = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
        }
        val minus = Button(this).apply {
            text = "-"
            isFocusable = true
            setOnClickListener {
                set((get() - step).coerceAtLeast(min))
                refresh()
            }
        }.also { styleOption(it) }
        val plus = Button(this).apply {
            text = "+"
            isFocusable = true
            setOnClickListener {
                set((get() + step).coerceAtMost(max))
                refresh()
            }
        }.also { styleOption(it) }
        refreshers.add { value.text = get().toString() }
        row.addView(minus, LinearLayout.LayoutParams(dp(64), dp(48)))
        row.addView(value, LinearLayout.LayoutParams(dp(80), LinearLayout.LayoutParams.WRAP_CONTENT))
        row.addView(plus, LinearLayout.LayoutParams(dp(64), dp(48)))
        parent.addView(row)
    }

    private fun addPresets(parent: LinearLayout) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val presets = arrayOf(
            R.string.preset_top to 12,
            R.string.preset_middle to 50,
            R.string.preset_bottom to 88,
        )
        for ((label, percent) in presets) {
            val btn = Button(this).apply {
                isFocusable = true
                setOnClickListener {
                    settings.subtitleVerticalPercent = percent
                    refresh()
                }
            }
            styleOption(btn)
            refreshers.add {
                val active = settings.subtitleVerticalPercent == percent
                btn.text = if (active) "${getString(label)}  \u2713" else getString(label)
            }
            row.addView(btn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        parent.addView(row)
    }

    private fun addToggle(parent: LinearLayout, label: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
        val button = Button(this).apply {
            isFocusable = true
            setOnClickListener {
                set(!get())
                refresh()
            }
        }
        styleOption(button)
        refreshers.add {
            // The checkmark alone says whether this is on, independent of focus color — so a
            // person can tell "is this active?" at a glance, without needing to first move the
            // remote onto it to see any state text.
            button.text = if (get()) "${getString(label)}  \u2713" else getString(label)
        }
        parent.addView(button, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(6) })
    }

    /**
     * Picks between Remote Play and one of the TV's own HDMI passthrough inputs, listed live via
     * [HdmiInputs.list] (android.media.tv.TvInputManager) — not a fixed "HDMI 1..4", since the
     * real number and order depend entirely on what this specific TV reports.
     */
    private fun addHdmiSelector(parent: LinearLayout) {
        parent.addView(TextView(this).apply {
            text = getString(R.string.label_image_source)
            setTextColor(Color.parseColor("#1E90FF"))
            textSize = 20f
            setPadding(0, dp(16), 0, dp(4))
        })
        parent.addView(TextView(this).apply {
            text = getString(R.string.hdmi_help)
            setTextColor(Color.parseColor("#AABBCC"))
            textSize = 13f
            setPadding(0, 0, 0, dp(8))
        })

        val inputs = HdmiInputs.list(this)
        val options = listOf(0 to getString(R.string.source_remote_play)) +
            inputs.map { it.port to it.label }

        for ((port, label) in options) {
            val btn = Button(this).apply {
                isFocusable = true
                setOnClickListener { settings.hdmiPort = port; refresh() }
            }
            styleOption(btn)
            refreshers.add {
                val active = settings.hdmiPort == port
                btn.text = if (active) "$label  \u2713" else label
            }
            parent.addView(btn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ).apply { topMargin = dp(6) })
        }
        if (inputs.isEmpty()) {
            parent.addView(TextView(this).apply {
                text = getString(R.string.hdmi_none_found)
                setTextColor(Color.parseColor("#AABBCC"))
                textSize = 13f
                setPadding(0, dp(4), 0, dp(4))
            })
        }
    }

    /**
     * The one shared focus style for every plain option button on this screen (toggles,
     * steppers, presets, the HDMI source rows, the back button):
     * - Unfocused: dark, calm background (#151921) with light gray-white text (#E2E8F0).
     * - Focused: vivid blue fill (#1D4ED8) with a 2dp white border, bold pure-white text
     *   (#FFFFFF), and a white side marker on the start edge, shown only while focused.
     * This is about navigation only. Whether an option is actually turned on is shown
     * separately, by a checkmark each control's own refresher adds to or removes from its
     * text — the two never share the same visual signal, so they cannot be confused.
     */
    private fun styleOption(button: Button) {
        val cornerRadius = dp(6).toFloat()

        val unfocusedBackground = GradientDrawable().apply {
            setColor(Color.parseColor("#151921"))
            this.cornerRadius = cornerRadius
        }
        val focusedBackground = GradientDrawable().apply {
            setColor(Color.parseColor("#1D4ED8"))
            setStroke(dp(2), Color.parseColor("#FFFFFF"))
            this.cornerRadius = cornerRadius
        }
        val focusMarker = GradientDrawable().apply {
            setColor(Color.parseColor("#FFFFFF"))
            setSize(dp(4), dp(28))
        }

        fun showUnfocused() {
            button.background = unfocusedBackground
            button.setTextColor(Color.parseColor("#E2E8F0"))
            button.typeface = Typeface.DEFAULT
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null)
            button.compoundDrawablePadding = 0
        }

        fun showFocused() {
            button.background = focusedBackground
            button.setTextColor(Color.parseColor("#FFFFFF"))
            button.typeface = Typeface.DEFAULT_BOLD
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(focusMarker, null, null, null)
            button.compoundDrawablePadding = dp(10)
        }

        showUnfocused()
        button.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) showFocused() else showUnfocused()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
