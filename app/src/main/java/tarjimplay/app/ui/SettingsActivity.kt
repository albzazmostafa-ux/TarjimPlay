package tarjimplay.app.ui

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import tarjimplay.app.R
import tarjimplay.app.settings.AppSettings

/** Subtitle appearance and reading options. Built in code so every control is reachable with the TV remote. */
class SettingsActivity : Activity() {

    private lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#050B14"))
            setPadding(dp(48), dp(32), dp(48), dp(32))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.title_settings)
            setTextColor(Color.parseColor("#1E90FF"))
            textSize = 28f
            setPadding(0, 0, 0, dp(16))
        })

        addStepper(root, R.string.set_font_size, 16, 48, 2,
            { settings.subtitleFontSize }, { settings.subtitleFontSize = it })
        addStepper(root, R.string.set_bg_opacity, 0, 100, 5,
            { settings.subtitleBgOpacity }, { settings.subtitleBgOpacity = it })
        addStepper(root, R.string.set_vertical, 60, 96, 2,
            { settings.subtitleVerticalPercent }, { settings.subtitleVerticalPercent = it })
        addToggle(root, R.string.set_stable_wait,
            { settings.stableWait }, { settings.stableWait = it })
        addToggle(root, R.string.set_roi,
            { settings.roiEnabled }, { settings.roiEnabled = it })

        root.addView(Button(this).apply {
            text = getString(R.string.btn_back)
            isFocusable = true
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(240), dp(52)).apply { topMargin = dp(16) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#050B14"))
            addView(root)
        })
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
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(TextView(this).apply {
            text = getString(label)
            setTextColor(Color.WHITE)
            textSize = 18f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val value = TextView(this).apply {
            text = get().toString()
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
        }
        val minus = Button(this).apply {
            text = "-"
            isFocusable = true
            setOnClickListener {
                set((get() - step).coerceAtLeast(min))
                value.text = get().toString()
            }
        }
        val plus = Button(this).apply {
            text = "+"
            isFocusable = true
            setOnClickListener {
                set((get() + step).coerceAtMost(max))
                value.text = get().toString()
            }
        }
        row.addView(minus, LinearLayout.LayoutParams(dp(64), dp(48)))
        row.addView(value, LinearLayout.LayoutParams(dp(72), LinearLayout.LayoutParams.WRAP_CONTENT))
        row.addView(plus, LinearLayout.LayoutParams(dp(64), dp(48)))
        parent.addView(row)
    }

    private fun addToggle(parent: LinearLayout, label: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
        val button = Button(this)
        fun refresh() {
            val state = getString(if (get()) R.string.state_on else R.string.state_off)
            button.text = getString(label) + ": " + state
        }
        button.isFocusable = true
        button.setOnClickListener {
            set(!get())
            refresh()
        }
        refresh()
        parent.addView(button, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(6) })
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
