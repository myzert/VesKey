package com.keyboard.app

import android.content.Context
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View

/**
 * Minimalist InputMethodService for Android tablets.
 * Automatically hides itself completely when a physical USB/Bluetooth keyboard is connected.
 */
class MinimalKeyboardService : InputMethodService(), KeyboardLayoutView.KeyboardListener {

    private lateinit var hardwareMonitor: HardwareKeyboardMonitor
    private var keyboardView: KeyboardLayoutView? = null
    private var currentImeOptions: Int = 0
    private var currentInputType: Int = 0
    private var suggestionRequestId = 0
    private var inputSessionId = 0
    private lateinit var googleTranslate: GoogleTranslate
    private lateinit var autoCorrector: AutoCorrector
    private val mainHandler = Handler(Looper.getMainLooper())
    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        when (key) {
            KEY_KEYBOARD_ORDER -> {
                val order = LanguageLayouts.KeyboardOrder.values().firstOrNull {
                    it.code == prefs.getString(KEY_KEYBOARD_ORDER, "qwerty")
                } ?: LanguageLayouts.KeyboardOrder.QWERTY
                keyboardView?.setKeyboardOrder(order)
            }
            KEY_KEYBOARD_LANG -> {
                val lang = LanguageLayouts.KeyboardLang.values().firstOrNull {
                    it.code == prefs.getString(KEY_KEYBOARD_LANG, LanguageLayouts.KeyboardLang.EN.code)
                } ?: LanguageLayouts.KeyboardLang.EN
                keyboardView?.setKeyboardLanguage(lang)
            }
            KEY_AUTOCOMPLETE -> keyboardView?.autocompleteEnabled = prefs.getBoolean(KEY_AUTOCOMPLETE, true)
            KEY_SWIPE_TYPING -> keyboardView?.swipeTypingEnabled = prefs.getBoolean(KEY_SWIPE_TYPING, true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        googleTranslate = GoogleTranslate()
        autoCorrector = AutoCorrector(this)
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(preferenceListener)
        hardwareMonitor = HardwareKeyboardMonitor(this) { isConnected ->
            if (isAutoHideEnabled() && isConnected) {
                requestHideSelf(0)
            }
        }
        hardwareMonitor.start()
    }

    override fun onDestroy() {
        hardwareMonitor.stop()
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(preferenceListener)
        googleTranslate.close()
        autoCorrector.close()
        keyboardView?.listener = null
        keyboardView = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val root = layoutInflater.inflate(R.layout.keyboard_view, null)
        val view = root.findViewById<KeyboardLayoutView>(R.id.keyboard_view)
        view.listener = this
        applySavedPreferences(view)
        keyboardView = view
        return root
    }

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val view = keyboardView ?: return
        view.exitResizeMode()
        applySavedPreferences(view)
        currentImeOptions = info?.imeOptions ?: 0
        currentInputType = info?.inputType ?: 0
        inputSessionId += 1
        suggestionRequestId += 1
        view.setEditorInfo(currentInputType, currentImeOptions)
        view.setWordSuggestions("", emptyList())
        // Commit any Speech-to-Text result returned by VoiceInputActivity
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pendingVoice = prefs.getString(KEY_PENDING_VOICE_TEXT, null)
        if (!pendingVoice.isNullOrEmpty()) {
            prefs.edit().remove(KEY_PENDING_VOICE_TEXT).apply()
            currentInputConnection?.commitText("$pendingVoice ", 1)
        }
    }

