# VesKey

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/veskey_logo.webp" alt="VesKey logo" width="192" />
</p>

Logo artwork: [HoYoverse CDN](https://fastcdn.hoyoverse.com/content-v2/hk4e/166131/637cbf59ea709e25f236b1039ba0b80d_5147141780292511785.png).

**A fully loaded Android keyboard project.** VesKey carries the KEYBOard codebase forward with a broader set of typing tools, language layouts, translation, emoji, clipboard, and customization features. It is built as a feature-rich keyboard rather than a minimalist one.

Main repository: [github.com/myzert/VesKey](https://github.com/myzert/VesKey)

## Features

- **Typing and correction:** Swipe Typing, optional automatic correction, and tappable word suggestions backed by the Android spell checker. Dictionary packs are enabled or downloaded by the user in Android settings.
- **Layouts:** English, Indonesian, Spanish, French AZERTY, German QWERTZ, Portuguese, Italian, Turkish, Dutch, Polish, Japanese Romaji, Arabic, and Russian. Choose the language's default order, QWERTY, ABC, or ZYX.
- **Translate in the current field:** Select text or leave the cursor in the chat field, choose a target language, and tap **Translate**. VesKey replaces the source only after Google returns a successful result. Translation uses a Google HTTPS request, with no local translation model or API key.
- **Emoji:** Categorized emoji picker with common skin-tone variants and keyword-based emoji suggestions in the candidate strip.
- **Clipboard:** Recent clips with persistent pins.
- **Editing and gestures:** Text-edit D-pad, cursor movement from Space, and swipe-left word deletion from Delete.
- **More keyboard tools:** Voice input, number row and numpad, long-press symbols and diacritics, function keys, themes, wallpaper, sound and haptic settings, resize, and one-handed mode.
- **Hardware support:** Automatically hide the on-screen keyboard when a USB or Bluetooth keyboard is connected.

## Build

Build the debug APK with:

```bash
./gradlew assembleDebug
```

GitHub Actions builds debug and unsigned release APKs when changes are pushed to `main` or a version tag is pushed.

## Project structure

```text
app/src/main/java/com/keyboard/app/
├── MinimalKeyboardService.kt  # Android InputMethodService and text handling
├── KeyboardLayoutView.kt      # Keyboard drawing, touch input, and panels
├── LanguageLayouts.kt         # Keyboard layouts
├── EmojiData.kt               # Emoji data
├── GoogleTranslate.kt         # Google Translate HTTPS client
├── AutoCorrector.kt           # Android spell checker integration
└── SettingsActivity.kt        # Keyboard settings
```

## License and source

VesKey is licensed under [GNU GPL v3](LICENSE).

Powered by the original [Toramadscientist/KEYBOard](https://github.com/Toramadscientist/KEYBOard) project.
