package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.userCollectionsDataStore by preferencesDataStore(name = "user_collections")

private val ucJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Личная подборка пользователя: название и фильмы в порядке добавления. */
@Serializable
data class UserCollection(
    val id: String,
    val title: String,
    val description: String = "",
    val movieIds: List<Long> = emptyList(),
    val createdAt: Long = 0L,
    /** Опубликована ли в общей ленте. */
    val published: Boolean = false,
)

/**
 * Подборки, которые человек собирает сам. Хранятся на устройстве и переживают
 * обновления приложения. Публикация в общий список появится позже — тогда
 * сюда добавится признак «опубликована» и код автора.
 */
class UserCollectionsStore(private val context: Context) {

    private val itemsKey = stringPreferencesKey("items")

    private val data = context.userCollectionsDataStore.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val items: Flow<List<UserCollection>> = data.map { prefs -> decode(prefs[itemsKey]) }

    suspend fun create(title: String, description: String = ""): String {
        val id = UUID.randomUUID().toString()
        edit { list ->
            list + UserCollection(
                id = id,
                title = title.trim().ifBlank { "Без названия" },
                description = description.trim(),
                createdAt = System.currentTimeMillis(),
            )
        }
        return id
    }

    suspend fun update(id: String, title: String, description: String) {
        val name = title.trim().ifBlank { "Без названия" }
        edit { list ->
            list.map {
                if (it.id == id) it.copy(title = name, description = description.trim()) else it
            }
        }
    }

    suspend fun delete(id: String) {
        edit { list -> list.filterNot { it.id == id } }
    }

    suspend fun setPublished(id: String, published: Boolean) {
        edit { list -> list.map { if (it.id == id) it.copy(published = published) else it } }
    }

    /** Подтягивает подборки с сервера после входа: только те, которых нет локально. */
    suspend fun importPublished(items: List<UserCollection>) {
        if (items.isEmpty()) return
        edit { list ->
            val have = list.map { it.id }.toSet()
            list + items.filter { it.id !in have }
        }
    }

    suspend fun addMovie(id: String, movieId: Long) {
        edit { list ->
            list.map { item ->
                when {
                    item.id != id -> item
                    movieId in item.movieIds -> item
                    else -> item.copy(movieIds = listOf(movieId) + item.movieIds)
                }
            }
        }
    }

    suspend fun removeMovie(id: String, movieId: Long) {
        edit { list ->
            list.map { item ->
                if (item.id == id) item.copy(movieIds = item.movieIds - movieId) else item
            }
        }
    }

    /** Сдвиг фильма внутри подборки: delta = -1 вверх, +1 вниз. */
    suspend fun moveMovie(id: String, movieId: Long, delta: Int) {
        edit { list ->
            list.map { item ->
                if (item.id != id) {
                    item
                } else {
                    val ids = item.movieIds.toMutableList()
                    val from = ids.indexOf(movieId)
                    val to = from + delta
                    if (from >= 0 && to in ids.indices) {
                        ids.removeAt(from)
                        ids.add(to, movieId)
                    }
                    item.copy(movieIds = ids)
                }
            }
        }
    }

    private suspend fun edit(block: (List<UserCollection>) -> List<UserCollection>) {
        context.userCollectionsDataStore.edit { prefs ->
            prefs[itemsKey] = ucJson.encodeToString(block(decode(prefs[itemsKey])))
        }
    }

    private fun decode(raw: String?): List<UserCollection> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { ucJson.decodeFromString<List<UserCollection>>(raw) }.getOrDefault(emptyList())
    }
}
