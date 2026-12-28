# DeepKey

<p align="center">
  <a href="docs/branding/cover-16x9.png"><img src="docs/branding/cover-16x9.png" alt="DeepKey — Android 极简离线原生输入法" width="100%"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/version-v1.5.0-007AFF" alt="v1.5.0">
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white" alt="Android 9+">
  <img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0">
  <img src="https://img.shields.io/badge/offline-100%25-success" alt="100% Offline">
</p>

<p align="center">
  <b>简体中文</b> · <a href="README_EN.md">English</a>
</p>

面向 Android 的极简、离线原生输入法（IME），基于 [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey) v1.4.1 的 fork。键盘延续 **iOS 18 经典扁平风格** 为视觉与交互基线，纯 Kotlin + Android Views 单 `Canvas` 自绘实现，无 Compose；应用界面改用内嵌 SoftUi，并加入全面屏布局、快捷粘贴、合成按键音等 fork 定制能力，仅面向常规直板手机。

| 项目 | 说明 |
|---|---|
| **当前版本** | `v1.5.0.1`（versionCode `20`） |
| **上游基线** | [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey) `v1.5.0` |
| **版本号说明** | 前三位为上游版本号，后续为当前 fork 基于上游版本号的 fork 版本号（不含上游小版本号），如 `1.5.0.1` = 上游 `1.5.0` + fork `1` |
| **包名** | `com.copydeep.deepkey` |
| **系统支持** | Android 9+（`minSdk 28` / `targetSdk 36`） |
| **架构支持** | `arm64-v8a`（现代 64 位直板手机） |
| **开源协议** | [GNU GPL v3.0](LICENSE) |

> 本仓库是面向个人使用的第三方 fork：键盘与输入引擎跟随上游，应用界面与交互在本仓库定制；Releases 与问题反馈均以本 fork 为准。

---

## 界面预览

| 深色 · English（长按重音） | 浅色 · 简体中文 |
|---|---|
| <img src="docs/screenshots/keyboard-dark.png" alt="深色英文键盘" width="420"> | <img src="docs/screenshots/keyboard-light.png" alt="浅色中文键盘" width="420"> |

60 秒宣传片：[deepkey-promo-1080p60.mp4](docs/media/deepkey-promo-1080p60.mp4)（1080p60，GitHub 内可直接播放）

---

## 核心特性

### 隐私与离线
- **输入数据不离开本机**：输入引擎、词频学习与剪切板记录仅在本机运行和保存；除「关于 → 检查更新」手动访问 GitHub Releases API 外，应用不发起网络请求，不收集、不上传任何输入数据，无遥测与广告。
- **联网仅用于检查更新**：为 fork 新增的「检查更新」申请 `INTERNET` 权限，仅读取本仓库已发布版本的元数据，不会后台上传输入内容。
- **禁止云备份与换机迁移**：全局关闭系统备份与数据迁移，密码及无痕输入框自动跳过个性化学习与敏感剪切板记录。
- **本地数据透明可控**：「本地数据」页集中展示英/中词库、表情、颜文字与剪切板记录，支持分项清除或一键重置。

### 中英文双语输入
- **英文全键盘**：字母 / 数字 / 符号三平面；离线 QuickType 智能预测与本机学习，支持原文候选格、无撇号缩略词提示（如 `dont → don't`、`im → I'm`）、候选级单步拼写建议与自动大小写（不做未经选择的自动改写）。
- **中文全键盘（全拼）**：内置 `librime 1.19.0` 与预编译 `rime-ice`（雾凇拼音），开箱即用免本机编译；支持平翘舌（`zh/z`、`ch/c`、`sh/s`）与部分前后鼻音（`en/eng`、`in/ing`）双向模糊音、触点感知 26 键拼音纠错（邻键按偏与非法连按）、高频英文短词与缩写混输候选（三者均支持设置内即时独立开关）、展开候选网格、前缀上屏与离线上下文联想。
- **中文九宫格（T9）**：在「键盘布局」中可与中文全键盘独立按需勾选（英文常开，支持 0–2 套中文并存）；支持竖屏与横屏分栏布局、级联音节锁定与「选拼音」循环、四向快划与长按十字盘、常用标点连击及数字「更多」页。
- **输入框智能适配**：自动识别密码、邮箱、地址栏、数字/电话、多行文本及终端等场景，切换合适键盘形态与 Return 动作键。

### 高频手势与效率工具
- **空格长按轨迹板**：全键盘与九宫格均支持长按空格精细移动光标，按字素簇步进不拆乱复合 Emoji，首尾边界不失焦。
- **完整手势体系**：地球键点按按固定顺序轮转切换已启用键盘（切至字母页时空格键短暂显示目标键盘名，九宫格同步合并渐隐还原）、长按呼出「剪切板 / 表情 / 收起」菜单；支持 Shift 单击/大写锁定/和弦/斜滑、临时切页滑选与双指和弦、加速连删、横竖屏旋转状态保持及系统导航栏底部无缝延伸融合（图标明暗随浅/深色自动同步）。
- **表情、颜文字与本地剪切板**：内置 Unicode 17.0 基础 Emoji 整页（按系统字体动态过滤）与常用颜文字条；本地剪切板支持「收藏 / 最近」双页卡片、全文查看、底栏原地确认删除以及复制后键盘顶边悬浮胶囊一键快捷粘贴（密码框自动隐藏）。
- **独立设置中心**：支持应用界面中/英切换、键盘布局选择、声音/触感/快捷粘贴/背景模糊与模糊方式/模糊拼音/拼音纠错/英文短词候选独立开关、竖屏按键高度、横竖屏底部留白与字号实时调节，以及完整离线开源协议阅读。

