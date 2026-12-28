# Custom Keyboard Pack Developer Guide

DeepKey uses a 7-module **microkernel + pluggable keyboard pack** architecture so new layouts, languages, or input methods can be added as isolated Gradle modules without modifying `:keyboard-host` or breaking existing packs.

---

## 1. Module Architecture (Strict DAG)

```text
                :core-contract          (Pure JVM — zero Android dependencies)
                 /           \
           :engine        :keyboard-host  (Single-Canvas microkernel host, reusable kits,
                 \           /             shared overlay window, Emoji & Clipboard full pages)
          +-------+---------+-------+
          |            |            |
   :packs:en-qwerty  :packs:zh-qwerty  :packs:zh-t9    (Self-contained keyboard packs — zero cross-pack deps)
          \            |            /
                     :app               (Thin Android IME shell, Composition Root, Settings UI, assets & JNI)
```

### Layer Contracts
- **`:core-contract`**: Pure JVM value types (`KeyboardPackId`, `KeyPageId`, `KeyboardCapabilities`, `KeyboardPackDescriptor`, `KeyboardPackRegistry`, `KeyboardSelectionPolicy`), SPI interfaces (`KeyboardPack`, `PackInputDriver`, `PackKeyEvent`, `GlobalImeEvent`, `PackCustomEvent`, `PackSurfaceState`, `EditorGateway`, `TimerScheduler`, `MainScheduler`), and grapheme/string utilities.
- **`:engine`**: Offline English/Chinese prediction, `RimeChineseEngine` (`librime` JNI bridge), `EditorContext`/`EditorFieldProfile`, `InputSession`, `ChineseInputController`, `BaseChineseInputDriver`, and history/clipboard coordinators. Zero UI or pack dependencies.
- **`:keyboard-host`**: Pack-agnostic single-`Canvas` `KeyboardView` (two-channel `KeyboardView.Listener` emitting `PackKeyEvent` + `GlobalImeEvent`), DPI-immune `KeyboardMetrics`/`FullPageMetrics`, `SharedOverlayHost` (single window shared by callouts, accent bars, T9 popups, globe menu, and clipboard context menu), `FullPageHost` (Emoji + Clipboard), gesture & candidate controllers, reusable layout kits (`QwertyGridKit`, `QwertySymbolKit`, `StandardSymbolPresets`, `FlickGridKit`), and the host Pack SPI (`HostKeyboardPack`, `PackSurfaceExtension`, `HostKeyboardPackRegistry`).
- **`:packs:*`**: Independent keyboard pack modules. Built-in packs live under `packs/en-qwerty`, `packs/zh-qwerty`, and `packs/zh-t9`. Packs may depend on `:core-contract`, `:engine`, and `:keyboard-host`, and **never** on each other or `:app`.
- **`:app`**: Thin Android shell (`DeepKeyService` + `ImeRuntime` Composition Root + `ImeLifecycleCoordinator` + `ImeEventRouter` + `ImeResourceCoordinator`), Settings Activities, `DefaultKeyboardPacks` metadata SSOT, bundled assets, and `libdeepkey_rime.so`.

---

## 2. Adding a New Keyboard Pack (5 Steps)

The example below adds a hypothetical `:packs:de-qwerty` pack.

### Step 1 — Create the Gradle Module

Create `packs/de-qwerty/build.gradle.kts` (mirroring `packs/en-qwerty/build.gradle.kts`):

```kotlin
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.copydeep.deepkey.packs.deqwerty"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        val javaVersion = JavaVersion.toVersion(libs.versions.jvmTarget.get())
        sourceCompatibility = javaVersion
        targetCompatibility = javaVersion
    }

    lint {
        abortOnError = true
    }

    buildFeatures {
        buildConfig = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvmTarget.get()))
    }
}

dependencies {
    api(project(":core-contract"))
    implementation(project(":keyboard-host"))
    implementation(project(":engine"))
    testImplementation(libs.junit)
}
```

Register the module in `settings.gradle.kts`:

```kotlin
include(":packs:de-qwerty")
```

And add it to `app/build.gradle.kts`:

```kotlin
implementation(project(":packs:de-qwerty"))
```

### Step 2 — Implement `HostKeyboardPack`

Implement `com.copydeep.deepkey.keyboard.pack.HostKeyboardPack` in `packs/de-qwerty/src/main/kotlin/com/copydeep/deepkey/packs/deqwerty/DeQwertyPack.kt`:

