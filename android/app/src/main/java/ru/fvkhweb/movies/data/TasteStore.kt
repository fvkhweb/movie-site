package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.tasteDataStore by preferencesDataStore(name = "taste")

/**
 * Вкусы человека: жанры и десятилетия. По ним строится лента «Для вас»,
 * поэтому спрашиваем один раз и даём поменять в настройках.
 */
data class Taste(
    val genres: Set<Int> = emptySet(),
    val decades: Set<Int> = emptySet(),
    val done: Boolean = false,
) {
    val hasAny: Boolean get() = genres.isNotEmpty() || decades.isNotEmpty()
}

class TasteStore(private val context: Context) {

    val taste: Flow<Taste> = context.tasteDataStore.data.map { prefs ->
        Taste(
            genres = prefs[genresKey]?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet(),
            decades = prefs[decadesKey]?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet(),
            done = prefs[doneKey] ?: false,
        )
    }

    suspend fun save(genres: Set<Int>, decades: Set<Int>) {
        context.tasteDataStore.edit { prefs ->
            prefs[genresKey] = genres.map { it.toString() }.toSet()
            prefs[decadesKey] = decades.map { it.toString() }.toSet()
            prefs[doneKey] = true
        }
    }

    /** Открыть экран вкусов заново, не стирая выбор. */
    suspend fun reopen() {
        context.tasteDataStore.edit { prefs -> prefs[doneKey] = false }
    }

    suspend fun skip() {
        context.tasteDataStore.edit { prefs -> prefs[doneKey] = true }
    }

    private companion object {
        val genresKey = stringSetPreferencesKey("genres")
        val decadesKey = stringSetPreferencesKey("decades")
        val doneKey = booleanPreferencesKey("done")
    }
}
