# librime bridge attribution

The files in this directory are adapted from the `native/librime-jni`
directory of [wasi-master/wmkeyboard](https://github.com/wasi-master/wmkeyboard)
(MIT License, Copyright (c) 2026 Wasi Master). The JNI entry points and
library name were renamed for this project; the deployment and session logic
follows the upstream bridge.

The build produces `libdeepkey_rime.so` from these upstream components
(all unmodified except `librime`, which applies the local patch
`patches/syllabifier-per-vertex-pruning.patch` for T9 dangling-abbreviation
pruning):

| Component | Version | License |
|---|---|---|
| librime | 1.19.0 (`49c36d6d1b637962900ac0be4e9fc78b5c09ef33`, patched) | BSD-3-Clause |
| LevelDB | librime submodule (`bb74ef73`) | BSD-3-Clause |
| marisa-trie | librime submodule (`3e87d53b`) | BSD-2-Clause |
| OpenCC | librime submodule (`025f371d`) | Apache-2.0 |
| yaml-cpp | librime submodule (`56e3bb55`) | MIT |
| Boost | 1.92.0 headers only | BSL-1.0 |

The bridge deliberately omits logging (built-in log facade compiled out), snappy
and every librime plugin, including Lua. rime-ice schemas that reference Lua
components will skip those components; the built-in pinyin engine still runs.
