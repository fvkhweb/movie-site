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
 * таблица на сервере закрыта, наружу торчат только функции sync_favorites
 * и sync_merge, которые сливают карты по каждому фильму отдельно.
 */
class SyncApi(private val client: OkHttpClient) {

    suspend fun sync(code: String, map: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("p_code", code)
            .put("p_map", map)
        call("$BASE/sync_favorites", payload)
    }

    /** Слияние двух кодов: результат остаётся в target, source удаляется. */
    suspend fun merge(source: String, target: String): JSONObject = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("p_source", source)
            .put("p_target", target)
        call("$BASE/sync_merge", payload)
    }

    private fun call(url: String, payload: JSONObject): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("apikey", KEY)
            .header("Authorization", "Bearer $KEY")
            .post(payload.toString().toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("sync ${response.code}: ${text.take(160)}")
            }
            return JSONObject(text)
        }
    }

    companion object {
        private const val BASE = "https://gxrobwzdcgigvnchpzua.supabase.co/rest/v1/rpc"
        const val KEY = "sb_publishable_A-vN74EpVcnv89QUaZQ20Q_NnscwT1R"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
