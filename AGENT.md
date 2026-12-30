# VesKey Development Guide

## Product direction

VesKey is a full-featured Android input method built from the KEYBOard source project. Keep the keyboard broad in tools and customization while preserving reliable typing and tablet support.

Current product areas include multilingual layouts, Swipe Typing, Android spell-checker correction and suggestions, Google Translate from the active text field, emoji, pinned clipboard history, voice input, editing tools, themes, and hardware keyboard handling.

## Implementation rules

- Keep input, rendering, settings, and hardware detection responsibilities in their existing service and view classes unless a change clearly benefits from a new focused class.
- Send normal key, space, enter, and delete actions through the active `InputConnection`. Translation must read the current field or selected text and must only replace source text after a successful response and a source recheck.
- Keep translation network work off the main thread. Do not add a local translation model or require a Google API key.
- Use Android's spell-checker provider for correction and suggestions. Do not bundle dictionary packs; users enable or download them in Android settings.
- Keep correction and suggestion features disabled for password, URI, email, and other unsuitable fields.
- Use “Swipe Typing” in user-facing labels. Keep suggestions manually selectable and automatic correction independently switchable.
- Null-check `currentInputConnection` before edits and invalidate pending asynchronous work when input fields change.
- Keep permissions limited to features the user can access. Translation is the only feature that needs internet access.

## Build

Use `./gradlew :app:assembleDebug` to build the debug APK. Keep the Gradle wrapper checked in so the project can build consistently in Code On The Go and CI.
