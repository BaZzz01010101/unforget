package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.util.TypedValue
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private val UNITS = listOf(
    Frequency.ONCE to R.string.never_repeat, Frequency.MINUTES to R.string.by_minutes, Frequency.HOURS to R.string.by_hours,
    Frequency.DAYS to R.string.by_days, Frequency.WEEKS to R.string.by_weeks, Frequency.MONTHS to R.string.by_months,
    Frequency.YEARS to R.string.by_years
)

private val PRESETS = listOf(
    R.string.never_repeat to Recurrence.ONCE,
    R.string.hourly to Recurrence(Frequency.HOURS),
    R.string.daily to Recurrence.DAILY,
    R.string.weekdays to Recurrence.WEEKDAYS,
    R.string.weekends to Recurrence(Frequency.WEEKS, weekdays = Recurrence.WEEKEND),
    R.string.weekly to Recurrence.WEEKLY,
    R.string.fortnightly to Recurrence(Frequency.WEEKS, 2),
    R.string.monthly to Recurrence.MONTHLY,
    R.string.last_day to Recurrence.LAST,
    R.string.last_workday to Recurrence.LAST_WORKDAY,
    R.string.yearly to Recurrence.YEARLY
)


private val ALL_DAYS = DayOfWeek.entries.toSet()

// Null bounds on a saved intraday rule mean a full day. Waking hours are a default for new rules only.
internal fun Recurrence.editorHours(waking: DayWindow): DayWindow =
    if (intraday) DayWindow.of(from, until) else waking

/**
 * The repeat settings: how often, every how many, on which days of the week, which day of the month and,
 * for repeats within a day, the hours. [start] is the event the series starts from: its weekday, day of
 * the month and time are the defaults. [done] gets the rule in its stored form.
 */
