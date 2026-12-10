package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

// Palette. Every colour the app draws comes from this list.
internal const val BG = 0xfff3f0eb.toInt()             // page background
internal const val SURFACE = Color.WHITE                // cards, fields and popups
internal const val OUTLINE = 0xffdcd5ca.toInt()         // card edges and dividers
internal const val FIELD_EDGE = 0xffc4bcb0.toInt()      // edges of things you can change
internal const val INK = 0xff242b33.toInt()             // text on light
internal const val MUTED = 0xff565f6b.toInt()           // secondary text on light
internal const val DARK = 0xff243245.toInt()            // bars and the alarm screen
internal const val DARK_RAISED = 0xff33465a.toInt()     // panels on dark
internal const val ON_DARK_MUTED = 0xffb4c0cf.toInt()   // secondary text on dark
internal const val ACCENT = 0xff17669a.toInt()          // actions on light
internal const val ACCENT_ON_DARK = 0xff8bcdf3.toInt()  // actions on dark
internal const val PALE = 0xffe1edf6.toInt()            // selection and notices
internal const val ALERT = 0xff9f321f.toInt()           // fired reminders and errors
internal const val WHITE = Color.WHITE
private const val PRESS = 0x1f243245
private const val PRESS_ON_DARK = 0x33ffffff
private const val HAIRLINE_ON_DARK = 0x1fffffff

// Type scale. Text sizes are in sp, so they follow the system font size.
internal const val SIZE_HEADLINE = 28f
internal const val SIZE_TITLE = 20f
internal const val SIZE_LARGE = 17f
internal const val SIZE_BODY = 15f
internal const val SIZE_SMALL = 13f

private val MEDIUM: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
internal fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

internal fun Context.surface(fill: Int, radius: Int, stroke: Int = 0, strokeWidth: Int = 1) =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(strokeWidth), stroke)
    }

/** Touch feedback drawn over [content], clipped to [mask] or, without a mask, to the content itself. */
internal fun ripple(content: Drawable?, mask: Drawable?, onDark: Boolean = false) =
    RippleDrawable(ColorStateList.valueOf(if (onDark) PRESS_ON_DARK else PRESS), content, mask)

/** Touch feedback for a full-width row or a bar section. */
internal fun listPress(onDark: Boolean = false) = ripple(null, ColorDrawable(Color.WHITE), onDark)

private fun circle() = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(Color.WHITE)
}

internal fun Context.label(value: CharSequence, size: Float, color: Int = INK, medium: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (medium) typeface = MEDIUM
    }

/** Dims a control that cannot be used right now. */
internal fun <T : View> T.available(value: Boolean): T {
    isEnabled = value
    alpha = if (value) 1f else 0.38f
    return this
}

internal enum class ButtonStyle { FILLED, OUTLINED, TEXT }

internal fun Context.button(
    value: String,
    style: ButtonStyle = ButtonStyle.OUTLINED,
    onDark: Boolean = false,
    action: () -> Unit
) = Button(this).apply {
    text = value
    textSize = SIZE_BODY
    typeface = MEDIUM
    isAllCaps = false
    letterSpacing = 0f
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    gravity = Gravity.CENTER
    minWidth = 0
    minimumWidth = 0
    minHeight = dp(48)
    minimumHeight = dp(48)
    stateListAnimator = null
    elevation = 0f
    val side = dp(if (style == ButtonStyle.TEXT) 12 else 20)
    setPadding(side, 0, side, 0)
    val accent = if (onDark) ACCENT_ON_DARK else ACCENT
    when (style) {
        ButtonStyle.FILLED -> {
            background = ripple(surface(accent, 24), null, onDark = !onDark)
            setTextColor(if (onDark) DARK else WHITE)
        }
        ButtonStyle.OUTLINED -> {
            background = ripple(surface(Color.TRANSPARENT, 24, if (onDark) ON_DARK_MUTED else FIELD_EDGE),
                surface(Color.WHITE, 24), onDark)
            setTextColor(accent)
        }
        ButtonStyle.TEXT -> {
            background = ripple(null, surface(Color.WHITE, 24), onDark)
            setTextColor(accent)
        }
    }
    setOnClickListener { action() }
}

