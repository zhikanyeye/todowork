package com.yangshizi.todo.data.quote

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** A quote and its original attribution. [uuid] links back to Hitokoto. */
data class FocusQuote(
    val text: String,
    val source: String = "",
    val author: String = "",
    val uuid: String = ""
)

/**
 * Fetches a small, local quote pool from the public Hitokoto API.
 * Offline launches and transient network errors retain the last good pool.
 */
class QuoteRepository(context: Context) {
    private val prefs = context.getSharedPreferences("focus_quotes", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun loadCached(): List<FocusQuote> {
        val json = prefs.getString(KEY_POOL, null) ?: return fallbackQuotes
        return runCatching {
            val array = JSONArray(json)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val text = item.optString("text").trim()
                    if (text.isNotEmpty()) {
                        add(FocusQuote(
                            text = text,
                            source = item.optString("source"),
                            author = item.optString("author"),
                            uuid = item.optString("uuid")
                        ))
                    }
                }
            }.ifEmpty { fallbackQuotes }
        }.getOrDefault(fallbackQuotes)
    }

    suspend fun refreshPool(): List<FocusQuote> = withContext(Dispatchers.IO) {
        val fresh = buildList {
            // A few short requests are kinder to the public service than a large burst.
            repeat(4) {
                fetchOne()?.let(::add)
            }
        }.distinctBy { it.text }
        if (fresh.isNotEmpty()) {
            val pool = (fresh + loadCached()).distinctBy { it.text }.take(16)
            prefs.edit().putString(KEY_POOL, JSONArray().apply {
                pool.forEach { quote ->
                    put(JSONObject().apply {
                        put("text", quote.text)
                        put("source", quote.source)
                        put("author", quote.author)
                        put("uuid", quote.uuid)
                    })
                }
            }.toString()).apply()
            pool
        } else {
            loadCached()
        }
    }

    private fun fetchOne(): FocusQuote? = runCatching {
        val request = Request.Builder()
            .url("https://v1.hitokoto.cn/?c=d&c=i&c=k&max_length=42&encode=json")
            .header("Accept", "application/json")
            .header("User-Agent", "YangshiziToDo/1.1")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string() ?: return@use null
            val item = JSONObject(body)
            val text = item.optString("hitokoto").trim()
            if (text.isEmpty()) return@use null
            FocusQuote(
                text = text,
                source = item.optString("from").takeUnless { it == "null" }.orEmpty(),
                author = item.optString("from_who").takeUnless { it == "null" }.orEmpty(),
                uuid = item.optString("uuid")
            )
        }
    }.onFailure { Log.w(TAG, "Unable to refresh quote", it) }.getOrNull()

    companion object {
        private const val TAG = "QuoteRepository"
        private const val KEY_POOL = "quote_pool"

        val fallbackQuotes = listOf(
            FocusQuote("保持心流，世界尽在掌握"),
            FocusQuote("每一步都在靠近目标"),
            FocusQuote("此刻专注，未来可期"),
            FocusQuote("心无旁骛，方能远行"),
            FocusQuote("静水流深，厚积薄发"),
            FocusQuote("不积跬步，无以至千里", "劝学", "荀子"),
            FocusQuote("道阻且长，行则将至"),
            FocusQuote("把今天过好，就是最好的准备")
        )
    }
}
