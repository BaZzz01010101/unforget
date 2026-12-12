package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.DialogInterface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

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
 * for repeats within a day, the hours. [start] is the event the series starts from: its weekday and day of
 * the month are the defaults. [done] gets the rule in its stored form.
 */
internal fun Activity.editRecurrence(initial: Recurrence, start: LocalDateTime, done: (Recurrence) -> Unit) {
    val startDay = start.toLocalDate()
    val startTime = start.toLocalTime().truncatedTo(ChronoUnit.MINUTES)

    // The dialog keeps the days explicit; the stored rule leaves them empty where the default applies.
    var frequency = Frequency.ONCE
    var interval = 1
    var days = setOf(startDay.dayOfWeek)
    var monthRule = MonthRule.DATE
    var week = 0
    var nthDay = startDay.dayOfWeek
    var from = startTime
    var until: LocalTime? = null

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
        from = rule.from ?: startTime
        until = rule.until
    }

    fun build(): Recurrence = when (frequency) {
        Frequency.ONCE -> Recurrence.ONCE
        Frequency.MINUTES, Frequency.HOURS ->
            Recurrence(frequency, interval, days.takeUnless { it == ALL_DAYS }.orEmpty(), from = from, until = until)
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

    val content = column().apply { setPadding(dp(24), dp(4), dp(24), dp(8)) }
    content.addView(button("Готовые варианты", ButtonStyle.TEXT) {
        AlertDialog.Builder(this).setTitle("Готовые варианты")
            .setItems(PRESETS.map { it.first }.toTypedArray()) { _, index ->
                load(PRESETS[index].second)
                refresh()
            }.show()
    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = -dp(12) }) // Text under the fields' edge.

    val unitField = field("Повторять") {
        val current = UNITS.indexOfFirst { it.first == frequency }
        AlertDialog.Builder(this).setTitle("Повторять")
            .setSingleChoiceItems(UNITS.map { it.second }.toTypedArray(), current) { dialog, index ->
                val target = UNITS[index].first
                if (target != frequency) {
                    val windowKept = intraday() && (target == Frequency.MINUTES || target == Frequency.HOURS)
                    if (!windowKept) days = defaultDays(target)
                    frequency = target
                    interval = if (target == Frequency.MINUTES) 30 else 1
                    monthRule = MonthRule.DATE
                    week = 0
                    refresh()
                }
                dialog.dismiss()
            }.show()
    }
    content.fill(unitField.view)

    // Every how many units: − and + step through the allowed range, the value itself opens a number box.
    val every = label("", SIZE_LARGE, INK, medium = true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        background = ripple(null, surface(SURFACE, 12))
        tooltipText = "Ввести число"
    }
    fun step(direction: Int) {
        val range = Recurrence.intervals(frequency)
        val size = if (frequency == Frequency.MINUTES) 5 else 1
        interval = (interval + direction * size).coerceIn(range)
        refresh()
    }
    val fewer = button("−", ButtonStyle.OUTLINED) { step(-1) }.apply { contentDescription = "Реже" }
    val more = button("+", ButtonStyle.OUTLINED) { step(1) }.apply { contentDescription = "Чаще" }
    every.setOnClickListener {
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
    val stepper = row().apply {
        setPadding(0, dp(8), 0, 0)
        addView(fewer)
        gap(8)
        weight(every)
        gap(8)
        addView(more)
    }
    content.fill(stepper)

    // Days of the week.
    val daysCaption = sectionHeader("Дни недели")
    val chips = DayOfWeek.entries.map { day ->
        label(Recurrence.shortName(day), SIZE_BODY, INK, medium = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            contentDescription = DAY_NAMES[day.value - 1]
            setOnClickListener {
                days = if (day in days) days - day else days + day
                refresh()
            }
        }
    }
    val chipRow = row().apply {
        chips.forEachIndexed { index, chip ->
            if (index > 0) gap(4)
            weight(chip)
        }
    }
    val dayShortcuts = row().apply {
        setPadding(0, dp(4), 0, 0)
        for ((caption, set) in listOf("Будни" to Recurrence.WORKWEEK, "Выходные" to Recurrence.WEEKEND, "Все" to ALL_DAYS)) {
            addView(button(caption, ButtonStyle.TEXT) {
                days = set
                refresh()
            })
        }
    }
    val daysBlock = column().apply {
        fill(daysCaption)
        fill(chipRow)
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

    // The hours of a repeat within a day.
    fun pickTime(initialTime: LocalTime, endOfDay: Boolean, change: (LocalTime?) -> Unit) {
        TimePickerDialog(this, { _, hour, minute -> change(LocalTime.of(hour, minute)) },
            initialTime.hour, initialTime.minute, true).apply {
            if (endOfDay) setButton(DialogInterface.BUTTON_NEUTRAL, "Конец дня") { _, _ -> change(null) }
        }.show()
    }
    val fromField = field("С") { pickTime(from, false) { from = it ?: from; refresh() } }
    val untilField = field("До") { pickTime(until ?: LocalTime.of(23, 0), true) { until = it; refresh() } }
    val windowBlock = column().apply {
        fill(sectionHeader("Часы"))
        fill(row().apply {
            weight(fromField.view)
            gap(12)
            weight(untilField.view)
        })
    }
    content.fill(windowBlock)

    val summary = label("", SIZE_BODY, ACCENT, medium = true).apply {
        setPadding(0, dp(16), 0, 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val upcoming = label("", SIZE_SMALL, MUTED).apply { setPadding(0, dp(4), 0, 0) }
    val warning = label("", SIZE_SMALL, ALERT).apply {
        setPadding(0, dp(4), 0, 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    content.fill(summary)
    content.fill(upcoming)
    content.fill(warning)

    val dialog = AlertDialog.Builder(this).setTitle("Повтор").setView(scroll(content))
        .setNegativeButton("Отмена", null)
        .setPositiveButton("Готово") { _, _ -> done(build()) }
        .show()
    sizePopup(dialog)
    val confirm = dialog.getButton(AlertDialog.BUTTON_POSITIVE)

    refresh = {
        val repeating = frequency != Frequency.ONCE
        unitField.show(UNITS.first { it.first == frequency }.second)
        stepper.visibility = if (repeating) View.VISIBLE else View.GONE
        val range = Recurrence.intervals(frequency)
        fewer.available(interval > range.first)
        more.available(interval < range.last)
        every.text = Recurrence(frequency, interval).every
        every.contentDescription = "${every.text}. Изменить число"

        daysBlock.visibility = if (frequency == Frequency.WEEKS || intraday()) View.VISIBLE else View.GONE
        for ((index, chip) in chips.withIndex()) {
            val on = DayOfWeek.of(index + 1) in days
            chip.isSelected = on
            chip.setTextColor(if (on) WHITE else INK)
            chip.background = ripple(if (on) surface(ACCENT, 22) else surface(SURFACE, 22, FIELD_EDGE), null)
        }

        monthField.view.visibility = if (frequency == Frequency.MONTHS) View.VISIBLE else View.GONE
        monthField.show(when (monthRule) {
            MonthRule.DATE -> "${startDay.dayOfMonth}-го числа"
            MonthRule.WEEKDAY -> Recurrence.nthWeekday(week, nthDay).replaceFirstChar(Char::uppercaseChar)
            else -> monthRule.label
        })

        windowBlock.visibility = if (intraday()) View.VISIBLE else View.GONE
        fromField.show(from.format(CLOCK))
        untilField.show(until?.format(CLOCK) ?: "Конец дня")

        val issue = problem()
        val rule = build()
        summary.text = rule.label
        summary.visibility = if (repeating && issue == null) View.VISIBLE else View.GONE
        warning.text = issue.orEmpty()
        warning.visibility = if (issue == null) View.GONE else View.VISIBLE
        upcoming.visibility = View.GONE
        if (repeating && issue == null) {
            val now = ZonedDateTime.now(ZoneId.systemDefault())
            val dates = generateSequence(rule.firstAt(start, now)) { rule.next(it, start) }.take(3)
            val coming = dates.joinToString(" · ", prefix = "Ближайшие: ") { "${Formats.date(it.toLocalDate())} ${it.format(CLOCK)}" }
            upcoming.text = coming
            upcoming.visibility = View.VISIBLE
        }
        confirm.available(issue == null)
    }
    refresh()
}