- Assign a unique `KeyboardPackId("de_qwerty")`, logical `group`, and `KeyboardCapabilities` (`isAsciiSafe`, `supportsAutoCaps`, `usesComposingEngine`, `preferredLanguageTag`, plus optional `usesT9Grid` and `supportsPinyinCorrection`).
- If your pack introduces a new chrome language (e.g. `"de"` or `"ja"`), register a `KeyboardChromeLocale` via `KeyboardStrings.registerLocale("de", ...)` so Return labels, globe menu, Emoji/Clipboard full pages, and clipboard toasts localize automatically without touching `:core-contract` or `:keyboard-host` (unregistered tags fall back to `"en"`).
- Reuse `:keyboard-host` layout kits (`QwertyGridKit`, `QwertySymbolKit`, `StandardSymbolPresets`, or `FlickGridKit`) to project `List<KeyRect>` in `buildKeyRects(...)` while keeping your pack's letter page, accent table, and page-switching rules inside your module.
- Optionally override `spaceHintLabel(pageId)` (e.g. `"Deutsch"` on `KeyPageId.LETTERS`) and `spaceHintSpanKeyId(pageId)` (when an adjacent key should visually merge with Space during the Globe-switch hint without altering touch hit-testing).
- For standard QWERTY layouts, leave `createSurfaceExtension(host) = null` (zero extra rendering/touch overhead).
- For non-QWERTY layouts needing custom grids, auxiliary strips/panels, or custom popups (like `:packs:zh-t9`), implement `PackSurfaceExtension`, which composes four optional capability facets (`PackLayoutFacet`, `PackAuxiliaryPanelFacet`, `PackGridGestureFacet`, `PackRenderFacet`) with safe no-op defaults so you override only what your pack needs:
  - Override `onActivated()` / `onDeactivated()` for pack switch lifecycle and `frameOverride` only if your pack alters host frame metrics.
  - Reuse `host.overlayHost` (`SharedOverlayHost`) and `host.paints` (`KeyboardPaints`) for popups so everything shares the single pre-sized transparent `OverlayPopupWindow` and shared paint pool.
  - Keep `drawAboveStrip` / `drawBehindKeys` strictly **read-only** (never mutate layouts inside `onDraw`; rebuild in `onMetricsChanged` / `syncAuxiliaryLayouts` / `onStateUpdate` / `onStripItemsChanged`).
  - Communicate pack-private actions via typed `PackCustomEvent` (`host.emitPackCustomEvent(payload)`) and receive visual updates via typed `PackSurfaceState` (`onStateUpdate(payload)`).

Reference implementations:
- Standard Latin QWERTY: [EnQwertyPack.kt](../packs/en-qwerty/src/main/kotlin/com/copydeep/deepkey/packs/enqwerty/EnQwertyPack.kt)
- Composing QWERTY: [ZhQwertyPack.kt](../packs/zh-qwerty/src/main/kotlin/com/copydeep/deepkey/packs/zhqwerty/ZhQwertyPack.kt)
- Custom 9-key grid + `PackSurfaceExtension`: [ZhT9Pack.kt](../packs/zh-t9/src/main/kotlin/com/copydeep/deepkey/packs/zht9/ZhT9Pack.kt) and [ZhT9Surface.kt](../packs/zh-t9/src/main/kotlin/com/copydeep/deepkey/packs/zht9/ZhT9Surface.kt)

### Step 3 — Implement `PackInputDriver`

Implement `com.copydeep.deepkey.core.spi.PackInputDriver` to handle `PackKeyEvent` (`CharTap`, `AccentSelected`, `Delete`, `DeleteRepeatEnded`, `Space`, `Return`, `MoveCursor`, `TrackpadEnded`, `SuggestionSelected`, `CandidateSelected`, `PredictionSelected`, `KaomojiOpen`/`KaomojiSelected`/`KaomojiClosed`, `PageChanged`, `ShiftChanged`, and typed pack-private `Custom(payload: PackCustomEvent)`) as well as the lifecycle hooks `onCommitTransient(...)`, `onConfirmAuxiliaryTransient()`, `onResetAuxiliaryTransient()`, `onComposingStateChanged(...)`, and `onReset()`.

Keep the driver host interface pure Kotlin so you can unit-test every input rule on the JVM without Android or Robolectric. See [EnInputDriver.kt](../packs/en-qwerty/src/main/kotlin/com/copydeep/deepkey/packs/enqwerty/EnInputDriver.kt) and [ZhQwertyInputDriver.kt](../packs/zh-qwerty/src/main/kotlin/com/copydeep/deepkey/packs/zhqwerty/ZhQwertyInputDriver.kt).

### Step 4 — Register in `:app` Composition Root

1. Append your pack to [DefaultKeyboardPacks.kt](../app/src/main/java/com/copydeep/deepkey/ime/DefaultKeyboardPacks.kt):
   ```kotlin
   val all: List<HostKeyboardPack> = listOf(
       EnQwertyPack,
       ZhQwertyPack,
       ZhT9Pack,
       DeQwertyPack,
   )
   ```
2. Wire your driver into `driversByPackId` in [ImeRuntime.kt](../app/src/main/java/com/copydeep/deepkey/ime/ImeRuntime.kt).
3. **Selection policy**: DeepKey uses `MultiSelectLayoutPolicy` (English QWERTY always enabled + any subset of registered Chinese packs cycled in fixed Globe-key order, persisted via `KeyboardSettingsStore.KEY_CHINESE_LAYOUTS`). If your fork introduces additional language groups, supply a custom `enabledPacksProvider` to `InputModeManager` and expose the toggles in Settings (or swap in `StandardDualLayoutPolicy` if you want mutually-exclusive dual layouts).

### Step 5 — Verify Against Project Guardrails

Run the full multi-module check before opening a PR:

```bash
./gradlew :core-contract:test testDebugUnitTest lintDebug :app:assembleDebug --console=plain
```

Verify your pack obeys all DeepKey invariants:
1. **Strict DAG**: zero imports from sibling `:packs:*` modules or `:app`.
2. **Offline & privacy**: zero network permissions, honor `isLearningAllowed()` on passwords and incognito fields.
3. **Read-only `onDraw` & zero hot-path allocations**: cache paths/layouts outside `draw*`; never call `PopupWindow.update()` during active gestures.
4. **DPI-immune geometry**: derive visual dimensions from `KeyboardMetrics` (`scaleX`/`scaleY`/`appearance.visualPtPx`) and `AdaptivePolicy.solvePortraitVertical(...)` (for custom portrait vertical frames) rather than raw `dp`/`sp`.
5. **Golden snapshot**: `KeyboardGeometrySnapshotTest` stays at zero pixel drift for existing layouts.
