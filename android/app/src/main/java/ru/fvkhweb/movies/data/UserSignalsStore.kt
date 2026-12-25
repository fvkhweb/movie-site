package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.signalsDataStore by preferencesDataStore(name = "user_signals")

/**
 * Действия человека, из которых собирается профиль вкуса.
 * Вес — насколько действие говорит о том, что фильм нравится (или нет).
 */
enum class SignalKind(val code: String, val weight: Double) {
    VIEW("v", 1.0),
    LIKE("l", 2.5),
    SKIP("s", -1.5),
    /** «Не интересно»: сильный минус, фильм скрывается надолго. */
    DISLIKE("d", -3.0),
    /** Пролистал карточку вниз без решения — слабый минус. */
    ADVANCE("ad", -0.35),
    FAVORITE_ADD("fa", 2.5),
    FAVORITE_REMOVE("fr", -2.0),
    WATCHED_ADD("wa", 3.0),
    WATCHED_REMOVE("wr", -2.0),
    TRAILER("t", 1.2),
    SHARE("sh", 1.2),
    SIMILAR("si", 0.8),
    COLLECTION_ADD("ca", 1.5),
}

data class UserSignal(
    val kind: SignalKind,
    val movieId: Long,
    val at: Long,
)

/**
 * Локальный журнал действий: открытия карточек, лайки и пропуски в ленте,
 * избранное, «просмотрено», трейлеры, «поделиться», добавление в подборки.
 *
 * Рекомендации строятся по свежим действиям (см. ForYouEngine): старые события
 * сохраняют вес, но со временем затухают, поэтому лента следует за текущими
 * предпочтениями. Журнал ограничен последними 400 событиями.
 *
 * Повторные открытия одного фильма в течение дня не копят вес: запись VIEW
 * обновляет время последнего открытия, а не добавляет новую строку.
 *
 * Здесь же хранится время последнего открытия приложения — по нему
 * уведомления молчат, если человек уже заходил сегодня.
 */
class UserSignalsStore(private val context: Context) {

    private val eventsKey = stringPreferencesKey("events")
    private val lastOpenKey = longPreferencesKey("last_open")

    val events: Flow<List<UserSignal>> = context.signalsDataStore.data.map { prefs ->
        parse(prefs[eventsKey])
    }

    suspend fun read(): List<UserSignal> = events.first()

    suspend fun record(kind: SignalKind, movieId: Long, at: Long = System.currentTimeMillis()) {
        if (movieId <= 0L) return
        context.signalsDataStore.edit { prefs ->
            val current = parse(prefs[eventsKey])
            // Открытие карточки в тот же день обновляет метку, а не добавляет
            // ещё один сигнал: иначе одно и то же кино перевешивает выбор.
            val base = if (kind == SignalKind.VIEW) {
                current.filterNot {
                    it.kind == SignalKind.VIEW &&
                        it.movieId == movieId &&
                        abs(at - it.at) <= VIEW_MERGE_MS
                }
            } else {
                current
            }
            val updated = (base + UserSignal(kind, movieId, at)).takeLast(MAX_EVENTS)
            prefs[eventsKey] = serialize(updated)
        }
    }

    /** Убирает последний сигнал этого типа для фильма — например, при «Вернуть». */
    suspend fun removeLast(kind: SignalKind, movieId: Long) {
        if (movieId <= 0L) return
        context.signalsDataStore.edit { prefs ->
            val current = parse(prefs[eventsKey])
            val index = current.indexOfLast { it.kind == kind && it.movieId == movieId }
            if (index < 0) return@edit
            val updated = current.toMutableList().apply { removeAt(index) }
            prefs[eventsKey] = serialize(updated)
        }
    }

    suspend fun markAppOpened(at: Long = System.currentTimeMillis()) {
        context.signalsDataStore.edit { prefs -> prefs[lastOpenKey] = at }
    }

    suspend fun lastOpenedAt(): Long =
        context.signalsDataStore.data.first()[lastOpenKey] ?: 0L

    /**
     * Открывал ли человек приложение сегодня (по местному времени телефона).
     * Если да — напоминания не шлём: он и так заходил.
     */
    suspend fun openedToday(): Boolean {
        val at = lastOpenedAt()
        if (at <= 0L) return false
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(at).atZone(zone).toLocalDate() == LocalDate.now(zone)
    }

    private fun parse(raw: String?): List<UserSignal> {
        if (raw.isNullOrBlank()) return emptyList()
        val byCode = SignalKind.entries.associateBy { it.code }
        return raw.split(';').mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 3) return@mapNotNull null
            val kind = byCode[parts[0]] ?: return@mapNotNull null
            val id = parts[1].toLongOrNull() ?: return@mapNotNull null
            val at = parts[2].toLongOrNull() ?: return@mapNotNull null
            UserSignal(kind, id, at)
        }
    }

    private fun serialize(events: List<UserSignal>): String =
        events.joinToString(";") { "${it.kind.code}:${it.movieId}:${it.at}" }

    private companion object {
        const val MAX_EVENTS = 400
        /** Сколько времени повторное открытие того же фильма считается тем же действием. */
        const val VIEW_MERGE_MS = 12L * 60 * 60 * 1000
    }
}
