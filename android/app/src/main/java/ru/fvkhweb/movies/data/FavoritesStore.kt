package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.favoritesDataStore by preferencesDataStore(name = "favorites")

/**
 * Избранное и его синхронизация.
 *
 * Список хранится дважды: набором id (для интерфейса) и картой
 * «id → [метка времени, 1/0]» (для слияния между устройствами).
 * Карта нужна, чтобы удаление на одном устройстве не «воскресало»
 * при следующем синке с другим.
 */
class FavoritesStore(private val context: Context) {

    private val idsKey = stringSetPreferencesKey("movie_ids")
    private val mapKey = stringPreferencesKey("sync_map")
    private val codeKey = stringPreferencesKey("sync_code")

    private val data = context.favoritesDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }

    val ids: Flow<Set<Long>> = data.map { prefs ->
        prefs[idsKey].orEmpty().mapNotNull(String::toLongOrNull).toSet()
    }

    /** Код пары; null — синхронизация не подключена. */
    val code: Flow<String?> = data.map { prefs -> prefs[codeKey] }

    /** Порядок избранного: последние добавленные — первыми. */
    val order: Flow<List<Long>> = data.map { prefs ->
        val map = readMap(prefs)
        val keys = map.keys()
        val items = ArrayList<Pair<Long, Long>>()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = map.optJSONArray(key) ?: continue
            if (value.optInt(1) != 1) continue
            val id = key.toLongOrNull() ?: continue
            items.add(id to value.optLong(0, 0L))
        }
        items
            .sortedWith(compareByDescending<Pair<Long, Long>> { it.second }.thenByDescending { it.first })
            .map { it.first }
    }

    suspend fun toggle(id: Long) {
        context.favoritesDataStore.edit { prefs ->
            val current = prefs[idsKey].orEmpty()
            val value = id.toString()
            val now = System.currentTimeMillis()
            val map = readMap(prefs)
            if (value in current) {
                prefs[idsKey] = current - value
                map.put(value, JSONArray().put(now).put(0))
            } else {
                prefs[idsKey] = current + value
                map.put(value, JSONArray().put(now).put(1))
            }
            prefs[mapKey] = JSONObject().put("v", 1).put("m", map).toString()
        }
    }

    suspend fun clear() {
        context.favoritesDataStore.edit { prefs ->
            val map = readMap(prefs)
            val now = System.currentTimeMillis()
            for (value in prefs[idsKey].orEmpty()) {
                map.put(value, JSONArray().put(now).put(0))
            }
            prefs.remove(idsKey)
            prefs[mapKey] = JSONObject().put("v", 1).put("m", map).toString()
        }
    }

    suspend fun setCode(code: String?) {
        context.favoritesDataStore.edit { prefs ->
            if (code.isNullOrBlank()) prefs.remove(codeKey) else prefs[codeKey] = code
        }
    }

    /** Карта избранного для отправки на сервер. */
    suspend fun readMap(): JSONObject = readMap(data.first())

    /**
     * Применяет карту, полученную с сервера: обновляет и набор id, и карту,
     * чтобы следующая отправка не «отменила» чужие изменения.
     */
    suspend fun applyMap(map: JSONObject) {
        context.favoritesDataStore.edit { prefs ->
            val ids = mutableSetOf<String>()
            val keys = map.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = map.optJSONArray(key)
                if (value != null && value.optInt(1) == 1) ids.add(key)
            }
            prefs[idsKey] = ids
            prefs[mapKey] = JSONObject().put("v", 1).put("m", map).toString()
        }
    }

    /** Старые установки хранят только набор id — переносим его в карту с нулевой меткой. */
    private fun readMap(prefs: Preferences): JSONObject {
        val raw = prefs[mapKey]
        if (!raw.isNullOrBlank()) {
            val parsed = runCatching { JSONObject(raw) }.getOrNull()
            val map = parsed?.optJSONObject("m")
            if (map != null) return map
        }
        val map = JSONObject()
        for (value in prefs[idsKey].orEmpty()) {
            map.put(value, JSONArray().put(0L).put(1))
        }
        return map
    }
}
