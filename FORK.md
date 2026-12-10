# DeepKey · ColorOS blur fork

Personal fork of [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey), based on
upstream `main` (`33da8d8`, the v1.0.0 release plus its README promo update) with a
small set of local features on top.

## What is on top of upstream

| Commit | Change |
|---|---|
| `feat(haptics)` | Vibrates when a candidate is committed, in both the candidate strip and the expanded Chinese panel. Uses the vibration-only path, so no key-click sound is played. |
| `feat(blur)` | Real Gaussian backdrop blur on ColorOS (OPPO / OnePlus / realme), plus a **Backdrop Blur** switch in Keyboard Appearance → Effects. |
| `docs` | This file. |

## Blur details

- Reflection bridge over the whitelisted `com.oplus.view.ViewRootManager`; no root,
  no LSPosed, no extra permission, no network.
- One class lookup per process. On any other ROM the lookup fails once and every
  entry point becomes a permanent no-op, so the fork stays pixel-identical to
  upstream there.
- Covers four surfaces: main keyboard, emoji page, clipboard page and the expanded
  Chinese candidate panel. They all draw a `0xB4` scrim over the blur instead of an
  opaque background.
- Turning the switch off releases the blur drawable, restores the view's original
  background and repaints the opaque theme colors. The change is applied live
  through `KeyboardSettingsStore` → `DeepKeyService` → `KeyboardView.setSettings`.
- Tuning knobs live in `keyboard/appearance/KeyboardBackdrop.kt`:
  `RADIUS_DP` (40dp), `SCRIM_ALPHA` (0xB4), `TINT_LIGHT` / `TINT_DARK`.

## Build

Same requirements as upstream: JDK 25, `compileSdk 37`, `build-tools 36.0.0`,
Gradle 9.x via the wrapper.

```bash
./gradlew :app:assembleDebug
```

Note for ARM64 build hosts: the SDK ships x86_64 `aapt2` / `aidl` / `zipalign`.
Replace them with the ARM64 builds from `Commit451/android-arm-build-tools` and set
`android.aapt2FromMavenOverride` in `~/.gradle/gradle.properties`.

`settings.gradle.kts` in this fork is the unmodified upstream file. If Maven Central
or `dl.google.com` is slow on your network, add mirrors locally and keep them out of
commits.

## Installing

The debug APK is signed with the debug key, which does not match the official
release. Uninstall the official build first (this clears input-method preferences):

```bash
adb uninstall com.copydeep.deepkey
adb install --no-streaming app-arm64-v8a-debug.apk
```

Then enable the IME:

```bash
adb shell ime enable com.copydeep.deepkey/.ime.DeepKeyService
adb shell ime set com.copydeep.deepkey/.ime.DeepKeyService
```

## Staying in sync with upstream

```bash
git remote add upstream https://github.com/CopyDeep/deepkey.git
git fetch upstream
git merge upstream/main
```

The blur code is isolated in `keyboard/appearance/` plus one switch row in the
appearance screen, so upstream refactors of layout or painting code are the only
places that should ever conflict.

## License

GPL-3.0, same as upstream. Original work © CopyDeep; fork changes carry the same
license.