### Fork 定制
- **SoftUi 应用界面**：主页、键盘设置、本地数据与开源许可改用内嵌 SoftUi v1.3.26（仅 UI 层，GPL-3.0）程序化视图构建；弹层统一为 SoftUi 面板并接入统一返回栈，关闭系统默认 Activity 转场；主页支持自选壁纸与毛玻璃卡片。
- **全面屏 26 键布局**：可选「全面屏布局」，底部地球 / 收起键盘裸图标延伸至系统导航栏；表情与剪贴板全页补齐底部地球 / 收起键盘键；竖屏、横屏底部留白独立调节。
- **剪贴板快捷粘贴**：支持「候选栏」（复制后显示 15 秒、打字消失）与「悬浮胶囊」两种样式，共用同一套粘贴状态机，密码输入框自动隐藏；使用「原生窗口模糊」时强制为「候选栏」样式（悬浮胶囊不可选）。
- **空格拖动光标**：提供「关闭 / 直接移动真实光标 / 预览光标」三种拖动方式，预览模式下松手落位，并支持选区状态下拖动预览。
- **键盘背景模糊**：可开关并自行选择模糊方式——「自动」在 ColorOS 设备上使用系统私有模糊、其他 Android 12+ 设备使用原生窗口模糊；「ColorOS 模糊」走私有接口、仅作用于键盘视图；「原生窗口模糊」走 AOSP `Window.setBackgroundBlurRadius`，作用于整个 IME 窗口——启用时快捷粘贴自动切换为「候选栏」样式（悬浮胶囊禁用），并收起键盘上方的透明头部带，窗口高度即键盘本体，不再出现越界模糊。
- **参数化合成按键音**：click / delete / modifier 三音色改为代码按阻尼正弦参数合成（不含内置音频素材），以 25% 音量经 SoundPool 预加载，未就绪时回退系统按键音；表情页格子 / 返回 / 分类点按为 click 音效，删除键及其连删为 Delete 音效，全面屏底部裸图标按键静音。
- **检查更新**：手动检查本 fork 的 GitHub Releases，展示新版本更新说明并可跳转下载页。

---

## 安装与启用

1. 前往 [Releases](https://github.com/wisely-leo/deepkey/releases) 下载最新安装包（`DeepKey-1.5.0.1.apk`）；上游原版见 [CopyDeep/deepkey Releases](https://github.com/CopyDeep/deepkey/releases)。
2. 安装后打开 **DeepKey**，点击 **启用键盘** 在系统设置中勾选 DeepKey，并在输入法切换器中设为当前输入法。
3. 可选使用 `adb` 安装（部分 ROM 如 ColorOS 需加 `--no-streaming`）：
   ```bash
   adb install --no-streaming -r DeepKey-1.5.0.1.apk
   adb shell ime enable com.copydeep.deepkey/.ime.DeepKeyService
   adb shell ime set com.copydeep.deepkey/.ime.DeepKeyService
   ```

---

## 从源码构建

### 环境要求
- JDK 25（字节码编译目标 Java 17），Android SDK（`compileSdk 37`，`build-tools 36.0.0`）。
- 仓库已内置预编译的 `libdeepkey_rime.so` 与 `rime-ice-prebuilt.zip`，常规构建无需 NDK / CMake；SoftUi 以源码形式内嵌，无额外依赖。

### 构建与测试
```bash
# 运行全部 7 模块 JVM 单元测试
./gradlew :core-contract:test testDebugUnitTest --console=plain

# 构建 Debug APK（arm64-v8a，或用 python tools/build_apk.py 输出至 dist/）
./gradlew :app:assembleDebug --console=plain
python tools/build_apk.py
```

连接已解锁的 `arm64-v8a` 真机后可运行仪器测试（设备需保持前台）：
```bash
./gradlew :app:connectedDebugAndroidTest --console=plain
```

### 自定义键盘包扩展
项目采用 7 模块「微内核宿主 + 可插拔键盘包」架构（`:core-contract`、`:engine`、`:keyboard-host`、`:packs:{en-qwerty,zh-qwerty,zh-t9}`、`:app`）。如需新增自定义语言或布局键盘包，请参阅 [自定义 KeyboardPack 开发者指南](docs/CUSTOM_KEYBOARD_PACK.md)。

### 构建签名 Release APK
复制 [keystore.properties.example](keystore.properties.example) 为 `keystore.properties` 并填写签名信息（或配置 `DEEPKEY_STORE_FILE`、`DEEPKEY_STORE_PASSWORD`、`DEEPKEY_KEY_ALIAS`、`DEEPKEY_KEY_PASSWORD`），然后运行：
```bash
python tools/build_apk.py release
```

> 可选重建：仅在升级 `librime` 或更新离线词库/图标数据时，参考 `tools/rime/`、`tools/prediction/`、`tools/emoji/`、`tools/kaomoji/` 与 `tools/icon/` 下的构建脚本。

---

## 开源许可与免责声明

- 本项目源代码基于 **GNU General Public License v3.0** 开源，完整文本见 [LICENSE](LICENSE)。
- 本仓库是基于 [CopyDeep/deepkey](https://github.com/CopyDeep/deepkey) 的第三方 fork，上游版权归原作者所有；fork 新增与修改部分同样以 GPL-3.0 发布，内嵌的 SoftUi（仅 UI 层）亦以 GPL-3.0 授权。
- 全部第三方开源组件、词库与数据来源的完整署名与协议见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 及应用内「关于 → 开源许可」。
- **免责声明**：DeepKey 为独立的开源实现，与上游作者及 Apple Inc. 均无任何隶属、授权或背书关系。应用不包含任何 Apple 专有字体、音效、图片或代码资源；字体与 Emoji 字形由设备系统提供，按键音由代码合成且不含 Apple 原始音频文件。
