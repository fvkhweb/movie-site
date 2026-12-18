package ru.fvkhweb.movies.data

import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Опубликованная подборка из общей ленты. */
@Serializable
data class FeedCollection(
    val id: String,
    val title: String,
    val description: String,
    val authorName: String,
    val movieIds: List<Long>,
    val likes: Int = 0,
    val views: Int = 0,
)

/** Ответ входа через Яндекс: тот же код синхронизации, что у человека был. */
data class YandexProfile(
    val syncCode: String,
    val name: String,
    val existed: Boolean,
)

/**
 * Связка с Яндексом и публикация подборок.
 *
 * Автор подборок не вводит второй код: секрет автора выводится из кода
 * синхронизации избранного. В базу уходит только он, сам код — никогда.
 */
class AuthorApi(private val client: OkHttpClient) {

    companion object {
        private const val BASE = "https://gxrobwzdcgigvnchpzua.supabase.co"

        fun authorKey(syncCode: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(("author:" + syncCode).toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun login(yandexToken: String, currentCode: String?): YandexProfile =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("yandex_token", yandexToken).apply {
                if (!currentCode.isNullOrBlank()) put("current_sync_code", currentCode)
            }
            val answer = JSONObject(post("$BASE/functions/v1/super-action", body.toString()))
            if (answer.has("error")) throw IllegalStateException(answer.optString("error"))
            YandexProfile(
                syncCode = answer.getString("sync_code"),
                name = answer.optString("name"),
                existed = answer.optBoolean("existed"),
            )
        }

    suspend fun publish(
        key: String,
        authorName: String,
        localId: String,
        title: String,
        description: String,
        movieIds: List<Long>,
    ) = withContext(Dispatchers.IO) {
        val ids = JSONArray().apply { movieIds.forEach { put(it) } }
        val body = JSONObject()
            .put("p_key", key)
            .put("p_author_name", authorName.ifBlank { "Автор" })
            .put("p_local_id", localId)
            .put("p_title", title)
            .put("p_description", description)
            .put("p_movie_ids", ids)
        post("$BASE/rest/v1/rpc/uc_publish", body.toString())
        Unit
    }

    suspend fun unpublish(key: String, localId: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_key", key).put("p_local_id", localId)
        post("$BASE/rest/v1/rpc/uc_unpublish", body.toString())
        Unit
    }

    suspend fun feed(limit: Int = 30): List<FeedCollection> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_limit", limit).put("p_offset", 0)
        val array = JSONArray(post("$BASE/rest/v1/rpc/uc_feed", body.toString()))
        buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val ids = item.optJSONArray("movie_ids") ?: JSONArray()
                val movies = ArrayList<Long>(ids.length())
                for (i in 0 until ids.length()) movies.add(ids.optLong(i))
                add(
                    FeedCollection(
                        id = item.optString("id"),
                        title = item.optString("title"),
                        description = item.optString("description"),
                        authorName = item.optString("author_name"),
                        movieIds = movies,
                        likes = item.optInt("likes"),
                        views = item.optInt("views"),
                    ),
                )
            }
        }
    }

    suspend fun like(collectionId: String, deviceId: String): Int = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_collection", collectionId).put("p_device", deviceId)
        post("$BASE/rest/v1/rpc/uc_like", body.toString()).trim().toIntOrNull() ?: 0
    }

    suspend fun unlike(collectionId: String, deviceId: String): Int = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_collection", collectionId).put("p_device", deviceId)
        post("$BASE/rest/v1/rpc/uc_unlike", body.toString()).trim().toIntOrNull() ?: 0
    }

    /** Уникальный просмотр с устройства; возвращает актуальное число. */
    suspend fun view(collectionId: String, deviceId: String): Int = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_collection", collectionId).put("p_device", deviceId)
        post("$BASE/rest/v1/rpc/uc_view", body.toString()).trim().toIntOrNull() ?: 0
    }

    /** Свои опубликованные подборки: возвращаются после переустановки и входа. */
    suspend fun mine(key: String): List<FeedCollection> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_key", key)
        val array = JSONArray(post("$BASE/rest/v1/rpc/uc_mine", body.toString()))
        buildList {
            for (index in 0 until array.length()) {
                val item = array.getJSONObject(index)
                val ids = item.optJSONArray("movie_ids") ?: JSONArray()
                val movies = ArrayList<Long>(ids.length())
                for (i in 0 until ids.length()) movies.add(ids.optLong(i))
                add(
                    FeedCollection(
                        id = item.optString("local_id"),
                        title = item.optString("title"),
                        description = item.optString("description"),
                        authorName = "",
                        movieIds = movies,
                    ),
                )
            }
        }
    }

    private fun post(url: String, body: String): String {
        val request = Request.Builder()
            .url(url)
            .addHeader("apikey", SyncApi.KEY)
            .addHeader("Authorization", "Bearer ${SyncApi.KEY}")
            .post(body.toRequestBody(jsonType))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("HTTP ${response.code}: ${text.take(160)}")
            }
            return text
        }
    }
}
