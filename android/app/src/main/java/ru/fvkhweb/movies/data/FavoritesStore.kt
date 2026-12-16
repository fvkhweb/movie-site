package ru.fvkhweb.movies.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
 * Отправная точка для избранного, добавленного до версии 1.6.0 (сентябрь 2020):
 * любой фильм, добавленный после обновления, получает настоящую метку и идёт выше.
 */
private const val LEGACY_ORDER_BASE = 1_600_000_000_000L

/** Ключ отметки «просмотрено» в общей карте — тот же префикс, что и на сайте. */
private const val WATCHED_PREFIX = "w:"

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
    private val backfilledKey = booleanPreferencesKey("order_backfilled")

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

    /** Порядок просмотренного: последние отмеченные — первыми, как на сайте. */
    val watchedOrder: Flow<List<Long>> = data.map { prefs ->
        val map = readMap(prefs)
        val keys = map.keys()
        val items = ArrayList<Pair<Long, Long>>()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!key.startsWith(WATCHED_PREFIX)) continue
            val value = map.optJSONArray(key) ?: continue
            if (value.optInt(1) != 1) continue
            val id = key.removePrefix(WATCHED_PREFIX).toLongOrNull() ?: continue
            items.add(id to value.optLong(0, 0L))
        }
        items
            .sortedWith(compareByDescending<Pair<Long, Long>> { it.second }.thenByDescending { it.first })
            .map { it.first }
    }

    /** Отметки «просмотрено»: подмножество избранного, как на сайте. */
    val watched: Flow<Set<Long>> = data.map { prefs ->
        val map = readMap(prefs)
        val keys = map.keys()
        val ids = HashSet<Long>()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!key.startsWith(WATCHED_PREFIX)) continue
            val value = map.optJSONArray(key) ?: continue
            if (value.optInt(1) != 1) continue
            key.removePrefix(WATCHED_PREFIX).toLongOrNull()?.let(ids::add)
        }
        ids
    }

    /**
     * До 1.6.0 приложение не записывало дату добавления, поэтому у старых
     * избранных метка нулевая и они сваливались в конец списка «по добавлению»
     * в порядке id. Берём порядок, в котором id лежат в наборе (он совпадает с
     * порядком добавления) и расставляем метки в прошлом: новые фильмы всё
     * равно окажутся выше. Метки сохраняются, чтобы порядок больше не менялся.
     */
    suspend fun backfillLegacyOrder() {
        context.favoritesDataStore.edit { prefs ->
            if (prefs[backfilledKey] == true) return@edit
            val ids = prefs[idsKey].orEmpty().toList()
            val map = readMap(prefs)
            var changed = false
            ids.forEachIndexed { index, value ->
                val current = map.optJSONArray(value)
                val stamp = current?.optLong(0, 0L) ?: 0L
                if (stamp <= 0L) {
                    map.put(
                        value,
                        JSONArray()
                            .put(LEGACY_ORDER_BASE + index)
                            .put(1),
                    )
                    changed = true
                }
            }
            if (changed) {
                prefs[mapKey] = JSONObject().put("v", 1).put("m", map).toString()
            }
            prefs[backfilledKey] = true
        }
    }

    /**
     * Старые отметки «просмотрено» без метки времени (пришли из синхронизации
     * или старых версий) получают синтетический порядок, чтобы сортировка
     * «Просмотрено» не сваливала их в кучу — как на сайте.
     */
    suspend fun backfillWatchedOrder() {
        context.favoritesDataStore.edit { prefs ->
            val map = readMap(prefs)
            val keys = map.keys()
            var changed = false
            var index = 0
            while (keys.hasNext()) {
                val key = keys.next()
                if (!key.startsWith(WATCHED_PREFIX)) continue
                val value = map.optJSONArray(key) ?: continue
                if (value.optInt(1) != 1) continue
                if (value.optLong(0, 0L) <= 0L) {
                    map.put(key, JSONArray().put(LEGACY_ORDER_BASE + index).put(1))
                    changed = true
                }
                index++
            }
            if (changed) {
                prefs[mapKey] = JSONObject().put("v", 1).put("m", map).toString()
            }
        }
    }

    /** Отметить просмотренным или вернуть в список «хочу посмотреть». */
    suspend fun toggleWatched(id: Long) {
        context.favoritesDataStore.edit { prefs ->
            val now = System.currentTimeMillis()
            val map = readMap(prefs)
            val key = WATCHED_PREFIX + id
            val isWatched = map.optJSONArray(key)?.optInt(1) == 1
            if (isWatched) {
                map.put(key, JSONArray().put(now).put(0))
            } else {
                map.put(key, JSONArray().put(now).put(1))
                // Просмотрено — всегда подмножество избранного, как на сайте.
                val ids = prefs[idsKey].orEmpty()
                if (id.toString() !in ids) prefs[idsKey] = ids + id.toString()
            }
            prefs[mapKey] = JSONObject().put("v", 1).put("m", map).toString()
        }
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
                // Убрали из избранного — снимаем и отметку «просмотрено».
                if (map.optJSONArray(WATCHED_PREFIX + value)?.optInt(1) == 1) {
                    map.put(WATCHED_PREFIX + value, JSONArray().put(now).put(0))
                }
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
                if (map.optJSONArray(WATCHED_PREFIX + value)?.optInt(1) == 1) {
                    map.put(WATCHED_PREFIX + value, JSONArray().put(now).put(0))
                }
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
                if (key.startsWith(WATCHED_PREFIX)) continue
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
