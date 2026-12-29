package io.github.bazzz01010101.unforget

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

internal fun supportedLocale(locales: List<Locale>): Locale =
    locales.firstOrNull { it.language == "en" || it.language == "ru" } ?: Locale.ENGLISH

internal fun speechTag(selection: String, ui: Locale, system: List<Locale>): String {
    if (selection.ifEmpty { ui.language } == "ru") return "ru-RU"
    return system.firstOrNull { it.language == "en" && it.country.isNotEmpty() }?.toLanguageTag() ?: "en-US"
}

internal class AppLanguages(private val context: Context) {
    private val prefs = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
    private val system: List<Locale> get() {
        val locales = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).systemLocales
            else Resources.getSystem().configuration.locales
        return List(locales.size()) { locales[it] }
    }

    fun initialize() {
        if (!prefs.contains("dictationLanguage")) {
            val existing = prefs.all.isNotEmpty() ||
                context.getSharedPreferences("reminders", Context.MODE_PRIVATE).all.isNotEmpty()
            dictation = if (existing) "ru" else ""
        }
        if (Build.VERSION.SDK_INT >= 33 && prefs.contains("appLanguage")) {
            val previous = prefs.getString("appLanguage", "").orEmpty()
            val manager = context.getSystemService(LocaleManager::class.java)
            if (previous.isNotEmpty() && manager.applicationLocales.isEmpty) selection = previous
            prefs.edit().remove("appLanguage").apply()
        }
    }

    var selection: String
        get() = if (Build.VERSION.SDK_INT >= 33)
            context.getSystemService(LocaleManager::class.java).applicationLocales[0]?.language
                ?: prefs.getString("appLanguage", "").orEmpty()
        else prefs.getString("appLanguage", "").orEmpty()
        set(value) {
            if (Build.VERSION.SDK_INT >= 33) {
                context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(value)
            } else prefs.edit().putString("appLanguage", value).apply()
        }

    var dictation: String
        get() = prefs.getString("dictationLanguage", "").orEmpty()
        set(value) { prefs.edit().putString("dictationLanguage", value).apply() }

    val locale: Locale get() {
        val choice = selection
        return if (choice.isEmpty()) supportedLocale(system)
        else system.firstOrNull { it.language == choice } ?: Locale.forLanguageTag(choice)
    }
    val recognitionTag get() = speechTag(dictation, locale, system)
}

internal fun Context.forLocale(locale: Locale): Context =
    createConfigurationContext(Configuration().apply { setLocale(locale) })

internal fun Context.localized(): Context = forLocale(AppLanguages(this).locale)

internal val Context.isDarkTheme get() = resources.configuration.isNightModeActive

abstract class LocalizedActivity : Activity() {
    override fun attachBaseContext(base: Context) {
        val languages = AppLanguages(base)
        languages.initialize()
        val config = Configuration().apply {
            setLocale(languages.locale)
            uiMode = if (Preferences(base).darkTheme) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    override fun onResume() {
        super.onResume()
        if (isDarkTheme != Preferences(this).darkTheme ||
            resources.configuration.locales[0].language != AppLanguages(this).locale.language) recreate()
    }
}

internal val voiceSections = listOf(
    R.string.time to R.array.phrases_time,
    R.string.widget_timer to R.array.timer_commands,
    R.string.advance to R.array.phrases_advance,
    R.string.guide_repeat to R.array.phrases_repeat,
    R.string.guide_intraday to R.array.phrases_intraday,
    R.string.guide_monthly to R.array.phrases_monthly
)
