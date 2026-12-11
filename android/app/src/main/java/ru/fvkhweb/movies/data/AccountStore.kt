package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.accountDataStore by preferencesDataStore(name = "account")

/**
 * Аккаунт: необязательная привязка Яндекс ID и имя автора подборок.
 * Код синхронизации здесь не хранится — он остаётся единственным кодом
 * в FavoritesStore и выдаётся Яндексом на новом устройстве.
 */
class AccountStore(private val context: Context) {

    private val linkedKey = booleanPreferencesKey("yandex_linked")
    private val nameKey = stringPreferencesKey("yandex_name")
    private val authorKey = stringPreferencesKey("author_name")
    private val deviceKey = stringPreferencesKey("device_id")
    private val onboardingKey = androidx.datastore.preferences.core.intPreferencesKey("onboarding_version")
    private val likedKey = androidx.datastore.preferences.core.stringSetPreferencesKey("liked_ids")

    val linked: Flow<Boolean> = context.accountDataStore.data.map { it[linkedKey] ?: false }
    val yandexName: Flow<String> = context.accountDataStore.data.map { it[nameKey].orEmpty() }
    val authorName: Flow<String> = context.accountDataStore.data.map { it[authorKey].orEmpty() }

    /** Идентификатор устройства для реакций: без аккаунта, стабилен на телефоне. */
    suspend fun deviceId(): String {
        var value = ""
        context.accountDataStore.edit { prefs ->
            value = prefs[deviceKey] ?: java.util.UUID.randomUUID().toString().also { prefs[deviceKey] = it }
        }
        return value
    }

    val liked: Flow<Set<String>> = context.accountDataStore.data.map { it[likedKey].orEmpty() }

    /** Версия приложения, для которой экран входа уже показывали (0 — не показывали). */
    val onboardingVersion: Flow<Int> = context.accountDataStore.data.map { it[onboardingKey] ?: 0 }

    suspend fun markOnboardingSeen(versionCode: Int) {
        context.accountDataStore.edit { prefs -> prefs[onboardingKey] = versionCode }
    }

    suspend fun setLiked(collectionId: String, liked: Boolean) {
        context.accountDataStore.edit { prefs ->
            val current = prefs[likedKey].orEmpty()
            prefs[likedKey] = if (liked) current + collectionId else current - collectionId
        }
    }

    suspend fun link(name: String) {
        context.accountDataStore.edit { prefs ->
            prefs[linkedKey] = true
            prefs[nameKey] = name
            if (prefs[authorKey].isNullOrBlank()) prefs[authorKey] = name
        }
    }

    suspend fun unlink() {
        context.accountDataStore.edit { prefs ->
            prefs[linkedKey] = false
            prefs.remove(nameKey)
        }
    }

    suspend fun setAuthorName(name: String) {
        context.accountDataStore.edit { prefs -> prefs[authorKey] = name.take(40) }
    }

    /**
     * Смена имени автора: не чаще трёх раз в неделю, чтобы не спамили никами.
     * Возвращает false, если лимит исчерпан или имя пустое.
     */
    suspend fun changeAuthorName(name: String): Boolean {
        val trimmed = name.trim().take(40)
        if (trimmed.isBlank()) return false
        val updatedKey = androidx.datastore.preferences.core.stringSetPreferencesKey("author_updated")
        var saved = false
        context.accountDataStore.edit { prefs ->
            val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
            val recent = prefs[updatedKey].orEmpty()
                .mapNotNull { it.toLongOrNull() }
                .filter { it > weekAgo }
            if (recent.size >= 3) return@edit
            prefs[authorKey] = trimmed
            prefs[updatedKey] = (recent + System.currentTimeMillis())
                .map { it.toString() }
                .toSet()
            saved = true
        }
        return saved
    }

    suspend fun readAuthorName(): String = authorName.first()
}
