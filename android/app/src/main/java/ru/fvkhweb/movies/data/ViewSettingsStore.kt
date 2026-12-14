package ru.fvkhweb.movies.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Настройки вида, общие для всех разделов: сейчас — компактная сетка
 * (только постеры). Хранятся в SharedPreferences, поэтому переживают запуск.
 */
class ViewSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _compact = MutableStateFlow(prefs.getBoolean(KEY_COMPACT, false))
    val compact: StateFlow<Boolean> = _compact

    fun setCompact(value: Boolean) {
        _compact.value = value
        prefs.edit().putBoolean(KEY_COMPACT, value).apply()
    }

    private companion object {
        const val PREFS = "view_settings"
        const val KEY_COMPACT = "compact_grid"
    }
}
