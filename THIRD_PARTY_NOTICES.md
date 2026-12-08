# Third-Party Notices & Attributions

DeepKey is licensed under the GNU General Public License v3.0 ([LICENSE](LICENSE), bundled in-app as `app/src/main/assets/licenses/deepkey-GPL-3.0.txt`).
Full copies of all bundled open-source license texts are shipped inside the APK under `app/src/main/assets/licenses/`.

## Runtime Libraries

DeepKey strips duplicate `META-INF/AL2.0` files during APK packaging and bundles the full Apache-2.0 text under `app/src/main/assets/licenses/apache-2.0.txt`:

| Component | Version / Pin | License | License File |
|---|---|---|---|
| [AndroidX Core KTX](https://developer.android.com/jetpack/androidx/releases/core) (`androidx.core:core-ktx`) | 1.19.1 | Apache-2.0 | `app/src/main/assets/licenses/apache-2.0.txt` |
| [Kotlin Standard Library](https://github.com/JetBrains/kotlin) (`kotlin-stdlib`) | Managed by AGP / Kotlin | Apache-2.0 | `app/src/main/assets/licenses/apache-2.0.txt` |

## Native Chinese Input Engine

The JNI bridge under `native/rime/` is adapted from [wasi-master/wmkeyboard](https://github.com/wasi-master/wmkeyboard) (`native/librime-jni`, MIT License; see `native/rime/NOTICE.md`, `native/rime/LICENSE-wmkeyboard-MIT.txt`, and `app/src/main/assets/licenses/wmkeyboard-MIT.txt`).

`libdeepkey_rime.so` statically links the following upstream open-source libraries (built without `glog`, `snappy`, or Lua plugins):

| Component | Version / Pin | License | License File |
|---|---|---|---|
| [librime](https://github.com/rime/librime) | 1.17.0 (`33e78140`) | BSD-3-Clause | `app/src/main/assets/licenses/librime-BSD-3-Clause.txt` |
| LevelDB | librime submodule (`99b3c03b`) | BSD-3-Clause | `app/src/main/assets/licenses/leveldb-BSD-3-Clause.txt` |
| marisa-trie | librime submodule (`3e87d53b`) | BSD-2-Clause | `app/src/main/assets/licenses/marisa-trie-BSD-2-Clause.txt` |
| OpenCC | librime submodule (`556ed224`) | Apache-2.0 | `app/src/main/assets/licenses/opencc-Apache-2.0.txt` |
| yaml-cpp | librime submodule (`2f86d137`) | MIT | `app/src/main/assets/licenses/yaml-cpp-MIT.txt` |
| Boost (headers only) | 1.92.0 | BSL-1.0 | `app/src/main/assets/licenses/boost-BSL-1.0.txt` |

## Language & Emoji Data

| Dataset | Usage in DeepKey | License | License File |
|---|---|---|---|
| [rime-ice（雾凇拼音）](https://github.com/iDvel/rime-ice) | Precompiled Simplified Chinese Pinyin schema & dictionaries (`app/src/main/assets/rime/rime-ice-prebuilt.zip`; source archive in `tools/rime/source/rime-ice.zip`). Upstream incorporates community dictionaries such as THUOCL (MIT), Tencent AI Lab word vectors (CC BY 3.0), and rime-essay (LGPL-3.0) under the rime-ice GPL-3.0 distribution. | GPL-3.0 | `app/src/main/assets/licenses/rime-ice-GPL-3.0.txt` |
| Google Books Ngram | Filtered English unigram and bigram frequency tables (`app/src/main/assets/prediction/en_words.tsv`, `en_bigrams.tsv`) | CC BY 3.0 | `app/src/main/assets/licenses/english-ngram-CC-BY-3.0.txt` |
| Unicode 16.0 `emoji-test.txt` | Base fully-qualified emoji sequence catalog (`app/src/main/assets/emoji/emoji.tsv`); rendered using the device's system emoji font | Unicode Data License | `app/src/main/assets/licenses/unicode-data-license.txt` |

## Original Assets, Fonts & Media

- **Kaomoji catalog (`app/src/main/assets/kaomoji/kaomoji.tsv`)**: Original 78-entry kaomoji list curated in `tools/kaomoji/kaomoji.txt`, distributed under DeepKey's GPL-3.0 license.
- **Launcher icon**: Original vector artwork under `tools/icon/designs/` and `app/src/main/res/`.
- **Fonts & Emoji glyphs**: DeepKey uses the Android device's system default sans-serif and system emoji fallback fonts. No font files are bundled.
- **No proprietary Apple assets**: DeepKey does not bundle SF Pro, AppleColorEmoji, iOS keyboard audio, or any Apple artwork.
