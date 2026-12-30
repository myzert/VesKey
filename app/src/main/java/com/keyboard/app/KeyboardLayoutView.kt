package com.keyboard.app

import android.animation.ValueAnimator
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.AttributeSet
import android.util.SparseArray
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * High-performance native Canvas keyboard with:
 * - Zero-allocation draw loop & instant ACTION_DOWN touch response
 * - Smooth throttled Resize overlay (eliminates WindowManager jumpiness)
 * - 4-column Feature Menu Grid (Themes, Clipboard, Text Edit, Translate, Number Row, Numpad, etc.)
 * - Auto/Manual Number-Only Numpad mode
 * - Categorized open-source Unicode Emoji picker with bottom SVG tabs & fling scroll
 * - Live Translate Bar + Language Picker above QWERTY (Google Translate web endpoint)
 * - Long-press unique Unicode & Latin diacritics popup + key press preview bubble
 * - Spacebar cursor glide (toggleable Gesture / Non-Gesture)
 */
class KeyboardLayoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface KeyboardListener {
        fun onText(text: String)
        fun onDelete()
        fun onDeleteWord() { onDelete() }
        fun onKeyEvent(keyCode: Int)
        fun onEnterAction(forceNewline: Boolean) {}
        fun onKeyEventWithMeta(keyCode: Int, metaState: Int) {}
        fun onContextAction(actionId: Int) {}
        fun onCommitReplace(deleteCount: Int, text: String) {}
        fun onStartVoiceInput(lang: LanguageLayouts.KeyboardLang) {}
        fun onShowSystemImePicker() {}
        fun onResizeFinished(heightScale: Float, widthScale: Float, bottomOffsetDp: Float) {}
        fun onSettingToggled(key: String, value: Boolean) {}
        fun onSettingIntChanged(key: String, value: Int) {}
        fun onSettingStringChanged(key: String, value: String) {}
        fun onOpenSettings() {}
        fun onTranslateCurrentText(target: TranslateData.Lang) {}
        fun onReplaceWord(word: String, replacement: String) {}
    }

    private enum class KeyboardMode {
        ALPHA, SYMBOLS_1, SYMBOLS_2, NUMPAD, EMOJI, CLIPBOARD, EDIT, MENU, LANG_MENU, FN_KEYS
    }

    private enum class KeyAction {
        TEXT, SHIFT, BACKSPACE, ENTER, SPACE, KEY_EVENT,
        MODE_SYMBOLS_1, MODE_SYMBOLS_2, MODE_ALPHA, MODE_EMOJI, CTRL, ALT
    }

    private enum class DragTarget {
        NONE, TOP_HANDLE, BOTTOM_HANDLE, LEFT_HANDLE, RIGHT_HANDLE, CENTER_HANDLE
    }

    private data class KeySpec(
        val label: String,
        val output: String? = null,
        val hint: String? = null,
        val action: KeyAction = KeyAction.TEXT,
        val weight: Float = 1f,
        val isSpecial: Boolean = false,
        val repeatable: Boolean = false,
        val keyCode: Int = KeyEvent.KEYCODE_UNKNOWN,
        val bounds: RectF = RectF()
    )

    var listener: KeyboardListener? = null

    var heightScale: Float = 1.0f
        set(value) {
            val clamped = value.coerceIn(MIN_HEIGHT_SCALE, MAX_HEIGHT_SCALE)
            if (field != clamped) {
                field = clamped
                if (width > 0 && height > 0 && isResizeMode) {
                    computeResizeBounds(width.toFloat(), height.toFloat())
                }
                requestLayout()
                invalidate()
            }
        }

    var widthScale: Float = 1.0f
        set(value) {
            val clamped = value.coerceIn(MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)
            if (field != clamped) {
                field = clamped
                if (width > 0 && height > 0) {
                    relayoutAllKeys()
                }
                invalidate()
            }
        }

    var bottomOffsetDp: Float = 0f
        set(value) {
            val clamped = value.coerceIn(MIN_BOTTOM_OFFSET_DP, MAX_BOTTOM_OFFSET_DP)
            if (field != clamped) {
                field = clamped
                if (width > 0 && height > 0 && isResizeMode) {
                    computeResizeBounds(width.toFloat(), height.toFloat())
                }
                requestLayout()
                invalidate()
            }
        }

    var showNumberRow: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (width > 0 && height > 0) relayoutAllKeys()
                requestLayout()
                invalidate()
            }
        }

    var fontScale: Float = 1.0f
        set(value) {
            val clamped = value.coerceIn(0.8f, 1.35f)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    private val soundFeedback = SoundFeedback(context)

    var hapticEnabled: Boolean
        get() = soundFeedback.hapticEnabled
        set(value) { soundFeedback.hapticEnabled = value }

    var soundEnabled: Boolean
        get() = soundFeedback.soundEnabled
        set(value) { soundFeedback.soundEnabled = value }

    var soundStyleId: Int
        get() = soundFeedback.soundStyle.id
        set(value) {
            soundFeedback.soundStyle = SoundFeedback.SoundStyle.values().getOrElse(value) { SoundFeedback.SoundStyle.SYSTEM }
        }

    var soundVolume: Int
        get() = soundFeedback.soundVolume
        set(value) { soundFeedback.soundVolume = value.coerceIn(10, 100) }

    var vibStrengthId: Int
        get() = soundFeedback.vibStrength.id
        set(value) {
            soundFeedback.vibStrength = SoundFeedback.VibStrength.values().getOrElse(value) { SoundFeedback.VibStrength.MEDIUM }
        }

    var topBarHeightDp: Float = 38f
        set(value) {
            val clamped = value.coerceIn(28f, 48f)
            if (field != clamped) {
                field = clamped
                topBarHeightPx = clamped * density
                topPaddingPx = topBarHeightPx + 6f * density
                if (width > 0 && height > 0) relayoutAllKeys()
                requestLayout()
                invalidate()
            }
        }

    var keyPreviewEnabled: Boolean = true
    var spaceGlideEnabled: Boolean = true
    var showFnKeysRow: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                if (!value) {
                    ctrlActive = false
                    altActive = false
                }
                if (width > 0 && height > 0) relayoutAllKeys()
                requestLayout()
                invalidate()
            }
        }

    private var ctrlActive = false
    private var altActive = false

    fun enterFnKeysMode() {
        mode = KeyboardMode.FN_KEYS
        if (width > 0 && height > 0) relayoutAllKeys()
        invalidate()
    }

    private var currentLang = LanguageLayouts.KeyboardLang.EN
    private var keyboardOrder = LanguageLayouts.KeyboardOrder.QWERTY
    private var romajiBuffer = StringBuilder()
    private val latinRowsCache = mutableMapOf<Pair<LanguageLayouts.KeyboardLang, LanguageLayouts.KeyboardOrder>, List<List<KeySpec>>>()

    fun reloadCustomSound() {
        soundFeedback.reloadCustomSound()
    }

    fun setKeyboardLanguage(lang: LanguageLayouts.KeyboardLang) {
        if (currentLang != lang) {
            currentLang = lang
            romajiBuffer.clear()
            if (width > 0 && height > 0) relayoutAllKeys()
            invalidate()
        }
    }

    private fun latinRowsFor(lang: LanguageLayouts.KeyboardLang): List<List<KeySpec>> =
        latinRowsCache.getOrPut(lang to keyboardOrder) { buildLatinRows(lang) }

    private fun buildLatinRows(lang: LanguageLayouts.KeyboardLang): List<List<KeySpec>> {
        val qwertyRows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val localeRows = LanguageLayouts.latinRows[lang] ?: alphaRows.take(3).map { row ->
            row.mapNotNull { it.output?.singleOrNull()?.takeIf { ch -> ch.isLetter() } }.joinToString("")
        }
        val sourceRows = if (keyboardOrder == LanguageLayouts.KeyboardOrder.LANGUAGE) localeRows else qwertyRows
        val letters = when (keyboardOrder) {
            LanguageLayouts.KeyboardOrder.LANGUAGE -> localeRows
            LanguageLayouts.KeyboardOrder.QWERTY -> qwertyRows
            else -> {
                val all = qwertyRows.joinToString("").toList().let { chars ->
                    if (keyboardOrder == LanguageLayouts.KeyboardOrder.ABC) chars.sorted() else chars.sortedDescending()
                }
                var offset = 0
                sourceRows.map { row -> all.subList(offset, offset + row.length).joinToString("").also { offset += row.length } }
            }
        }
        val top = letters[0].map { KeySpec(it.toString(), it.toString()) }
        val middle = letters[1].map { KeySpec(it.toString(), it.toString()) }
        val bottom = listOf(KeySpec("SHIFT", action = KeyAction.SHIFT, weight = 1.45f, isSpecial = true)) +
            letters[2].map { KeySpec(it.toString(), it.toString()) } +
            listOf(KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.45f, isSpecial = true, repeatable = true))
        return listOf(top, middle, bottom, alphaRows[3])
    }

    fun setAutoCapitalizeNext() {
        if (autoCapitalizeEnabled && mode == KeyboardMode.ALPHA && shiftState == ShiftState.OFF) {
            shiftState = ShiftState.SHIFTED
            invalidate()
        }
    }

    fun setKeyboardOrder(order: LanguageLayouts.KeyboardOrder) {
        if (keyboardOrder != order) {
            keyboardOrder = order
            if (width > 0 && height > 0) relayoutAllKeys()
            invalidate()
        }
    }

    var wallpaperDim: Int = 35
        set(value) {
            val clamped = value.coerceIn(0, 85)
            if (field != clamped) {
                field = clamped
                invalidate()
            }
        }

    var wallpaperCrop: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                updateWallpaperMatrix()
                invalidate()
            }
        }

    // 0 = Off, 1 = Right-handed, 2 = Left-handed
    var oneHandedMode: Int = 0
        set(value) {
            val clamped = value.coerceIn(0, 2)
            if (field != clamped) {
                field = clamped
                if (width > 0 && height > 0) relayoutAllKeys()
                invalidate()
            }
        }

    private enum class ShiftState {
        OFF, SHIFTED, CAPS_LOCK
    }

    private var mode = KeyboardMode.ALPHA
    private var shiftState = ShiftState.OFF
    private var lastShiftTapTimeMs = 0L

    // Multitouch tracking
    private val activePointers = SparseArray<KeySpec>()
    private val longPressTriggeredPointers = SparseArray<Boolean>()
    private val shiftPointers = HashSet<Int>()
    private var repeatPointerId = MotionEvent.INVALID_POINTER_ID

    // Key press preview bubble (on tap) & long-press popup (variants)
    private var previewKey: KeySpec? = null
    private val previewBubbleRect = RectF()
    private var popupPointerId = MotionEvent.INVALID_POINTER_ID
    private var popupKey: KeySpec? = null
    private var popupVariants: List<String> = emptyList()
    private var popupSelectedIndex = 0
    private val popupRect = RectF()
    private val popupItemRects = mutableListOf<RectF>()

    // Spacebar cursor glide state (strictly cursor glide, no language popup on hold)
    private var spaceGlidePointerId = MotionEvent.INVALID_POINTER_ID
    private var spaceGlideStartX = 0f
    private var spaceGlideStartY = 0f
    private var spaceGlideLastX = 0f
    private var spaceGlideActive = false

    // Language menu hit areas
    private val langMenuRects = mutableListOf<RectF>()
    private val langMenuSystemRect = RectF()
    private val langMenuBackRect = RectF()

    // Clean top bar hit areas
    private val menuBtnRect = RectF()
    private val emojiBtnRect = RectF()
    private val translateBtnRect = RectF()
    private val micBtnRect = RectF()
    private val langBtnRect = RectF()
    private val resizeBtnRect = RectF()

    // Live Translate Bar (sits in top bar above QWERTY just like screenshot 2)
    private var tlBarActive = false
    private var tlSelectingLang = false
    private var tlTargetLang = TranslateData.Lang.EN
    private var translationStatusText = ""
    private val tlCloseRect = RectF()
    private val tlLangBtnRect = RectF()
    private val tlActionBtnRect = RectF()
    private val tlLangGridRects = mutableListOf<RectF>()
    private val tlLangList = TranslateData.targetLanguages()
    var autocompleteEnabled: Boolean = true
    private var suggestedWord = ""
    private var wordSuggestions: List<String> = emptyList()
    private val wordSuggestionRects = mutableListOf<RectF>()
    private var translationLoading = false

    fun setTranslationStatus(message: String?, loading: Boolean = false) {
        translationLoading = loading
        translationStatusText = message.orEmpty()
        invalidate()
    }

    fun setWordSuggestions(word: String, suggestions: List<String>) {
        suggestedWord = word
        wordSuggestions = if (autocompleteEnabled) {
            suggestions.filter { it.isNotBlank() && !it.equals(word, ignoreCase = true) }.distinct().take(3)
        } else emptyList()
        invalidate()
    }

    var swipeTypingEnabled: Boolean = true
    private var swipePointerId = MotionEvent.INVALID_POINTER_ID
    private var swipeLastX = 0f
    private var swipeLastY = 0f
    private var swipeLastOutput = ""
    private var swipeText = StringBuilder()
    private var swipeActive = false
    private var backspaceGesturePointerId = MotionEvent.INVALID_POINTER_ID
    private var backspaceDownX = 0f
    private var backspaceDownY = 0f
    private var backspaceGestureTriggered = false

    // 4-column Menu Grid (screenshot 6)
    private data class MenuTile(val id: String, val label: String, var active: Boolean = false, val rect: RectF = RectF())
    private val menuTiles = mutableListOf<MenuTile>()
    private val menuBackRect = RectF()
    private val menuEditBtnRect = RectF()
    private val menuPrevDotRect = RectF()
    private val menuNextDotRect = RectF()
    private val menuFrameRect = RectF()
    private var menuPage = 0
    private var menuPageCount = 2
    private var isMenuEditMode = false
    private var menuEditAnim = 0f
    private var menuEditAnimator: android.animation.ValueAnimator? = null
    private val pinnedTopBarIds = mutableListOf<String>()
    private val pinnedSlotRects = mutableListOf<RectF>()
    private var menuDragStartX = 0f
    private var menuIsSwiping = false
    private var menuSlideOffsetX = 0f
    private var menuSlideAnimator: android.animation.ValueAnimator? = null
    private var pressedMenuIndex = -1

    // Lightweight in-memory clipboard history
    private val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    private val clipboardHistory = mutableListOf<String>()
    private val clipboardPinned = context.getSharedPreferences(CLIPBOARD_PREFS, Context.MODE_PRIVATE)
        .getStringSet(CLIPBOARD_PINNED_KEY, emptySet()).orEmpty().toMutableSet()
    private val clipboardItemRects = mutableListOf<RectF>()
    private val clipboardPinRects = mutableListOf<RectF>()
    private val clipboardBackRect = RectF()
    private val clipboardClearRect = RectF()

    init {
        clipboardHistory.addAll(clipboardPinned.take(6))
    }

    // Text Editing Panel (circular D-pad + quick actions, screenshot 5)
    private val editUpRect = RectF()
    private val editDownRect = RectF()
    private val editLeftRect = RectF()
    private val editRightRect = RectF()
    private val editCenterRect = RectF()
    private val editSelectAllRect = RectF()
    private val editCopyRect = RectF()
    private val editPasteRect = RectF()
    private val editDelRect = RectF()
    private val editBackRect = RectF()
    private val editDpadBgRect = RectF()
    private var pressedEditId = 0

    // Resize overlay state & throttled smooth drag
    private var isResizeMode = false
    private var resizeAnimProgress = 0f
    private var resizeAnimator: ValueAnimator? = null
    private var resetAnimator: ValueAnimator? = null
    private var dragTarget = DragTarget.NONE
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragStartScale = 1.0f
    private var dragStartWidthScale = 1.0f
    private var dragStartBottomDp = 0f
    private var lastResizeLayoutMs = 0L
    private var resizePressedBtn = 0

    private val borderRect = RectF()
    private val topHandleRect = RectF()
    private val bottomHandleRect = RectF()
    private val leftHandleRect = RectF()
    private val rightHandleRect = RectF()
    private val resetBtnRect = RectF()
    private val doneBtnRect = RectF()
    private val centerIconRect = RectF()

    // Wallpaper + pre-allocated Matrix (no allocation in onDraw)
    private var wallpaperBitmap: Bitmap? = null
    private val wallpaperMatrix = Matrix()
    private var lastWallpaperModified: Long = -1L
    private var hasDynamicPalette = false
    private var dynKeyColor = 0
    private var dynSpecialColor = 0
    private var dynPressedColor = 0
    private var dynActiveColor = 0
    private var dynAccentColor = 0

    private val handler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null
    private val longPressRunnables = SparseArray<Runnable>()

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity
    private val keyGapX = 3.5f * density
    private val keyGapY = 6.0f * density
    private val cornerRadiusPx = 10f * density
    private val sidePaddingPx = 6f * density
    private var topBarHeightPx = 38f * density
    private var topPaddingPx = topBarHeightPx + 6f * density
    private val baseBottomPaddingPx = 30f * density
    private val borderCornerPx = 24f * density
    private val borderStrokePx = 2.5f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderStrokePx
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        textSize = 10.5f * scaledDensity
    }

    private val primaryTextSizePx = 21f * scaledDensity
    private val secondaryTextSizePx = 14f * scaledDensity
    private val spaceTextSizePx = 13f * scaledDensity
    private val barTextSizePx = 12.5f * scaledDensity

    private val colorBg = context.getColor(R.color.kb_background)
    private val colorKey = context.getColor(R.color.kb_key_bg)
    private val colorSpecial = context.getColor(R.color.kb_key_special_bg)
    private val colorPressed = context.getColor(R.color.kb_key_pressed_bg)
    private val colorActive = context.getColor(R.color.kb_key_active_bg)
    private val colorText = context.getColor(R.color.kb_key_text)
    private val colorHint = context.getColor(R.color.kb_key_hint_text)
    private val colorActiveText = context.getColor(R.color.kb_key_active_text)
    private val colorResizeAccent = context.getColor(R.color.kb_resize_accent)
    private val colorResizeOverlay = context.getColor(R.color.kb_resize_overlay)
    private val colorResizeBtnBg = context.getColor(R.color.kb_resize_btn_bg)
    private val colorResizeBtnText = context.getColor(R.color.kb_resize_btn_text)

    private val numberRowKeys: List<KeySpec> = listOf(
        KeySpec("1", "1"), KeySpec("2", "2"), KeySpec("3", "3"),
        KeySpec("4", "4"), KeySpec("5", "5"), KeySpec("6", "6"),
        KeySpec("7", "7"), KeySpec("8", "8"), KeySpec("9", "9"),
        KeySpec("0", "0")
    )

    private val alphaRows: List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("q", "q", hint = "1"), KeySpec("w", "w", hint = "2"),
            KeySpec("e", "e", hint = "3"), KeySpec("r", "r", hint = "4"),
            KeySpec("t", "t", hint = "5"), KeySpec("y", "y", hint = "6"),
            KeySpec("u", "u", hint = "7"), KeySpec("i", "i", hint = "8"),
            KeySpec("o", "o", hint = "9"), KeySpec("p", "p", hint = "0")
        ),
        listOf(
            KeySpec("a", "a"), KeySpec("s", "s"), KeySpec("d", "d"),
            KeySpec("f", "f"), KeySpec("g", "g"), KeySpec("h", "h"),
            KeySpec("j", "j"), KeySpec("k", "k"), KeySpec("l", "l")
        ),
        listOf(
            KeySpec("SHIFT", action = KeyAction.SHIFT, weight = 1.45f, isSpecial = true),
            KeySpec("z", "z"), KeySpec("x", "x"), KeySpec("c", "c"),
            KeySpec("v", "v"), KeySpec("b", "b"), KeySpec("n", "n"),
            KeySpec("m", "m"),
            KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.45f, isSpecial = true, repeatable = true)
        ),
        listOf(
            KeySpec("?123", action = KeyAction.MODE_SYMBOLS_1, weight = 1.35f, isSpecial = true),
            KeySpec("EMOJI", action = KeyAction.MODE_EMOJI, weight = 0.95f, isSpecial = true),
            KeySpec(",", ",", weight = 0.85f, isSpecial = true),
            KeySpec("KEYBOard", " ", action = KeyAction.SPACE, weight = 4.2f),
            KeySpec(".", ".", weight = 0.85f, isSpecial = true),
            KeySpec("ENTER", action = KeyAction.ENTER, weight = 1.4f, isSpecial = true)
        )
    )

    private val symbols1Rows: List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("1", "1"), KeySpec("2", "2"), KeySpec("3", "3"),
            KeySpec("4", "4"), KeySpec("5", "5"), KeySpec("6", "6"),
            KeySpec("7", "7"), KeySpec("8", "8"), KeySpec("9", "9"),
            KeySpec("0", "0")
        ),
        listOf(
            KeySpec("@", "@"), KeySpec("#", "#"), KeySpec("$", "$"),
            KeySpec("_", "_"), KeySpec("&", "&"), KeySpec("-", "-"),
            KeySpec("+", "+"), KeySpec("(", "("), KeySpec(")", ")"),
            KeySpec("/", "/")
        ),
        listOf(
            KeySpec("=\\<", action = KeyAction.MODE_SYMBOLS_2, weight = 1.45f, isSpecial = true),
            KeySpec("*", "*"), KeySpec("\"", "\""), KeySpec("'", "'"),
            KeySpec(":", ":"), KeySpec(";", ";"), KeySpec("!", "!"),
            KeySpec("?", "?"),
            KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.45f, isSpecial = true, repeatable = true)
        ),
        listOf(
            KeySpec("ABC", action = KeyAction.MODE_ALPHA, weight = 1.35f, isSpecial = true),
            KeySpec("EMOJI", action = KeyAction.MODE_EMOJI, weight = 0.95f, isSpecial = true),
            KeySpec(",", ",", weight = 0.85f, isSpecial = true),
            KeySpec("=  ~  %", " ", action = KeyAction.SPACE, weight = 4.2f),
            KeySpec(".", ".", weight = 0.85f, isSpecial = true),
            KeySpec("ENTER", action = KeyAction.ENTER, weight = 1.4f, isSpecial = true)
        )
    )

    private val symbols2Rows: List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("~", "~"), KeySpec("`", "`"), KeySpec("|", "|"),
            KeySpec("•", "•"), KeySpec("√", "√"), KeySpec("π", "π"),
            KeySpec("÷", "÷"), KeySpec("×", "×"), KeySpec("§", "§"),
            KeySpec("Δ", "Δ")
        ),
        listOf(
            KeySpec("£", "£"), KeySpec("¢", "¢"), KeySpec("€", "€"),
            KeySpec("¥", "¥"), KeySpec("^", "^"), KeySpec("°", "°"),
            KeySpec("=", "="), KeySpec("{", "{"), KeySpec("}", "}"),
            KeySpec("\\", "\\")
        ),
        listOf(
            KeySpec("?123", action = KeyAction.MODE_SYMBOLS_1, weight = 1.45f, isSpecial = true),
            KeySpec("%", "%"), KeySpec("©", "©"), KeySpec("®", "®"),
            KeySpec("™", "™"), KeySpec("✓", "✓"), KeySpec("[", "["),
            KeySpec("]", "]"),
            KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.45f, isSpecial = true, repeatable = true)
        ),
        listOf(
            KeySpec("ABC", action = KeyAction.MODE_ALPHA, weight = 1.35f, isSpecial = true),
            KeySpec("EMOJI", action = KeyAction.MODE_EMOJI, weight = 0.95f, isSpecial = true),
            KeySpec("<", "<", weight = 0.85f, isSpecial = true),
            KeySpec("KEYBOard", " ", action = KeyAction.SPACE, weight = 4.2f),
            KeySpec(">", ">", weight = 0.85f, isSpecial = true),
            KeySpec("ENTER", action = KeyAction.ENTER, weight = 1.4f, isSpecial = true)
        )
    )

    // Clean 4x4 Number-Only / Numpad layout
    private val numpadRows: List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("1", "1"), KeySpec("2", "2"), KeySpec("3", "3"),
            KeySpec("-", "-", weight = 0.85f, isSpecial = true)
        ),
        listOf(
            KeySpec("4", "4"), KeySpec("5", "5"), KeySpec("6", "6"),
            KeySpec("␣", " ", weight = 0.85f, isSpecial = true)
        ),
        listOf(
            KeySpec("7", "7"), KeySpec("8", "8"), KeySpec("9", "9"),
            KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 0.85f, isSpecial = true, repeatable = true)
        ),
        listOf(
            KeySpec("ABC", action = KeyAction.MODE_ALPHA, weight = 1.0f, isSpecial = true),
            KeySpec("0", "0", weight = 1.0f),
            KeySpec(".", ".", weight = 1.0f, isSpecial = true),
            KeySpec("ENTER", action = KeyAction.ENTER, weight = 0.85f, isSpecial = true)
        )
    )

    // Accessibility / Hidden Function & Modifier Keys (CTRL, ALT, ESC, TAB, F1-F12)
    private val fnBarKeys: List<KeySpec> = listOf(
        KeySpec("CTRL", action = KeyAction.CTRL, weight = 1.2f, isSpecial = true),
        KeySpec("ALT", action = KeyAction.ALT, weight = 1.1f, isSpecial = true),
        KeySpec("ESC", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_ESCAPE, weight = 1.0f, isSpecial = true),
        KeySpec("TAB", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_TAB, weight = 1.0f, isSpecial = true),
        KeySpec("◀", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_LEFT, weight = 0.85f, isSpecial = true),
        KeySpec("▼", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_DOWN, weight = 0.85f, isSpecial = true),
        KeySpec("▲", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_UP, weight = 0.85f, isSpecial = true),
        KeySpec("▶", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_RIGHT, weight = 0.85f, isSpecial = true)
    )

    private val fnPanelRows: List<List<KeySpec>> = listOf(
        listOf(
            KeySpec("F1", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F1),
            KeySpec("F2", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F2),
            KeySpec("F3", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F3),
            KeySpec("F4", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F4),
            KeySpec("F5", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F5),
            KeySpec("F6", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F6)
        ),
        listOf(
            KeySpec("F7", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F7),
            KeySpec("F8", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F8),
            KeySpec("F9", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F9),
            KeySpec("F10", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F10),
            KeySpec("F11", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F11),
            KeySpec("F12", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_F12)
        ),
        listOf(
            KeySpec("CTRL", action = KeyAction.CTRL, weight = 1.2f, isSpecial = true),
            KeySpec("ALT", action = KeyAction.ALT, weight = 1.2f, isSpecial = true),
            KeySpec("ESC", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_ESCAPE, weight = 1.1f, isSpecial = true),
            KeySpec("TAB", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_TAB, weight = 1.1f, isSpecial = true),
            KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.2f, isSpecial = true, repeatable = true)
        ),
        listOf(
            KeySpec("ABC", action = KeyAction.MODE_ALPHA, weight = 1.3f, isSpecial = true),
            KeySpec("◀", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_LEFT, weight = 1.0f, isSpecial = true),
            KeySpec("▼", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_DOWN, weight = 1.0f, isSpecial = true),
            KeySpec("▲", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_UP, weight = 1.0f, isSpecial = true),
            KeySpec("▶", action = KeyAction.KEY_EVENT, keyCode = KeyEvent.KEYCODE_DPAD_RIGHT, weight = 1.0f, isSpecial = true),
            KeySpec("ENTER", action = KeyAction.ENTER, weight = 1.3f, isSpecial = true)
        )
    )

    // Categorized open-source Unicode Emoji state (categories at BOTTOM)
    private val emojiCategories = EmojiData.Category.values()
    private var currentEmojiCategory = EmojiData.Category.SMILEYS
    private var currentEmojiList: List<String> = emptyList()
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("Noto Color Emoji", Typeface.NORMAL)
    }
    private val emojiTabRects = Array(EmojiData.Category.values().size) { RectF() }
    private val emojiCategoryBarRect = RectF()
    private var emojiScrollY = 0f
    private var emojiMaxScrollY = 0f
    private var emojiDragStartY = 0f
    private var emojiDragStartScroll = 0f
    private var emojiIsScrolling = false
    private var emojiTouchInArea = false
    private var emojiPressedIndex = -1
    private var emojiPressedFooterBtn = 0
    private var emojiCols = 10
    private val emojiBackRect = RectF()
    private val emojiDelRect = RectF()
    private val emojiAreaRect = RectF()
    private val emojiScroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null

    private var currentImeAction: Int = android.view.inputmethod.EditorInfo.IME_ACTION_NONE
    private var autoCapitalizeEnabled = true

    fun setEditorInfo(inputType: Int, imeOptions: Int) {
        val noEnterAction = (imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        currentImeAction = if (noEnterAction) {
            android.view.inputmethod.EditorInfo.IME_ACTION_NONE
        } else {
            imeOptions and android.view.inputmethod.EditorInfo.IME_MASK_ACTION
        }
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        autoCapitalizeEnabled = cls == InputType.TYPE_CLASS_TEXT && variation !in setOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        )
        shiftState = if (autoCapitalizeEnabled) ShiftState.SHIFTED else ShiftState.OFF
        val shouldNumpad = cls == InputType.TYPE_CLASS_NUMBER ||
            cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        if (shouldNumpad && mode != KeyboardMode.NUMPAD) {
            mode = KeyboardMode.NUMPAD
            if (width > 0 && height > 0) relayoutAllKeys()
        } else if (!shouldNumpad && mode == KeyboardMode.NUMPAD) {
            mode = KeyboardMode.ALPHA
            if (width > 0 && height > 0) relayoutAllKeys()
        }
        invalidate()
    }

    private fun loadEmojiCategory(category: EmojiData.Category) {
        emojiScroller.abortAnimation()
        currentEmojiCategory = category
        currentEmojiList = EmojiData.getEmojis(context, category, emojiPaint)
        emojiScrollY = 0f
        emojiPressedIndex = -1
        updateEmojiScrollBounds()
    }

    private fun updateEmojiScrollBounds() {
        if (emojiAreaRect.width() <= 0f) return
        emojiCols = if (emojiAreaRect.width() > 600f * density) 12 else 10
        val cellSize = emojiAreaRect.width() / emojiCols
        val rows = (currentEmojiList.size + emojiCols - 1) / emojiCols
        val contentH = rows * cellSize
        emojiMaxScrollY = (contentH - emojiAreaRect.height()).coerceAtLeast(0f)
        emojiScrollY = emojiScrollY.coerceIn(0f, emojiMaxScrollY)
    }

    private val arabicKeyRows: List<List<KeySpec>> by lazy {
        LanguageLayouts.arabicRows.map { row -> row.map { ch -> KeySpec(ch, ch) } } +
            listOf(
                listOf(
                    KeySpec("?123", action = KeyAction.MODE_SYMBOLS_1, weight = 1.35f, isSpecial = true),
                    KeySpec("EMOJI", action = KeyAction.MODE_EMOJI, weight = 0.95f, isSpecial = true),
                    KeySpec("،", "،", weight = 0.85f, isSpecial = true),
                    KeySpec("SPACE", " ", action = KeyAction.SPACE, weight = 4.2f),
                    KeySpec(".", ".", weight = 0.85f, isSpecial = true),
                    KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.15f, isSpecial = true, repeatable = true),
                    KeySpec("ENTER", action = KeyAction.ENTER, weight = 1.25f, isSpecial = true)
                )
            )
    }

    private val russianKeyRows: List<List<KeySpec>> by lazy {
        listOf(
            LanguageLayouts.russianRows[0].map { ch -> KeySpec(ch, ch) },
            LanguageLayouts.russianRows[1].map { ch -> KeySpec(ch, ch) },
            listOf(KeySpec("SHIFT", action = KeyAction.SHIFT, weight = 1.35f, isSpecial = true)) +
                LanguageLayouts.russianRows[2].map { ch -> KeySpec(ch, ch) } +
                listOf(KeySpec("DEL", action = KeyAction.BACKSPACE, weight = 1.35f, isSpecial = true, repeatable = true)),
            alphaRows[3]
        )
    }

    private fun currentRows(): List<List<KeySpec>> = when (mode) {
        KeyboardMode.ALPHA -> {
            val base = when (currentLang) {
                LanguageLayouts.KeyboardLang.AR -> arabicKeyRows
                LanguageLayouts.KeyboardLang.RU -> russianKeyRows
                else -> latinRowsFor(currentLang)
            }
            val withNum = if (showNumberRow) listOf(numberRowKeys) + base else base
            if (showFnKeysRow) listOf(fnBarKeys) + withNum else withNum
        }
        KeyboardMode.SYMBOLS_1 -> symbols1Rows
        KeyboardMode.SYMBOLS_2 -> symbols2Rows
        KeyboardMode.NUMPAD -> numpadRows
        KeyboardMode.FN_KEYS -> fnPanelRows
        else -> alphaRows
    }

    private fun refreshClipboardHistory() {
        val clip = clipboardManager.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(context)?.toString()?.trim() ?: return
        if (text.isNotEmpty() && !clipboardHistory.contains(text)) {
            clipboardHistory.add(0, text)
            while (clipboardHistory.size > 6) {
                val removable = clipboardHistory.indexOfLast { it !in clipboardPinned }
                if (removable < 0) {
                    clipboardHistory.remove(text)
                    break
                }
                clipboardHistory.removeAt(removable)
            }
        }
    }

    fun reloadWallpaper() {
        val file = File(context.filesDir, WALLPAPER_FILE_NAME)
        if (!file.exists()) {
            wallpaperBitmap = null
            lastWallpaperModified = -1L
            hasDynamicPalette = false
            invalidate()
            return
        }
        val modified = file.lastModified()
        if (modified == lastWallpaperModified && wallpaperBitmap != null) return

        val bmp = BitmapFactory.decodeFile(file.absolutePath)
        wallpaperBitmap = bmp
        lastWallpaperModified = modified
        if (bmp != null) {
            extractDynamicPalette(bmp)
            updateWallpaperMatrix()
        } else {
            hasDynamicPalette = false
        }
        invalidate()
    }

    private fun updateWallpaperMatrix() {
        val bmp = wallpaperBitmap ?: return
        if (width <= 0 || height <= 0) return
        val vw = width.toFloat()
        val vh = height.toFloat()
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val scale = if (wallpaperCrop) maxOf(vw / bw, vh / bh) else minOf(vw / bw, vh / bh)
        val dx = (vw - bw * scale) / 2f
        val dy = (vh - bh * scale) / 2f
        wallpaperMatrix.reset()
        wallpaperMatrix.setScale(scale, scale)
        wallpaperMatrix.postTranslate(dx, dy)
    }

    private fun extractDynamicPalette(source: Bitmap) {
        val sample = Bitmap.createScaledBitmap(source, 8, 8, true)
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        val count = sample.width * sample.height
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val pixel = sample.getPixel(x, y)
                rSum += Color.red(pixel)
                gSum += Color.green(pixel)
                bSum += Color.blue(pixel)
            }
        }
        if (sample !== source) sample.recycle()

        val avgColor = Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
        val hsv = FloatArray(3)
        Color.colorToHSV(avgColor, hsv)
        val hue = hsv[0]
        val sat = hsv[1].coerceIn(0.15f, 0.55f)

        val isDarkMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        if (isDarkMode) {
            dynKeyColor = Color.HSVToColor(0xCC, floatArrayOf(hue, (sat * 0.65f).coerceAtMost(0.4f), 0.22f))
            dynSpecialColor = Color.HSVToColor(0xD8, floatArrayOf(hue, sat, 0.32f))
            dynPressedColor = Color.HSVToColor(0xEE, floatArrayOf(hue, sat, 0.46f))
            dynActiveColor = Color.HSVToColor(0xF0, floatArrayOf(hue, (sat * 1.15f).coerceAtMost(0.7f), 0.58f))
            dynAccentColor = Color.HSVToColor(floatArrayOf(hue, (sat * 1.1f).coerceAtMost(0.65f), 0.78f))
        } else {
            dynKeyColor = Color.HSVToColor(0xD8, floatArrayOf(hue, (sat * 0.25f).coerceAtMost(0.18f), 0.97f))
            dynSpecialColor = Color.HSVToColor(0xE0, floatArrayOf(hue, (sat * 0.45f).coerceAtMost(0.32f), 0.87f))
            dynPressedColor = Color.HSVToColor(0xF0, floatArrayOf(hue, (sat * 0.6f).coerceAtMost(0.42f), 0.76f))
            dynActiveColor = Color.HSVToColor(0xF0, floatArrayOf(hue, (sat * 1.1f).coerceAtMost(0.7f), 0.62f))
            dynAccentColor = Color.HSVToColor(floatArrayOf(hue, (sat * 1.1f).coerceAtMost(0.7f), 0.52f))
        }
        hasDynamicPalette = true
    }

    fun enterResizeMode() {
        stopKeyRepeat()
        cancelAllLongPresses()
        clearPopup()
        previewKey = null
        activePointers.clear()
        longPressTriggeredPointers.clear()
        shiftPointers.clear()
        isResizeMode = true
        dragTarget = DragTarget.NONE
        resizePressedBtn = 0
        if (width > 0 && height > 0) {
            computeResizeBounds(width.toFloat(), height.toFloat())
        }
        animateResizeOverlay(1f)
    }

    fun exitResizeMode() {
        if (!isResizeMode) return
        resizeAnimator?.cancel()
        resetAnimator?.cancel()
        isResizeMode = false
        resizeAnimProgress = 0f
        dragTarget = DragTarget.NONE
        resizePressedBtn = 0
        invalidate()
    }

    private fun animateResizeOverlay(target: Float, onEnd: (() -> Unit)? = null) {
        resizeAnimator?.cancel()
        resizeAnimator = ValueAnimator.ofFloat(resizeAnimProgress, target).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                resizeAnimProgress = anim.animatedValue as Float
                invalidate()
            }
            if (onEnd != null) {
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        onEnd()
                    }
                })
            }
            start()
        }
    }

    private fun animateResetResize() {
        resetAnimator?.cancel()
        val startScale = heightScale
        val startWidth = widthScale
        val startOffset = bottomOffsetDp
        resetAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                heightScale = startScale + (1.0f - startScale) * t
                widthScale = startWidth + (1.0f - startWidth) * t
                bottomOffsetDp = startOffset + (0f - startOffset) * t
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    heightScale = 1.0f
                    widthScale = 1.0f
                    bottomOffsetDp = 0f
                    listener?.onResizeFinished(heightScale, widthScale, bottomOffsetDp)
                }
            })
            start()
        }
    }

    override fun computeScroll() {
        if (mode == KeyboardMode.EMOJI && emojiScroller.computeScrollOffset()) {
            emojiScrollY = emojiScroller.currY.toFloat().coerceIn(0f, emojiMaxScrollY)
            postInvalidateOnAnimation()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val baseRowHeightDp = if (isLandscape) 50f else 64f
        var rowCount = 4
        if (mode == KeyboardMode.ALPHA) {
            if (showNumberRow) rowCount++
            if (showFnKeysRow) rowCount++
        }
        val scaleAdj = when (rowCount) {
            6 -> 0.76f
            5 -> 0.86f
            else -> 1f
        }
        val rowHeightPx = (baseRowHeightDp * scaleAdj) * heightScale * density
        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val desiredHeight = (rowCount * rowHeightPx + (rowCount - 1) * keyGapY + topPaddingPx + bottomPad).toInt()
        setMeasuredDimension(width, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateWallpaperMatrix()
        relayoutAllKeys()
    }

    private fun relayoutAllKeys() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        computeTopBarBounds(w)
        val alphaWithRows = buildList {
            if (showFnKeysRow) add(fnBarKeys)
            if (showNumberRow) add(numberRowKeys)
            addAll(latinRowsFor(currentLang))
        }
        val arWithRows = buildList {
            if (showFnKeysRow) add(fnBarKeys)
            if (showNumberRow) add(numberRowKeys)
            addAll(arabicKeyRows)
        }
        val ruWithRows = buildList {
            if (showFnKeysRow) add(fnBarKeys)
            if (showNumberRow) add(numberRowKeys)
            addAll(russianKeyRows)
        }
        computeBoundsFor(alphaWithRows, w, h, true)
        for (lang in LanguageLayouts.latinRows.keys) {
            val localized = buildList {
                if (showFnKeysRow) add(fnBarKeys)
                if (showNumberRow) add(numberRowKeys)
                addAll(latinRowsFor(lang))
            }
            computeBoundsFor(localized, w, h, true)
        }
        computeBoundsFor(arWithRows, w, h, false)
        computeBoundsFor(ruWithRows, w, h, false)
        computeBoundsFor(symbols1Rows, w, h, false)
        computeBoundsFor(symbols2Rows, w, h, false)
        computeBoundsFor(numpadRows, w, h, false)
        computeBoundsFor(fnPanelRows, w, h, false)
        computeEmojiBounds(w, h)
        computeClipboardBounds(w, h)
        computeEditBounds(w, h)
        computeMenuBounds(w, h)
        computeLangMenuBounds(w, h)
        computeTranslateLangGridBounds(w, h)
        computeResizeBounds(w, h)
    }

    private fun computeTopBarBounds(totalWidth: Float) {
        val pad = 8f * density
        val btnH = (topBarHeightPx - 10f * density).coerceAtLeast(22f * density)
        val top = (topBarHeightPx - btnH) / 2f + 2f * density
        val iconSize = (btnH * 1.25f).coerceAtLeast(32f * density)
        val gap = 10f * density

        menuBtnRect.set(pad, top, pad + iconSize, top + btnH)
        emojiBtnRect.set(menuBtnRect.right + gap, top, menuBtnRect.right + gap + iconSize, top + btnH)
        translateBtnRect.set(emojiBtnRect.right + gap, top, emojiBtnRect.right + gap + iconSize, top + btnH)
        micBtnRect.set(translateBtnRect.right + gap, top, translateBtnRect.right + gap + iconSize, top + btnH)
        langBtnRect.set(micBtnRect.right + gap, top, micBtnRect.right + gap + iconSize * 1.15f, top + btnH)
        resizeBtnRect.set(totalWidth - pad - iconSize, top, totalWidth - pad, top + btnH)

        // Live Translate Bar bounds
        tlCloseRect.set(pad, top, pad + 32f * density, top + btnH)
        tlLangBtnRect.set(tlCloseRect.right + 6f * density, top, tlCloseRect.right + 114f * density, top + btnH)
        tlActionBtnRect.set(totalWidth - pad - 86f * density, top, totalWidth - pad, top + btnH)
    }

    private fun computeTranslateLangGridBounds(totalWidth: Float, totalHeight: Float) {
        tlLangGridRects.clear()
        val pad = 12f * density
        val cols = 3
        val rows = (tlLangList.size + cols - 1) / cols
        val gap = 8f * density
        val startY = topPaddingPx + 8f * density
        val availH = (totalHeight - startY - baseBottomPaddingPx - 12f * density).coerceAtLeast(120f * density)
        val cellW = (totalWidth - pad * 2 - gap * (cols - 1)) / cols
        val cellH = ((availH - gap * (rows - 1)) / rows).coerceAtLeast(36f * density)
        for (i in tlLangList.indices) {
            val r = i / cols
            val c = i % cols
            val left = pad + c * (cellW + gap)
            val top = startY + r * (cellH + gap)
            tlLangGridRects.add(RectF(left, top, left + cellW, top + cellH))
        }
    }

    private fun computeEmojiBounds(totalWidth: Float, totalHeight: Float) {
        val pad = 8f * density
        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val footerH = 36f * density
        val footerTop = totalHeight - bottomPad - footerH
        val btnW = 64f * density

        // Category tabs bar at the BOTTOM (right above ABC / Delete footer)
        val tabBarH = 34f * density
        val tabBarTop = footerTop - tabBarH - 4f * density
        emojiCategoryBarRect.set(pad, tabBarTop, totalWidth - pad, tabBarTop + tabBarH)
        val tabW = emojiCategoryBarRect.width() / emojiCategories.size
        for (i in emojiCategories.indices) {
            val left = emojiCategoryBarRect.left + i * tabW
            emojiTabRects[i].set(left, emojiCategoryBarRect.top, left + tabW, emojiCategoryBarRect.bottom)
        }

        emojiBackRect.set(pad, footerTop, pad + btnW, footerTop + footerH)
        emojiDelRect.set(totalWidth - pad - btnW, footerTop, totalWidth - pad, footerTop + footerH)

        emojiAreaRect.set(pad, topPaddingPx, totalWidth - pad, tabBarTop - 6f * density)
        if (currentEmojiList.isEmpty()) {
            loadEmojiCategory(currentEmojiCategory)
        } else {
            updateEmojiScrollBounds()
        }
    }

    private fun computeClipboardBounds(totalWidth: Float, totalHeight: Float) {
        clipboardItemRects.clear()
        clipboardPinRects.clear()
        val pad = 10f * density
        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val footerH = 38f * density
        val footerTop = totalHeight - bottomPad - footerH
        val btnW = 88f * density
        clipboardBackRect.set(pad, footerTop, pad + btnW, footerTop + footerH)
        clipboardClearRect.set(totalWidth - pad - btnW, footerTop, totalWidth - pad, footerTop + footerH)

        val listTop = topPaddingPx + 24f * density
        val listBottom = footerTop - 8f * density
        val cols = 2
        val rows = 3
        val gap = 8f * density
        val cellW = (totalWidth - pad * 2 - gap * (cols - 1)) / cols
        val cellH = ((listBottom - listTop - gap * (rows - 1)) / rows).coerceAtLeast(36f * density)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val left = pad + c * (cellW + gap)
                val top = listTop + r * (cellH + gap)
                val rect = RectF(left, top, left + cellW, top + cellH)
                clipboardItemRects.add(rect)
                val pinSize = 34f * density
                clipboardPinRects.add(RectF(rect.right - pinSize, rect.top, rect.right, rect.top + pinSize))
            }
        }
    }

    private fun computeEditBounds(totalWidth: Float, totalHeight: Float) {
        val pad = 12f * density
        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val top = topPaddingPx + 4f * density
        val bottom = totalHeight - bottomPad - 4f * density
        val cx = totalWidth / 2f
        val cy = (top + bottom) / 2f

        val dpadR = minOf((bottom - top) * 0.45f, 76f * density)
        editDpadBgRect.set(cx - dpadR, cy - dpadR, cx + dpadR, cy + dpadR)
        val centerR = dpadR * 0.36f
        editCenterRect.set(cx - centerR, cy - centerR, cx + centerR, cy + centerR)

        val arrowR = 24f * density
        editUpRect.set(cx - arrowR, cy - dpadR * 0.72f - arrowR * 0.5f, cx + arrowR, cy - dpadR * 0.72f + arrowR * 0.5f)
        editDownRect.set(cx - arrowR, cy + dpadR * 0.72f - arrowR * 0.5f, cx + arrowR, cy + dpadR * 0.72f + arrowR * 0.5f)
        editLeftRect.set(cx - dpadR * 0.72f - arrowR * 0.5f, cy - arrowR, cx - dpadR * 0.72f + arrowR * 0.5f, cy + arrowR)
        editRightRect.set(cx + dpadR * 0.72f - arrowR * 0.5f, cy - arrowR, cx + dpadR * 0.72f + arrowR * 0.5f, cy + arrowR)

        val sideW = ((cx - dpadR - pad * 2)).coerceIn(66f * density, 110f * density)
        val btnH = 42f * density
        editSelectAllRect.set(pad, cy - btnH - 8f * density, pad + sideW, cy - 8f * density)
        editCopyRect.set(pad, cy + 8f * density, pad + sideW, cy + btnH + 8f * density)

        editPasteRect.set(totalWidth - pad - sideW, cy - btnH - 8f * density, totalWidth - pad, cy - 8f * density)
        editDelRect.set(totalWidth - pad - sideW, cy + 8f * density, totalWidth - pad, cy + btnH + 8f * density)

        editBackRect.set(pad, bottom - 34f * density, pad + 72f * density, bottom)
    }

    private fun computeMenuBounds(totalWidth: Float, totalHeight: Float) {
        menuTiles.clear()
        val pad = 10f * density
        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val footerH = 34f * density
        val footerTop = totalHeight - bottomPad - footerH
        menuBackRect.set(pad, footerTop, pad + 64f * density, footerTop + footerH)
        menuEditBtnRect.set(totalWidth - pad - 56f * density, footerTop, totalWidth - pad, footerTop + footerH)
        val midX = totalWidth / 2f
        val dotY = footerTop + footerH / 2f
        menuPrevDotRect.set(midX - 28f * density, dotY - 14f * density, midX, dotY + 14f * density)
        menuNextDotRect.set(midX, dotY - 14f * density, midX + 28f * density, dotY + 14f * density)

        val oneHandLabel = when (oneHandedMode) {
            1 -> "1-Hand: R"
            2 -> "1-Hand: L"
            else -> "One-handed"
        }
        val allItems = listOf(
            Triple("clipboard", "Clipboard", false),
            Triple("edit", "Text Edit", false),
            Triple("translate", "Translate", tlBarActive),
            Triple("settings", "Settings", false),
            Triple("fn", "Ctrl/F1-12", mode == KeyboardMode.FN_KEYS || showFnKeysRow),
            Triple("sound", "Sound", soundEnabled),
            Triple("numrow", "Number Row", showNumberRow),
            Triple("numpad", "Numpad", false),
            Triple("lang", "Language", false),
            Triple("onehand", oneHandLabel, oneHandedMode != 0),
            Triple("glide", "Space Glide", spaceGlideEnabled),
            Triple("resize", "Resize", false)
        )

        val cols = 2
        val rows = 4
        val perPage = cols * rows
        menuPageCount = (allItems.size + perPage - 1) / perPage
        menuPage = menuPage.coerceIn(0, (menuPageCount - 1).coerceAtLeast(0))
        val pageItems = allItems.drop(menuPage * perPage).take(perPage)

        val gapX = 10f * density
        val gapY = 8f * density
        val gridTop = topPaddingPx + 6f * density + 18f * density * menuEditAnim
        val gridBottom = footerTop - 8f * density
        menuFrameRect.set(pad - 3f * density, gridTop - 4f * density, totalWidth - pad + 3f * density, gridBottom + 4f * density)
        val cellW = (totalWidth - pad * 2 - gapX * (cols - 1)) / cols
        val cellH = ((gridBottom - gridTop - gapY * (rows - 1)) / rows).coerceAtLeast(32f * density)

        for (i in pageItems.indices) {
            val r = i / cols
            val c = i % cols
            val left = pad + c * (cellW + gapX)
            val top = gridTop + r * (cellH + gapY)
            val (id, label, active) = pageItems[i]
            menuTiles.add(MenuTile(id, label, active, RectF(left, top, left + cellW, top + cellH)))
        }
    }

    private fun computeLangMenuBounds(totalWidth: Float, totalHeight: Float) {
        langMenuRects.clear()
        val pad = 12f * density
        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val footerH = 36f * density
        val footerTop = totalHeight - bottomPad - footerH
        langMenuBackRect.set(pad, footerTop, pad + 80f * density, footerTop + footerH)
        langMenuSystemRect.set(totalWidth - pad - 130f * density, footerTop, totalWidth - pad, footerTop + footerH)

        val langs = LanguageLayouts.KeyboardLang.values()
        val listTop = topPaddingPx + 6f * density
        val listBottom = footerTop - 8f * density
        val gap = 7f * density
        val cols = 2
        val rows = (langs.size + cols - 1) / cols
        val cellW = (totalWidth - pad * 2 - gap) / cols
        val cellH = ((listBottom - listTop - gap * (rows - 1)) / rows).coerceAtLeast(22f * density)
        for (i in langs.indices) {
            val row = i / cols
            val col = i % cols
            val left = pad + col * (cellW + gap)
            val top = listTop + row * (cellH + gap)
            langMenuRects.add(RectF(left, top, left + cellW, top + cellH))
        }
    }

    private fun computeBoundsFor(rows: List<List<KeySpec>>, totalWidth: Float, totalHeight: Float, isAlpha: Boolean) {
        val maxKeyboardWidthPx = 1080f * density
        var usableWidth = minOf(totalWidth - sidePaddingPx * 2, maxKeyboardWidthPx) * widthScale
        var startOffsetX = (totalWidth - usableWidth) / 2f

        if (oneHandedMode != 0) {
            val oneHandWidth = usableWidth * 0.82f
            startOffsetX = if (oneHandedMode == 1) {
                totalWidth - sidePaddingPx - oneHandWidth
            } else {
                sidePaddingPx
            }
            usableWidth = oneHandWidth
        }

        val bottomPad = baseBottomPaddingPx + bottomOffsetDp * density
        val rowCount = rows.size
        val usableHeight = totalHeight - topPaddingPx - bottomPad - keyGapY * (rowCount - 1)
        val rowHeight = (usableHeight / rowCount).coerceAtLeast(24f * density)
        val middleAlphaRowIdx = if (isAlpha) {
            1 + (if (showFnKeysRow) 1 else 0) + (if (showNumberRow) 1 else 0)
        } else -1

        for (r in rows.indices) {
            val row = rows[r]
            val rowInset = if (r == middleAlphaRowIdx) usableWidth * 0.025f else 0f
            val rowWidth = usableWidth - rowInset * 2
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val rowGaps = keyGapX * (row.size - 1)
            val availableRowWidth = rowWidth - rowGaps

            var x = startOffsetX + rowInset
            val y = topPaddingPx + r * (rowHeight + keyGapY)
            for (key in row) {
                val keyWidth = availableRowWidth * (key.weight / totalWeight)
                key.bounds.set(x, y, x + keyWidth, y + rowHeight)
                x += keyWidth + keyGapX
            }
        }
    }

    private fun computeResizeBounds(totalWidth: Float, totalHeight: Float) {
        val inset = 4f * density
        val maxW = (totalWidth - inset * 2) * widthScale
        val frameLeft = (totalWidth - maxW) / 2f
        val frameRight = frameLeft + maxW
        val bottomPad = bottomOffsetDp * density
        val frameBottom = (totalHeight - bottomPad - inset).coerceAtLeast(inset + 80f * density)
        borderRect.set(frameLeft, inset, frameRight, frameBottom)

        val handleW = 46f * density
        val handleH = 5f * density
        val cx = borderRect.centerX()
        val cy = borderRect.centerY()
        topHandleRect.set(cx - handleW / 2f, borderRect.top + 8f * density, cx + handleW / 2f, borderRect.top + 8f * density + handleH)
        bottomHandleRect.set(cx - handleW / 2f, borderRect.bottom - 13f * density, cx + handleW / 2f, borderRect.bottom - 13f * density + handleH)
        leftHandleRect.set(borderRect.left + 8f * density, cy - handleW / 2f, borderRect.left + 8f * density + handleH, cy + handleW / 2f)
        rightHandleRect.set(borderRect.right - 13f * density, cy - handleW / 2f, borderRect.right - 8f * density, cy + handleW / 2f)

        val btnW = 104f * density
        val btnH = 40f * density
        val iconR = 19f * density
        val gap = 12f * density

        centerIconRect.set(cx - iconR, cy - iconR, cx + iconR, cy + iconR)
        resetBtnRect.set(centerIconRect.left - gap - btnW, cy - btnH / 2f, centerIconRect.left - gap, cy + btnH / 2f)
        doneBtnRect.set(centerIconRect.right + gap, cy - btnH / 2f, centerIconRect.right + gap + btnW, cy + btnH / 2f)
    }

    private fun isKeyPressed(key: KeySpec): Boolean {
        for (i in 0 until activePointers.size()) {
            if (activePointers.valueAt(i) === key) return true
        }
        return false
    }

    private fun isEffectiveShiftActive(): Boolean = shiftState != ShiftState.OFF || shiftPointers.isNotEmpty()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(colorBg)

        val isDarkMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bmp = wallpaperBitmap
        if (bmp != null && !bmp.isRecycled) {
            canvas.save()
            canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawBitmap(bmp, wallpaperMatrix, bitmapPaint)
            val dimAlpha = ((wallpaperDim / 100f) * 255).toInt().coerceIn(0, 220)
            bgPaint.color = if (isDarkMode) Color.argb(dimAlpha, 0, 0, 0) else Color.argb(dimAlpha, 255, 255, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            canvas.restore()
        }

        val activeKeyColor = if (hasDynamicPalette) dynKeyColor else colorKey
        val activeSpecialColor = if (hasDynamicPalette) dynSpecialColor else colorSpecial
        val activePressedColor = if (hasDynamicPalette) dynPressedColor else colorPressed
        val activeShiftColor = if (hasDynamicPalette) dynActiveColor else colorActive

        if (tlBarActive) {
            drawTranslateBar(canvas, activeSpecialColor, activeShiftColor)
        } else {
            drawTopBar(canvas, activeSpecialColor, activeShiftColor)
        }

        if (tlBarActive && tlSelectingLang) {
            drawTranslateLangPicker(canvas, activeKeyColor, activeSpecialColor, activeShiftColor)
        } else {
            when (mode) {
                KeyboardMode.CLIPBOARD -> drawClipboardPanel(canvas, activeKeyColor, activeSpecialColor)
                KeyboardMode.EMOJI -> drawEmojiPanel(canvas, activeSpecialColor, activePressedColor)
                KeyboardMode.EDIT -> drawEditPanel(canvas, activeKeyColor, activeSpecialColor, activePressedColor)
                KeyboardMode.MENU -> drawMenuPanel(canvas, activeKeyColor, activeSpecialColor, activeShiftColor)
                KeyboardMode.LANG_MENU -> drawLangMenuPanel(canvas, activeKeyColor, activeSpecialColor, activeShiftColor)
                else -> drawKeyboardKeys(canvas, activeKeyColor, activeSpecialColor, activePressedColor, activeShiftColor)
            }
        }

        if (popupKey != null && popupVariants.isNotEmpty()) {
            drawLongPressPopup(canvas, activeSpecialColor, activeShiftColor)
        } else if (keyPreviewEnabled && previewKey != null && mode != KeyboardMode.EMOJI) {
            drawKeyPreviewBubble(canvas, activeSpecialColor)
        }

        if (isResizeMode || resizeAnimProgress > 0.01f) {
            drawResizeOverlay(canvas, activeSpecialColor)
        }
    }

    private fun drawKeyboardKeys(
        canvas: Canvas,
        activeKeyColor: Int,
        activeSpecialColor: Int,
        activePressedColor: Int,
        activeShiftColor: Int
    ) {
        val shiftActive = isEffectiveShiftActive() && mode == KeyboardMode.ALPHA

        for (row in currentRows()) {
            for (key in row) {
                val isShiftKeyActive = key.action == KeyAction.SHIFT && shiftActive
                val isModifierActive = (key.action == KeyAction.CTRL && ctrlActive) ||
                    (key.action == KeyAction.ALT && altActive)
                val isEnterKey = key.action == KeyAction.ENTER
                val isPressed = isKeyPressed(key)

                bgPaint.color = when {
                    isPressed -> activePressedColor
                    isShiftKeyActive || isModifierActive -> activeShiftColor
                    isEnterKey -> activeShiftColor
                    key.isSpecial -> activeSpecialColor
                    else -> activeKeyColor
                }

                canvas.drawRoundRect(key.bounds, cornerRadiusPx, cornerRadiusPx, bgPaint)

                val hint = key.hint
                if (hint != null && mode == KeyboardMode.ALPHA) {
                    hintPaint.color = colorHint
                    canvas.drawText(
                        hint,
                        key.bounds.right - 7f * density,
                        key.bounds.top + 14f * density,
                        hintPaint
                    )
                }

                val iconColor = if (isShiftKeyActive || isEnterKey) colorActiveText else colorText
                when (key.action) {
                    KeyAction.SHIFT -> KeyboardIcons.drawShift(
                        canvas, key.bounds.centerX(), key.bounds.centerY(), density,
                        iconColor, filled = shiftActive, capsLock = shiftState == ShiftState.CAPS_LOCK
                    )
                    KeyAction.BACKSPACE -> KeyboardIcons.drawBackspace(
                        canvas, key.bounds.centerX(), key.bounds.centerY(), density, colorText
                    )
                    KeyAction.ENTER -> {
                        val effectiveAction = if (isEffectiveShiftActive()) {
                            android.view.inputmethod.EditorInfo.IME_ACTION_NONE
                        } else currentImeAction
                        KeyboardIcons.drawEnterAction(
                            canvas, key.bounds.centerX(), key.bounds.centerY(), density, colorActiveText, effectiveAction
                        )
                    }
                    KeyAction.MODE_EMOJI -> KeyboardIcons.drawEmojiFace(
                        canvas, key.bounds.centerX(), key.bounds.centerY(), density * 1.1f, colorText
                    )
                    else -> {
                        val displayLabel = when {
                            key.action == KeyAction.SPACE && spaceGlideActive -> "◀  Cursor  ▶"
                            key.action == KeyAction.SPACE -> currentLang.spaceLabel
                            key.action == KeyAction.TEXT && shiftActive && key.label.length == 1 -> key.label.uppercase()
                            else -> key.label
                        }
                        textPaint.textSize = when {
                            key.action == KeyAction.SPACE -> spaceTextSizePx * fontScale
                            displayLabel.length > 1 -> secondaryTextSizePx * fontScale
                            else -> primaryTextSizePx * fontScale
                        }
                        textPaint.color = if (isShiftKeyActive || isModifierActive) colorActiveText else colorText
                        val fm = textPaint.fontMetrics
                        val baseline = -(fm.ascent + fm.descent) / 2f
                        canvas.drawText(displayLabel, key.bounds.centerX(), key.bounds.centerY() + baseline, textPaint)
                    }
                }
            }
        }
    }

    private fun drawKeyPreviewBubble(canvas: Canvas, panelColor: Int) {
        val k = previewKey ?: return
        if (k.isSpecial || k.action == KeyAction.SPACE) return
        val w = maxOf(k.bounds.width() * 1.15f, 40f * density)
        val h = 44f * density
        val left = (k.bounds.centerX() - w / 2f).coerceIn(2f * density, width - w - 2f * density)
        val top = (k.bounds.top - h - 4f * density).coerceAtLeast(2f * density)
        previewBubbleRect.set(left, top, left + w, top + h)

        bgPaint.color = panelColor
        canvas.drawRoundRect(previewBubbleRect, cornerRadiusPx, cornerRadiusPx, bgPaint)

        val label = if (isEffectiveShiftActive() && mode == KeyboardMode.ALPHA && k.label.length == 1) {
            k.label.uppercase()
        } else k.label
        textPaint.color = colorText
        textPaint.textSize = 24f * scaledDensity * fontScale
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        canvas.drawText(label, previewBubbleRect.centerX(), previewBubbleRect.centerY() + baseline, textPaint)
    }

    private fun drawLongPressPopup(canvas: Canvas, panelColor: Int, activeColor: Int) {
        val accent = if (hasDynamicPalette) dynAccentColor else colorResizeAccent
        bgPaint.color = panelColor
        canvas.drawRoundRect(popupRect, cornerRadiusPx, cornerRadiusPx, bgPaint)
        strokePaint.color = accent
        strokePaint.strokeWidth = 1.5f * density
        canvas.drawRoundRect(popupRect, cornerRadiusPx, cornerRadiusPx, strokePaint)
        strokePaint.strokeWidth = borderStrokePx

        textPaint.textSize = primaryTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        for (i in popupVariants.indices) {
            if (i >= popupItemRects.size) break
            val r = popupItemRects[i]
            val selected = i == popupSelectedIndex
            if (selected) {
                bgPaint.color = activeColor
                canvas.drawRoundRect(r, cornerRadiusPx * 0.8f, cornerRadiusPx * 0.8f, bgPaint)
            }
            textPaint.color = if (selected) colorActiveText else colorText
            canvas.drawText(popupVariants[i], r.centerX(), r.centerY() + baseline, textPaint)
        }
    }

    private fun drawTopBar(canvas: Canvas, specialColor: Int, activeColor: Int) {
        val btnR = 8f * density
        // Clean top bar: left Menu Grid trigger + user-pinned items only
        bgPaint.color = if (mode == KeyboardMode.MENU) activeColor else specialColor
        canvas.drawRoundRect(menuBtnRect, btnR, btnR, bgPaint)
        drawMenuGridIcon(canvas, menuBtnRect.centerX(), menuBtnRect.centerY(), if (mode == KeyboardMode.MENU) colorActiveText else colorText)

        wordSuggestionRects.clear()
        if (wordSuggestions.isNotEmpty() && !tlBarActive) {
            val gap = 5f * density
            val left = menuBtnRect.right + gap
            val right = width - 8f * density
            val slotW = ((right - left - gap * (wordSuggestions.size - 1)) / wordSuggestions.size).coerceAtLeast(42f * density)
            textPaint.textSize = barTextSizePx
            val fm = textPaint.fontMetrics
            val baseline = -(fm.ascent + fm.descent) / 2f
            for (i in wordSuggestions.indices) {
                val rect = RectF(left + i * (slotW + gap), menuBtnRect.top, left + i * (slotW + gap) + slotW, menuBtnRect.bottom)
                wordSuggestionRects.add(rect)
                bgPaint.color = specialColor
                canvas.drawRoundRect(rect, 7f * density, 7f * density, bgPaint)
                textPaint.color = colorText
                val suggestion = wordSuggestions[i]
                val maxTextWidth = (rect.width() - 16f * density).coerceAtLeast(1f)
                val visibleChars = textPaint.breakText(suggestion, true, maxTextWidth, null)
                val label = if (visibleChars < suggestion.length && visibleChars > 1) {
                    suggestion.take(visibleChars - 1) + "…"
                } else suggestion.take(visibleChars.coerceAtLeast(1))
                canvas.drawText(label, rect.centerX(), rect.centerY() + baseline, textPaint)
            }
            pinnedSlotRects.clear()
            return
        }

        pinnedSlotRects.clear()
        val gap = 8f * density
        val slotW = menuBtnRect.width()
        var x = menuBtnRect.right + gap
        for (id in pinnedTopBarIds) {
            if (x + slotW > width - 8f * density) break
            val rect = RectF(x, menuBtnRect.top, x + slotW, menuBtnRect.bottom)
            pinnedSlotRects.add(rect)
            bgPaint.color = specialColor
            canvas.drawRoundRect(rect, btnR, btnR, bgPaint)
            KeyboardIcons.drawMenuTileIcon(canvas, id, rect.centerX(), rect.centerY(), density * 0.85f, colorText)
            x += slotW + gap
        }
    }

    private fun drawMenuGridIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        bgPaint.color = color
        val s = 4.2f * density
        val g = 2.2f * density
        canvas.drawRoundRect(cx - s - g / 2f, cy - s - g / 2f, cx - g / 2f, cy - g / 2f, 1.2f * density, 1.2f * density, bgPaint)
        canvas.drawRoundRect(cx + g / 2f, cy - s - g / 2f, cx + s + g / 2f, cy - g / 2f, 1.2f * density, 1.2f * density, bgPaint)
        canvas.drawRoundRect(cx - s - g / 2f, cy + g / 2f, cx - g / 2f, cy + s + g / 2f, 1.2f * density, 1.2f * density, bgPaint)
        canvas.drawRoundRect(cx + g / 2f, cy + g / 2f, cx + s + g / 2f, cy + s + g / 2f, 1.2f * density, 1.2f * density, bgPaint)
    }

    private fun drawTranslateBar(canvas: Canvas, specialColor: Int, activeColor: Int) {
        val btnR = 8f * density
        textPaint.textSize = barTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        bgPaint.color = specialColor
        canvas.drawRoundRect(tlCloseRect, btnR, btnR, bgPaint)
        textPaint.color = colorText
        canvas.drawText("←", tlCloseRect.centerX(), tlCloseRect.centerY() + baseline, textPaint)

        bgPaint.color = if (tlSelectingLang) activeColor else specialColor
        canvas.drawRoundRect(tlLangBtnRect, btnR, btnR, bgPaint)
        textPaint.color = if (tlSelectingLang) colorActiveText else colorText
        canvas.drawText("Auto → ${tlTargetLang.displayName.take(6)} ▾", tlLangBtnRect.centerX(), tlLangBtnRect.centerY() + baseline, textPaint)

        // Live preview text in middle
        val midLeft = tlLangBtnRect.right + 6f * density
        val midRight = tlActionBtnRect.left - 6f * density
        val preview = when {
            translationLoading -> "Translating…"
            translationStatusText.isNotEmpty() -> translationStatusText
            else -> "Translate current chat text"
        }
        textPaint.color = if (translationStatusText.isNotEmpty()) colorText else colorHint
        val maxPreviewWidth = (midRight - midLeft - 8f * density).coerceAtLeast(1f)
        val visibleChars = textPaint.breakText(preview, true, maxPreviewWidth, null)
        val previewLabel = if (visibleChars < preview.length && visibleChars > 1) {
            preview.take(visibleChars - 1) + "…"
        } else preview.take(visibleChars.coerceAtLeast(1))
        canvas.drawText(previewLabel, (midLeft + midRight) / 2f, tlLangBtnRect.centerY() + baseline, textPaint)

        bgPaint.color = if (translationLoading) specialColor else activeColor
        canvas.drawRoundRect(tlActionBtnRect, btnR, btnR, bgPaint)
        textPaint.color = colorActiveText
        canvas.drawText(if (translationLoading) "…" else "Translate", tlActionBtnRect.centerX(), tlActionBtnRect.centerY() + baseline, textPaint)
    }

    private fun drawTranslateLangPicker(canvas: Canvas, keyColor: Int, specialColor: Int, activeColor: Int) {
        textPaint.textSize = barTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        for (i in tlLangList.indices) {
            if (i >= tlLangGridRects.size) break
            val lang = tlLangList[i]
            val r = tlLangGridRects[i]
            val selected = lang == tlTargetLang
            bgPaint.color = if (selected) activeColor else keyColor
            canvas.drawRoundRect(r, cornerRadiusPx, cornerRadiusPx, bgPaint)
            textPaint.color = if (selected) colorActiveText else colorText
            canvas.drawText(lang.displayName, r.centerX(), r.centerY() + baseline, textPaint)
        }
    }

    private fun drawEmojiPanel(canvas: Canvas, specialColor: Int, pressedColor: Int) {
        val activeColor = if (hasDynamicPalette) dynActiveColor else colorActive

        // Scrollable emoji grid on TOP
        val cols = emojiCols.coerceAtLeast(1)
        val cellSize = emojiAreaRect.width() / cols
        emojiPaint.textSize = (cellSize * 0.58f).coerceIn(18f * scaledDensity, 28f * scaledDensity)
        emojiPaint.color = colorText
        val fm = emojiPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        canvas.save()
        canvas.clipRect(emojiAreaRect)
        if (currentEmojiList.isEmpty()) {
            textPaint.color = colorHint
            textPaint.textSize = barTextSizePx
            canvas.drawText("No emojis", emojiAreaRect.centerX(), emojiAreaRect.centerY(), textPaint)
        } else {
            for (i in currentEmojiList.indices) {
                val col = i % cols
                val row = i / cols
                val cy = emojiAreaRect.top + row * cellSize + cellSize / 2f - emojiScrollY
                if (cy + cellSize < emojiAreaRect.top || cy - cellSize > emojiAreaRect.bottom) continue
                val cx = emojiAreaRect.left + col * cellSize + cellSize / 2f
                if (i == emojiPressedIndex) {
                    bgPaint.color = pressedColor
                    canvas.drawRoundRect(
                        cx - cellSize * 0.42f, cy - cellSize * 0.42f,
                        cx + cellSize * 0.42f, cy + cellSize * 0.42f,
                        8f * density, 8f * density, bgPaint
                    )
                }
                canvas.drawText(currentEmojiList[i], cx, cy + baseline, emojiPaint)
            }
        }
        canvas.restore()

        // Category SVG tabs at BOTTOM (right above ABC / Delete footer)
        val tabRadius = 10f * density
        bgPaint.color = specialColor
        canvas.drawRoundRect(emojiCategoryBarRect, tabRadius, tabRadius, bgPaint)

        for (i in emojiCategories.indices) {
            val tabRect = emojiTabRects[i]
            val cat = emojiCategories[i]
            val isSelected = cat == currentEmojiCategory
            if (isSelected) {
                bgPaint.color = activeColor
                canvas.drawRoundRect(
                    tabRect.left + 2f * density, tabRect.top + 2f * density,
                    tabRect.right - 2f * density, tabRect.bottom - 2f * density,
                    tabRadius * 0.85f, tabRadius * 0.85f, bgPaint
                )
            }
            val iconColor = if (isSelected) colorActiveText else colorText
            KeyboardIcons.drawEmojiCategoryIcon(canvas, cat, tabRect.centerX(), tabRect.centerY(), density, iconColor)
        }

        // Bottom footer: ABC | Category Name | Backspace
        val btnR = cornerRadiusPx
        textPaint.textSize = barTextSizePx
        val bfm = textPaint.fontMetrics
        val bbase = -(bfm.ascent + bfm.descent) / 2f

        bgPaint.color = if (emojiPressedFooterBtn == 1) pressedColor else specialColor
        textPaint.color = colorText
        canvas.drawRoundRect(emojiBackRect, btnR, btnR, bgPaint)
        canvas.drawText("ABC", emojiBackRect.centerX(), emojiBackRect.centerY() + bbase, textPaint)

        textPaint.color = colorHint
        canvas.drawText("${currentEmojiCategory.label} (${currentEmojiList.size})", width / 2f, emojiBackRect.centerY() + bbase, textPaint)

        bgPaint.color = if (emojiPressedFooterBtn == 2) pressedColor else specialColor
        canvas.drawRoundRect(emojiDelRect, btnR, btnR, bgPaint)
        KeyboardIcons.drawBackspace(canvas, emojiDelRect.centerX(), emojiDelRect.centerY(), density, colorText)
    }

    private fun drawClipboardPanel(canvas: Canvas, keyColor: Int, specialColor: Int) {
        textPaint.textSize = barTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        textPaint.color = colorHint
        canvas.drawText("Tap to paste · ☆ to pin", width / 2f, topPaddingPx + 14f * density, textPaint)

        if (clipboardHistory.isEmpty()) {
            textPaint.color = colorHint
            canvas.drawText("Clipboard is empty", width / 2f, height / 2f, textPaint)
        } else {
            for (i in clipboardHistory.indices) {
                if (i >= clipboardItemRects.size) break
                val rect = clipboardItemRects[i]
                bgPaint.color = keyColor
                canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, bgPaint)
                val raw = clipboardHistory[i].replace("\n", " ")
                val preview = if (raw.length > 16) raw.take(16) + "…" else raw
                textPaint.color = colorText
                canvas.drawText(preview, rect.left + 10f * density, rect.centerY() + baseline, textPaint)
                textPaint.textSize = (barTextSizePx * 0.9f).coerceAtLeast(12f * density)
                canvas.drawText(if (clipboardHistory[i] in clipboardPinned) "★" else "☆",
                    clipboardPinRects[i].centerX(), clipboardPinRects[i].centerY() + baseline, textPaint)
                textPaint.textSize = barTextSizePx
            }
        }

        val btnR = cornerRadiusPx
        bgPaint.color = specialColor
        textPaint.color = colorText
        canvas.drawRoundRect(clipboardBackRect, btnR, btnR, bgPaint)
        canvas.drawText("ABC", clipboardBackRect.centerX(), clipboardBackRect.centerY() + baseline, textPaint)

        canvas.drawRoundRect(clipboardClearRect, btnR, btnR, bgPaint)
        canvas.drawText("Clear", clipboardClearRect.centerX(), clipboardClearRect.centerY() + baseline, textPaint)
    }

    private fun drawEditPanel(canvas: Canvas, keyColor: Int, specialColor: Int, pressedColor: Int) {
        textPaint.textSize = barTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        // Circular D-pad
        bgPaint.color = specialColor
        canvas.drawOval(editDpadBgRect, bgPaint)
        bgPaint.color = if (pressedEditId == 5) pressedColor else keyColor
        canvas.drawOval(editCenterRect, bgPaint)
        textPaint.color = colorText
        canvas.drawText("SELECT", editCenterRect.centerX(), editCenterRect.centerY() + baseline, textPaint)

        textPaint.textSize = 15f * scaledDensity
        val afm = textPaint.fontMetrics
        val abase = -(afm.ascent + afm.descent) / 2f
        canvas.drawText("▲", editUpRect.centerX(), editUpRect.centerY() + abase, textPaint)
        canvas.drawText("▼", editDownRect.centerX(), editDownRect.centerY() + abase, textPaint)
        canvas.drawText("◀", editLeftRect.centerX(), editLeftRect.centerY() + abase, textPaint)
        canvas.drawText("▶", editRightRect.centerX(), editRightRect.centerY() + abase, textPaint)

        // Side action buttons
        textPaint.textSize = barTextSizePx
        fun drawSideBtn(r: RectF, label: String, id: Int) {
            bgPaint.color = if (pressedEditId == id) pressedColor else keyColor
            canvas.drawRoundRect(r, cornerRadiusPx, cornerRadiusPx, bgPaint)
            textPaint.color = colorText
            canvas.drawText(label, r.centerX(), r.centerY() + baseline, textPaint)
        }
        drawSideBtn(editSelectAllRect, "Select All", 6)
        drawSideBtn(editCopyRect, "Copy", 7)
        drawSideBtn(editPasteRect, "Paste", 8)
        drawSideBtn(editDelRect, "Delete", 9)

        bgPaint.color = specialColor
        textPaint.color = colorText
        canvas.drawRoundRect(editBackRect, cornerRadiusPx, cornerRadiusPx, bgPaint)
        canvas.drawText("ABC", editBackRect.centerX(), editBackRect.centerY() + baseline, textPaint)
    }

    private fun drawMenuPanel(canvas: Canvas, keyColor: Int, specialColor: Int, activeColor: Int) {
        val labelPaint = Paint(textPaint).apply {
            textAlign = Paint.Align.LEFT
            textSize = 13.5f * scaledDensity
        }
        val chevronPaint = Paint(textPaint).apply {
            textAlign = Paint.Align.RIGHT
            textSize = 16f * scaledDensity
        }
        val labelFm = labelPaint.fontMetrics
        val labelBase = -(labelFm.ascent + labelFm.descent) / 2f
        val chevFm = chevronPaint.fontMetrics
        val chevBase = -(chevFm.ascent + chevFm.descent) / 2f
        val subPanelIds = setOf("clipboard", "edit", "numpad", "lang", "fn")

        if (menuEditAnim > 0.01f) {
            val prevAlpha = textPaint.alpha
            textPaint.alpha = (menuEditAnim * 255f).toInt().coerceIn(0, 255)
            textPaint.color = colorText
            textPaint.textSize = 12f * scaledDensity
            canvas.drawText("Tap item to pin / unpin", width / 2f, menuFrameRect.top - 7f * density, textPaint)
            textPaint.alpha = prevAlpha

            strokePaint.color = if (hasDynamicPalette) dynAccentColor else colorResizeAccent
            strokePaint.alpha = (menuEditAnim * 255f).toInt().coerceIn(0, 255)
            strokePaint.strokeWidth = 1.6f * density
            canvas.drawRoundRect(menuFrameRect, 18f * density, 18f * density, strokePaint)
            strokePaint.alpha = 255
        }

        canvas.save()
        canvas.clipRect(menuFrameRect.left - 4f * density, menuFrameRect.top - 4f * density, menuFrameRect.right + 4f * density, menuFrameRect.bottom + 4f * density)
        canvas.translate(menuSlideOffsetX, 0f)
        for (i in menuTiles.indices) {
            val tile = menuTiles[i]
            val pillR = tile.rect.height() / 2f
            bgPaint.color = when {
                i == pressedMenuIndex -> colorPressed
                tile.active -> activeColor
                else -> keyColor
            }
            canvas.drawRoundRect(tile.rect, pillR, pillR, bgPaint)
            val contentColor = if (tile.active) colorActiveText else colorText
            val iconX = tile.rect.left + 22f * density
            val cy = tile.rect.centerY()
            KeyboardIcons.drawMenuTileIcon(canvas, tile.id, iconX, cy, density * 0.85f, contentColor)
            labelPaint.color = contentColor
            canvas.drawText(tile.label, tile.rect.left + 44f * density, cy + labelBase, labelPaint)
            val isPinned = isMenuEditMode && pinnedTopBarIds.contains(tile.id)
            if (isPinned) {
                strokePaint.color = activeColor
                strokePaint.strokeWidth = 2f * density
                canvas.drawRoundRect(tile.rect, pillR, pillR, strokePaint)
            }
            if (tile.id in subPanelIds || isPinned) {
                chevronPaint.color = if (isPinned) activeColor else contentColor
                canvas.drawText(if (isPinned) "✓" else "›", tile.rect.right - 16f * density, cy + chevBase, chevronPaint)
            }
        }
        canvas.restore()

        val btnR = menuBackRect.height() / 2f
        bgPaint.color = specialColor
        textPaint.color = colorText
        textPaint.textSize = barTextSizePx
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f
        canvas.drawRoundRect(menuBackRect, btnR, btnR, bgPaint)
        canvas.drawText("✕", menuBackRect.centerX(), menuBackRect.centerY() + baseline, textPaint)

        // Page indicator dots
        if (menuPageCount > 1) {
            val dotY = menuBackRect.centerY()
            val spacing = 14f * density
            val startX = width / 2f - spacing * (menuPageCount - 1) / 2f
            for (p in 0 until menuPageCount) {
                bgPaint.color = if (p == menuPage) colorText else colorHint
                canvas.drawCircle(startX + p * spacing, dotY, 3.6f * density, bgPaint)
            }
        }

        // Outlined Edit (pencil) / Done (checkmark) pill button
        if (isMenuEditMode) {
            bgPaint.color = activeColor
            canvas.drawRoundRect(menuEditBtnRect, btnR, btnR, bgPaint)
            textPaint.color = colorActiveText
            canvas.drawText("✓", menuEditBtnRect.centerX(), menuEditBtnRect.centerY() + baseline, textPaint)
        } else {
            strokePaint.color = colorHint
            strokePaint.strokeWidth = 1.4f * density
            canvas.drawRoundRect(menuEditBtnRect, btnR, btnR, strokePaint)
            textPaint.color = colorText
            canvas.drawText("✎", menuEditBtnRect.centerX(), menuEditBtnRect.centerY() + baseline, textPaint)
        }
    }

    private fun drawLangMenuPanel(canvas: Canvas, keyColor: Int, specialColor: Int, activeColor: Int) {
        val langs = LanguageLayouts.KeyboardLang.values()
        textPaint.textSize = 14f * scaledDensity
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        for (i in langs.indices) {
            if (i >= langMenuRects.size) break
            val lang = langs[i]
            val r = langMenuRects[i]
            val selected = lang == currentLang
            bgPaint.color = if (selected) activeColor else keyColor
            canvas.drawRoundRect(r, cornerRadiusPx, cornerRadiusPx, bgPaint)
            textPaint.color = if (selected) colorActiveText else colorText
            val label = if (selected) "✓  ${lang.displayName}" else lang.displayName
            canvas.drawText(label, r.centerX(), r.centerY() + baseline, textPaint)
        }

        bgPaint.color = specialColor
        textPaint.color = colorText
        textPaint.textSize = barTextSizePx
        val bfm = textPaint.fontMetrics
        val bbase = -(bfm.ascent + bfm.descent) / 2f
        canvas.drawRoundRect(langMenuBackRect, cornerRadiusPx, cornerRadiusPx, bgPaint)
        canvas.drawText("ABC", langMenuBackRect.centerX(), langMenuBackRect.centerY() + bbase, textPaint)

        canvas.drawRoundRect(langMenuSystemRect, cornerRadiusPx, cornerRadiusPx, bgPaint)
        canvas.drawText("System IME", langMenuSystemRect.centerX(), langMenuSystemRect.centerY() + bbase, textPaint)
    }

    private fun drawResizeOverlay(canvas: Canvas, btnBgColor: Int) {
        val alphaFactor = resizeAnimProgress.coerceIn(0f, 1f)
        val alphaInt = (alphaFactor * 255).toInt()
        val accent = if (hasDynamicPalette) dynAccentColor else colorResizeAccent
        val pressedColor = if (hasDynamicPalette) dynPressedColor else colorPressed

        bgPaint.color = Color.argb(
            (Color.alpha(colorResizeOverlay) * alphaFactor).toInt(),
            Color.red(colorResizeOverlay), Color.green(colorResizeOverlay), Color.blue(colorResizeOverlay)
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        strokePaint.color = accent
        strokePaint.alpha = alphaInt
        canvas.drawRoundRect(borderRect, borderCornerPx, borderCornerPx, strokePaint)
        strokePaint.alpha = 255

        bgPaint.color = accent
        bgPaint.alpha = alphaInt
        val handleR = topHandleRect.height() / 2f
        canvas.drawRoundRect(topHandleRect, handleR, handleR, bgPaint)
        canvas.drawRoundRect(bottomHandleRect, handleR, handleR, bgPaint)
        canvas.drawRoundRect(leftHandleRect, handleR, handleR, bgPaint)
        canvas.drawRoundRect(rightHandleRect, handleR, handleR, bgPaint)

        textPaint.color = colorText
        textPaint.alpha = alphaInt
        textPaint.textSize = 12f * scaledDensity
        canvas.drawText("${(widthScale * 100f).toInt()}% × ${(heightScale * 100f).toInt()}%", centerIconRect.centerX(), centerIconRect.top - 10f * density, textPaint)

        val scale = 0.85f + 0.15f * alphaFactor
        canvas.save()
        canvas.scale(scale, scale, borderRect.centerX(), borderRect.centerY())

        bgPaint.color = if (dragTarget == DragTarget.CENTER_HANDLE) pressedColor else colorBg
        bgPaint.alpha = alphaInt
        canvas.drawOval(centerIconRect, bgPaint)
        textPaint.color = colorText
        textPaint.alpha = alphaInt
        textPaint.textSize = 18f * scaledDensity
        val iconFm = textPaint.fontMetrics
        canvas.drawText("✥", centerIconRect.centerX(), centerIconRect.centerY() - (iconFm.ascent + iconFm.descent) / 2f, textPaint)

        val baseBtnBg = if (hasDynamicPalette) btnBgColor else colorResizeBtnBg
        val btnR = resetBtnRect.height() / 2f
        textPaint.color = colorResizeBtnText
        textPaint.alpha = alphaInt
        textPaint.textSize = 14f * scaledDensity
        val btnFm = textPaint.fontMetrics
        val btnBaseline = -(btnFm.ascent + btnFm.descent) / 2f

        bgPaint.color = if (resizePressedBtn == 1) pressedColor else baseBtnBg
        bgPaint.alpha = alphaInt
        canvas.drawRoundRect(resetBtnRect, btnR, btnR, bgPaint)
        canvas.drawText("↻  Reset", resetBtnRect.centerX(), resetBtnRect.centerY() + btnBaseline, textPaint)

        bgPaint.color = if (resizePressedBtn == 2) pressedColor else baseBtnBg
        bgPaint.alpha = alphaInt
        canvas.drawRoundRect(doneBtnRect, btnR, btnR, bgPaint)
        canvas.drawText("✓  Selesai", doneBtnRect.centerX(), doneBtnRect.centerY() + btnBaseline, textPaint)

        canvas.restore()
        bgPaint.alpha = 255
        textPaint.alpha = 255
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isResizeMode) return handleResizeTouch(event)

        val action = event.actionMasked
        val index = event.actionIndex

        when (action) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(index)
                val y = event.getY(index)

                if (action == MotionEvent.ACTION_DOWN && y <= topBarHeightPx + 4f * density) {
                    if (tlBarActive) return handleTranslateBarTap(x, y)
                    for (i in wordSuggestionRects.indices) {
                        if (i < wordSuggestions.size && wordSuggestionRects[i].contains(x, y)) {
                            listener?.onReplaceWord(suggestedWord, wordSuggestions[i])
                            setWordSuggestions("", emptyList())
                            return true
                        }
                    }
                    if (!menuBtnRect.contains(x, y)) {
                        for (i in pinnedSlotRects.indices) {
                            if (i < pinnedTopBarIds.size && pinnedSlotRects[i].contains(x, y)) {
                                executeMenuAction(pinnedTopBarIds[i])
                                invalidate()
                                return true
                            }
                        }
                        return true
                    }
                    return handleTopBarTap(x, y)
                }

                if (action == MotionEvent.ACTION_DOWN && tlBarActive && tlSelectingLang) {
                    return handleTranslateLangTap(x, y)
                }

                if (action == MotionEvent.ACTION_DOWN && mode == KeyboardMode.EMOJI) {
                    return handleEmojiDown(event, index, x, y)
                }

                if (action == MotionEvent.ACTION_DOWN && mode == KeyboardMode.CLIPBOARD) {
                    return handleClipboardDown(x, y)
                }

                if (action == MotionEvent.ACTION_DOWN && mode == KeyboardMode.EDIT) {
                    return handleEditDown(x, y)
                }

                if (action == MotionEvent.ACTION_DOWN && mode == KeyboardMode.MENU) {
                    return handleMenuDown(x, y)
                }

                if (action == MotionEvent.ACTION_DOWN && mode == KeyboardMode.LANG_MENU) {
                    return handleLangMenuDown(x, y)
                }

                val pointerId = event.getPointerId(index)
                val key = findKeyAt(x, y)
                if (key != null) {
                    soundFeedback.playKeyFeedback(this, key.isSpecial)
                    activePointers.put(pointerId, key)
                    longPressTriggeredPointers.put(pointerId, false)
                    previewKey = key

                    if (key.action == KeyAction.SHIFT) {
                        shiftPointers.add(pointerId)
                        toggleShiftOrCapsLock()
                    } else if (key.action == KeyAction.SPACE) {
                        spaceGlidePointerId = pointerId
                        spaceGlideStartX = x
                        spaceGlideStartY = y
                        spaceGlideLastX = x
                        spaceGlideActive = false
                    } else if (key.action == KeyAction.ENTER) {
                        val enterVariants = listOf("↵", "➤")
                        scheduleLongPress(pointerId, key, enterVariants)
                    } else if (key.repeatable) {
                        if (key.action == KeyAction.BACKSPACE && mode == KeyboardMode.ALPHA && !tlBarActive) {
                            backspaceGesturePointerId = pointerId
                            backspaceDownX = x
                            backspaceDownY = y
                            backspaceGestureTriggered = false
                        }
                        handleKeyPress(key)
                        startKeyRepeat(pointerId, key)
                    } else {
                        if (swipeTypingEnabled && currentLang != LanguageLayouts.KeyboardLang.JA && swipePointerId == MotionEvent.INVALID_POINTER_ID && mode == KeyboardMode.ALPHA && key.action == KeyAction.TEXT &&
                            key.output?.singleOrNull()?.let(::isLatinSwipeKey) == true
                        ) {
                            swipePointerId = pointerId
                            swipeLastX = x
                            swipeLastY = y
                            swipeLastOutput = key.output!!.let {
                                if (isEffectiveShiftActive()) it.uppercase(Locale.forLanguageTag(currentLang.code)) else it
                            }
                            swipeText = StringBuilder(swipeLastOutput)
                            swipeActive = false
                        }
                        val variants = KeyPopupData.getVariants(key.label, isEffectiveShiftActive() && mode == KeyboardMode.ALPHA)
                        handleKeyPress(key)
                        if (variants.isNotEmpty()) {
                            scheduleLongPress(pointerId, key, variants)
                        }
                    }
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == KeyboardMode.MENU && menuPageCount > 1) {
                    val dx = event.getX(0) - menuDragStartX
                    if (abs(dx) > 18f * density) {
                        menuIsSwiping = true
                        pressedMenuIndex = -1
                        menuSlideOffsetX = dx * 0.45f
                        invalidate()
                    }
                    return true
                }
                if (mode == KeyboardMode.EMOJI) {
                    if (emojiTouchInArea) {
                        velocityTracker?.addMovement(event)
                        val dy = emojiDragStartY - event.getY(0)
                        if (abs(dy) > 8f * density) {
                            emojiIsScrolling = true
                            emojiPressedIndex = -1
                            emojiScrollY = (emojiDragStartScroll + dy).coerceIn(0f, emojiMaxScrollY)
                            invalidate()
                        }
                    }
                    return true
                }

                if (popupPointerId != MotionEvent.INVALID_POINTER_ID && popupVariants.isNotEmpty()) {
                    val pIdx = event.findPointerIndex(popupPointerId)
                    if (pIdx >= 0) {
                        val px = event.getX(pIdx)
                        var bestIdx = popupSelectedIndex
                        var bestDist = Float.MAX_VALUE
                        for (i in popupItemRects.indices) {
                            val d = abs(px - popupItemRects[i].centerX())
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = i
                            }
                        }
                        if (bestIdx != popupSelectedIndex) {
                            popupSelectedIndex = bestIdx
                            invalidate()
                        }
                        return true
                    }
                }

                if (swipeTypingEnabled && swipePointerId != MotionEvent.INVALID_POINTER_ID && popupPointerId == MotionEvent.INVALID_POINTER_ID) {
                    val sIdx = event.findPointerIndex(swipePointerId)
                    if (sIdx >= 0) {
                        val x = event.getX(sIdx)
                        val y = event.getY(sIdx)
                        val dx = x - swipeLastX
                        val dy = y - swipeLastY
                        val steps = (sqrt(dx * dx + dy * dy) / (8f * density)).toInt().coerceAtLeast(1)
                        for (step in 1..steps) {
                            val progress = step.toFloat() / steps
                            if (appendSwipePoint(swipeLastX + dx * progress, swipeLastY + dy * progress)) {
                                cancelPendingLongPress(swipePointerId)
                            }
                        }
                        swipeLastX = x
                        swipeLastY = y
                    }
                }

                if (backspaceGesturePointerId != MotionEvent.INVALID_POINTER_ID && !backspaceGestureTriggered) {
                    val bIdx = event.findPointerIndex(backspaceGesturePointerId)
                    if (bIdx >= 0) {
                        val dx = event.getX(bIdx) - backspaceDownX
                        val dy = event.getY(bIdx) - backspaceDownY
                        if (dx < -24f * density && abs(dx) > abs(dy) * 1.3f) {
                            stopKeyRepeat()
                            cancelPendingLongPress(backspaceGesturePointerId)
                            listener?.onDeleteWord()
                            backspaceGestureTriggered = true
                            activePointers.remove(backspaceGesturePointerId)
                            invalidate()
                        }
                    }
                }

                if (spaceGlidePointerId != MotionEvent.INVALID_POINTER_ID) {
                    val sIdx = event.findPointerIndex(spaceGlidePointerId)
                    if (sIdx >= 0) {
                        val sx = event.getX(sIdx)
                        val sy = event.getY(sIdx)
                        val totalDx = abs(sx - spaceGlideStartX)
                        val totalDy = abs(sy - spaceGlideStartY)
                        if (spaceGlideEnabled && !spaceGlideActive && totalDx > 14f * density && totalDx > totalDy * 1.3f) {
                            spaceGlideActive = true
                            spaceGlideLastX = sx
                            parent?.requestDisallowInterceptTouchEvent(true)
                            invalidate()
                        }
                        if (spaceGlideActive) {
                            val dx = sx - spaceGlideLastX
                            val stepPx = 12f * density
                            if (abs(dx) >= stepPx) {
                                val steps = (dx / stepPx).toInt()
                                val keyCode = if (steps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                                repeat(abs(steps)) { listener?.onKeyEvent(keyCode) }
                                spaceGlideLastX += steps * stepPx
                            }
                        }
                    }
                }

                var changed = false
                for (i in 0 until event.pointerCount) {
                    val pointerId = event.getPointerId(i)
                    if (pointerId == spaceGlidePointerId || pointerId == popupPointerId || pointerId == swipePointerId) continue
                    val current = activePointers.get(pointerId) ?: continue
                    if (!current.bounds.contains(event.getX(i), event.getY(i))) {
                        if (repeatPointerId == pointerId) stopKeyRepeat()
                        cancelPendingLongPress(pointerId)
                        shiftPointers.remove(pointerId)
                        activePointers.remove(pointerId)
                        longPressTriggeredPointers.remove(pointerId)
                        if (previewKey === current) previewKey = null
                        changed = true
                    }
                }
                if (changed) invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP -> {
                if (mode == KeyboardMode.EMOJI && action == MotionEvent.ACTION_UP) {
                    return handleEmojiUp(event, index)
                }

                if (mode == KeyboardMode.EDIT && action == MotionEvent.ACTION_UP) {
                    pressedEditId = 0
                    if (editBackRect.contains(event.getX(index), event.getY(index))) {
                        mode = KeyboardMode.ALPHA
                    }
                    invalidate()
                    return true
                }

                if (mode == KeyboardMode.MENU && action == MotionEvent.ACTION_UP) {
                    return handleMenuUp(event.getX(index), event.getY(index))
                }

                val pointerId = event.getPointerId(index)
                previewKey = null

                if (pointerId == popupPointerId && popupVariants.isNotEmpty()) {
                    val chosen = popupVariants.getOrNull(popupSelectedIndex)
                    if (popupKey?.action == KeyAction.ENTER) {
                        if (chosen == "↵") {
                            listener?.onEnterAction(forceNewline = true)
                        } else {
                            listener?.onEnterAction(forceNewline = false)
                        }
                    } else if (chosen != null) {
                        listener?.onCommitReplace(1, chosen)
                    }
                    clearPopup()
                    clearSwipeState()
                    activePointers.remove(pointerId)
                    longPressTriggeredPointers.remove(pointerId)
                    invalidate()
                    return true
                }

                if (pointerId == swipePointerId) {
                    if (swipeActive && swipeText.isNotEmpty()) listener?.onText(swipeText.toString() + " ")
                    cancelPendingLongPress(pointerId)
                    shiftPointers.remove(pointerId)
                    clearSwipeState()
                    previewKey = null
                    activePointers.remove(pointerId)
                    longPressTriggeredPointers.remove(pointerId)
                    invalidate()
                    return true
                }

                if (pointerId == backspaceGesturePointerId) {
                    if (repeatPointerId == pointerId) stopKeyRepeat()
                    cancelPendingLongPress(pointerId)
                    activePointers.remove(pointerId)
                    longPressTriggeredPointers.remove(pointerId)
                    backspaceGesturePointerId = MotionEvent.INVALID_POINTER_ID
                    backspaceGestureTriggered = false
                    invalidate()
                    return true
                }

                // Normal Enter tap (popup was not triggered)
                val releasedKey = activePointers.get(pointerId)
                if (releasedKey?.action == KeyAction.ENTER && longPressTriggeredPointers.get(pointerId) != true) {
                    handleKeyPress(releasedKey)
                }

                if (pointerId == spaceGlidePointerId) {
                    if (!spaceGlideActive) {
                        romajiBuffer.clear()
                        listener?.onText(" ")
                    }
                    spaceGlidePointerId = MotionEvent.INVALID_POINTER_ID
                    spaceGlideActive = false
                    activePointers.remove(pointerId)
                    invalidate()
                    return true
                }

                if (repeatPointerId == pointerId) stopKeyRepeat()
                cancelPendingLongPress(pointerId)
                shiftPointers.remove(pointerId)
                activePointers.remove(pointerId)
                longPressTriggeredPointers.remove(pointerId)
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                stopKeyRepeat()
                cancelAllLongPresses()
                clearPopup()
                if (swipeActive && swipeText.isNotEmpty()) listener?.onText(swipeText.toString())
                clearSwipeState()
                backspaceGesturePointerId = MotionEvent.INVALID_POINTER_ID
                backspaceGestureTriggered = false
                previewKey = null
                spaceGlidePointerId = MotionEvent.INVALID_POINTER_ID
                spaceGlideActive = false
                activePointers.clear()
                longPressTriggeredPointers.clear()
                shiftPointers.clear()
                emojiTouchInArea = false
                emojiIsScrolling = false
                emojiPressedIndex = -1
                emojiPressedFooterBtn = 0
                pressedEditId = 0
                pressedMenuIndex = -1
                recycleVelocityTracker()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleTopBarTap(x: Float, y: Float): Boolean {
        if (menuBtnRect.contains(x, y)) {
            stopKeyRepeat(); cancelAllLongPresses(); clearPopup()
            mode = if (mode == KeyboardMode.MENU) KeyboardMode.ALPHA else KeyboardMode.MENU
            if (mode == KeyboardMode.MENU) computeMenuBounds(width.toFloat(), height.toFloat())
            invalidate()
            return true
        }
        if (emojiBtnRect.contains(x, y)) {
            stopKeyRepeat(); cancelAllLongPresses(); clearPopup()
            if (mode == KeyboardMode.EMOJI) mode = KeyboardMode.ALPHA else {
                loadEmojiCategory(currentEmojiCategory); mode = KeyboardMode.EMOJI
            }
            invalidate()
            return true
        }
        if (translateBtnRect.contains(x, y)) {
            stopKeyRepeat(); cancelAllLongPresses(); clearPopup()
            openTranslateBarFromField()
            invalidate()
            return true
        }
        if (micBtnRect.contains(x, y)) {
            stopKeyRepeat(); cancelAllLongPresses(); clearPopup()
            listener?.onStartVoiceInput(currentLang)
            return true
        }
        if (langBtnRect.contains(x, y)) {
            stopKeyRepeat(); cancelAllLongPresses(); clearPopup()
            if (mode == KeyboardMode.LANG_MENU) {
                mode = KeyboardMode.ALPHA
            } else {
                computeLangMenuBounds(width.toFloat(), height.toFloat())
                mode = KeyboardMode.LANG_MENU
            }
            invalidate()
            return true
        }
        if (resizeBtnRect.contains(x, y)) {
            enterResizeMode()
            return true
        }
        return true
    }

    private fun openTranslateBarFromField() {
        tlBarActive = true
        tlSelectingLang = false
        mode = KeyboardMode.ALPHA
        translationStatusText = ""
        translationLoading = false
    }

    private fun handleTranslateBarTap(x: Float, y: Float): Boolean {
        if (tlCloseRect.contains(x, y)) {
            translationLoading = false
            tlBarActive = false
            tlSelectingLang = false
            translationStatusText = ""
            invalidate()
            return true
        }
        if (tlLangBtnRect.contains(x, y)) {
            tlSelectingLang = !tlSelectingLang
            invalidate()
            return true
        }
        if (tlActionBtnRect.contains(x, y) && !translationLoading) {
            listener?.onTranslateCurrentText(tlTargetLang)
            return true
        }
        return true
    }

    private fun handleTranslateLangTap(x: Float, y: Float): Boolean {
        for (i in tlLangGridRects.indices) {
            if (i < tlLangList.size && tlLangGridRects[i].contains(x, y)) {
                tlTargetLang = tlLangList[i]
                tlSelectingLang = false
                translationStatusText = ""
                translationLoading = false
                invalidate()
                return true
            }
        }
        return true
    }

    private fun handleMenuDown(x: Float, y: Float): Boolean {
        menuDragStartX = x
        menuIsSwiping = false
        pressedMenuIndex = -1
        for (i in menuTiles.indices) {
            if (menuTiles[i].rect.contains(x, y)) {
                pressedMenuIndex = i
                invalidate()
                return true
            }
        }
        return true
    }

    private fun toggleMenuEditMode(enable: Boolean) {
        if (isMenuEditMode == enable) return
        isMenuEditMode = enable
        menuEditAnimator?.cancel()
        val target = if (enable) 1f else 0f
        menuEditAnimator = android.animation.ValueAnimator.ofFloat(menuEditAnim, target).apply {
            duration = 220L
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { anim ->
                menuEditAnim = anim.animatedValue as Float
                computeMenuBounds(width.toFloat(), height.toFloat())
                invalidate()
            }
            start()
        }
    }

    private fun animateMenuPageTo(targetPage: Int, fromOffsetX: Float) {
        menuPage = targetPage.coerceIn(0, (menuPageCount - 1).coerceAtLeast(0))
        computeMenuBounds(width.toFloat(), height.toFloat())
        menuSlideAnimator?.cancel()
        menuSlideAnimator = android.animation.ValueAnimator.ofFloat(fromOffsetX, 0f).apply {
            duration = 280L
            interpolator = android.view.animation.DecelerateInterpolator(1.8f)
            addUpdateListener { anim ->
                menuSlideOffsetX = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun handleMenuUp(x: Float, y: Float): Boolean {
        if (menuIsSwiping && menuPageCount > 1) {
            val dx = x - menuDragStartX
            menuIsSwiping = false
            pressedMenuIndex = -1
            val threshold = width * 0.16f
            if (abs(dx) > threshold) {
                val next = if (dx < 0f) menuPage + 1 else menuPage - 1
                if (next in 0 until menuPageCount) {
                    val startFrom = if (dx < 0f) width * 0.42f else -width * 0.42f
                    animateMenuPageTo(next, startFrom)
                } else {
                    animateMenuPageTo(menuPage, menuSlideOffsetX)
                }
            } else {
                animateMenuPageTo(menuPage, menuSlideOffsetX)
            }
            return true
        }
        if (menuBackRect.contains(x, y)) {
            pressedMenuIndex = -1
            toggleMenuEditMode(false)
            mode = KeyboardMode.ALPHA
            invalidate()
            return true
        }
        if (menuEditBtnRect.contains(x, y)) {
            pressedMenuIndex = -1
            toggleMenuEditMode(!isMenuEditMode)
            return true
        }
        if (menuPageCount > 1 && menuPrevDotRect.contains(x, y)) {
            pressedMenuIndex = -1
            menuPage = (menuPage - 1 + menuPageCount) % menuPageCount
            computeMenuBounds(width.toFloat(), height.toFloat())
            invalidate()
            return true
        }
        if (menuPageCount > 1 && menuNextDotRect.contains(x, y)) {
            pressedMenuIndex = -1
            menuPage = (menuPage + 1) % menuPageCount
            computeMenuBounds(width.toFloat(), height.toFloat())
            invalidate()
            return true
        }
        val idx = pressedMenuIndex
        pressedMenuIndex = -1
        if (idx in menuTiles.indices && menuTiles[idx].rect.contains(x, y)) {
            val id = menuTiles[idx].id
            if (isMenuEditMode) {
                if (pinnedTopBarIds.contains(id)) {
                    pinnedTopBarIds.remove(id)
                } else {
                    pinnedTopBarIds.add(id)
                }
                invalidate()
                return true
            }
            executeMenuAction(id)
            invalidate()
            return true
        }
        invalidate()
        return true
    }

    private fun executeMenuAction(id: String) {
        when (id) {
                "themes", "settings" -> {
                    mode = KeyboardMode.ALPHA
                    listener?.onOpenSettings()
                }
                "clipboard" -> {
                    refreshClipboardHistory()
                    mode = KeyboardMode.CLIPBOARD
                }
                "edit" -> mode = KeyboardMode.EDIT
                "translate" -> {
                    if (tlBarActive) {
                        tlBarActive = false
                        translationStatusText = ""
                        translationLoading = false
                    } else {
                        openTranslateBarFromField()
                    }
                    mode = KeyboardMode.ALPHA
                }
                "voice" -> {
                    mode = KeyboardMode.ALPHA
                    listener?.onStartVoiceInput(currentLang)
                }
                "fn" -> {
                    mode = KeyboardMode.FN_KEYS
                    relayoutAllKeys()
                }
                "sound" -> {
                    soundEnabled = !soundEnabled
                    listener?.onSettingToggled(MinimalKeyboardService.KEY_SOUND_ENABLED, soundEnabled)
                    computeMenuBounds(width.toFloat(), height.toFloat())
                }
                "numrow" -> {
                    showNumberRow = !showNumberRow
                    listener?.onSettingToggled(MinimalKeyboardService.KEY_NUMBER_ROW, showNumberRow)
                    computeMenuBounds(width.toFloat(), height.toFloat())
                }
                "numpad" -> {
                    mode = KeyboardMode.NUMPAD
                    relayoutAllKeys()
                }
                "lang" -> {
                    computeLangMenuBounds(width.toFloat(), height.toFloat())
                    mode = KeyboardMode.LANG_MENU
                }
                "onehand" -> {
                    oneHandedMode = (oneHandedMode + 1) % 3
                    listener?.onSettingIntChanged(MinimalKeyboardService.KEY_ONE_HANDED, oneHandedMode)
                    computeMenuBounds(width.toFloat(), height.toFloat())
                }
                "glide" -> {
                    spaceGlideEnabled = !spaceGlideEnabled
                    listener?.onSettingToggled(MinimalKeyboardService.KEY_SPACE_GLIDE, spaceGlideEnabled)
                    computeMenuBounds(width.toFloat(), height.toFloat())
                }
                "resize" -> {
                    mode = KeyboardMode.ALPHA
                    enterResizeMode()
                }
                "settings" -> {
                    mode = KeyboardMode.ALPHA
                    listener?.onOpenSettings()
                }
            }
    }

    private fun handleLangMenuDown(x: Float, y: Float): Boolean {
        if (langMenuBackRect.contains(x, y)) {
            mode = KeyboardMode.ALPHA
            invalidate()
            return true
        }
        if (langMenuSystemRect.contains(x, y)) {
            mode = KeyboardMode.ALPHA
            invalidate()
            listener?.onShowSystemImePicker()
            return true
        }
        val langs = LanguageLayouts.KeyboardLang.values()
        for (i in langMenuRects.indices) {
            if (i < langs.size && langMenuRects[i].contains(x, y)) {
                setKeyboardLanguage(langs[i])
                listener?.onSettingStringChanged(MinimalKeyboardService.KEY_KEYBOARD_LANG, langs[i].code)
                mode = KeyboardMode.ALPHA
                invalidate()
                return true
            }
        }
        return true
    }

    private fun handleEmojiDown(event: MotionEvent, index: Int, x: Float, y: Float): Boolean {
        emojiScroller.abortAnimation()
        emojiTouchInArea = false
        emojiIsScrolling = false
        emojiPressedIndex = -1
        emojiPressedFooterBtn = 0

        for (i in emojiTabRects.indices) {
            if (emojiTabRects[i].contains(x, y)) {
                loadEmojiCategory(emojiCategories[i])
                invalidate()
                return true
            }
        }
        if (emojiBackRect.contains(x, y)) {
            emojiPressedFooterBtn = 1
            invalidate()
            return true
        }
        if (emojiDelRect.contains(x, y)) {
            emojiPressedFooterBtn = 2
            listener?.onDelete()
            val delKey = KeySpec("DEL", action = KeyAction.BACKSPACE, repeatable = true)
            val pointerId = event.getPointerId(index)
            activePointers.put(pointerId, delKey)
            startKeyRepeat(pointerId, delKey)
            invalidate()
            return true
        }
        if (emojiAreaRect.contains(x, y)) {
            emojiTouchInArea = true
            emojiDragStartY = y
            emojiDragStartScroll = emojiScrollY
            emojiPressedIndex = findEmojiIndexAt(x, y)
            recycleVelocityTracker()
            velocityTracker = VelocityTracker.obtain()?.apply { addMovement(event) }
            invalidate()
        }
        return true
    }

    private fun handleEmojiUp(event: MotionEvent, index: Int): Boolean {
        val pointerId = event.getPointerId(index)
        if (repeatPointerId == pointerId) stopKeyRepeat()
        activePointers.remove(pointerId)

        val ux = event.getX(index)
        val uy = event.getY(index)
        if (emojiPressedFooterBtn == 1 && emojiBackRect.contains(ux, uy)) {
            mode = KeyboardMode.ALPHA
        } else if (emojiTouchInArea && emojiIsScrolling) {
            velocityTracker?.let { vt ->
                vt.addMovement(event)
                vt.computeCurrentVelocity(1000)
                val vy = -vt.yVelocity.toInt()
                if (abs(vy) > 150) {
                    emojiScroller.fling(0, emojiScrollY.toInt(), 0, vy, 0, 0, 0, emojiMaxScrollY.toInt())
                    postInvalidateOnAnimation()
                }
            }
        } else if (emojiTouchInArea && !emojiIsScrolling && emojiAreaRect.contains(ux, uy)) {
            val emojiIdx = findEmojiIndexAt(ux, uy)
            if (emojiIdx in currentEmojiList.indices) {
                val chosen = currentEmojiList[emojiIdx]
                listener?.onText(chosen)
                EmojiData.recordRecentEmoji(context, chosen)
            }
        }
        recycleVelocityTracker()
        emojiTouchInArea = false
        emojiIsScrolling = false
        emojiPressedIndex = -1
        emojiPressedFooterBtn = 0
        invalidate()
        return true
    }

    private fun handleClipboardDown(x: Float, y: Float): Boolean {
        if (clipboardBackRect.contains(x, y)) {
            mode = KeyboardMode.ALPHA
            invalidate()
            return true
        }
        if (clipboardClearRect.contains(x, y)) {
            clipboardHistory.clear()
            clipboardPinned.clear()
            clipboardPrefs().edit().remove(CLIPBOARD_PINNED_KEY).apply()
            invalidate()
            return true
        }
        for (i in clipboardHistory.indices) {
            if (i < clipboardPinRects.size && clipboardPinRects[i].contains(x, y)) {
                val value = clipboardHistory[i]
                if (!clipboardPinned.add(value)) clipboardPinned.remove(value)
                clipboardPrefs().edit().putStringSet(CLIPBOARD_PINNED_KEY, clipboardPinned.toSet()).apply()
                invalidate()
                return true
            }
            if (i < clipboardItemRects.size && clipboardItemRects[i].contains(x, y)) {
                listener?.onText(clipboardHistory[i])
                return true
            }
        }
        return true
    }

    private fun clipboardPrefs() = context.getSharedPreferences(CLIPBOARD_PREFS, Context.MODE_PRIVATE)

    private fun handleEditDown(x: Float, y: Float): Boolean {
        if (editBackRect.contains(x, y)) {
            mode = KeyboardMode.ALPHA
            invalidate()
            return true
        }
        when {
            editUpRect.contains(x, y) -> { pressedEditId = 1; listener?.onKeyEvent(KeyEvent.KEYCODE_DPAD_UP) }
            editDownRect.contains(x, y) -> { pressedEditId = 2; listener?.onKeyEvent(KeyEvent.KEYCODE_DPAD_DOWN) }
            editLeftRect.contains(x, y) -> { pressedEditId = 3; listener?.onKeyEvent(KeyEvent.KEYCODE_DPAD_LEFT) }
            editRightRect.contains(x, y) -> { pressedEditId = 4; listener?.onKeyEvent(KeyEvent.KEYCODE_DPAD_RIGHT) }
            editCenterRect.contains(x, y) -> { pressedEditId = 5; listener?.onContextAction(android.R.id.selectAll) }
            editSelectAllRect.contains(x, y) -> { pressedEditId = 6; listener?.onContextAction(android.R.id.selectAll) }
            editCopyRect.contains(x, y) -> { pressedEditId = 7; listener?.onContextAction(android.R.id.copy) }
            editPasteRect.contains(x, y) -> { pressedEditId = 8; listener?.onContextAction(android.R.id.paste) }
            editDelRect.contains(x, y) -> { pressedEditId = 9; listener?.onDelete() }
        }
        invalidate()
        return true
    }

    private fun findEmojiIndexAt(x: Float, y: Float): Int {
        val cols = emojiCols.coerceAtLeast(1)
        val cellSize = emojiAreaRect.width() / cols
        val col = ((x - emojiAreaRect.left) / cellSize).toInt().coerceIn(0, cols - 1)
        val row = ((y - emojiAreaRect.top + emojiScrollY) / cellSize).toInt()
        val idx = row * cols + col
        return if (idx in currentEmojiList.indices) idx else -1
    }

    private fun handleResizeTouch(event: MotionEvent): Boolean {
        val touchSlop = 40f * density
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val baseRowHeightDp = if (isLandscape) 50f else 64f
        val baseTotalHeightPx = 4f * baseRowHeightDp * density

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetAnimator?.cancel()
                if (resetBtnRect.contains(event.x, event.y)) {
                    resizePressedBtn = 1
                    invalidate()
                    return true
                }
                if (doneBtnRect.contains(event.x, event.y)) {
                    resizePressedBtn = 2
                    invalidate()
                    return true
                }
                val centerTouchRadius = 36f * density
                val dx = event.x - centerIconRect.centerX()
                val dy = event.y - centerIconRect.centerY()
                if (dx * dx + dy * dy <= centerTouchRadius * centerTouchRadius) {
                    dragTarget = DragTarget.CENTER_HANDLE
                    dragStartY = event.rawY
                    dragStartBottomDp = bottomOffsetDp
                    invalidate()
                    return true
                }
                if (abs(event.y - topHandleRect.centerY()) <= touchSlop) {
                    dragTarget = DragTarget.TOP_HANDLE
                    dragStartY = event.rawY
                    dragStartScale = heightScale
                    return true
                }
                if (abs(event.y - bottomHandleRect.centerY()) <= touchSlop) {
                    dragTarget = DragTarget.BOTTOM_HANDLE
                    dragStartY = event.rawY
                    dragStartBottomDp = bottomOffsetDp
                    return true
                }
                if (abs(event.x - leftHandleRect.centerX()) <= touchSlop) {
                    dragTarget = DragTarget.LEFT_HANDLE
                    dragStartX = event.rawX
                    dragStartWidthScale = widthScale
                    return true
                }
                if (abs(event.x - rightHandleRect.centerX()) <= touchSlop) {
                    dragTarget = DragTarget.RIGHT_HANDLE
                    dragStartX = event.rawX
                    dragStartWidthScale = widthScale
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (resizePressedBtn == 1 && !resetBtnRect.contains(event.x, event.y)) {
                    resizePressedBtn = 0; invalidate()
                } else if (resizePressedBtn == 2 && !doneBtnRect.contains(event.x, event.y)) {
                    resizePressedBtn = 0; invalidate()
                }

                // Smoothly throttle IME window requestLayout (~45ms + exponential smoothing) to avoid jumps
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastResizeLayoutMs < 45L) return true

                val dy = event.rawY - dragStartY
                val dx = event.rawX - dragStartX
                val totalW = width.toFloat().coerceAtLeast(100f)
                when (dragTarget) {
                    DragTarget.TOP_HANDLE -> {
                        val targetScale = (dragStartScale - dy / baseTotalHeightPx)
                            .coerceIn(MIN_HEIGHT_SCALE, MAX_HEIGHT_SCALE)
                        val smoothed = heightScale + (targetScale - heightScale) * 0.45f
                        if (abs(smoothed - heightScale) >= 0.008f) {
                            lastResizeLayoutMs = now
                            heightScale = smoothed
                        }
                    }
                    DragTarget.BOTTOM_HANDLE,
                    DragTarget.CENTER_HANDLE -> {
                        val targetDp = (dragStartBottomDp - dy / density)
                            .coerceIn(MIN_BOTTOM_OFFSET_DP, MAX_BOTTOM_OFFSET_DP)
                        val smoothed = bottomOffsetDp + (targetDp - bottomOffsetDp) * 0.45f
                        if (abs(smoothed - bottomOffsetDp) >= 1.0f) {
                            lastResizeLayoutMs = now
                            bottomOffsetDp = smoothed
                        }
                    }
                    DragTarget.LEFT_HANDLE -> {
                        val targetW = (dragStartWidthScale - (dx * 2f) / totalW)
                            .coerceIn(MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)
                        if (abs(targetW - widthScale) >= 0.01f) {
                            lastResizeLayoutMs = now
                            widthScale = targetW
                        }
                    }
                    DragTarget.RIGHT_HANDLE -> {
                        val targetW = (dragStartWidthScale + (dx * 2f) / totalW)
                            .coerceIn(MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)
                        if (abs(targetW - widthScale) >= 0.01f) {
                            lastResizeLayoutMs = now
                            widthScale = targetW
                        }
                    }
                    DragTarget.NONE -> {}
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (resizePressedBtn == 1 && resetBtnRect.contains(event.x, event.y)) {
                    animateResetResize()
                } else if (resizePressedBtn == 2 && doneBtnRect.contains(event.x, event.y)) {
                    listener?.onResizeFinished(heightScale, widthScale, bottomOffsetDp)
                    animateResizeOverlay(0f) { isResizeMode = false }
                } else if (dragTarget != DragTarget.NONE) {
                    val dy = event.rawY - dragStartY
                    val dx = event.rawX - dragStartX
                    val totalW = width.toFloat().coerceAtLeast(100f)
                    when (dragTarget) {
                        DragTarget.TOP_HANDLE -> heightScale = (dragStartScale - dy / baseTotalHeightPx).coerceIn(MIN_HEIGHT_SCALE, MAX_HEIGHT_SCALE)
                        DragTarget.BOTTOM_HANDLE, DragTarget.CENTER_HANDLE -> bottomOffsetDp = (dragStartBottomDp - dy / density).coerceIn(MIN_BOTTOM_OFFSET_DP, MAX_BOTTOM_OFFSET_DP)
                        DragTarget.LEFT_HANDLE -> widthScale = (dragStartWidthScale - (dx * 2f) / totalW).coerceIn(MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)
                        DragTarget.RIGHT_HANDLE -> widthScale = (dragStartWidthScale + (dx * 2f) / totalW).coerceIn(MIN_WIDTH_SCALE, MAX_WIDTH_SCALE)
                        DragTarget.NONE -> {}
                    }
                }
                resizePressedBtn = 0
                dragTarget = DragTarget.NONE
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                resizePressedBtn = 0
                dragTarget = DragTarget.NONE
                invalidate()
                return true
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        stopKeyRepeat()
        cancelAllLongPresses()
        clearPopup()
        clearSwipeState()
        backspaceGesturePointerId = MotionEvent.INVALID_POINTER_ID
        backspaceGestureTriggered = false
        previewKey = null
        recycleVelocityTracker()
        soundFeedback.release()
        resizeAnimator?.cancel()
        resetAnimator?.cancel()
        activePointers.clear()
        longPressTriggeredPointers.clear()
        shiftPointers.clear()
        isResizeMode = false
        resizeAnimProgress = 0f
        dragTarget = DragTarget.NONE
        resizePressedBtn = 0
        super.onDetachedFromWindow()
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun findKeyAt(x: Float, y: Float): KeySpec? {
        for (row in currentRows()) {
            for (key in row) {
                if (key.bounds.contains(x, y)) return key
            }
        }
        var closest: KeySpec? = null
        var bestDistSq = Float.MAX_VALUE
        val maxFallbackDistPx = 22f * density
        val maxDistSq = maxFallbackDistPx * maxFallbackDistPx
        for (row in currentRows()) {
            for (key in row) {
                val dx = x - key.bounds.centerX()
                val dy = y - key.bounds.centerY()
                val distSq = dx * dx + dy * dy
                if (distSq < bestDistSq) {
                    bestDistSq = distSq
                    closest = key
                }
            }
        }
        return if (closest != null &&
            y >= topPaddingPx - 6f * density &&
            bestDistSq <= maxDistSq * 4f
        ) closest else null
    }

    private fun toggleShiftOrCapsLock() {
        val now = System.currentTimeMillis()
        shiftState = when {
            shiftState == ShiftState.CAPS_LOCK -> ShiftState.OFF
            shiftState == ShiftState.SHIFTED && (now - lastShiftTapTimeMs) <= DOUBLE_TAP_CAPS_MS -> ShiftState.CAPS_LOCK
            shiftState == ShiftState.SHIFTED -> ShiftState.OFF
            else -> ShiftState.SHIFTED
        }
        lastShiftTapTimeMs = now
    }

    private fun clearSwipeState() {
        swipePointerId = MotionEvent.INVALID_POINTER_ID
        swipeLastOutput = ""
        swipeText = StringBuilder()
        swipeActive = false
    }

    private fun isLatinSwipeKey(char: Char): Boolean = char in 'a'..'z' || char.code in 0x00C0..0x024F

    private fun appendSwipePoint(x: Float, y: Float): Boolean {
        val key = findKeyWithinBounds(x, y) ?: return false
        val letter = key.output?.singleOrNull()
        if (key.action != KeyAction.TEXT || letter == null || !isLatinSwipeKey(letter)) return false
        if (letter.lowercase() == swipeLastOutput.lowercase()) return false
        if (!swipeActive) {
            listener?.onDelete()
            swipeActive = true
        }
        swipeText.append(letter.lowercase())
        swipeLastOutput = letter.toString()
        previewKey = key
        invalidate()
        return true
    }

    private fun findKeyWithinBounds(x: Float, y: Float): KeySpec? {
        for (row in currentRows()) {
            for (key in row) if (key.bounds.contains(x, y)) return key
        }
        return null
    }

    private fun handleKeyPress(key: KeySpec) {
        when (key.action) {
            KeyAction.SHIFT -> toggleShiftOrCapsLock()
            KeyAction.CTRL -> {
                ctrlActive = !ctrlActive
                invalidate()
            }
            KeyAction.ALT -> {
                altActive = !altActive
                invalidate()
            }
            KeyAction.BACKSPACE -> {
                listener?.onDelete()
            }
            KeyAction.ENTER -> {
                listener?.onEnterAction(forceNewline = isEffectiveShiftActive())
            }
            KeyAction.SPACE -> {
                listener?.onText(" ")
            }
            KeyAction.KEY_EVENT -> {
                val meta = (if (ctrlActive) KeyEvent.META_CTRL_ON else 0) or
                    (if (altActive) KeyEvent.META_ALT_ON else 0)
                if (meta != 0) {
                    listener?.onKeyEventWithMeta(key.keyCode, meta)
                    ctrlActive = false
                    altActive = false
                } else {
                    listener?.onKeyEvent(key.keyCode)
                }
            }
            KeyAction.MODE_SYMBOLS_1 -> { stopKeyRepeat(); mode = KeyboardMode.SYMBOLS_1 }
            KeyAction.MODE_SYMBOLS_2 -> { stopKeyRepeat(); mode = KeyboardMode.SYMBOLS_2 }
            KeyAction.MODE_ALPHA -> { stopKeyRepeat(); mode = KeyboardMode.ALPHA }
            KeyAction.MODE_EMOJI -> {
                stopKeyRepeat()
                loadEmojiCategory(currentEmojiCategory)
                mode = KeyboardMode.EMOJI
            }
            KeyAction.TEXT -> {
                val raw = key.output ?: return
                if ((ctrlActive || altActive) && raw.length == 1) {
                    val ch = raw[0].lowercaseChar()
                    val keyCode = when (ch) {
                        in 'a'..'z' -> KeyEvent.KEYCODE_A + (ch - 'a')
                        in '0'..'9' -> KeyEvent.KEYCODE_0 + (ch - '0')
                        else -> KeyEvent.KEYCODE_UNKNOWN
                    }
                    if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                        val meta = (if (ctrlActive) KeyEvent.META_CTRL_ON else 0) or
                            (if (altActive) KeyEvent.META_ALT_ON else 0)
                        listener?.onKeyEventWithMeta(keyCode, meta)
                        ctrlActive = false
                        altActive = false
                        return
                    }
                }
                val out = if (isEffectiveShiftActive() && mode == KeyboardMode.ALPHA && raw.length == 1) {
                    raw.uppercase(Locale.forLanguageTag(currentLang.code))
                } else {
                    raw
                }
                if (currentLang == LanguageLayouts.KeyboardLang.JA && mode == KeyboardMode.ALPHA && out.length == 1 && out[0].lowercaseChar() in 'a'..'z') {
                    listener?.onText(out)
                    romajiBuffer.append(out.lowercase())
                    val match = LanguageLayouts.matchRomajiSuffix(romajiBuffer.toString())
                    if (match != null) {
                        listener?.onCommitReplace(match.first, match.second)
                        romajiBuffer.clear()
                        if (match.second.length >= 2 && match.second.last() in 'a'..'z') {
                            romajiBuffer.append(match.second.last())
                        }
                    } else if (romajiBuffer.length > 4) {
                        romajiBuffer.deleteCharAt(0)
                    }
                } else {
                    romajiBuffer.clear()
                    listener?.onText(out)
                }
                if (shiftState == ShiftState.SHIFTED && shiftPointers.isEmpty() && mode == KeyboardMode.ALPHA) {
                    shiftState = ShiftState.OFF
                }
            }
        }
    }

    private fun showLongPressPopup(pointerId: Int, key: KeySpec, variants: List<String>) {
        popupPointerId = pointerId
        popupKey = key
        popupVariants = variants
        popupSelectedIndex = 0
        previewKey = null

        val itemW = 36f * density
        val itemH = 42f * density
        val pad = 4f * density
        val totalW = variants.size * itemW + pad * 2
        val totalH = itemH + pad * 2

        val left = (key.bounds.centerX() - totalW / 2f).coerceIn(4f * density, (width - totalW - 4f * density).coerceAtLeast(4f * density))
        val top = (key.bounds.top - totalH - 6f * density).coerceAtLeast(2f * density)
        popupRect.set(left, top, left + totalW, top + totalH)

        popupItemRects.clear()
        for (i in variants.indices) {
            val l = left + pad + i * itemW
            popupItemRects.add(RectF(l, top + pad, l + itemW, top + pad + itemH))
        }
    }

    private fun clearPopup() {
        popupPointerId = MotionEvent.INVALID_POINTER_ID
        popupKey = null
        popupVariants = emptyList()
        popupSelectedIndex = 0
        popupItemRects.clear()
    }

    private fun scheduleLongPress(pointerId: Int, key: KeySpec, variants: List<String>) {
        cancelPendingLongPress(pointerId)
        val runnable = Runnable {
            if (activePointers.get(pointerId) === key) {
                longPressTriggeredPointers.put(pointerId, true)
                showLongPressPopup(pointerId, key, variants)
                invalidate()
            }
        }
        longPressRunnables.put(pointerId, runnable)
        handler.postDelayed(runnable, LONG_PRESS_DELAY_MS)
    }

    private fun cancelPendingLongPress(pointerId: Int) {
        longPressRunnables.get(pointerId)?.let { handler.removeCallbacks(it) }
        longPressRunnables.remove(pointerId)
    }

    private fun cancelAllLongPresses() {
        for (i in 0 until longPressRunnables.size()) {
            handler.removeCallbacks(longPressRunnables.valueAt(i))
        }
        longPressRunnables.clear()
    }

    private fun startKeyRepeat(pointerId: Int, key: KeySpec) {
        stopKeyRepeat()
        repeatPointerId = pointerId
        val runnable = object : Runnable {
            override fun run() {
                if (activePointers.get(pointerId) === key) {
                    handleKeyPress(key)
                    handler.postDelayed(this, REPEAT_INTERVAL_MS)
                }
            }
        }
        repeatRunnable = runnable
        handler.postDelayed(runnable, REPEAT_INITIAL_DELAY_MS)
    }

    private fun stopKeyRepeat() {
        repeatRunnable?.let { handler.removeCallbacks(it) }
        repeatRunnable = null
        repeatPointerId = MotionEvent.INVALID_POINTER_ID
    }

    companion object {
        private const val REPEAT_INITIAL_DELAY_MS = 280L
        private const val REPEAT_INTERVAL_MS = 38L
        private const val LONG_PRESS_DELAY_MS = 230L
        private const val DOUBLE_TAP_CAPS_MS = 350L
        private const val CLIPBOARD_PREFS = "keyboard_clipboard"
        private const val CLIPBOARD_PINNED_KEY = "pinned_items"
        const val MIN_HEIGHT_SCALE = 0.65f
        const val MAX_HEIGHT_SCALE = 1.40f
        const val MIN_WIDTH_SCALE = 0.70f
        const val MAX_WIDTH_SCALE = 1.00f
        const val MIN_BOTTOM_OFFSET_DP = 0f
        const val MAX_BOTTOM_OFFSET_DP = 96f
        const val WALLPAPER_FILE_NAME = "keyboard_bg.jpg"
    }
}