/** A 48 dp icon button. Long press shows [description] as a tooltip. */
internal fun Context.iconButton(
    icon: Int,
    description: String,
    tint: Int = WHITE,
    onDark: Boolean = true,
    action: () -> Unit
) = ImageButton(this).apply {
    layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    setImageResource(icon)
    imageTintList = ColorStateList.valueOf(tint)
    scaleType = ImageView.ScaleType.CENTER
    setPadding(0, 0, 0, 0)
    contentDescription = description
    tooltipText = description
    background = ripple(null, circle(), onDark)
    setOnClickListener { action() }
}

/** The dark top bar without a title, for screens that fill it themselves. */
internal fun Context.toolbar(): LinearLayout = row().apply {
    minimumHeight = dp(56)
    setPadding(dp(4), dp(4), dp(4), dp(4))
    setBackgroundColor(DARK)
}

internal fun Context.toolbar(title: String, navigation: View? = null): LinearLayout =
    toolbar().apply { toolbarTitle(title, navigation) }

internal fun LinearLayout.toolbarTitle(title: String, navigation: View? = null) {
    if (navigation != null) addView(navigation)
    addView(context.label(title, SIZE_TITLE, WHITE, medium = true).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        isAccessibilityHeading = true
        setPadding(context.dp(if (navigation == null) 12 else 16), 0, context.dp(8), 0)
    }, LinearLayout.LayoutParams(0, -2, 1f))
}

internal fun Context.sectionHeader(text: String) = label(text, SIZE_SMALL, MUTED, medium = true).apply {
    setPadding(dp(4), dp(20), dp(4), dp(8))
    isAccessibilityHeading = true
}

/** A white card that holds rows of a list. */
internal fun Context.group(content: LinearLayout.() -> Unit) = column().apply {
    background = surface(SURFACE, 12, OUTLINE)
    clipToOutline = true
    content()
}

