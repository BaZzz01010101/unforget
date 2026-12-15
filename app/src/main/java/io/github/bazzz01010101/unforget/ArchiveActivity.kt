package io.github.bazzz01010101.unforget

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout

class ArchiveActivity : LocalizedActivity() {
    private val source by lazy { EventList.valueOf(intent.getStringExtra("list")!!) }
    private val store by lazy { ReminderStore(this) }
    private val alarms by lazy { ReminderAlarms(this) }
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { draw() }
    private val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        handler.removeCallbacks(refresh)
        handler.post(refresh)
    }
    private lateinit var rows: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        rows = column().apply { setPadding(dp(6), dp(8), dp(6), dp(16)) }
        page(column().apply {
            setBackgroundColor(BG)
            fill(toolbar(getString(source.label), iconButton(R.drawable.ic_back, getString(R.string.back)) { finish() }))
            addView(scroll(rows), LinearLayout.LayoutParams(-1, 0, 1f))
        })
    }

    override fun onStart() {
        super.onStart()
        store.observe(changes)
        draw()
    }

    override fun onStop() {
        store.stopObserving(changes)
        handler.removeCallbacks(refresh)
        super.onStop()
    }

    private fun draw() {
        handler.removeCallbacks(refresh)
        rows.removeAllViews()
        val records = store.all(source).sortedByDescending { it.archivedAt }
        if (records.isEmpty()) {
            val text = if (source == EventList.TRASH) getString(R.string.trash_empty) else getString(R.string.completed_empty)
            rows.fill(label(text, SIZE_BODY, MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(64), 0, dp(16))
            })
        }
        for (record in records) {
            val card = row().apply {
                minimumHeight = dp(72)
                setPadding(dp(16), dp(8), dp(4), dp(8))
                background = surface(SURFACE, 8, OUTLINE)
                weight(column().apply {
                    fill(label(formats.title(record), SIZE_LARGE, INK))
                    fill(label(formats.dateTime(record.eventAt), SIZE_BODY, MUTED))
                })
                addView(iconButton(R.drawable.ic_restore, getString(R.string.restore_item, formats.title(record)), ACCENT, onDark = false) {
                    if (alarms.reactivate(record)) {
                        message(getString(R.string.restored))
                    } else if (store.find(record.id, source) != null) {
                        startActivity(EditorActivity.intent(this@ArchiveActivity, id = record.id)
                            .putExtra("sourceList", source.name).putExtra(EXTRA_REVISION, record.revision))
                    } else draw()
                })
            }
            rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
        val retention = store.retention(source)
        records.lastOrNull()?.expiresAt(retention)?.let {
            handler.postDelayed(refresh, (it - System.currentTimeMillis()).coerceAtLeast(1))
        }
    }
}
