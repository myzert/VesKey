package com.keyboard.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Multi-page categorized settings screen with live keyboard preview,
 * first-install onboarding, custom sound/vibration settings, top-bar sizing,
 * wallpaper controls, and language selection.
 */
class SettingsActivity : Activity() {

    private lateinit var hardwareMonitor: HardwareKeyboardMonitor
    private lateinit var statusView: TextView
    private lateinit var imeStatusView: TextView
    private lateinit var setDefaultImeBtn: Button
    private lateinit var previewView: KeyboardLayoutView
    private lateinit var onboardingCard: LinearLayout

    private lateinit var backBtn: Button
    private lateinit var headerTitle: TextView
    private lateinit var pageHome: LinearLayout
    private lateinit var pageSetup: LinearLayout
    private lateinit var pageLayout: LinearLayout
    private lateinit var pageSound: LinearLayout
    private lateinit var pageWallpaper: LinearLayout
    private lateinit var pageTyping: LinearLayout
    private lateinit var pageAccessibility: LinearLayout
    private var currentPage = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val prefs = getSharedPreferences(MinimalKeyboardService.PREFS_NAME, Context.MODE_PRIVATE)
        previewView = findViewById(R.id.preview_keyboard_view)
        onboardingCard = findViewById(R.id.card_setup_onboarding)
        backBtn = findViewById(R.id.btn_settings_back)
        headerTitle = findViewById(R.id.tv_settings_header)

        pageHome = findViewById(R.id.page_home)
        pageSetup = findViewById(R.id.page_setup)
        pageLayout = findViewById(R.id.page_layout)
        pageSound = findViewById(R.id.page_sound)
        pageWallpaper = findViewById(R.id.page_wallpaper)
        pageTyping = findViewById(R.id.page_typing)
        pageAccessibility = findViewById(R.id.page_accessibility)

        findViewById<View>(R.id.cat_setup).setOnClickListener { showPage(1, getString(R.string.cat_setup_title)) }
        findViewById<View>(R.id.cat_layout).setOnClickListener { showPage(2, getString(R.string.cat_layout_title)) }
        findViewById<View>(R.id.cat_sound).setOnClickListener { showPage(3, getString(R.string.cat_sound_title)) }
        findViewById<View>(R.id.cat_wallpaper).setOnClickListener { showPage(4, getString(R.string.cat_wallpaper_title)) }
        findViewById<View>(R.id.cat_typing).setOnClickListener { showPage(5, getString(R.string.cat_typing_title)) }
        findViewById<View>(R.id.cat_accessibility).setOnClickListener { showPage(6, getString(R.string.cat_accessibility_title)) }
        backBtn.setOnClickListener { showPage(0, getString(R.string.settings_title)) }

        // Page 1: Setup & Hardware
        val enableImeBtn = findViewById<Button>(R.id.btn_enable_ime)
        setDefaultImeBtn = findViewById(R.id.btn_set_default_ime)
        imeStatusView = findViewById(R.id.tv_ime_status)
        statusView = findViewById(R.id.tv_hardware_status)
        val autoHideSwitch = findViewById<Switch>(R.id.switch_auto_hide)

        enableImeBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        setDefaultImeBtn.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            if (isImeEnabledInSystem(imm)) {
                window.decorView.post { imm.showInputMethodPicker() }
            } else {
                Toast.makeText(this, R.string.setup_enable_first_toast, Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        }
        autoHideSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_AUTO_HIDE, true)
        autoHideSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_AUTO_HIDE, isChecked).apply()
        }

        // Page 2: Layout & Size
        val heightSeekBar = findViewById<SeekBar>(R.id.seekbar_height)
        val heightValueView = findViewById<TextView>(R.id.tv_height_value)
        val widthSeekBar = findViewById<SeekBar>(R.id.seekbar_width)
        val widthValueView = findViewById<TextView>(R.id.tv_width_value)
        val fontSeekBar = findViewById<SeekBar>(R.id.seekbar_font_size)
        val fontValueView = findViewById<TextView>(R.id.tv_font_value)
        val topBarSeekBar = findViewById<SeekBar>(R.id.seekbar_topbar_size)
        val topBarValueView = findViewById<TextView>(R.id.tv_topbar_value)
        val numberRowSwitch = findViewById<Switch>(R.id.switch_number_row)
        val openResizePreviewBtn = findViewById<Button>(R.id.btn_open_resize_preview)

        val minPercent = MinimalKeyboardService.MIN_HEIGHT_PERCENT
        val maxPercent = MinimalKeyboardService.MAX_HEIGHT_PERCENT
        val savedPercent = prefs.getInt(MinimalKeyboardService.KEY_HEIGHT_PERCENT, MinimalKeyboardService.DEFAULT_HEIGHT_PERCENT)
            .coerceIn(minPercent, maxPercent)
        heightSeekBar.max = maxPercent - minPercent
        heightSeekBar.progress = savedPercent - minPercent
        heightValueView.text = getString(R.string.pref_height_value, savedPercent)
        heightSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val p = minPercent + progress
                heightValueView.text = getString(R.string.pref_height_value, p)
                if (fromUser) {
                    prefs.edit().putInt(MinimalKeyboardService.KEY_HEIGHT_PERCENT, p).apply()
                    previewView.heightScale = p / 100f
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val minW = MinimalKeyboardService.MIN_WIDTH_PERCENT
        val maxW = MinimalKeyboardService.MAX_WIDTH_PERCENT
        val savedWidth = prefs.getInt(MinimalKeyboardService.KEY_WIDTH_PERCENT, 100).coerceIn(minW, maxW)
        widthSeekBar.max = maxW - minW
        widthSeekBar.progress = savedWidth - minW
        widthValueView.text = getString(R.string.pref_height_value, savedWidth)
        widthSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val p = minW + progress
                widthValueView.text = getString(R.string.pref_height_value, p)
                if (fromUser) {
                    prefs.edit().putInt(MinimalKeyboardService.KEY_WIDTH_PERCENT, p).apply()
                    previewView.widthScale = p / 100f
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val savedFont = prefs.getInt(MinimalKeyboardService.KEY_FONT_PERCENT, 100).coerceIn(80, 135)
        fontSeekBar.max = 55
        fontSeekBar.progress = savedFont - 80
        fontValueView.text = getString(R.string.pref_height_value, savedFont)
        fontSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val p = 80 + progress
                fontValueView.text = getString(R.string.pref_height_value, p)
                if (fromUser) {
                    prefs.edit().putInt(MinimalKeyboardService.KEY_FONT_PERCENT, p).apply()
                    previewView.fontScale = p / 100f
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        val savedTopBar = prefs.getInt(MinimalKeyboardService.KEY_TOP_BAR_DP, 38).coerceIn(28, 48)
        topBarSeekBar.max = 20
        topBarSeekBar.progress = savedTopBar - 28
        topBarValueView.text = getString(R.string.pref_dp_value, savedTopBar)
        topBarSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val dp = 28 + progress
                topBarValueView.text = getString(R.string.pref_dp_value, dp)
                if (fromUser) {
                    prefs.edit().putInt(MinimalKeyboardService.KEY_TOP_BAR_DP, dp).apply()
                    previewView.topBarHeightDp = dp.toFloat()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        numberRowSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_NUMBER_ROW, false)
        numberRowSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_NUMBER_ROW, isChecked).apply()
            previewView.showNumberRow = isChecked
        }
        openResizePreviewBtn.setOnClickListener { previewView.enterResizeMode() }

        // Page 3: Sound & Vibration
        val soundSwitch = findViewById<Switch>(R.id.switch_sound_enabled)
        val soundStyleGroup = findViewById<RadioGroup>(R.id.rg_sound_style)
        val soundVolSeekBar = findViewById<SeekBar>(R.id.seekbar_sound_volume)
        val soundVolValue = findViewById<TextView>(R.id.tv_sound_volume)
        val uploadSoundBtn = findViewById<Button>(R.id.btn_upload_sound)
        val clearSoundBtn = findViewById<Button>(R.id.btn_clear_sound)
        val hapticSwitch = findViewById<Switch>(R.id.switch_haptic)
        val vibStrengthGroup = findViewById<RadioGroup>(R.id.rg_vib_strength)

        fun updateSoundControlsEnabled(enabled: Boolean) {
            soundVolSeekBar.isEnabled = enabled
            uploadSoundBtn.isEnabled = enabled
            clearSoundBtn.isEnabled = enabled
            for (i in 0 until soundStyleGroup.childCount) {
                soundStyleGroup.getChildAt(i).isEnabled = enabled
            }
        }
        fun updateVibControlsEnabled(enabled: Boolean) {
            for (i in 0 until vibStrengthGroup.childCount) {
                vibStrengthGroup.getChildAt(i).isEnabled = enabled
            }
        }

        soundSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_SOUND_ENABLED, false)
        updateSoundControlsEnabled(soundSwitch.isChecked)
        soundSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_SOUND_ENABLED, isChecked).apply()
            previewView.soundEnabled = isChecked
            updateSoundControlsEnabled(isChecked)
        }

        val savedStyle = prefs.getInt(MinimalKeyboardService.KEY_SOUND_STYLE, 0)
        soundStyleGroup.check(
            when (savedStyle) {
                1 -> R.id.rb_sound_soft
                2 -> R.id.rb_sound_typewriter
                3 -> R.id.rb_sound_mech
                4 -> R.id.rb_sound_custom
                else -> R.id.rb_sound_system
            }
        )
        soundStyleGroup.setOnCheckedChangeListener { _, checkedId ->
            val style = when (checkedId) {
                R.id.rb_sound_soft -> 1
                R.id.rb_sound_typewriter -> 2
                R.id.rb_sound_mech -> 3
                R.id.rb_sound_custom -> 4
                else -> 0
            }
            prefs.edit().putInt(MinimalKeyboardService.KEY_SOUND_STYLE, style).apply()
            previewView.soundStyleId = style
        }

        uploadSoundBtn.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "audio/*"
            }
            startActivityForResult(intent, REQUEST_PICK_SOUND)
        }
        clearSoundBtn.setOnClickListener {
            val file = File(filesDir, SoundFeedback.CUSTOM_SOUND_FILE)
            if (file.exists()) file.delete()
            previewView.reloadCustomSound()
            Toast.makeText(this, R.string.sound_cleared_toast, Toast.LENGTH_SHORT).show()
        }

        val savedVol = prefs.getInt(MinimalKeyboardService.KEY_SOUND_VOLUME, 50).coerceIn(10, 100)
        soundVolSeekBar.max = 90
        soundVolSeekBar.progress = savedVol - 10
        soundVolValue.text = getString(R.string.pref_height_value, savedVol)
        soundVolSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val vol = 10 + progress
                soundVolValue.text = getString(R.string.pref_height_value, vol)
                if (fromUser) {
                    prefs.edit().putInt(MinimalKeyboardService.KEY_SOUND_VOLUME, vol).apply()
                    previewView.soundVolume = vol
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        hapticSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_HAPTIC, false)
        updateVibControlsEnabled(hapticSwitch.isChecked)
        hapticSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_HAPTIC, isChecked).apply()
            previewView.hapticEnabled = isChecked
            updateVibControlsEnabled(isChecked)
        }

        val savedVib = prefs.getInt(MinimalKeyboardService.KEY_VIB_STRENGTH, 1)
        vibStrengthGroup.check(
            when (savedVib) {
                0 -> R.id.rb_vib_light
                2 -> R.id.rb_vib_strong
                else -> R.id.rb_vib_medium
            }
        )
        vibStrengthGroup.setOnCheckedChangeListener { _, checkedId ->
            val vib = when (checkedId) {
                R.id.rb_vib_light -> 0
                R.id.rb_vib_strong -> 2
                else -> 1
            }
            prefs.edit().putInt(MinimalKeyboardService.KEY_VIB_STRENGTH, vib).apply()
            previewView.vibStrengthId = vib
        }

        // Page 4: Wallpaper & Image
        val pickWallpaperBtn = findViewById<Button>(R.id.btn_pick_wallpaper)
        val clearWallpaperBtn = findViewById<Button>(R.id.btn_clear_wallpaper)
        val dimSeekBar = findViewById<SeekBar>(R.id.seekbar_wallpaper_dim)
        val dimValueView = findViewById<TextView>(R.id.tv_wallpaper_dim_value)
        val cropSwitch = findViewById<Switch>(R.id.switch_wallpaper_crop)

        pickWallpaperBtn.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(intent, REQUEST_PICK_WALLPAPER)
        }
        clearWallpaperBtn.setOnClickListener {
            val file = File(filesDir, KeyboardLayoutView.WALLPAPER_FILE_NAME)
            if (file.exists()) file.delete()
            previewView.reloadWallpaper()
        }

        val savedDim = prefs.getInt(MinimalKeyboardService.KEY_WALLPAPER_DIM, 35).coerceIn(0, 85)
        dimSeekBar.max = 85
        dimSeekBar.progress = savedDim
        dimValueView.text = getString(R.string.pref_height_value, savedDim)
        dimSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                dimValueView.text = getString(R.string.pref_height_value, progress)
                if (fromUser) {
                    prefs.edit().putInt(MinimalKeyboardService.KEY_WALLPAPER_DIM, progress).apply()
                    previewView.wallpaperDim = progress
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        cropSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_WALLPAPER_CROP, true)
        cropSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_WALLPAPER_CROP, isChecked).apply()
            previewView.wallpaperCrop = isChecked
        }

        // Page 5: Typing & Languages
        val langGroup = findViewById<RadioGroup>(R.id.rg_language)
        val orderGroup = findViewById<RadioGroup>(R.id.rg_keyboard_order)
        val spaceGlideSwitch = findViewById<Switch>(R.id.switch_space_glide)
        val keyPreviewSwitch = findViewById<Switch>(R.id.switch_key_preview)
        val autoCorrectSwitch = findViewById<Switch>(R.id.switch_auto_correct)
        val autocompleteSwitch = findViewById<Switch>(R.id.switch_autocomplete)
        val swipeTypingSwitch = findViewById<Switch>(R.id.switch_swipe_typing)
        findViewById<Button>(R.id.btn_spell_checker_settings).setOnClickListener {
            try {
                startActivity(Intent("android.settings.TEXT_SERVICES_SETTINGS"))
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
        }

        val savedLang = prefs.getString(MinimalKeyboardService.KEY_KEYBOARD_LANG, LanguageLayouts.KeyboardLang.EN.code)
        for (i in 0 until langGroup.childCount) {
            val button = langGroup.getChildAt(i) as? android.widget.RadioButton ?: continue
            if (button.tag?.toString() == savedLang) langGroup.check(button.id)
        }
        langGroup.setOnCheckedChangeListener { _, checkedId ->
            val selectedCode = findViewById<android.widget.RadioButton>(checkedId)?.tag?.toString()
            val lang = LanguageLayouts.KeyboardLang.values().firstOrNull { it.code == selectedCode }
                ?: LanguageLayouts.KeyboardLang.EN
            prefs.edit().putString(MinimalKeyboardService.KEY_KEYBOARD_LANG, lang.code).apply()
            previewView.setKeyboardLanguage(lang)
        }

        val savedOrder = prefs.getString(MinimalKeyboardService.KEY_KEYBOARD_ORDER, "qwerty")
        for (i in 0 until orderGroup.childCount) {
            val button = orderGroup.getChildAt(i) as? android.widget.RadioButton ?: continue
            if (button.tag?.toString() == savedOrder) {
                orderGroup.check(button.id)
                previewView.setKeyboardOrder(
                    LanguageLayouts.KeyboardOrder.values().firstOrNull { it.code == savedOrder }
                        ?: LanguageLayouts.KeyboardOrder.QWERTY
                )
            }
        }
        orderGroup.setOnCheckedChangeListener { _, checkedId ->
            val code = findViewById<android.widget.RadioButton>(checkedId)?.tag?.toString() ?: "qwerty"
            val order = LanguageLayouts.KeyboardOrder.values().firstOrNull { it.code == code }
                ?: LanguageLayouts.KeyboardOrder.QWERTY
            prefs.edit().putString(MinimalKeyboardService.KEY_KEYBOARD_ORDER, order.code).apply()
            previewView.setKeyboardOrder(order)
        }

        autoCorrectSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_AUTO_CORRECT, true)
        autoCorrectSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_AUTO_CORRECT, enabled).apply()
        }
        autocompleteSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_AUTOCOMPLETE, true)
        previewView.autocompleteEnabled = autocompleteSwitch.isChecked
        autocompleteSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_AUTOCOMPLETE, enabled).apply()
            previewView.autocompleteEnabled = enabled
        }
        swipeTypingSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_SWIPE_TYPING, true)
        previewView.swipeTypingEnabled = swipeTypingSwitch.isChecked
        swipeTypingSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_SWIPE_TYPING, enabled).apply()
            previewView.swipeTypingEnabled = enabled
        }

        spaceGlideSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_SPACE_GLIDE, true)
        spaceGlideSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_SPACE_GLIDE, isChecked).apply()
            previewView.spaceGlideEnabled = isChecked
        }

        keyPreviewSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_KEY_PREVIEW, true)
        keyPreviewSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_KEY_PREVIEW, isChecked).apply()
            previewView.keyPreviewEnabled = isChecked
        }

        // Page 6: Accessibility & Hidden Keys (CTRL / ALT / F1-F12)
        val fnRowSwitch = findViewById<Switch>(R.id.switch_fn_row)
        val previewFnKeysBtn = findViewById<Button>(R.id.btn_preview_fn_keys)

        fnRowSwitch.isChecked = prefs.getBoolean(MinimalKeyboardService.KEY_FN_ROW_ENABLED, false)
        fnRowSwitch.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(MinimalKeyboardService.KEY_FN_ROW_ENABLED, isChecked).apply()
            previewView.showFnKeysRow = isChecked
        }
        previewFnKeysBtn.setOnClickListener {
            previewView.enterFnKeysMode()
        }

        hardwareMonitor = HardwareKeyboardMonitor(this) { connected -> updateStatusText(connected) }
        hardwareMonitor.start()
        updateStatusText(hardwareMonitor.isPhysicalKeyboardConnected())
        updateImeStatus()
        syncPreview()
    }

    private fun showPage(page: Int, title: String) {
        currentPage = page
        headerTitle.text = title
        backBtn.visibility = if (page == 0) View.GONE else View.VISIBLE
        findViewById<View>(R.id.preview_container).visibility =
            if (page == 2 || page == 4 || page == 6) View.VISIBLE else View.GONE
        pageHome.visibility = if (page == 0) View.VISIBLE else View.GONE
        pageSetup.visibility = if (page == 1) View.VISIBLE else View.GONE
        pageLayout.visibility = if (page == 2) View.VISIBLE else View.GONE
        pageSound.visibility = if (page == 3) View.VISIBLE else View.GONE
        pageWallpaper.visibility = if (page == 4) View.VISIBLE else View.GONE
        pageTyping.visibility = if (page == 5) View.VISIBLE else View.GONE
        pageAccessibility.visibility = if (page == 6) View.VISIBLE else View.GONE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentPage != 0) {
            showPage(0, getString(R.string.settings_title))
        } else {
            super.onBackPressed()
        }
    }

    private fun syncPreview() {
        val prefs = getSharedPreferences(MinimalKeyboardService.PREFS_NAME, Context.MODE_PRIVATE)
        val percent = prefs.getInt(MinimalKeyboardService.KEY_HEIGHT_PERCENT, MinimalKeyboardService.DEFAULT_HEIGHT_PERCENT)
            .coerceIn(MinimalKeyboardService.MIN_HEIGHT_PERCENT, MinimalKeyboardService.MAX_HEIGHT_PERCENT)
        previewView.heightScale = percent / 100f
        previewView.widthScale = prefs.getInt(MinimalKeyboardService.KEY_WIDTH_PERCENT, 100) / 100f
        previewView.fontScale = prefs.getInt(MinimalKeyboardService.KEY_FONT_PERCENT, 100) / 100f
        previewView.topBarHeightDp = prefs.getInt(MinimalKeyboardService.KEY_TOP_BAR_DP, 38).toFloat()
        previewView.showNumberRow = prefs.getBoolean(MinimalKeyboardService.KEY_NUMBER_ROW, false)
        previewView.wallpaperDim = prefs.getInt(MinimalKeyboardService.KEY_WALLPAPER_DIM, 35)
        previewView.wallpaperCrop = prefs.getBoolean(MinimalKeyboardService.KEY_WALLPAPER_CROP, true)
        previewView.keyPreviewEnabled = prefs.getBoolean(MinimalKeyboardService.KEY_KEY_PREVIEW, true)
        previewView.spaceGlideEnabled = prefs.getBoolean(MinimalKeyboardService.KEY_SPACE_GLIDE, true)
        previewView.hapticEnabled = prefs.getBoolean(MinimalKeyboardService.KEY_HAPTIC, false)
        previewView.soundEnabled = prefs.getBoolean(MinimalKeyboardService.KEY_SOUND_ENABLED, false)
        previewView.soundStyleId = prefs.getInt(MinimalKeyboardService.KEY_SOUND_STYLE, 0)
        previewView.soundVolume = prefs.getInt(MinimalKeyboardService.KEY_SOUND_VOLUME, 50)
        previewView.vibStrengthId = prefs.getInt(MinimalKeyboardService.KEY_VIB_STRENGTH, 1)
        previewView.reloadCustomSound()
        previewView.showFnKeysRow = prefs.getBoolean(MinimalKeyboardService.KEY_FN_ROW_ENABLED, false)
        val langCode = prefs.getString(MinimalKeyboardService.KEY_KEYBOARD_LANG, LanguageLayouts.KeyboardLang.EN.code)
        previewView.setKeyboardLanguage(
            LanguageLayouts.KeyboardLang.values().firstOrNull { it.code == langCode }
                ?: LanguageLayouts.KeyboardLang.EN
        )
        previewView.reloadWallpaper()
    }

    override fun onResume() {
        super.onResume()
        updateImeStatus()
        syncPreview()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateImeStatus()
    }

    private fun isImeEnabledInSystem(imm: InputMethodManager): Boolean {
        val expectedId = ComponentName(this, MinimalKeyboardService::class.java).flattenToShortString()
        return imm.enabledInputMethodList.any { it.id == expectedId || it.packageName == packageName }
    }

    private fun updateImeStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val expectedId = ComponentName(this, MinimalKeyboardService::class.java).flattenToShortString()
        val isEnabled = isImeEnabledInSystem(imm)
        val defaultIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val isDefault = defaultIme == expectedId || defaultIme?.startsWith("$packageName/") == true

        imeStatusView.setText(
            when {
                isDefault -> R.string.ime_status_active
                isEnabled -> R.string.ime_status_enabled
                else -> R.string.ime_status_disabled
            }
        )
        setDefaultImeBtn.isEnabled = true
        onboardingCard.visibility = if (isDefault) View.GONE else View.VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode == REQUEST_PICK_WALLPAPER) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    val dest = File(filesDir, KeyboardLayoutView.WALLPAPER_FILE_NAME)
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                previewView.reloadWallpaper()
            } catch (_: Exception) {}
        } else if (requestCode == REQUEST_PICK_SOUND) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    val dest = File(filesDir, SoundFeedback.CUSTOM_SOUND_FILE)
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                getSharedPreferences(MinimalKeyboardService.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(MinimalKeyboardService.KEY_SOUND_ENABLED, true)
                    .putInt(MinimalKeyboardService.KEY_SOUND_STYLE, 4)
                    .apply()
                findViewById<Switch>(R.id.switch_sound_enabled).isChecked = true
                findViewById<RadioGroup>(R.id.rg_sound_style).check(R.id.rb_sound_custom)
                previewView.soundEnabled = true
                previewView.soundStyleId = 4
                previewView.reloadCustomSound()
                Toast.makeText(this, R.string.sound_uploaded_toast, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        hardwareMonitor.stop()
        super.onDestroy()
    }

    private fun updateStatusText(connected: Boolean) {
        statusView.setText(if (connected) R.string.status_connected else R.string.status_disconnected)
    }

    companion object {
        private const val REQUEST_PICK_WALLPAPER = 1001
        private const val REQUEST_PICK_SOUND = 1002
    }
}