    private fun applySavedPreferences(view: KeyboardLayoutView) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        view.heightScale = getSavedHeightScale()
        view.widthScale = getSavedWidthScale()
        view.bottomOffsetDp = getSavedBottomOffsetDp()
        view.showNumberRow = prefs.getBoolean(KEY_NUMBER_ROW, false)
        view.hapticEnabled = prefs.getBoolean(KEY_HAPTIC, false)
        view.keyPreviewEnabled = prefs.getBoolean(KEY_KEY_PREVIEW, true)
        view.spaceGlideEnabled = prefs.getBoolean(KEY_SPACE_GLIDE, true)
        view.autocompleteEnabled = prefs.getBoolean(KEY_AUTOCOMPLETE, true)
        view.swipeTypingEnabled = prefs.getBoolean(KEY_SWIPE_TYPING, true)
        view.setKeyboardOrder(
            LanguageLayouts.KeyboardOrder.values().firstOrNull { it.code == prefs.getString(KEY_KEYBOARD_ORDER, "qwerty") }
                ?: LanguageLayouts.KeyboardOrder.QWERTY
        )
        view.fontScale = (prefs.getInt(KEY_FONT_PERCENT, 100) / 100f).coerceIn(0.8f, 1.35f)
        view.wallpaperDim = prefs.getInt(KEY_WALLPAPER_DIM, 35)
        view.wallpaperCrop = prefs.getBoolean(KEY_WALLPAPER_CROP, true)
        view.oneHandedMode = prefs.getInt(KEY_ONE_HANDED, 0)
        view.topBarHeightDp = prefs.getInt(KEY_TOP_BAR_DP, 38).toFloat()
        view.soundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, false)
        view.soundStyleId = prefs.getInt(KEY_SOUND_STYLE, 0)
        view.soundVolume = prefs.getInt(KEY_SOUND_VOLUME, 50)
        view.vibStrengthId = prefs.getInt(KEY_VIB_STRENGTH, 1)
        view.reloadCustomSound()
        view.showFnKeysRow = prefs.getBoolean(KEY_FN_ROW_ENABLED, false)
        val langCode = prefs.getString(KEY_KEYBOARD_LANG, LanguageLayouts.KeyboardLang.EN.code)
        view.setKeyboardLanguage(
            LanguageLayouts.KeyboardLang.values().firstOrNull { it.code == langCode }
                ?: LanguageLayouts.KeyboardLang.EN
        )
        view.reloadWallpaper()
    }

    override fun onEvaluateFullscreenMode(): Boolean {
        // Never cover the entire tablet screen.
        return false
    }

    override fun onEvaluateInputViewShown(): Boolean {
        if (isAutoHideEnabled() && hardwareMonitor.isPhysicalKeyboardConnected(resources.configuration)) {
            return false
        }
        return super.onEvaluateInputViewShown()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hardwareMonitor.onConfigurationChanged(newConfig)
        if (isAutoHideEnabled() && hardwareMonitor.isPhysicalKeyboardConnected(newConfig)) {
            requestHideSelf(0)
        }
    }

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return
        suggestionRequestId += 1
        val before = ic.getTextBeforeCursor(160, 0)?.toString().orEmpty()
        val nextSentence = text == " " && before.trimEnd().lastOrNull()?.let { it in setOf('.', '!', '?') } == true
        ic.commitText(text, 1)
        if (nextSentence) keyboardView?.setAutoCapitalizeNext()
        if (!supportsWordTools()) {
            keyboardView?.setWordSuggestions("", emptyList())
            return
        }

        val current = ic.getTextBeforeCursor(160, 0)?.toString().orEmpty()
        val delimiter = text.lastOrNull()?.takeIf { it.isWhitespace() || it in ".,!?;:" }
        val completedMatch = if (delimiter != null && delimiter != '\n' && delimiter != '\t') {
            Regex("([\\p{L}]{2,})[ \\t.,!?;:]$").find(current)
        } else null
        if (completedMatch != null) {
            val word = completedMatch.groupValues[1]
            val suffix = current.substring(completedMatch.range.first + word.length)
            val sessionId = inputSessionId
            keyboardView?.setWordSuggestions("", emptyList())
            val autoCorrect = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CORRECT, true)
            if (autoCorrect) autoCorrector.suggest(word, getTypingLanguageCode()) { suggestion ->
                if (suggestion.isNullOrBlank() || suggestion.equals(word, ignoreCase = true)) return@suggest
                if (sessionId != inputSessionId || !getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_CORRECT, true)) return@suggest
                val active = currentInputConnection ?: return@suggest
                val latest = active.getTextBeforeCursor(160, 0)?.toString().orEmpty()
                if (latest.endsWith(word + suffix)) {
                    active.deleteSurroundingText(word.length + suffix.length, 0)
                    active.commitText(suggestion + suffix, 1)
                }
            }
            return
        }

        val word = Regex("([\\p{L}]{1,})$").find(current)?.groupValues?.get(1)
        if (word.isNullOrEmpty()) {
            keyboardView?.setWordSuggestions("", emptyList())
            return
        }
        val request = suggestionRequestId
        autoCorrector.suggestions(word, getTypingLanguageCode()) { options ->
            if (request == suggestionRequestId && currentInputConnection?.getTextBeforeCursor(160, 0)?.toString()?.endsWith(word) == true) {
                keyboardView?.setWordSuggestions(word, mergeSuggestions(word, options))
            }
        }
    }

    private fun supportsWordTools(): Boolean {
        val cls = currentInputType and android.text.InputType.TYPE_MASK_CLASS
        val variation = currentInputType and android.text.InputType.TYPE_MASK_VARIATION
        return cls == android.text.InputType.TYPE_CLASS_TEXT && variation !in setOf(
            android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            android.text.InputType.TYPE_TEXT_VARIATION_URI,
            android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,
            android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        )
    }

    private fun getTypingLanguageCode(): String = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(KEY_KEYBOARD_LANG, LanguageLayouts.KeyboardLang.EN.code)
        ?: LanguageLayouts.KeyboardLang.EN.code

    override fun onReplaceWord(word: String, replacement: String) {
        suggestionRequestId += 1
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(160, 0)?.toString().orEmpty()
        if (!before.endsWith(word)) return
        ic.deleteSurroundingText(word.length, 0)
        ic.commitText(replacement, 1)
        keyboardView?.setWordSuggestions("", emptyList())
    }

    override fun onTranslateCurrentText(target: TranslateData.Lang) {
        val connection = currentInputConnection ?: return
        val selectedText = connection.getSelectedText(0)?.toString()?.takeIf { it.isNotBlank() }
        val before = if (selectedText == null) connection.getTextBeforeCursor(1000, 0)?.toString().orEmpty() else ""
        val after = if (selectedText == null) connection.getTextAfterCursor(1000, 0)?.toString().orEmpty() else ""
        val sourceText = selectedText ?: before + after
        if (sourceText.isBlank()) {
            keyboardView?.setTranslationStatus("No text to translate")
            return
        }

        val selected = selectedText != null
        val sessionId = inputSessionId
        keyboardView?.setTranslationStatus("Translating…", loading = true)
        googleTranslate.translate(sourceText, target) { translated ->
            mainHandler.post {
                if (translated.isNullOrBlank()) {
                    keyboardView?.setTranslationStatus("Translation failed; original text kept")
                    return@post
                }
                if (sessionId != inputSessionId || currentInputConnection !== connection) {
                    keyboardView?.setTranslationStatus("Input changed; translate again")
                    return@post
                }

                if (selected) {
                    if (connection.getSelectedText(0)?.toString() != sourceText) {
                        keyboardView?.setTranslationStatus("Selection changed; translate again")
                        return@post
                    }
                    connection.commitText(translated, 1)
                } else {
                    val latestBefore = connection.getTextBeforeCursor(before.length, 0)?.toString().orEmpty()
                    val latestAfter = connection.getTextAfterCursor(after.length, 0)?.toString().orEmpty()
                    if (latestBefore != before || latestAfter != after) {
                        keyboardView?.setTranslationStatus("Input changed; translate again")
                        return@post
                    }
                    connection.deleteSurroundingText(before.length, after.length)
                    connection.commitText(translated, 1)
                }
                keyboardView?.setTranslationStatus("Translated")
                refreshWordSuggestions()
            }
        }
    }

    override fun onDelete() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
        refreshWordSuggestions()
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(500, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        val trailingWhitespace = before.takeLastWhile { it.isWhitespace() }
        val textWithoutWhitespace = before.dropLast(trailingWhitespace.length)
        val lastWord = textWithoutWhitespace.takeLastWhile { !it.isWhitespace() }
        val deleteCount = trailingWhitespace.length + lastWord.length
        if (deleteCount > 0) ic.deleteSurroundingText(deleteCount, 0)
        refreshWordSuggestions()
    }

    private fun refreshWordSuggestions() {
        suggestionRequestId += 1
        if (!supportsWordTools()) return
        val word = currentInputConnection?.getTextBeforeCursor(160, 0)?.toString()
            ?.let { Regex("([\\p{L}]{1,})$").find(it)?.groupValues?.get(1) }
        if (word.isNullOrEmpty()) {
            keyboardView?.setWordSuggestions("", emptyList())
            return
        }
        val request = suggestionRequestId
        autoCorrector.suggestions(word, getTypingLanguageCode()) { options ->
            if (request == suggestionRequestId && currentInputConnection?.getTextBeforeCursor(160, 0)?.toString()?.endsWith(word) == true) {
                keyboardView?.setWordSuggestions(word, mergeSuggestions(word, options))
            }
        }
    }

    private fun mergeSuggestions(word: String, corrections: List<String>): List<String> =
        (EmojiData.suggestionsForWord(word) + corrections).distinct().take(3)

    override fun onKeyEvent(keyCode: Int) {
        onKeyEventWithMeta(keyCode, 0)
    }

    override fun onEnterAction(forceNewline: Boolean) {
        val ic = currentInputConnection ?: return
        if (forceNewline) {
            onKeyEvent(KeyEvent.KEYCODE_ENTER)
            keyboardView?.setAutoCapitalizeNext()
            return
        }
        val noEnterAction = (currentImeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val action = currentImeOptions and android.view.inputmethod.EditorInfo.IME_MASK_ACTION
        if (!noEnterAction && action != android.view.inputmethod.EditorInfo.IME_ACTION_NONE &&
            action != android.view.inputmethod.EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            ic.performEditorAction(action)
        } else {
            onKeyEvent(KeyEvent.KEYCODE_ENTER)
        }
        keyboardView?.setAutoCapitalizeNext()
    }

    override fun onKeyEventWithMeta(keyCode: Int, metaState: Int) {
        val ic = currentInputConnection ?: return
        val now = android.os.SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }

    override fun onContextAction(actionId: Int) {
        val ic = currentInputConnection ?: return
        ic.performContextMenuAction(actionId)
    }

    override fun onCommitReplace(deleteCount: Int, text: String) {
        val ic = currentInputConnection ?: return
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
        }
        ic.commitText(text, 1)
    }

    override fun onResizeFinished(heightScale: Float, widthScale: Float, bottomOffsetDp: Float) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hPercent = (heightScale * 100f).toInt().coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)
        val wPercent = (widthScale * 100f).toInt().coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT)
        prefs.edit()
            .putInt(KEY_HEIGHT_PERCENT, hPercent)
            .putInt(KEY_WIDTH_PERCENT, wPercent)
            .putFloat(KEY_BOTTOM_OFFSET_DP, bottomOffsetDp.coerceIn(
                KeyboardLayoutView.MIN_BOTTOM_OFFSET_DP,
                KeyboardLayoutView.MAX_BOTTOM_OFFSET_DP
            ))
            .apply()
    }

    override fun onStartVoiceInput(lang: LanguageLayouts.KeyboardLang) {
        val intent = android.content.Intent(this, VoiceInputActivity::class.java).apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(VoiceInputActivity.EXTRA_LANG_CODE, VoiceInputActivity.localeFor(lang))
        }
        startActivity(intent)
    }

    override fun onShowSystemImePicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.showInputMethodPicker()
    }

    override fun onSettingStringChanged(key: String, value: String) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(key, value).apply()
        if (key == KEY_KEYBOARD_ORDER) {
            keyboardView?.setKeyboardOrder(
                LanguageLayouts.KeyboardOrder.values().firstOrNull { it.code == value }
                    ?: LanguageLayouts.KeyboardOrder.QWERTY
            )
        }
    }

    override fun onSettingToggled(key: String, value: Boolean) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(key, value).apply()
    }

    override fun onSettingIntChanged(key: String, value: Int) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(key, value).apply()
    }

    override fun onOpenSettings() {
        val intent = android.content.Intent(this, SettingsActivity::class.java).apply {
            addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun isAutoHideEnabled(): Boolean {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_HIDE, true)
    }

    private fun getSavedHeightScale(): Float {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val percent = prefs.getInt(KEY_HEIGHT_PERCENT, DEFAULT_HEIGHT_PERCENT)
        return (percent / 100f).coerceIn(
            KeyboardLayoutView.MIN_HEIGHT_SCALE,
            KeyboardLayoutView.MAX_HEIGHT_SCALE
        )
    }

    private fun getSavedWidthScale(): Float {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val percent = prefs.getInt(KEY_WIDTH_PERCENT, 100)
        return (percent / 100f).coerceIn(
            KeyboardLayoutView.MIN_WIDTH_SCALE,
            KeyboardLayoutView.MAX_WIDTH_SCALE
        )
    }

    private fun getSavedBottomOffsetDp(): Float {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getFloat(KEY_BOTTOM_OFFSET_DP, 0f).coerceIn(
            KeyboardLayoutView.MIN_BOTTOM_OFFSET_DP,
            KeyboardLayoutView.MAX_BOTTOM_OFFSET_DP
        )
    }

    companion object {
        const val PREFS_NAME = "minimal_keyboard_prefs"
        const val KEY_AUTO_HIDE = "auto_hide_on_physical_keyboard"
        const val KEY_HEIGHT_PERCENT = "keyboard_height_percent"
        const val KEY_WIDTH_PERCENT = "keyboard_width_percent"
        const val KEY_BOTTOM_OFFSET_DP = "keyboard_bottom_offset_dp"
        const val MIN_WIDTH_PERCENT = 70
        const val MAX_WIDTH_PERCENT = 100
        const val KEY_NUMBER_ROW = "show_number_row"
        const val KEY_HAPTIC = "haptic_feedback_enabled"
        const val KEY_KEY_PREVIEW = "key_press_preview_enabled"
        const val KEY_SPACE_GLIDE = "space_cursor_glide_enabled"
        const val KEY_FONT_PERCENT = "keyboard_font_percent"
        const val KEY_WALLPAPER_DIM = "wallpaper_dim_percent"
        const val KEY_WALLPAPER_CROP = "wallpaper_crop_mode"
        const val KEY_ONE_HANDED = "one_handed_mode"
        const val KEY_KEYBOARD_LANG = "keyboard_language_code"
        const val KEY_KEYBOARD_ORDER = "keyboard_order"
        const val KEY_AUTO_CORRECT = "auto_correct_enabled"
        const val KEY_AUTOCOMPLETE = "autocomplete_enabled"
        const val KEY_SWIPE_TYPING = "swipe_typing_enabled"
        const val KEY_PENDING_VOICE_TEXT = "pending_voice_text"
        const val KEY_TOP_BAR_DP = "top_bar_height_dp"
        const val KEY_SOUND_ENABLED = "key_sound_enabled"
        const val KEY_SOUND_STYLE = "key_sound_style"
        const val KEY_SOUND_VOLUME = "key_sound_volume"
        const val KEY_VIB_STRENGTH = "key_vib_strength"
        const val KEY_FN_ROW_ENABLED = "accessibility_fn_row_enabled"
        const val DEFAULT_HEIGHT_PERCENT = 100
        const val MIN_HEIGHT_PERCENT = 65
        const val MAX_HEIGHT_PERCENT = 160
    }
}
