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

data class ForYouDecision(
    val movieId: Long,
    val liked: Boolean,
    val disliked: Boolean = false,
)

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
 *
 * «Не интересно» действует полгода и сильнее влияет на профиль: это
 * осознанное «не моё», а не «не сейчас».
 *
 * Показы запоминаются на 30 дней, чтобы уже виденные карточки не
 * возвращались наверх при ежедневной пересборке колоды.
 */
class ForYouStore(private val context: Context) {

    private val skippedKey = stringPreferencesKey("skipped_until")
    private val dislikedKey = stringPreferencesKey("disliked_until")
    private val shownKey = stringPreferencesKey("shown_days")
    private val deckKey = stringPreferencesKey("deck_ids")
    private val cursorKey = intPreferencesKey("cursor")
    private val historyKey = stringPreferencesKey("history")
    private val dayKey = longPreferencesKey("day")
    private val tasteKey = stringPreferencesKey("taste_sig")

    private val data = context.forYouDataStore.data

    /** Все пропуски: id фильма → день (epochDay), до которого он скрыт. */
    val skippedUntil: Flow<Map<Long, Long>> = data.map { prefs ->
        parseMap(prefs[skippedKey])
    }

    /** Активные пропуски на сегодня. */
    val skipped: Flow<Set<Long>> = skippedUntil.map { map ->
        val today = LocalDate.now().toEpochDay()
        map.filterValues { it > today }.keys
    }

    /** Скрытые по «Не интересно»: id фильма → день, до которого скрыт. */
    val dislikedUntil: Flow<Map<Long, Long>> = data.map { prefs ->
        parseMap(prefs[dislikedKey])
    }

    val disliked: Flow<Set<Long>> = dislikedUntil.map { map ->
        val today = LocalDate.now().toEpochDay()
        map.filterValues { it > today }.keys
    }

    /** Когда карточка последний раз показывалась: id → день (epochDay). */
    val shown: Flow<Map<Long, Long>> = data.map { prefs ->
        parseMap(prefs[shownKey])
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

    suspend fun readSkipped(): Set<Long> {
        val today = LocalDate.now().toEpochDay()
        return parseMap(data.first()[skippedKey]).filterValues { it > today }.keys
    }

    suspend fun readDisliked(): Set<Long> {
        val today = LocalDate.now().toEpochDay()
        return parseMap(data.first()[dislikedKey]).filterValues { it > today }.keys
    }

    suspend fun readShown(): Map<Long, Long> = parseMap(data.first()[shownKey])

    suspend fun saveFeed(feed: ForYouFeed) {
        context.forYouDataStore.edit { prefs ->
            prefs[deckKey] = feed.deck.joinToString(",")
            prefs[cursorKey] = feed.cursor
            prefs[historyKey] = feed.history.joinToString(";") {
                val code = when {
                    it.liked -> "1"
                    it.disliked -> "2"
                    else -> "0"
                }
                "${it.movieId}:$code"
            }
            prefs[dayKey] = feed.day
            prefs[tasteKey] = feed.tasteSig
        }
    }

    suspend fun skip(movieId: Long) {
        val until = LocalDate.now().toEpochDay() + SKIP_DAYS
        context.forYouDataStore.edit { prefs ->
            val map = parseMap(prefs[skippedKey]).toMutableMap()
            map[movieId] = until
            prefs[skippedKey] = serializeMap(map)
        }
    }

    suspend fun unskip(movieId: Long) {
        context.forYouDataStore.edit { prefs ->
            val map = parseMap(prefs[skippedKey]).toMutableMap()
            if (map.remove(movieId) != null) prefs[skippedKey] = serializeMap(map)
        }
    }

    /** «Не интересно»: фильм не показывается 180 дней. */
    suspend fun dislike(movieId: Long) {
        val until = LocalDate.now().toEpochDay() + DISLIKE_DAYS
        context.forYouDataStore.edit { prefs ->
            val map = parseMap(prefs[dislikedKey]).toMutableMap()
            map[movieId] = until
            prefs[dislikedKey] = serializeMap(map)
        }
    }

    suspend fun undislike(movieId: Long) {
        context.forYouDataStore.edit { prefs ->
            val map = parseMap(prefs[dislikedKey]).toMutableMap()
            if (map.remove(movieId) != null) prefs[dislikedKey] = serializeMap(map)
        }
    }

    /** Запоминает показ карточки, чтобы она не возвращалась наверх каждый день. */
    suspend fun markShown(movieId: Long) {
        if (movieId <= 0L) return
        val today = LocalDate.now().toEpochDay()
        context.forYouDataStore.edit { prefs ->
            val map = parseMap(prefs[shownKey]).toMutableMap()
            map[movieId] = today
            val fresh = map.filterValues { today - it <= SHOWN_KEEP_DAYS }
            val trimmed = if (fresh.size > MAX_SHOWN) {
                fresh.entries
                    .sortedByDescending { it.value }
                    .take(MAX_SHOWN)
                    .associate { it.key to it.value }
            } else {
                fresh
            }
            prefs[shownKey] = serializeMap(trimmed)
        }
    }

    /** Убирает просроченные пропуски и «не интересно»: после срока фильм снова доступен. */
    suspend fun pruneExpiredSkips() {
        val today = LocalDate.now().toEpochDay()
        context.forYouDataStore.edit { prefs ->
            val skipped = parseMap(prefs[skippedKey])
            val freshSkipped = skipped.filterValues { it > today }
            if (freshSkipped.size != skipped.size) {
                prefs[skippedKey] = serializeMap(freshSkipped)
            }
            val disliked = parseMap(prefs[dislikedKey])
            val freshDisliked = disliked.filterValues { it > today }
            if (freshDisliked.size != disliked.size) {
                prefs[dislikedKey] = serializeMap(freshDisliked)
            }
        }
    }

    private fun parseMap(raw: String?): Map<Long, Long> {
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

    private fun serializeMap(map: Map<Long, Long>): String =
        map.entries.joinToString(";") { "${it.key}:${it.value}" }

    private fun parseHistory(raw: String?): List<ForYouDecision> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(';').mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 2) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            val code = parts[1]
            ForYouDecision(
                movieId = id,
                liked = code == "1",
                disliked = code == "2",
            )
        }
    }

    companion object {
        /** Сколько дней пропущенный фильм не показывается в ленте. */
        const val SKIP_DAYS = 14L
        /** Сколько дней фильм скрыт после «Не интересно». */
        const val DISLIKE_DAYS = 180L
        /** Сколько дней помним показ карточки. */
        const val SHOWN_KEEP_DAYS = 60L
        const val MAX_SHOWN = 500
    }
}
