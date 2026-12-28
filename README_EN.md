# DeepKey

<p align="center">
  <a href="docs/branding/cover-16x9.png"><img src="docs/branding/cover-16x9.png" alt="DeepKey — Minimalist Offline Native IME for Android" width="100%"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/version-v1.5.0-007AFF" alt="v1.5.0">
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white" alt="Android 9+">
  <img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0">
  <img src="https://img.shields.io/badge/offline-100%25-success" alt="100% Offline">
</p>

<p align="center">
  <a href="README.md">简体中文</a> · <b>English</b>
</p>

A minimalist, offline native Android Input Method Editor (IME), forked from [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey) v1.5.0. The keyboard keeps the classic **iOS 18 flat** style as its visual and interaction baseline, built with pure Kotlin and Android Views on a single custom `Canvas` — no Jetpack Compose; the app UI is rebuilt on vendored SoftUi and adds fork-specific features such as fullscreen layout, quick paste, and synthesized key sounds. Designed for standard slab phones.

| Item | Details |
|---|---|
| **Version** | `v1.5.0.1` (versionCode `20`) |
| **Upstream baseline** | [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey) `v1.5.0` |
| **Version scheme** | First three segments are the upstream version; the rest is the fork version built on that upstream version (excluding upstream minor versions), e.g. `1.5.0.1` = upstream `1.5.0` + fork `1` |
| **Package** | `com.copydeep.deepkey` |
| **Android Support** | Android 9+ (`minSdk 28` / `targetSdk 36`) |
| **ABI** | `arm64-v8a` (64-bit slab phones) |
| **License** | [GNU GPL v3.0](LICENSE) |

> This repository is a personal third-party fork: the keyboard and input engine follow upstream, while the app UI and interactions are customized here; releases and issue reports should target this fork.

---

## Previews

| Dark · English (Long-Press Accents) | Light · Simplified Chinese |
|---|---|
| <img src="docs/screenshots/keyboard-dark.png" alt="Dark English Keyboard" width="420"> | <img src="docs/screenshots/keyboard-light.png" alt="Light Chinese Keyboard" width="420"> |

60-second promo video: [deepkey-promo-1080p60.mp4](docs/media/deepkey-promo-1080p60.mp4) (1080p60, playable directly on GitHub)

---

## Highlights

### Privacy & Offline
- **Input data stays on-device**: all input engines, local learning, and clipboard history run and stay entirely on-device; apart from the manual **About → Check for Updates** request to the GitHub Releases API, the app makes no network requests and collects or uploads no input data, with no telemetry or ads.
- **Network only for update checks**: the `INTERNET` permission is requested for the fork's **Check for Updates** feature, which only reads release metadata from this repository and never uploads input content in the background.
- **No cloud backup or transfer**: cloud backup and device-transfer extraction are disabled; password and incognito fields automatically opt out of learning and sensitive clipboard capture.
- **Transparent local data**: inspect and clear English/Chinese dictionaries, emoji, kaomoji, and clipboard data individually or all at once in **Personal Data**.

### Bilingual English & Chinese Input
- **English QWERTY**: letters / numbers / symbols planes with offline QuickType predictions, local learning, raw-token cell, apostrophe-free contraction suggestions (`dont → don't`, `im → I'm`), fallback 1-edit spelling suggestions, and smart auto-capitalization (never auto-rewrites unchosen words).
- **Chinese Full Pinyin (QWERTY)**: powered by `librime 1.19.0` and precompiled `rime-ice` (ready out of the box with no on-device compile); supports bidirectional `zh/z`, `ch/c`, `sh/s` and `en/eng`, `in/ing` fuzzy pinyin, touch-aware 26-key pinyin correction (adjacent-key and double-tap typos), mixed English word & contraction suggestions (all toggleable independently in settings), expandable candidate grid, prefix commits, and offline next-word prediction.
- **Chinese 9-Key (T9)**: independently toggleable alongside Chinese QWERTY in **Keyboards** (English stays enabled; enable 0–2 Chinese layouts); supports portrait and split-pane landscape layouts, cascading pinyin locking and syllable cycling, 4-way flicks and cross long-press popups, punctuation tap cycling, and a numeric More page.
- **Field-aware adaptation**: adapts keyboard layout, capitalization, predictions, and Return actions cleanly across password, email, URL, numeric/phone, multiline, and terminal fields.

### Gestures & Built-in Tools
- **Spacebar trackpad**: long-press Space on both QWERTY and T9 to glide the cursor smoothly by grapheme cluster without losing editor focus at text boundaries.
- **Full gesture suite**: tap Globe to cycle enabled keyboards in fixed order (with a brief spacebar keyboard-name hint and smooth T9 merged-spacebar reveal on letter pages) or long-press for Clipboard / Emoji / Hide; Shift tap/Caps/chord/slide, temporary page slides and 2-finger chords, accelerating grapheme-safe Backspace, seamless rotation state continuity, and edge-to-edge background extension behind the system navigation bar (auto-syncing light/dark system bar icons).
- **Emoji, Kaomoji & Local Clipboard**: full-page Unicode 17.0 emoji picker (filtered by system glyph support) and kaomoji strip; two-tab Favorites / Recent clipboard with full-text reader, inline delete confirmation, and a floating quick-paste capsule above the keyboard (automatically hidden in password fields).
- **Dedicated Settings**: independent EN/ZH app UI language, keyboard layout selector, sound/haptic/quick-paste/backdrop-blur-and-method/fuzzy-pinyin/pinyin-correction/mixed-English toggles, live portrait key-height, portrait/landscape bottom-spacing, and font-size sliders, and offline open-source licenses.

