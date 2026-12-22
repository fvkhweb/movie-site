package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.forYouDataStore by preferencesDataStore(name = "for_you")

data class ForYouDecision(val movieId: Long, val liked: Boolean)

/**
 * Лента «Для вас»: колода карточек, позиция в ней и история свайпов.
 * Хранится между заходами в раздел и перезапусками приложения.
 */
data class ForYouFeed(
    val deck: List<Long> = emptyList(),
    val cursor: Int = 0,
    val history: List<ForYouDecision> = emptyList(),
    val day: Long = 0L,
    val tasteSig: String = "",
)

/**
 * Состояние ленты «Для вас».
 *
 * Пропуск действует 14 дней: после этого фильм снова может попасть в
 * подборку. Пока пропуск активен, фильм исключён из ленты, а его жанры и
 * режиссёры немного теряют в весе — лента подстраивается под вкус.
 */
class ForYouStore(private val context: Context) {

    private val skippedKey = stringPreferencesKey("skipped_until")
    private val deckKey = stringPreferencesKey("deck_ids")
    private val cursorKey = intPreferencesKey("cursor")
    private val historyKey = stringPreferencesKey("history")
    private val dayKey = longPreferencesKey("day")
    private val tasteKey = stringPreferencesKey("taste_sig")

    private val data = context.forYouDataStore.data

    /** Все пропуски: id фильма → день (epochDay), до которого он скрыт. */
    val skippedUntil: Flow<Map<Long, Long>> = data.map { prefs ->
        parseSkipped(prefs[skippedKey])
    }

    /** Активные пропуски на сегодня. */
    val skipped: Flow<Set<Long>> = skippedUntil.map { map ->
        val today = LocalDate.now().toEpochDay()
        map.filterValues { it > today }.keys
    }

    val feed: Flow<ForYouFeed> = data.map { prefs ->
        ForYouFeed(
            deck = prefs[deckKey].orEmpty().split(',').mapNotNull { it.toLongOrNull() },
            cursor = prefs[cursorKey] ?: 0,
            history = parseHistory(prefs[historyKey]),
            day = prefs[dayKey] ?: 0L,
            tasteSig = prefs[tasteKey].orEmpty(),
        )
    }

    suspend fun readFeed(): ForYouFeed = feed.first()

    suspend fun readSkipped(): Set<Long> = skipped.first()

    suspend fun saveFeed(feed: ForYouFeed) {
        context.forYouDataStore.edit { prefs ->
            prefs[deckKey] = feed.deck.joinToString(",")
            prefs[cursorKey] = feed.cursor
            prefs[historyKey] = feed.history.joinToString(";") {
                "${it.movieId}:${if (it.liked) 1 else 0}"
            }
            prefs[dayKey] = feed.day
            prefs[tasteKey] = feed.tasteSig
        }
    }

    suspend fun skip(movieId: Long) {
        val until = LocalDate.now().toEpochDay() + SKIP_DAYS
        context.forYouDataStore.edit { prefs ->
            val map = parseSkipped(prefs[skippedKey]).toMutableMap()
            map[movieId] = until
            prefs[skippedKey] = serializeSkipped(map)
        }
    }

    suspend fun unskip(movieId: Long) {
        context.forYouDataStore.edit { prefs ->
            val map = parseSkipped(prefs[skippedKey]).toMutableMap()
            if (map.remove(movieId) != null) prefs[skippedKey] = serializeSkipped(map)
        }
    }

    /** Убирает просроченные пропуски: после 14 дней фильм снова доступен ленте. */
    suspend fun pruneExpiredSkips() {
        val today = LocalDate.now().toEpochDay()
        val map = parseSkipped(data.first()[skippedKey])
        if (map.values.none { it <= today }) return
        context.forYouDataStore.edit { prefs ->
            val fresh = parseSkipped(prefs[skippedKey]).filterValues { it > today }
            prefs[skippedKey] = serializeSkipped(fresh)
        }
    }

    private fun parseSkipped(raw: String?): Map<Long, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<Long, Long>()
        raw.split(';').forEach { entry ->
            val parts = entry.split(':')
            if (parts.size == 2) {
                val id = parts[0].toLongOrNull() ?: return@forEach
                val until = parts[1].toLongOrNull() ?: return@forEach
                result[id] = until
            }
        }
        return result
    }

    private fun serializeSkipped(map: Map<Long, Long>): String =
        map.entries.joinToString(";") { "${it.key}:${it.value}" }

    private fun parseHistory(raw: String?): List<ForYouDecision> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';').mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 2) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            ForYouDecision(id, parts[1] == "1")
        }
    }

    companion object {
        /** Сколько дней пропущенный фильм не показывается в ленте. */
        const val SKIP_DAYS = 14L
    }
}
