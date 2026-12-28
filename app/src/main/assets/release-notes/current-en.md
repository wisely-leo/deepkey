Changes from the previous release **v1.4.1.7**, version `1.5.0.1` (versionCode `20`).

Highlights: **merge upstream DeepKey v1.5.0 (`0ee5fc1`)**. All upstream v1.5.0 features and fixes are included while keeping every fork customization; areas that overlapped with upstream (edge-to-edge / system navigation bar) now follow the upstream implementation.

## New features and UI improvements
- **Release notes now render GitHub-flavored Markdown**: The update dialog renders the release body with the Markdown renderer added in the bundled SoftUi (headings, lists, bold, inline code, links, tables, code blocks, quotes, etc.) instead of showing raw markup; a new "What's New in This Version" entry under About shows the bundled release notes and follows the app language (Chinese / English).
- **Keyboard background seamlessly extends into the system navigation bar (upstream v1.5.0)**: The background of the normal keyboard, expanded candidate panel, Chinese 9-key layout and full emoji / clipboard pages now fills the bottom edge of the screen (with matching dark-mode candidate dividers), removing bottom color bars and scrims; navigation bar icon contrast follows light / dark mode, gesture navigation gets no extra padding, and 3-button navigation blends transparently while keeping a safe inset.
- **Chinese full-pinyin and 9-key layouts can be enabled together, with a new Space-key switch hint (upstream v1.5.0)**: The either-or restriction between the two Chinese keyboards is lifted; enable either or both in "Keyboards" (old settings migrate automatically), and the globe key cycles through English → Chinese full-pinyin → Chinese 9-key; the Space key briefly shows the target keyboard name on letter pages and restores smoothly; number / password / phone / date fields uniformly switch to the English QWERTY number page and restore on focus loss.
- **English personal dictionary and better common-word ranking (upstream v1.5.0)**: The English keyboard recalls frequently used local words (preserving capitalization and short acronyms such as `DeepKey`, `LGTM`) and common collocations; English-Chinese suggestions and emoji / kaomoji history use time-decayed ranking that protects recently used entries.
- **Chinese engine upgrade and overall speedup (upstream v1.5.0)**: The Chinese input engine is upgraded to `librime 1.19.0` with refreshed prebuilt dictionaries; cold-start loading, on-demand candidate paging and UI rendering are optimized, significantly reducing first-show latency and improving continuous typing, emoji page opening and candidate scrolling / expansion.
- **Fork customizations fully preserved**:
  - **SoftUi app UI (v1.3.28)**: Home / Keyboard Settings / Personal Data / Open Source Licenses use unified SoftUi pages and panels, with custom wallpaper and glass cards on Home.
  - **Full-screen 26-key layout and full-page bottom bar**: The bare globe / hide-keyboard icons at the bottom extend into the system navigation bar, and emoji / clipboard pages fill in bottom keys; portrait key height (90%–115%) and portrait / landscape bottom spacing are adjusted independently.
  - **Clipboard quick paste**: "Candidate bar" (fresh items for 15 seconds after copying, dismissed on typing) and "floating capsule" styles share one paste state machine; hidden automatically in password fields, and clipboard history keeps a total character cap.
  - **Space-drag cursor**: Off / move real cursor directly / preview cursor modes; preview drops the cursor on release and supports dragging a preview while a selection exists.
  - **Chinese full-pinyin editing enhancements**: In-place pinyin editing at the cursor, manual syllable splitting, long-press Backspace behavior and candidate feedback are kept; English short-word suggestions with the trimmed dictionary, consolidated 26-key correction and the independent fuzzy-pinyin toggle are kept.
  - **Selectable background blur backend**: Auto / ColorOS private blur / native window blur; native window blur forces quick paste to the candidate bar and collapses the transparent header strip above the keyboard.
  - **Parametric synthesized key sounds (p6_round, 25% volume)**: click / delete / modifier timbres synthesized in code with no bundled audio assets; emoji grid / back / category use click, Delete and repeat-delete use Delete, and the full-screen bottom bare icons are silent.
  - **Update check**: Manually checks this fork's GitHub Releases and shows the release notes.
- **Bundled SoftUi synced to v1.3.27 and new APIs actually adopted**: Panel subtitle, per-item subtitle and disabled-state support for single-choice dialogs (`SoftUi.ChoiceOption` / `SoftUi.singleChoiceDialog`), with README / license version bumps; the keyboard layout, space-drag, quick-paste and blur-backend dialogs all use the new API and the duplicate local `SoftUiChoicePanel` implementation was removed; the `GlassSync` weak-reference fix matches the earlier fork fix (`5ce44ca`).
- **Bundled SoftUi synced to v1.3.28**: Adds the dependency-free GitHub-flavored Markdown renderer `SoftUiMarkdown` and facades `SoftUi.markdownView` / `SoftUi.markdownDialog` (headings, lists, tables, code blocks, quotes, inline styles, links, etc., with the dialog using the official scroll area with automatic clipping and height limit); DeepKey's update-notes dialog and "What's New in This Version" both use the new API to render Markdown.
- **Merge adaptation notes**:
  - Edge-to-edge and system navigation bar blending follow upstream v1.5.0 (the fork's earlier standalone edge-to-edge commit is retired to avoid parallel duplicate implementations); fork features such as the full-screen 26-key bottom strip are kept.
  - "Enable both" Chinese keyboards use upstream `chineseLayouts` configuration and migration instead of the fork's old either-or layout dialog, rebuilt as a SoftUi option panel.
  - The kaomoji keyboard is drawn by the upstream unified render pipeline (`prepareFittedCentered` + `drawPreparedText`), removing the fork's old duplicate drawing code.
  - The candidate coordinator keeps both the fork's caret preview and the upstream commit selection echo.
  - Config migration keeps the fork's legacy rule: `preview_cursor_enabled → trackpad_drag_mode` (v2 step, including the boolean switch mapping).

## Fixes
- Fixed losing composition and duplicated pinyin on rotation, cross-field text mix-ups when switching quickly, selection glitches in some web input fields, missed corrections in 26-key spelling and stray spaces after English punctuation (upstream v1.5.0).
- Improved Shift combos, 9-key pinyin row fling scrolling and touch recovery after anomalies (upstream v1.5.0).
- Fixed cleared clipboard items reappearing after restart, the floating paste capsule overflowing bounds, and out-of-sync full-text view state (upstream v1.5.0).
- Fixed merge-induced missing key-type branches, duplicated kaomoji drawing, mismatched test fake signatures, incomplete layout-dialog and migration tests, and duplicated candidate state callbacks; all modules compile and unit tests are green again.

## Upgrade notes
- Same signature as v1.4.1.7, so it installs over it directly and keeps existing settings and local data; config version migrates automatically (including the old "preview cursor" switch migrating to the space-drag mode).
- The legacy either-or Chinese layout setting migrates automatically to "enable both" and can be adjusted in "Keyboards".
- System navigation bar blending now follows upstream v1.5.0; if the fork "full-screen layout" was enabled before, the bottom bare-icon strip remains active.
- Upstream prebuilt dictionaries were updated; the first Chinese keyboard invocation after upgrading performs a one-time load.
