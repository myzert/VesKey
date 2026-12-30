<p align="center">
  <img src="icon-android-keyboard.svg" alt="KEYBOard Logo" width="112" height="112" />
</p>

<h1 align="center">KeyBored</h1>

<p align="center">
  Main development repository: <a href="https://github.com/myzert/KeyBored">github.com/myzert/KeyBored</a>
</p>

<p align="center">
  Lightweight, open-source Android IME for phones and tablets with automatic physical keyboard detection, Google Translate, and built-in productivity tools.
</p>

<p align="center">
  <a href="#features">Features</a> •
  <a href="#project-structure">Project Structure</a> •
  <a href="#build--setup">Build & Setup</a> •
  <a href="#license">License</a>
</p>

---

## Features

- **Lightweight** — No telemetry, contacts, or storage permissions. Translation downloads no models and needs no API key; text is sent to Google over HTTPS for translation.
- **Physical Keyboard Auto-Hide** — Detects USB OTG and Bluetooth keyboards in real time via `InputManager` and automatically hides the virtual keyboard (configurable in Settings).
- **Multilingual Layouts** — Supports **EN**, **ID**, **JA (Romaji → Hiragana)**, **AR**, and **RU**. Long-press the **Spacebar** for quick switching or the system IME picker.
- **Google Quick Translator** — Choose a target language, select text or leave the cursor in the field, then tap **Translate**. It translates the selection or current field and replaces the source only after Google returns a result. Uses a lightweight web request with no local language models or API key.
- **Auto-Correct** — Applies suggestions from the Android spell checker when a word is finished. The app bundles no dictionary; users enable a spell checker and download its language dictionary from Android settings. Available languages depend on that provider.
- **Typing Options** — Capitalizes the first letter in text fields and after sentence endings. Settings can turn auto-correct and swipe typing on or off; word suggestions stay tappable for manual replacement. Choose the language's default order, QWERTY, ABC, or ZYX.
- **Gesture Delete** — Swipe left from the Delete key to remove the word before the cursor. Swipe typing adds a space after the word and runs auto-correct.
- **More Latin Layouts** — Adds Spanish, French AZERTY, German QWERTZ, Portuguese, Italian, Turkish, Dutch, and Polish alongside English and Indonesian. Japanese Romaji, Arabic, and Russian remain available.
- **Unicode Emoji Picker** — Expanded emoji sets with common skin-tone variants, filtered through Android's system emoji font to prevent missing glyph boxes, organized into 10 category tabs.
- **Smart Input & Customization**
  - **Auto Numpad** — Triggers on numeric/phone fields or manually from the Menu Grid.
  - **Long-Press Popups** — Quick access to digits, fractions, superscripts, symbols, and Latin diacritics.
  - **Text Editing D-Pad** — Built-in `Select All`, `Copy`, `Paste`, `Delete`, plus optional Spacebar cursor glide.
  - **Interactive Resize** — Smooth drag handles directly on the keyboard or inside Settings.
  - **Themes & Audio** — Light/Dark mode, optional custom wallpaper with dynamic palette extraction, 4 click sound profiles, and 3 vibration levels.

---

## Project Structure

```text
app/src/main/
├── AndroidManifest.xml
├── res/
│   ├── xml/method.xml                 # IME metadata
│   ├── layout/                        # Keyboard & settings layouts
│   └── values(-night)/                # Light/dark themes, strings & styles
└── java/com/keyboard/app/
    ├── MinimalKeyboardService.kt      # Core InputMethodService
    ├── HardwareKeyboardMonitor.kt     # USB/BT keyboard detection
    ├── KeyboardLayoutView.kt          # Canvas rendering & touch handler
    ├── KeyboardIcons.kt               # Vector-style Canvas icons
    ├── EmojiData.kt                   # Categorized emoji dataset
    ├── KeyPopupData.kt                # Diacritics, digits & symbols
    ├── LanguageLayouts.kt             # Multilingual keymaps
    ├── TranslateData.kt               # Translation language names and codes
    ├── GoogleTranslate.kt             # Lightweight Google Translate HTTPS client
    ├── AutoCorrector.kt               # Android spell checker integration
    ├── SoundFeedback.kt               # Audio & haptic feedback
    └── SettingsActivity.kt            # Settings UI & live preview
```

---

## Build & Setup

### GitHub Actions CI
Pushing to `main` (or a `v*` tag) triggers `.github/workflows/build.yml` to build `app-debug.apk` and `app-release-unsigned.apk`, upload artifacts, and publish them to **GitHub Releases**.

### Local Build
```bash
./gradlew assembleDebug
```

### Enable via ADB
```bash
adb shell ime enable com.keyboard.app/.MinimalKeyboardService
adb shell ime set com.keyboard.app/.MinimalKeyboardService
```

---

## License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see the [LICENSE](LICENSE) file for details.

---

Powered by [Toramadscientist/KEYBOard](https://github.com/Toramadscientist/KEYBOard).
