package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.Editable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

internal const val BG = 0xfff3f0eb.toInt()
internal const val INK = 0xff242b33.toInt()
internal const val MUTED = 0xff565f6b.toInt()
internal const val DARK = 0xff243245.toInt()
internal const val ACCENT = 0xff17669a.toInt()
internal const val PALE = 0xffe1edf6.toInt()
internal const val WHITE = Color.WHITE

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

internal fun Context.surface(color: Int, radius: Int = 5): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

internal fun Context.ripple(color: Int, radius: Int = 0) =
    android.graphics.drawable.RippleDrawable(
        ColorStateList.valueOf(0x30204060),
        surface(color, radius),
        null
    )

internal fun Context.label(value: String, size: Float, color: Int = INK, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

internal fun Context.button(value: String, prominent: Boolean = false, action: () -> Unit) =
    Button(this).apply {
        text = value
        textSize = 14f
        isAllCaps = false
        minHeight = dp(48)
        minimumHeight = dp(48)
        setPadding(dp(13), 0, dp(13), 0)
        background = ripple(if (prominent) ACCENT else PALE, 5)
        elevation = 0f
        stateListAnimator = null
        setTextColor(if (prominent) WHITE else INK)
        setOnClickListener { action() }
    }

internal fun Context.toolbarAction(icon: Int, description: String, action: () -> Unit) =
    android.widget.ImageButton(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(4) }
        setPadding(dp(10), dp(10), dp(10), dp(10))
        setImageResource(icon)
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        contentDescription = description
        background = ripple(0xff33465a.toInt(), 6)
        setOnClickListener { action() }
    }

internal fun Context.toolbar(title: String): LinearLayout = row().apply {
    setPadding(dp(16), dp(6), dp(10), dp(6))
    setBackgroundColor(DARK)
    addView(label(title, 23f, WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
}

internal fun Context.scroll(content: View) = ScrollView(this).apply {
    isFillViewport = false
    addView(content)
}

internal fun Activity.page(root: View) {
    window.setDecorFitsSystemWindows(false)
    val frame = android.widget.FrameLayout(this).apply {
        setBackgroundColor(DARK)
        addView(root, android.widget.FrameLayout.LayoutParams(-1, -1))
        setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
    }
    setContentView(frame)
    frame.requestApplyInsets()
}

internal fun Activity.sizePopup(dialog: AlertDialog) {
    val width = windowManager.currentWindowMetrics.bounds.width()
    dialog.window?.apply {
        setLayout(minOf(width - dp(28), dp(520)), WindowManager.LayoutParams.WRAP_CONTENT)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    }
}

internal fun Context.message(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
internal fun LinearLayout.fill(view: View) = addView(view, LinearLayout.LayoutParams(-1, -2))
internal fun LinearLayout.weight(view: View) = addView(view, LinearLayout.LayoutParams(0, -2, 1f))

internal fun Activity.numberDialog(title: String, initial: Int, range: IntRange, save: (Int) -> Unit) {
    val input = android.widget.EditText(this).apply {
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
        setText(initial.toString())
        selectAll()
    }
    val content = column().apply { setPadding(dp(20), 0, dp(20), 0); fill(input) }
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(content)
        .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = input.text.toString().toIntOrNull()
            if (value == null || value !in range) {
                input.error = "Допустимый диапазон: ${range.first}–${range.last}"
            } else {
                save(value)
                dialog.dismiss()
            }
        }
    }
    dialog.show()
}

internal fun Activity.showDurationPicker(
    title: String,
    initial: Int,
    positive: String,
    steps: List<Int> = TimerScale.values,
    manualMinutes: Boolean = false,
    action: (Int) -> Unit
) {
    val current = label("", 27f, ACCENT, true).apply { gravity = Gravity.CENTER }
    fun position(minutes: Int) = steps.indices.minBy { kotlin.math.abs(steps[it] - minutes) }
    val input = if (manualMinutes) EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(3))
        gravity = Gravity.CENTER
        contentDescription = "Длительность в минутах"
        setSelectAllOnFocus(true)
        setText(initial.toString())
    } else null
    val slider = SeekBar(this).apply {
        max = steps.lastIndex
        progress = position(initial)
        contentDescription = "Длительность"
    }
    fun display(minutes: Int?) {
        current.text = minutes?.takeIf { it in steps.first()..steps.last() }
            ?.let { Formats.duration(it.toLong()) }.orEmpty()
    }
    input?.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
            val minutes = text?.toString()?.toIntOrNull()
            if (minutes != null) slider.progress = position(minutes)
            display(minutes)
        }
        override fun afterTextChanged(text: Editable?) = Unit
    })
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
            if (fromUser) input?.setText(steps[progress].toString())
            if (input == null || fromUser) display(steps[progress])
        }
        override fun onStartTrackingTouch(view: SeekBar) = Unit
        override fun onStopTrackingTouch(view: SeekBar) = Unit
    })
    display(if (input == null) steps[slider.progress] else initial)
    val content = column().apply {
        setPadding(dp(18), dp(13), dp(18), 0)
        isFocusableInTouchMode = true
        fill(current)
        if (input == null) fill(slider) else fill(row().apply {
            weight(slider)
            addView(input, LinearLayout.LayoutParams(dp(54), -2))
            addView(label("мин", 13f, MUTED))
        })
        fill(row().apply {
            weight(label(Formats.duration(steps.first().toLong()), 13f, MUTED))
            addView(label(Formats.duration(steps.last().toLong()), 13f, MUTED))
        })
    }
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(content)
        .setNegativeButton("Отмена", null)
        .setPositiveButton(positive, null).create()
    dialog.show()
    sizePopup(dialog)
    content.requestFocus()
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val minutes = if (input == null) steps[slider.progress] else input.text.toString().toIntOrNull()
        if (minutes == null || minutes !in steps.first()..steps.last()) {
            input?.error = "От ${steps.first()} до ${steps.last()} мин"
        } else {
            dialog.dismiss()
            action(minutes)
        }
    }
}
