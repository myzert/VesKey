package com.keyboard.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import java.util.Locale

/**
 * Zero-permission Speech-to-Text (STT) bridge using the system's built-in
 * RecognizerIntent dialog. Does not require RECORD_AUDIO permission.
 */
class VoiceInputActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val langCode = intent.getStringExtra(EXTRA_LANG_CODE) ?: "id-ID"
        val sttIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langCode)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now...")
        }
        try {
            startActivityForResult(sttIntent, REQUEST_SPEECH)
        } catch (_: Exception) {
            Toast.makeText(this, "System Speech-to-Text not available", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SPEECH && resultCode == RESULT_OK) {
            val results = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = results?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) {
                val prefs = getSharedPreferences(MinimalKeyboardService.PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(MinimalKeyboardService.KEY_PENDING_VOICE_TEXT, spoken).apply()
            }
        }
        finish()
    }

    companion object {
        const val EXTRA_LANG_CODE = "extra_lang_code"
        private const val REQUEST_SPEECH = 2001

        fun localeFor(lang: LanguageLayouts.KeyboardLang): String = when (lang) {
            LanguageLayouts.KeyboardLang.EN -> "en-US"
            LanguageLayouts.KeyboardLang.ID -> "id-ID"
            LanguageLayouts.KeyboardLang.ES -> "es-ES"
            LanguageLayouts.KeyboardLang.FR -> "fr-FR"
            LanguageLayouts.KeyboardLang.DE -> "de-DE"
            LanguageLayouts.KeyboardLang.PT -> "pt-BR"
            LanguageLayouts.KeyboardLang.IT -> "it-IT"
            LanguageLayouts.KeyboardLang.TR -> "tr-TR"
            LanguageLayouts.KeyboardLang.NL -> "nl-NL"
            LanguageLayouts.KeyboardLang.PL -> "pl-PL"
            LanguageLayouts.KeyboardLang.JA -> "ja-JP"
            LanguageLayouts.KeyboardLang.AR -> "ar-SA"
            LanguageLayouts.KeyboardLang.RU -> "ru-RU"
            else -> Locale.getDefault().toLanguageTag()
        }
    }
}
