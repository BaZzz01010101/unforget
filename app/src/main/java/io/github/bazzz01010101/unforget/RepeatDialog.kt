package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private val UNITS = listOf(
    Frequency.ONCE to "Не повторять", Frequency.MINUTES to "По минутам", Frequency.HOURS to "По часам",
    Frequency.DAYS to "По дням", Frequency.WEEKS to "По неделям", Frequency.MONTHS to "По месяцам",
    Frequency.YEARS to "По годам"
)

private val PRESETS = listOf(
    "Не повторять" to Recurrence.ONCE,
    "Каждый час" to Recurrence(Frequency.HOURS),
    "Каждый день" to Recurrence.DAILY,
    "По будням" to Recurrence.WEEKDAYS,
    "По выходным" to Recurrence(Frequency.WEEKS, weekdays = Recurrence.WEEKEND),
    "Каждую неделю" to Recurrence.WEEKLY,
    "Каждые 2 недели" to Recurrence(Frequency.WEEKS, 2),
    "Каждый месяц" to Recurrence.MONTHLY,
    "Последний день месяца" to Recurrence.LAST,
    "Последний рабочий день месяца" to Recurrence.LAST_WORKDAY,
    "Каждый год" to Recurrence.YEARLY
)

private val DAY_NAMES = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")
private val ALL_DAYS = DayOfWeek.entries.toSet()
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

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

    fun load(rule: Recurrence) {
        frequency = rule.frequency
        interval = rule.interval
        days = rule.weekdays.ifEmpty { defaultDays(rule.frequency) }
        monthRule = rule.monthRule
        week = rule.week
        nthDay = rule.weekdays.firstOrNull()?.takeIf { rule.monthRule == MonthRule.WEEKDAY } ?: startDay.dayOfWeek
        // Hours the scale cannot show, from older versions, are cut to fit it.
        hours = if (rule.intraday && (rule.from != null || rule.until != null)) DayWindow.of(rule.from, rule.until).fitted
            else waking
    }

    fun build(): Recurrence = when (frequency) {
        Frequency.ONCE -> Recurrence.ONCE
        Frequency.MINUTES, Frequency.HOURS ->
            Recurrence(frequency, interval, days.takeUnless { it == ALL_DAYS }.orEmpty(), from = hours.from, until = hours.until)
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
        if ((frequency == Frequency.WEEKS || intraday()) && days.isEmpty()) "Выбери хотя бы один день недели"
        else build().problem()

    load(initial)
    var refresh: () -> Unit = {}

    val content = column().apply { setPadding(dp(16), dp(20), dp(16), dp(4)) }

    // How often, with the ready-made rules next to it.
    val unitField = field("Повторять") {
        val current = UNITS.indexOfFirst { it.first == frequency }
        AlertDialog.Builder(this).setTitle("Повторять")
            .setSingleChoiceItems(UNITS.map { it.second }.toTypedArray(), current) { dialog, index ->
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
        addView(iconButton(R.drawable.ic_presets, "Готовые варианты", ACCENT, onDark = false) {
            AlertDialog.Builder(this@editRecurrence).setTitle("Готовые варианты")
                .setItems(PRESETS.map { it.first }.toTypedArray()) { _, index ->
                    load(PRESETS[index].second)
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
        tooltipText = "Ввести число"
        setOnClickListener {
            val unit = when (frequency) {
                Frequency.MINUTES -> "минут"
                Frequency.HOURS -> "часов"
                Frequency.DAYS -> "дней"
                Frequency.WEEKS -> "недель"
                Frequency.MONTHS -> "месяцев"
                else -> "лет"
            }
            numberDialog("Каждые сколько $unit?", interval, Recurrence.intervals(frequency)) {
                interval = it
                refresh()
            }
        }
    }
    val slider = SeekBar(this).apply {
        minHeight = dp(40)
        contentDescription = "Интервал"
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
        label(Recurrence.shortName(day), SIZE_BODY, INK, medium = true).apply {
            gravity = Gravity.CENTER
            contentDescription = DAY_NAMES[day.value - 1]
            setOnClickListener {
                days = if (day in days) days - day else days + day
                refresh()
            }
        }
    }
    val chipRow = row().apply {
        chips.forEachIndexed { index, chip ->
            // Wider than tall even on a narrow phone.
            if (index > 0) gap(4)
            addView(chip, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
    }
    val dayShortcuts = row().apply {
        for ((caption, set) in listOf("Будни" to Recurrence.WORKWEEK, "Выходные" to Recurrence.WEEKEND, "Все" to ALL_DAYS)) {
            addView(button(caption, ButtonStyle.TEXT) {
                days = set
                refresh()
            })
        }
    }
    val daysBlock = column().apply {
        setPadding(0, dp(12), 0, 0)
        fill(chipRow)
        // The text of the first button lines up with the chips.
        addView(dayShortcuts, LinearLayout.LayoutParams(-2, -2).apply { marginStart = -dp(12) })
    }
    content.fill(daysBlock)

    // Day of the month: the start's date, its weekday in the month, or one of the month ends.
    val monthField = field("День месяца") {
        val k = (startDay.dayOfMonth - 1) / 7 + 1
        val options = buildList {
            add("${startDay.dayOfMonth}-го числа" to Triple(MonthRule.DATE, 0, startDay.dayOfWeek))
            if (k <= 4) add(Recurrence.nthWeekday(k, startDay.dayOfWeek).replaceFirstChar(Char::uppercaseChar) to
                Triple(MonthRule.WEEKDAY, k, startDay.dayOfWeek))
            if (startDay.plusWeeks(1).month != startDay.month) {
                add(Recurrence.nthWeekday(-1, startDay.dayOfWeek).replaceFirstChar(Char::uppercaseChar) to
                    Triple(MonthRule.WEEKDAY, -1, startDay.dayOfWeek))
            }
            for (rule in MonthRule.entries.drop(2)) add(rule.label to Triple(rule, 0, startDay.dayOfWeek))
        }
        val current = options.indexOfFirst { (_, choice) ->
            choice.first == monthRule && (monthRule != MonthRule.WEEKDAY || (choice.second == week && choice.third == nthDay))
        }
        AlertDialog.Builder(this).setTitle("День месяца")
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

    val summary = label("", SIZE_BODY, ACCENT, medium = true).apply {
        setPadding(0, dp(12), 0, 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val upcoming = column().apply { setPadding(0, dp(6), 0, 0) }
    val warning = label("", SIZE_SMALL, ALERT).apply {
        setPadding(0, dp(8), 0, 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    content.fill(summary)
    content.fill(upcoming)
    content.fill(warning)

    val dialog = AlertDialog.Builder(this).setView(scroll(content))
        .setNegativeButton("Отмена", null)
        .setPositiveButton("Готово") { _, _ -> done(build()) }
        .show()
    // Nearly the full width: a narrow margin keeps the screen behind visible.
    dialog.window?.apply {
        setBackgroundDrawable(InsetDrawable(surface(SURFACE, 28), dp(12), dp(24), dp(12), dp(24)))
        setLayout(minOf(windowManager.currentWindowMetrics.bounds.width(), dp(600)), WindowManager.LayoutParams.WRAP_CONTENT)
    }
    val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

    refresh = {
        val repeating = frequency != Frequency.ONCE
        unitField.show(UNITS.first { it.first == frequency }.second)

        intervalBlock.visibility = if (repeating) View.VISIBLE else View.GONE
        stops = Recurrence.intervalStops(frequency)
        slider.max = stops.lastIndex
        slider.progress = stops.indices.minBy { abs(stops[it] - interval) }
        every.text = Recurrence(frequency, interval).every
        slider.stateDescription = every.text
        every.contentDescription = "${every.text}. Ввести число"

        daysBlock.visibility = if (frequency == Frequency.WEEKS || intraday()) View.VISIBLE else View.GONE
        for ((index, chip) in chips.withIndex()) {
            val on = DayOfWeek.of(index + 1) in days
            chip.isSelected = on
            chip.setTextColor(if (on) WHITE else INK)
            chip.background = ripple(if (on) surface(ACCENT, 12) else surface(SURFACE, 12, FIELD_EDGE), null)
        }

        monthField.view.visibility = if (frequency == Frequency.MONTHS) View.VISIBLE else View.GONE
        monthField.show(when (monthRule) {
            MonthRule.DATE -> "${startDay.dayOfMonth}-го числа"
            MonthRule.WEEKDAY -> Recurrence.nthWeekday(week, nthDay).replaceFirstChar(Char::uppercaseChar)
            else -> monthRule.label
        })

        hoursBlock.visibility = if (intraday()) View.VISIBLE else View.GONE

        val issue = problem()
        val rule = build()
        summary.text = rule.label
        summary.visibility = if (repeating && issue == null) View.VISIBLE else View.GONE
        warning.text = issue.orEmpty()
        warning.visibility = if (issue == null) View.GONE else View.VISIBLE
        upcoming.removeAllViews()
        if (repeating && issue == null) {
            val now = ZonedDateTime.now(ZoneId.systemDefault())
            upcoming.fill(label("Ближайшие", SIZE_SMALL, MUTED))
            generateSequence(rule.firstAt(start, now)) { rule.next(it, start) }.take(3).forEach {
                val time = it.truncatedTo(ChronoUnit.MINUTES).format(CLOCK)
                upcoming.fill(label("${Formats.date(it.toLocalDate())} в $time", SIZE_BODY, INK).apply {
                    setPadding(0, dp(2), 0, 0)
                })
            }
        }
        confirm.available(issue == null)
    }
    refresh()
}
