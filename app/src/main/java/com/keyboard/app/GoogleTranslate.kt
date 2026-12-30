package com.keyboard.app

import android.util.Log
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Lightweight Google Translate web request; no local models or API key are required. */
class GoogleTranslate {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    fun translate(text: String, target: TranslateData.Lang, callback: (String?) -> Unit) {
        if (text.isBlank()) {
            callback("")
            return
        }
        executor.execute {
            var connection: HttpURLConnection? = null
            val result = try {
                val targetCode = when (target) {
                    TranslateData.Lang.JV -> "jw"
                    else -> target.code
                }
                val encodedText = URLEncoder.encode(text, Charsets.UTF_8.name())
                val endpoint = "https://translate.googleapis.com/translate_a/single" +
                    "?client=gtx&sl=auto&tl=$targetCode&dt=t&q=$encodedText"
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 12_000
                    readTimeout = 12_000
                    setRequestProperty("User-Agent", "KEYBOard Android IME")
                }
                if (connection.responseCode !in 200..299) error("Translation request failed")
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val segments = JSONArray(body).optJSONArray(0) ?: error("Invalid translation response")
                buildString {
                    for (i in 0 until segments.length()) {
                        val segment = segments.optJSONArray(i) ?: continue
                        append(segment.optString(0))
                    }
                }.takeIf { it.isNotBlank() }
            } catch (e: Exception) {
                Log.w(TAG, "Google Translate request failed (${e.javaClass.simpleName})")
                null
            } finally {
                connection?.disconnect()
            }
            callback(result)
        }
    }

    fun close() {
        executor.shutdownNow()
    }

    private companion object {
        const val TAG = "GoogleTranslate"
    }
}