internal fun Activity.editRecurrence(initial: Recurrence, start: LocalDateTime, done: (Recurrence) -> Unit) {
    val startDay = start.toLocalDate()
    val waking = Preferences(this).waking

    // The dialog keeps the days explicit; the stored rule leaves them empty where the default applies.
    var frequency = Frequency.ONCE
    var interval = 1
    var days = setOf(startDay.dayOfWeek)
    var monthRule = MonthRule.DATE
    var week = 0
    var nthDay = startDay.dayOfWeek
    var hours = waking

    fun intraday() = frequency == Frequency.MINUTES || frequency == Frequency.HOURS
    fun defaultDays(target: Frequency) =
        if (target == Frequency.MINUTES || target == Frequency.HOURS) ALL_DAYS else setOf(startDay.dayOfWeek)

    fun load(rule: Recurrence, window: DayWindow) {
        frequency = rule.frequency
        interval = rule.interval
        days = rule.weekdays.ifEmpty { defaultDays(rule.frequency) }
        monthRule = rule.monthRule
        week = rule.week
        nthDay = rule.weekdays.firstOrNull()?.takeIf { rule.monthRule == MonthRule.WEEKDAY } ?: startDay.dayOfWeek
        hours = window
    }

    fun build(): Recurrence = when (frequency) {
        Frequency.ONCE -> Recurrence.ONCE
        Frequency.MINUTES, Frequency.HOURS ->
            Recurrence(frequency, interval, days.takeUnless { it == ALL_DAYS }.orEmpty(),
                from = hours.from.takeUnless { initial.from == null && hours.start == 0 }, until = hours.until)
        Frequency.DAYS, Frequency.YEARS -> Recurrence(frequency, interval)
        Frequency.WEEKS -> when {
            interval == 1 && days == ALL_DAYS -> Recurrence.DAILY
            // The start's own weekday is the default, so the rule keeps the older stored form.
            days == setOf(startDay.dayOfWeek) -> Recurrence(Frequency.WEEKS, interval)
            else -> Recurrence(Frequency.WEEKS, interval, days)
        }
        Frequency.MONTHS -> if (monthRule == MonthRule.WEEKDAY) {
            Recurrence(Frequency.MONTHS, interval, setOf(nthDay), MonthRule.WEEKDAY, week)
        } else Recurrence(Frequency.MONTHS, interval, monthRule = monthRule)
    }

    fun problem(): String? =
        if ((frequency == Frequency.WEEKS || intraday()) && days.isEmpty()) getString(R.string.choose_weekday)
        else build().problem()?.let { message ->
            val range = Recurrence.intervals(frequency)
            getString(message, range.first, range.last)
        }

    load(initial, initial.editorHours(waking))
    var refresh: () -> Unit = {}

    val content = column().apply { setPadding(dp(16), dp(20), dp(16), dp(4)) }

    // How often, with the ready-made rules next to it.
    val unitField = field(getString(R.string.repeat_action)) {
        val current = UNITS.indexOfFirst { it.first == frequency }
        AlertDialog.Builder(this).setTitle(getString(R.string.repeat_action))
            .setSingleChoiceItems(UNITS.map { getString(it.second) }.toTypedArray(), current) { dialog, index ->
                val target = UNITS[index].first
                if (target != frequency) {
                    val withinDay = target == Frequency.MINUTES || target == Frequency.HOURS
                    if (!(intraday() && withinDay)) days = defaultDays(target)
                    frequency = target
                    interval = if (target == Frequency.MINUTES) 30 else 1
                    monthRule = MonthRule.DATE
                    week = 0
                    refresh()
                }
                dialog.dismiss()
            }.show()
    }
    content.fill(row().apply {
        weight(unitField.view)
        gap(4)
        addView(iconButton(R.drawable.ic_presets, getString(R.string.presets), ACCENT, onDark = false) {
            AlertDialog.Builder(this@editRecurrence).setTitle(getString(R.string.presets))
                .setItems(PRESETS.map { getString(it.first) }.toTypedArray()) { _, index ->
                    load(PRESETS[index].second, waking)
                    refresh()
                }.show()
        })
    })

    // Every how many units: a slider through the usual counts; the value itself opens a number box.
    var stops = Recurrence.intervalStops(frequency)
    val every = label("", SIZE_LARGE, INK, medium = true).apply {
        minHeight = dp(40)
        gravity = Gravity.CENTER_VERTICAL
        background = ripple(null, surface(SURFACE, 8))
        tooltipText = getString(R.string.enter_number)
        setOnClickListener {
            val unit = when (frequency) {
                Frequency.MINUTES -> getString(R.string.minutes)
                Frequency.HOURS -> getString(R.string.hours)
                Frequency.DAYS -> getString(R.string.days)
                Frequency.WEEKS -> getString(R.string.weeks)
                Frequency.MONTHS -> getString(R.string.months)
                else -> getString(R.string.years)
            }
            numberDialog(getString(R.string.every_count, unit), interval, Recurrence.intervals(frequency)) {
                interval = it
                refresh()
            }
        }
    }
    val slider = SeekBar(this).apply {
        minHeight = dp(40)
        contentDescription = getString(R.string.interval)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && stops[progress] != interval) {
                    interval = stops[progress]
                    refresh()
                }
            }
            override fun onStartTrackingTouch(view: SeekBar) = Unit
            override fun onStopTrackingTouch(view: SeekBar) = Unit
        })
    }
    val intervalBlock = column().apply {
        setPadding(0, dp(8), 0, 0)
        addView(every, LinearLayout.LayoutParams(-2, -2))
        fill(slider)
    }
    content.fill(intervalBlock)

    // Days of the week.
    val chips = DayOfWeek.entries.map { day ->
        label(formats.shortName(day), SIZE_BODY, INK, medium = true).apply {
            gravity = Gravity.CENTER
            contentDescription = resources.getStringArray(R.array.day_names)[day.value - 1]
            setOnClickListener {
                days = if (day in days) days - day else days + day
                refresh()
            }
        }
    }
    val chipRow = dayRow(chips)
    val dayShortcuts = dayRow(listOf(
        R.string.workweek to Recurrence.WORKWEEK,
        R.string.weekend to Recurrence.WEEKEND,
        R.string.all_days to ALL_DAYS
    ).map { (caption, set) ->
        button(getString(caption), ButtonStyle.TEXT) {
            days = set
            refresh()
        }
    })
    val daysBlock = column().apply {
        setPadding(0, dp(12), 0, 0)
        fill(chipRow)
        fill(dayShortcuts)
    }
    content.fill(daysBlock)

    // Day of the month: the start's date, its weekday in the month, or one of the month ends.
    val monthField = field(getString(R.string.day_of_month)) {
        val k = (startDay.dayOfMonth - 1) / 7 + 1
        val options = buildList {
            add(getString(R.string.month_date, startDay.dayOfMonth) to Triple(MonthRule.DATE, 0, startDay.dayOfWeek))
            if (k <= 4) add(formats.nthWeekday(k, startDay.dayOfWeek).replaceFirstChar(Char::uppercaseChar) to
                Triple(MonthRule.WEEKDAY, k, startDay.dayOfWeek))
            if (startDay.plusWeeks(1).month != startDay.month) {
                add(formats.nthWeekday(-1, startDay.dayOfWeek).replaceFirstChar(Char::uppercaseChar) to
                    Triple(MonthRule.WEEKDAY, -1, startDay.dayOfWeek))
            }
            for (rule in MonthRule.entries.drop(2)) add(getString(rule.label) to Triple(rule, 0, startDay.dayOfWeek))
        }
        val current = options.indexOfFirst { (_, choice) ->
            choice.first == monthRule && (monthRule != MonthRule.WEEKDAY || (choice.second == week && choice.third == nthDay))
        }
        AlertDialog.Builder(this).setTitle(getString(R.string.day_of_month))
            .setSingleChoiceItems(options.map { it.first }.toTypedArray(), current) { dialog, index ->
                val (rule, nth, day) = options[index].second
                monthRule = rule
                week = nth
                nthDay = day
                refresh()
                dialog.dismiss()
            }.show()
    }
    content.addView(monthField.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

    // The hours of a repeat within a day; a tap on the waking band of the scale sets them to the waking hours.
    val hoursBlock = HoursSlider(this, hours, waking).apply {
        onChange = {
            hours = it
            refresh()
        }
    }
    content.addView(hoursBlock, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

    // The fields above already say what the rule is; the next times show it in dates.
    val upcoming = column().apply { setPadding(0, dp(16), 0, 0) }
    val warning = validationWarning().apply {
        setPadding(dp(16), dp(8), dp(16), 0)
    }
    content.fill(upcoming)
    val form = column().apply {
        addView(scroll(content), LinearLayout.LayoutParams(-1, -2, 1f))
        fill(warning)
    }

    val dialog = AlertDialog.Builder(this).setView(form)
        .setNegativeButton(getString(R.string.cancel), null)
        .setPositiveButton(getString(R.string.done)) { _, _ -> done(build()) }
        .show()
    // Nearly the full width: a narrow margin keeps the screen behind visible.
    dialog.window?.apply {
        setBackgroundDrawable(InsetDrawable(surface(SURFACE, 28), dp(12), dp(24), dp(12), dp(24)))
        setLayout(minOf(windowManager.currentWindowMetrics.bounds.width(), dp(600)), WindowManager.LayoutParams.WRAP_CONTENT)
    }
    val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

    refresh = {
        val repeating = frequency != Frequency.ONCE
        unitField.show(getString(UNITS.first { it.first == frequency }.second))

        intervalBlock.visibility = if (repeating) View.VISIBLE else View.GONE
        stops = Recurrence.intervalStops(frequency)
        slider.max = stops.lastIndex
        slider.progress = stops.indices.minBy { abs(stops[it] - interval) }
        every.text = formats.every(Recurrence(frequency, interval))
        slider.stateDescription = every.text
        every.contentDescription = getString(R.string.edit_number, every.text)

        daysBlock.visibility = if (frequency == Frequency.WEEKS || intraday()) View.VISIBLE else View.GONE
        for ((index, chip) in chips.withIndex()) {
            val on = DayOfWeek.of(index + 1) in days
            chip.isSelected = on
            chip.setTextColor(if (on) ON_ACCENT else INK)
            val shape = if (on) surface(ACCENT, 10) else surface(SURFACE, 10, FIELD_EDGE)
            chip.background = InsetDrawable(ripple(shape, null), dp(2), dp(6), dp(2), dp(6))
        }

        monthField.view.visibility = if (frequency == Frequency.MONTHS) View.VISIBLE else View.GONE
        monthField.show(when (monthRule) {
            MonthRule.DATE -> getString(R.string.month_date, startDay.dayOfMonth)
            MonthRule.WEEKDAY -> formats.nthWeekday(week, nthDay).replaceFirstChar(Char::uppercaseChar)
            else -> getString(monthRule.label)
        })

        hoursBlock.set(hours, notify = false)
        hoursBlock.visibility = if (intraday()) View.VISIBLE else View.GONE

        val issue = problem()
        val rule = build()
        warning.text = issue.orEmpty()
        warning.visibility = if (issue == null) View.GONE else View.VISIBLE
        upcoming.removeAllViews()
        upcoming.visibility = if (repeating && issue == null) View.VISIBLE else View.GONE
        if (repeating && issue == null) {
            val now = ZonedDateTime.now(ZoneId.systemDefault())
            upcoming.fill(label(getString(R.string.upcoming), SIZE_SMALL, MUTED))
            generateSequence(rule.firstAt(start, now)) { rule.next(it, start) }.take(3).forEach {
                val time = it.truncatedTo(ChronoUnit.MINUTES).format(formats.clock)
                upcoming.fill(label(getString(R.string.date_at_time, formats.date(it.toLocalDate()), time), SIZE_BODY, INK).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }
        confirm.available(issue == null)
    }
    refresh()
}

// Keep the full cell tappable. Fit the longest label once for the whole row.
private fun Activity.dayRow(cells: List<TextView>) = object : LinearLayout(this) {
    private val preferred = cells.first().textSize
    private val widest = cells.maxOf { it.paint.measureText(it.text.toString()) }

    init {
        isBaselineAligned = false
        cells.forEach {
            it.setPadding(0, 0, 0, 0)
            it.maxLines = 1
            it.includeFontPadding = false
            addView(it, LayoutParams(0, dp(48), 1f))
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val cell = MeasureSpec.getSize(widthMeasureSpec) / cells.size
        val scale = minOf(1f, (cell - dp(8)).coerceAtLeast(1) / widest, dp(25) / preferred)
        for (label in cells) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, preferred * scale)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
