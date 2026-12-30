package com.keyboard.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Uses the Android user's selected spell checker to suggest completed words. */
class AutoCorrector(context: Context) : SpellCheckerSession.SpellCheckerSessionListener {
    private val manager = context.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as TextServicesManager
    private val ids = AtomicInteger()
    private data class Pending(val callback: (List<String>) -> Unit)
    private val callbacks = ConcurrentHashMap<Int, Pending>()
    private val sessions = ConcurrentHashMap<String, SpellCheckerSession>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val suggestionTimeoutMs = 700L

    fun suggest(word: String, languageCode: String, callback: (String?) -> Unit) {
        suggestions(word, languageCode) { callback(it.firstOrNull()) }
    }

    fun suggestions(word: String, languageCode: String, callback: (List<String>) -> Unit) {
        val locale = languageCode.ifBlank { Locale.getDefault().toLanguageTag() }
        val spellSession = getSession(locale)
        if (spellSession == null) {
            callback(emptyList())
            return
        }
        val id = ids.incrementAndGet()
        callbacks[id] = Pending(callback)
        mainHandler.postDelayed({
            callbacks.remove(id)?.callback?.invoke(emptyList())
        }, suggestionTimeoutMs)
        try {
            spellSession.getSuggestions(TextInfo(word, id, id), 3)
        } catch (_: RuntimeException) {
            callbacks.remove(id)?.let { pending -> mainHandler.post { pending.callback(emptyList()) } }
        }
    }

    override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {
        if (results.isNullOrEmpty()) return
        results.forEach { info ->
            val pending = callbacks.remove(info.cookie) ?: return@forEach
            val suggestions = (0 until info.suggestionsCount)
                .map { info.getSuggestionAt(it) }
                .filter { it.isNotBlank() }
            mainHandler.post { pending.callback(suggestions.distinct()) }
        }
    }

    override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) = Unit

    fun close() {
        callbacks.clear()
        sessions.values.forEach { it.close() }
        sessions.clear()
    }

    private fun getSession(locale: String): SpellCheckerSession? {
        sessions[locale]?.let { return it }
        return synchronized(sessions) {
            sessions[locale] ?: try {
                manager.newSpellCheckerSession(null, Locale.forLanguageTag(locale), this, false)
                    ?.also { sessions[locale] = it }
            } catch (_: RuntimeException) {
                null
            }
        }
    }

}
