package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.remindersDataStore by preferencesDataStore(name = "reminders")

/** Настройки локальных напоминаний о фильмах из избранного. */
data class ReminderSettings(
    /** Включены по умолчанию: человек сам выключит, если не нужны. */
    val enabled: Boolean = true,
    val days: Int = 3,
    val hour: Int = 15,
    /** Уведомления о подборках: новые подборки авторов и напоминание раз в два дня. */
    val collections: Boolean = true,
)

class ReminderSettingsStore(private val context: Context) {

    val settings: Flow<ReminderSettings> = context.remindersDataStore.data.map { prefs ->
        ReminderSettings(
            enabled = prefs[enabledKey] ?: true,
            days = prefs[daysKey] ?: 3,
            hour = prefs[hourKey] ?: 15,
            collections = prefs[collectionsKey] ?: true,
        )
    }

    suspend fun update(settings: ReminderSettings) {
        context.remindersDataStore.edit { prefs ->
            prefs[enabledKey] = settings.enabled
            prefs[daysKey] = settings.days.coerceIn(1, 60)
            prefs[hourKey] = settings.hour.coerceIn(0, 23)
            prefs[collectionsKey] = settings.collections
        }
    }

    /** Спрашивали ли разрешение на уведомления: систему дёргаем один раз. */
    suspend fun wasAsked(): Boolean =
        context.remindersDataStore.data.first()[askedKey] ?: false

    suspend fun markAsked() {
        context.remindersDataStore.edit { prefs -> prefs[askedKey] = true }
    }

    /** Когда последний раз отправляли напоминание; 0 — ещё не отправляли. */
    suspend fun lastSentAt(): Long =
        context.remindersDataStore.data.first()[lastSentKey] ?: 0L

    suspend fun markSent(at: Long) {
        context.remindersDataStore.edit { prefs -> prefs[lastSentKey] = at }
    }

    /** Номер следующего варианта текста (0..2), чередуется по кругу. */
    suspend fun nextVariant(): Int {
        var value = 0
        context.remindersDataStore.edit { prefs ->
            value = prefs[variantKey] ?: 0
            prefs[variantKey] = (value + 1) % 3
        }
        return value
    }

    /** id подборок, о которых уже уведомляли: повторно не пишем. */
    suspend fun seenCollections(): Set<String> =
        context.remindersDataStore.data.first()[seenCollectionsKey]
            ?.split(',')
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

    suspend fun markSeenCollections(ids: Set<String>) {
        context.remindersDataStore.edit { prefs ->
            prefs[seenCollectionsKey] = ids.toList().takeLast(200).joinToString(",")
        }
    }

    /** Когда последний раз отправляли напоминание о подборках; 0 — ещё не отправляли. */
    suspend fun lastDigestSentAt(): Long =
        context.remindersDataStore.data.first()[lastDigestKey] ?: 0L

    suspend fun markDigestSent(at: Long) {
        context.remindersDataStore.edit { prefs -> prefs[lastDigestKey] = at }
    }

    /** Номер следующего варианта текста напоминания о подборках (0..2). */
    suspend fun nextDigestVariant(): Int {
        var value = 0
        context.remindersDataStore.edit { prefs ->
            value = prefs[digestVariantKey] ?: 0
            prefs[digestVariantKey] = (value + 1) % 3
        }
        return value
    }

    private companion object {
        val enabledKey = booleanPreferencesKey("enabled")
        val daysKey = intPreferencesKey("days")
        val hourKey = intPreferencesKey("hour")
        val lastSentKey = longPreferencesKey("last_sent")
        val askedKey = booleanPreferencesKey("asked")
        val variantKey = intPreferencesKey("variant")
        val collectionsKey = booleanPreferencesKey("collections")
        val seenCollectionsKey = stringPreferencesKey("seen_collections")
        val lastDigestKey = longPreferencesKey("digest_last_sent")
        val digestVariantKey = intPreferencesKey("digest_variant")
    }
}
