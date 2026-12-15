# DeepKey · ColorOS blur & typing-comfort fork

Personal fork of [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey), rebased onto
upstream **v1.2.5** (`01bbe4a`). Upstream now ships a complete nine-key T9 (flick
gestures, pinyin bar, 416-syllable table, landscape panel, punctuation cycling), so this
fork no longer carries a T9 implementation of its own: the T9 keyboard, the pinyin bar
and the landscape panel are all upstream code.

Everything below is what this fork adds on top of v1.2.5.

## What is on top of upstream

| Area | Change |
|---|---|
| Backdrop blur | Real Gaussian backdrop blur on ColorOS (OPPO / OnePlus / realme), plus a **Backdrop Blur** switch in Keyboard Appearance → Effects. |
| Manual segmentation | The separator is the engine's own `'` delimiter, the same character the nine-key grid's 分隔 key writes. Long-pressing Shift inserts one at the caret and removes every manual separator on a second press; rime re-segments the spelling itself, so the fork owns no second segmentation engine. A spelling the syllable table cannot parse (`zhapisbsbsb`, abbreviation runs) still gets the delimiter, after its first whole syllable. `sanitizePinyinBuffer` keeps the delimiter alive on the way in. |
| Composing caret | The pinyin buffer is edited in place through the editor's own caret: long-press Space moves it inside the uncommitted pinyin (sliding up/down at the ends continues into the editor). Nothing is drawn above Space. The editor first has to prove it can host a caret inside its marked span; if it ends the composition on the probe or never answers, cursor moves fall back to upstream's finish-composition path instead of editing an invisible buffer. Nine-key behaves the same way: its insertion point is a raw-token index, so 分隔 and Backspace act where that caret sits. While the 26-key caret sits inside the pinyin, the candidate strip follows it: the candidates of the spelling before the caret replace the whole-buffer list, fetched through a side query that restores the live input and is dropped as soon as the buffer moves. Raw-key fields (`TYPE_NULL` class: terminals, games) skip the probe, the caret and the preview entirely, so cursor moves keep upstream's finish-composition + DPAD path. If an editor drops the composing span while its own cursor handle is dragged over the pinyin, the unchanged text is re-marked as composing and the caret follows the drag instead of ending the composition. |
| Trackpad cursor drag | Long-press Space then drag moves the editor caret like iOS. Three mutually exclusive modes in Keyboard Settings: off (upstream character-by-character stepping), **direct** (`setSelection` while dragging, no overlay), and **preview** (a floating caret lands where you release). On API 34+ editors the character boxes come from `InputConnection.requestTextBoundsInfo`; editors that refuse or times out fall back to a temporary 256-character composing region. The drag never scrolls the editor out of the visible page — iOS-style edge auto-scroll is not implemented. |
| Held Delete | Holding Delete and sliding up clears everything in the field; sliding down restores the last deleted run (8 runs of history). A bubble above the Delete key shows the pending action. |
| Clipboard peek | A newly copied text is parked for 15 seconds as a single chip at the head of the candidate strip. Tapping it commits it, typing dismisses it, and it never reappears once shown or dismissed. |
| Candidate commit feedback | Committing a candidate from the strip, the expanded panel or the landscape panel fires a dedicated `FeedbackEvent.CANDIDATE_COMMIT`, so the tap feels consistent with a key press. |

## Where the changes live

| Path | Contents |
|---|---|
| `keyboard/theme/ColorOSBlur.kt`, `KeyboardBackdrop.kt` | Blur bridge and its tuning knobs. |
| `ime/chinese/ComposingCaret.kt` | Pure insertion-point model for the 26-key pinyin buffer (leaves the hand-typed apostrophes untouched). |
| `ime/chinese/T9CaretMap.kt` | Maps a nine-key raw-token insertion point to a character offset in the composing text, and back. |
| `ime/chinese/EditorCaretTracker.kt` | Pure state machine for the editor-caret capability probe: pending → confirmed / rejected (span ended or timed out). |
| `ime/chinese/PinyinSegmentation.kt` | Display-only segmentation (`nihao` → `ni'hao`) built on the upstream syllable table; a run the table cannot read (`zhapisbsbsb`) keeps its readable head and is cut once per initial (`zha'pi's'b's'b's'b`). |
| `ime/InputController.kt`, `ime/ChineseInputController.kt` | Selection tracking inside the composing span, deletion history and caret placement. |
| `keyboard/gesture/DeleteHoldController.kt`, `KeyGestureCoordinator.kt` | Held-Delete gesture arbitration. |
| `keyboard/theme/DeleteHoldBubblePainter.kt` | The bubble drawn above Delete while it is held. |
| `keyboard/core/ClipboardPeek.kt`, `FeedbackPolicy.kt` | Peek window/label rules, the commit feedback event and the silent syllable-break tick. |
| `keyboard/KeyboardStripState.kt`, `candidate/*` | Strip ownership, the clipboard chip's layout/hit-test/painting, and strip dispatch. |
| `ime/PreviewCursor.kt`, `ime/TrackpadCursorController.kt`, `keyboard/popup/PreviewCursorPopup.kt` | Trackpad cursor drag: one session per gesture, the API 34 `requestTextBoundsInfo` path with a temporary composing-span fallback, and the preview overlay. |
| `ui/chrome/TrackpadDragDialog.kt` | Three-way single-select sheet for the trackpad drag style (off / direct / preview). |

## Blur details

- Reflection bridge over the whitelisted `com.oplus.view.ViewRootManager`; no root, no
  LSPosed, no extra permission, no network.
- One class lookup per process. On any other ROM the lookup fails once and every entry
  point becomes a permanent no-op, so the fork stays pixel-identical to upstream there.
- Covers four surfaces: main keyboard, emoji page, clipboard page and the expanded
  Chinese candidate panel. They all draw a `0xB4` scrim over the blur instead of an
  opaque background.
- Turning the switch off releases the blur drawable, restores the view's original
  background and repaints the opaque theme colors. The change is applied live through
  `KeyboardSettingsStore` → `DeepKeyService` → `KeyboardView.setSettings`.
- Tuning knobs live in `keyboard/theme/KeyboardBackdrop.kt`: `RADIUS_DP` (40dp),
  `SCRIM_ALPHA` (0xB4), `TINT_LIGHT` / `TINT_DARK`.

## Build

Same requirements as upstream: JDK 25, `compileSdk 37`, `build-tools 36.0.0`, Gradle 9.x
via the wrapper.

```bash
./gradlew :app:assembleDebug
```

Note for ARM64 build hosts: the SDK ships x86_64 `aapt2` / `aidl` / `zipalign`. Replace
them with the ARM64 builds from `Commit451/android-arm-build-tools` and set
`android.aapt2FromMavenOverride` in `~/.gradle/gradle.properties`.
`settings.gradle.kts` in this fork is the unmodified upstream file. If Maven Central or
`dl.google.com` is slow on your network, add mirrors locally and keep them out of commits.

## Release signing

The release build reads four environment variables; without all of them Gradle silently
falls back to the debug key.

```bash
export DEEPKEY_STORE_FILE=/path/to/deepkey-release.jks \
       DEEPKEY_STORE_PASSWORD=*** \
       DEEPKEY_KEY_ALIAS=deepkey \
       DEEPKEY_KEY_PASSWORD=***
./gradlew :app:assembleRelease
```

## Installing

The debug APK is signed with the debug key, which does not match the release build.
Uninstall the official build first (this clears input-method preferences):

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

The fork keeps its additions in separate files wherever possible (blur, caret model,
segmentation, DeleteHold, clipboard peek), so upstream refactors of the layout or the
painting code are the only places that should ever conflict.

## License

GPL-3.0, same as upstream. Original work © CopyDeep; fork changes carry the same license.
