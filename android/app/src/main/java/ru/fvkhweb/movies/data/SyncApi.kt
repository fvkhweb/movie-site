package ru.fvkhweb.movies.data

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Обмен избранным через Supabase.
 *
 * Ключ публичный (publishable) — он лежит и в APK, и в JS сайта, это нормально:
 * таблица на сервере закрыта, наружу торчит только функция sync_favorites,
 * которая сливает карты по каждому фильму отдельно.
 */
class SyncApi(private val client: OkHttpClient) {

    suspend fun sync(code: String, map: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("p_code", code)
            .put("p_map", map)
            .toString()
            .toRequestBody(JSON)
        val request = Request.Builder()
            .url(URL)
            .header("apikey", KEY)
            .header("Authorization", "Bearer $KEY")
            .post(payload)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("sync ${response.code}: ${text.take(160)}")
            }
            JSONObject(text)
        }
    }

    private companion object {
        const val URL = "https://gxrobwzdcgigvnchpzua.supabase.co/rest/v1/rpc/sync_favorites"
        const val KEY = "sb_publishable_A-vN74EpVcnv89QUaZQ20Q_NnscwT1R"
        val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