### Fork Additions
- **SoftUi app UI**: Home, Keyboard Settings, Personal Data, and Open Source Licenses are built programmatically with vendored SoftUi v1.3.26 (UI layer only, GPL-3.0); dialogs use SoftUi panels with a unified back stack, system default Activity transitions are disabled, and Home supports a custom wallpaper with glass cards.
- **Fullscreen 26-key layout**: optional **Fullscreen** layout extends the bottom bare Globe / Hide-keyboard icons into the system navigation bar; Emoji and Clipboard full pages gain bottom Globe / Hide-keyboard icons; portrait and landscape bottom spacing are adjustable independently.
- **Clipboard quick paste**: choose between **Candidate bar** (shown for 15 seconds after copying, dismissed on typing) and **Floating capsule**, sharing the same paste state machine and automatically hidden in password fields; while **Native Window Blur** is on, quick paste is forced to the Candidate bar style (the capsule option is disabled).
- **Spacebar cursor drag**: **Off / Move real caret / Preview caret** modes; Preview shows a following caret and commits on release, including while a selection exists.
- **Keyboard backdrop blur**: toggle it and pick the blur method — **Automatic** (ColorOS private blur on ColorOS devices, native window blur elsewhere), **ColorOS Blur** (private API scoped to the keyboard view), or **Native Window Blur** (AOSP `Window.setBackgroundBlurRadius` over the whole IME window; while it is on, quick paste switches to the **Candidate bar** style — the capsule is disabled — and the transparent band above the keyboard collapses, so the window is exactly the keyboard and the blur can no longer spill past it).
- **Parameterized synthesized key sounds**: click / delete / modifier tones are generated in code from damped-sine parameters (no bundled audio assets), preloaded through SoundPool at 25% volume and falling back to system key sounds when not ready; Emoji cells / Back / Category taps use click, Delete (including repeat) uses Delete, and the bottom bare icon keys are silent.
- **Update check**: manually check this fork's GitHub Releases, show release notes, and open the download page.

---

## Installation & Setup

1. Download the latest APK (`DeepKey-1.5.0.1.apk`) from [Releases](https://github.com/wisely-leo/deepkey/releases); the upstream release is available at [CopyDeep/deepkey Releases](https://github.com/CopyDeep/deepkey/releases).
2. Open **DeepKey**, tap **Enable Keyboard** in Android Settings, and select DeepKey in the input method picker.
3. Optional `adb` install (`--no-streaming` is required on some OEM ROMs such as ColorOS):
   ```bash
   adb install --no-streaming -r DeepKey-1.5.0.1.apk
   adb shell ime enable com.copydeep.deepkey/.ime.DeepKeyService
   adb shell ime set com.copydeep.deepkey/.ime.DeepKeyService
   ```

---

## Building from Source

### Requirements
- JDK 25 (Java 17 bytecode target), Android SDK (`compileSdk 37`, `build-tools 36.0.0`).
- Prebuilt `libdeepkey_rime.so` and `rime-ice-prebuilt.zip` are included; standard builds need no NDK/CMake; SoftUi is vendored as source with no extra dependencies.

### Build & Test
```bash
# Run all JVM unit tests across all 7 modules
./gradlew :core-contract:test testDebugUnitTest --console=plain

# Build arm64-v8a debug APK (or use python tools/build_apk.py to output into dist/)
./gradlew :app:assembleDebug --console=plain
python tools/build_apk.py
```

With an unlocked `arm64-v8a` device connected (kept in the foreground), run instrumentation tests:
```bash
./gradlew :app:connectedDebugAndroidTest --console=plain
```

### Custom Keyboard Packs
DeepKey uses a 7-module microkernel + pluggable pack architecture (`:core-contract`, `:engine`, `:keyboard-host`, `:packs:{en-qwerty,zh-qwerty,zh-t9}`, `:app`). To build and register a new language or layout pack, see the [Custom Keyboard Pack Developer Guide](docs/CUSTOM_KEYBOARD_PACK.md).

### Signed Release APK
Copy [keystore.properties.example](keystore.properties.example) to `keystore.properties` and fill it in (or set `DEEPKEY_STORE_FILE`, `DEEPKEY_STORE_PASSWORD`, `DEEPKEY_KEY_ALIAS`, and `DEEPKEY_KEY_PASSWORD`), then run:
```bash
python tools/build_apk.py release
```

> Optional rebuilds: only needed when upgrading `librime` or regenerating offline dictionaries/icons; see scripts under `tools/rime/`, `tools/prediction/`, `tools/emoji/`, `tools/kaomoji/`, and `tools/icon/`.

---

## License & Disclaimer

- Source code is licensed under the **GNU General Public License v3.0**; see [LICENSE](LICENSE).
- This repository is a third-party fork of [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey); upstream copyright belongs to its original authors. Fork additions and modifications are also released under GPL-3.0, and the vendored SoftUi (UI layer only) is licensed under GPL-3.0.
- Full third-party attributions are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and viewable offline in **About → Open Source Licenses**.
- **Disclaimer**: DeepKey is an independent open-source implementation and is not affiliated with, authorized, or endorsed by the upstream authors or Apple Inc. No proprietary Apple fonts, sounds, images, or code are bundled; fonts and emoji glyphs are provided by the host Android system, and key sounds are synthesized in code without Apple audio files.
