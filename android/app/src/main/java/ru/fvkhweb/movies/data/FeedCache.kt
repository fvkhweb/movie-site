package ru.fvkhweb.movies.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class CachedFeed(
    val savedAt: Long = 0L,
    val items: List<FeedCollection> = emptyList(),
)

/**
 * Последняя удачно загруженная лента подборок: показываем её сразу при входе
 * в раздел, пока свежая версия тихо подтягивается из сети.
 */
class FeedCache(context: Context) {
    private val file = File(context.filesDir, "feed.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Возвращает сохранённые подборки и время их загрузки (0 — кэша нет). */
    suspend fun read(): Pair<List<FeedCollection>, Long> = withContext(Dispatchers.IO) {
        runCatching {
            if (!file.exists()) return@runCatching emptyList<FeedCollection>() to 0L
            val cached = json.decodeFromString<CachedFeed>(file.readText())
            cached.items to cached.savedAt
        }.getOrDefault(emptyList<FeedCollection>() to 0L)
    }

    suspend fun write(items: List<FeedCollection>, savedAt: Long) {
        withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(file.parentFile, "feed.json.tmp")
                tmp.writeText(json.encodeToString(CachedFeed(savedAt = savedAt, items = items)))
                if (!tmp.renameTo(file)) {
                    file.writeText(tmp.readText())
                    tmp.delete()
                }
            }
        }
    }
}