internal fun Context.divider(onDark: Boolean = false) = View(this).apply {
    setBackgroundColor(if (onDark) HAIRLINE_ON_DARK else OUTLINE)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

internal fun LinearLayout.addDivider(inset: Int = 0, onDark: Boolean = false) {
    addView(context.divider(onDark), LinearLayout.LayoutParams(-1, context.dp(1)).apply {
        marginStart = context.dp(inset)
    })
}

/** A list row with a title and an optional value below it. */
internal class ListLine(val view: LinearLayout, private val valueView: TextView?) {
    var value: CharSequence
        get() = valueView?.text ?: ""
        set(text) { valueView?.text = text }

    fun valueColor(color: Int) {
        valueView?.setTextColor(color)
    }
}

internal fun Context.line(title: String, value: CharSequence? = null, action: (() -> Unit)? = null): ListLine {
    val valueView = value?.let { label(it, SIZE_BODY, MUTED) }
    val view = row().apply {
        minimumHeight = dp(if (valueView == null) 56 else 68)
        setPadding(dp(16), dp(10), dp(8), dp(10))
        addView(column().apply {
            fill(label(title, SIZE_LARGE, INK))
            if (valueView != null) fill(valueView.apply { setPadding(0, dp(2), 0, 0) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) {
            background = listPress()
            setOnClickListener { action() }
        }
    }
    return ListLine(view, valueView)
}

internal fun Context.switchLine(title: String, checked: Boolean, change: (Boolean) -> Unit) = Switch(this).apply {
    text = title
    textSize = SIZE_LARGE
    setTextColor(INK)
    isChecked = checked
    minHeight = dp(56)
    setPadding(dp(16), 0, dp(16), 0)
    background = listPress()
    setOnCheckedChangeListener { _, on -> change(on) }
}

/** An outlined box that shows a value and opens a picker when tapped. */
internal class PickerField(val view: LinearLayout, val value: TextView) {
    /** [spoken] replaces what TalkBack reads, e.g. for a dash that stands for an empty value. */
    fun show(text: CharSequence, color: Int = INK, spoken: String? = null) {
        value.text = text
        value.setTextColor(color)
        view.contentDescription = spoken
    }
}

internal fun Context.field(caption: String, action: () -> Unit): PickerField {
    val value = label("", SIZE_LARGE, INK).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setPadding(0, dp(2), 0, 0)
    }
    val view = column().apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(60)
        setPadding(dp(16), dp(8), dp(12), dp(8))
        background = ripple(surface(SURFACE, 12, FIELD_EDGE), null)
        fill(label(caption, SIZE_SMALL, MUTED))
        fill(value)
        setOnClickListener { action() }
    }
    return PickerField(view, value)
}

internal fun Context.fieldBackground(focused: Boolean) =
    surface(SURFACE, 12, if (focused) ACCENT else FIELD_EDGE, if (focused) 2 else 1)

/** A tinted strip that explains a problem and opens the place to fix it. */
internal fun Context.notice(title: String, text: String, actionLabel: String, action: () -> Unit) = row().apply {
    setPadding(dp(16), dp(12), dp(12), dp(12))
    background = ripple(surface(PALE, 12), null)
    addView(column().apply {
        fill(label(title, SIZE_BODY, INK, medium = true))
        fill(label(text, SIZE_SMALL, MUTED).apply { setPadding(0, dp(2), 0, 0) })
    }, LinearLayout.LayoutParams(0, -2, 1f))
    addView(label(actionLabel, SIZE_BODY, ACCENT, medium = true).apply {
        setPadding(dp(12), 0, dp(4), 0)
    })
    setOnClickListener { action() }
}

internal fun Context.scroll(content: View) = ScrollView(this).apply {
    isFillViewport = false
    addView(content)
}

/**
 * Shows a full-screen page edge to edge: the status bar area takes the toolbar colour and
 * the navigation bar area takes [bottom], so each screen ends in the colour of its last element.
 */
internal fun Activity.page(root: View, bottom: Int = BG) {
    window.setDecorFitsSystemWindows(false)
    val statusShade = View(this).apply { setBackgroundColor(DARK) }
    val frame = FrameLayout(this).apply {
        setBackgroundColor(bottom)
        addView(root, FrameLayout.LayoutParams(-1, -1))
        addView(statusShade, FrameLayout.LayoutParams(-1, 0, Gravity.TOP))
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            root.layoutParams = (root.layoutParams as FrameLayout.LayoutParams).apply {
                setMargins(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            }
            statusShade.layoutParams = statusShade.layoutParams.apply { height = bars.top }
            insets
        }
    }
    setContentView(frame)
    val lightBottom = Color.luminance(bottom) > 0.5f
    window.insetsController?.setSystemBarsAppearance(
        if (lightBottom) WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
    )
    frame.requestApplyInsets()
}

/** Shows [root] as a rounded white sheet in a dialog-themed activity. */
internal fun Activity.popup(root: View, maxWidth: Int = 520) {
    root.background = surface(SURFACE, 24)
    root.clipToOutline = true
    setContentView(root)
    window.setLayout(minOf(windowManager.currentWindowMetrics.bounds.width() - dp(32), dp(maxWidth)),
        WindowManager.LayoutParams.WRAP_CONTENT)
}

internal fun Context.popupTitle(text: String) = label(text, SIZE_TITLE, INK, medium = true).apply {
    setPadding(dp(24), dp(20), dp(24), dp(8))
    isAccessibilityHeading = true
}

internal fun Activity.sizePopup(dialog: AlertDialog) {
    val width = windowManager.currentWindowMetrics.bounds.width()
    dialog.window?.apply {
        setLayout(minOf(width - dp(32), dp(520)), WindowManager.LayoutParams.WRAP_CONTENT)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    }
}

internal fun Context.message(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
internal fun LinearLayout.fill(view: View) = addView(view, LinearLayout.LayoutParams(-1, -2))
internal fun LinearLayout.weight(view: View) = addView(view, LinearLayout.LayoutParams(0, -2, 1f))
internal fun LinearLayout.gap(size: Int) = addView(View(context), LinearLayout.LayoutParams(context.dp(size), context.dp(size)))

/** A digits-only box with the same outline as the form fields. */
internal fun Context.numberInput(initial: Int, sidePadding: Int = 16) = EditText(this).apply {
    inputType = InputType.TYPE_CLASS_NUMBER
    textSize = SIZE_LARGE
    setTextColor(INK)
    setText(initial.toString())
    background = fieldBackground(focused = false)
    setPadding(dp(sidePadding), dp(12), dp(sidePadding), dp(12))
    setOnFocusChangeListener { _, focused -> background = fieldBackground(focused) }
}

internal fun Activity.numberDialog(title: String, initial: Int, range: IntRange, save: (Int) -> Unit) {
    val input = numberInput(initial).apply { selectAll() }
    val content = column().apply { setPadding(dp(24), dp(12), dp(24), 0); fill(input) }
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
    range: IntRange = 1..720,
    positions: Int = 40,
    action: (Int) -> Unit
) {
    val steps = TimerScale.stops(range, positions)
    val start = initial.coerceIn(range)
    fun position(value: Int) = steps.indices.minBy { kotlin.math.abs(steps[it] - value) }
    fun digits(length: Int, description: String) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(length))
        setSingleLine()
        minHeight = dp(48)
        setPadding(0, 0, 0, 0)
        background = null
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        textSize = SIZE_HEADLINE
        typeface = MEDIUM
        fontFeatureSettings = "tnum"
        setWidth(maxOf(dp(48), kotlin.math.ceil(paint.measureText("8".repeat(length))).toInt() + dp(2)))
        setTextColor(ACCENT)
        contentDescription = description
        setSelectAllOnFocus(true)
    }
    val hours = digits((range.last / 60).toString().length, "Часы")
    val minutes = digits(2, "Минуты")
    fun display(value: Int) {
        hours.setText(String.format(java.util.Locale.ROOT, "%d", value / 60))
        minutes.setText(String.format(java.util.Locale.ROOT, "%02d", value % 60))
    }
    fun entered(): Int? {
        val h = hours.text.toString().toIntOrNull() ?: return null
        val m = minutes.text.toString().toIntOrNull() ?: return null
        return (h * 60L + m).takeIf { m in 0..59 && it in range.first.toLong()..range.last.toLong() }?.toInt()
    }
    display(start)
    val slider = SeekBar(this).apply {
        max = steps.lastIndex
        progress = position(start)
        stateDescription = Formats.duration(start.toLong())
        minHeight = dp(48)
        contentDescription = "Длительность"
    }
    val content = column().apply {
        setPadding(dp(16), dp(12), dp(16), 0)
        isFocusableInTouchMode = true
        fill(row().apply {
            gravity = Gravity.CENTER
            addView(hours)
            addView(label(" ч", SIZE_LARGE, ACCENT))
            addView(minutes)
            addView(label(" мин", SIZE_LARGE, ACCENT))
        })
        fill(slider)
        fill(row().apply {
            setPadding(dp(16), 0, dp(16), 0)
            weight(label(Formats.duration(range.first.toLong()), SIZE_SMALL, MUTED))
            addView(label(Formats.duration(range.last.toLong()), SIZE_SMALL, MUTED))
        })
    }
    val dialog = AlertDialog.Builder(this).setTitle(title).setView(content)
        .setNegativeButton("Отмена", null)
        .setPositiveButton(positive) { _, _ -> entered()?.let(action) }.create()
    content.requestFocus()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
    dialog.show()
    sizePopup(dialog)
    val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    var movingSlider = false
    val watcher = object : TextWatcher {
        override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(text: Editable?) {
            if (movingSlider) return
            val value = entered()
            confirm.isEnabled = value != null
            if (value != null) {
                slider.progress = position(value)
                slider.stateDescription = Formats.duration(value.toLong())
            }
        }
    }
    hours.addTextChangedListener(watcher)
    minutes.addTextChangedListener(watcher)
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
            if (!fromUser) return
            movingSlider = true
            display(steps[progress])
            view.stateDescription = Formats.duration(steps[progress].toLong())
            movingSlider = false
            confirm.isEnabled = true
        }
        override fun onStartTrackingTouch(view: SeekBar) = Unit
        override fun onStopTrackingTouch(view: SeekBar) = Unit
    })
}
