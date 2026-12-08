# DeepKey

<p align="center">
  <a href="docs/branding/cover-16x9.png"><img src="docs/branding/cover-16x9.png" alt="DeepKey — Android 上的 iOS 风格键盘" width="100%"></a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white" alt="Android 9+">
  <img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="GPL-3.0">
  <img src="https://img.shields.io/badge/offline-100%25-success" alt="完全离线">
</p>

面向 Android 的极简、完全离线原生输入法（IME），采用经典的扁平键位布局与操作逻辑，纯 Kotlin + Android Views 单 Canvas 自绘实现（无 Compose，无联网权限）。

- **当前版本**：`v1.0.0 (261209)`
- **包名**：`com.copydeep.deepkey`
- **支持系统**：Android 9+（`minSdk 28` / `targetSdk 36`）
- **架构支持**：`arm64-v8a`（真机）、`x86_64`（模拟器）
- **开源协议**：[GNU GPL v3.0](LICENSE)

---

## 核心特性

- **隐私与完全离线**
  - 无 `INTERNET` 权限，全部输入处理、词库学习与剪切板记录均在本机完成。
  - 禁用 Android 云备份与换机数据迁移（`android:allowBackup="false"` + `data_extraction_rules.xml` 全域排除）。
  - 「本地数据」二级页面提供英文个人词库、中文用户词库、表情记录、颜文字记录与剪切板记录的结构化详情卡片查看与单项/一键重置。
- **中英文双语输入**
  - **英文**：QWERTY / 数字 / 符号三平面、自研本地 QuickType（词频 + bigram + 本地学习、原文格、智能大小写与字段资格判定）。
  - **中文全拼**：直连 `librime 1.17.0` + 预编译 `rime-ice`（雾凇拼音），APK 首次使用仅解压、无需本机编译；支持拼音预编辑、横向滚动候选条、可变宽展开候选网格与惯性滚动、前缀上屏，以及符号页 `^_^`（78 条自整理常用颜文字，支持本机频次置前学习）。
  - **键盘启用开关**：支持在主页「设置 → 键盘选项」多选弹窗中独立控制英文与中文键盘的启用状态（至少保留开启一个）；仅开启一个时，点按地球键保持当前布局不切换，长按功能菜单仍正常可用。
- **完整交互与高频手势**
  - 双键盘启用时点按地球键切换中/英文；长按地球键呼出三行菜单（剪切板 / 表情 / 收起，默认选中收起）。
  - 空格长按轨迹板精细移动光标（内置横竖屏步距调优）。
  - Shift 单击/双击大写锁定/和弦/斜滑、123/#+=/ABC 临时切页滑选与双指和弦、退格长按加速连发与多码点 Emoji 整组删除。
  - 统一长按拓展字符（直接长按、普通滑选、Shift 斜滑、临时切页滑选停顿均支持），含下拉取消与多指并发保护。
  - 同一输入框横竖屏旋转保留平面、表情页分类/位置、剪切板页与当前页签、Shift/Caps 与颜文字条。
- **表情与本地剪切板**
  - **表情整页**：Unicode 16.0 基础 Emoji（按系统字体动态过滤）、iOS 18 九大分类图标底栏（支持点按与按住滑动速切）、连续横向惯性滚动与按频次排序的 40 项历史区（停留在历史区点选时不重排防误触），左下角对称返回箭头与右下角退格图标。
  - **本地剪切板**：独立的「收藏」与「最近」双页 2×3 超椭圆卡片（各最多 6 条，单条支持最高 65,536 字符并自动分片安全提交）、底部页签滑动速切、长按悬浮胶囊菜单（查看全文 / 收藏 / 前移 / 后移 / 删除）、带圆润向上发送箭头的全文阅读页、底部栏原地删除确认条，以及免通知权限的键盘内悬浮胶囊操作提示（收藏 / 单删 / 清空，文案跟随当前键盘语言）。
- **直板机适配与设置中心**
  - 原生 iOS 18 风格分组卡片主页与三个独立二级页，支持中/英文多语言界面（英文默认 + 简体中文，优先跟随系统，并可在主页「设置 → 应用语言」或 Android 13+ 系统设置中切换）：
    - **设置分组（应用语言 / 键盘选项 / 键盘外观 / 本地数据）**：
      - **应用语言**：独立控制 App 界面语言（跟随系统 / 简体中文 / English），不影响键盘内部布局。
      - **键盘选项**：多选弹窗控制英文/中文键盘启用状态（至少保留一个）。
      - **键盘外观**：支持横竖屏底部空白（自动适配方向与手势/三键导航）与按键/中英候选字号实时调节及恢复默认。
      - **本地数据**：统一查看本机各分类数据概要与详情卡片，支持分类清理或整体重置。
    - **关于分组（作者信息 / 开源许可）**：
      - **作者信息**：iOS 风格弹窗卡片展示作者名称、邮箱、哔哩哔哩与作者寄语，支持长按复制。
      - **开源许可**：按组件与数据集分组列出开源声明，支持离线全文阅读随包协议。

---

## 界面预览

| 深色 · English（长按重音） | 浅色 · 简体中文 |
|---|---|
| <img src="docs/screenshots/keyboard-dark.png" alt="深色英文键盘" width="420"> | <img src="docs/screenshots/keyboard-light.png" alt="浅色中文键盘" width="420"> |

60 秒宣传片：[deepkey-promo-1080p60.mp4](docs/media/deepkey-promo-1080p60.mp4)（1080p60，GitHub 内可直接播放）

---

## 安装与启用

1. 从 [Releases](../../releases) 或构建输出获取对应架构的安装包（现代真机选择 `deepkey-v*-arm64-v8a-release.apk` 或 `deepkey-arm64-v8a-debug.apk`）。
2. 安装后打开 **DeepKey**，点击 **启用键盘** 在系统设置中勾选 DeepKey，并在输入法切换器中设为当前输入法。
3. 如使用 `adb` 安装（部分 ROM 如 ColorOS 需关闭 streaming install）：
   ```bash
   adb install --no-streaming -r dist/deepkey-v1.0.0-arm64-v8a-release.apk
   adb shell ime enable com.copydeep.deepkey/.ime.DeepKeyService
   adb shell ime set com.copydeep.deepkey/.ime.DeepKeyService
   ```

---

## 从源码构建

### 环境要求

- JDK 25（编译目标 Java 17）
- Android SDK（`compileSdk 37`，`build-tools 36.0.0`）
- 仓库已包含预编译的 `libdeepkey_rime.so` 与 `rime-ice-prebuilt.zip`，常规构建无需 NDK/CMake。

### 构建 Debug APK 与运行测试

```bash
# 运行全部 JVM 单元测试（259 项）
./gradlew :app:testDebugUnitTest --console=plain

# 构建按 ABI 分包的 Debug APK（arm64-v8a / x86_64）
./gradlew :app:assembleDebug --console=plain
# 或使用封装脚本复制到 dist/
tools/build-apk.sh
```

连接已解锁的 Android 真机后，可运行仪器测试（常规 116 项，另有按需预编译测试 1 项）：

```bash
./gradlew :app:connectedDebugAndroidTest --console=plain
```

### 构建签名 Release APK

1. 复制 [keystore.properties.example](keystore.properties.example) 为 `keystore.properties`（已被 `.gitignore` 忽略），填入你的签名证书路径、别名与密码；或设置环境变量 `DEEPKEY_STORE_FILE`、`DEEPKEY_STORE_PASSWORD`、`DEEPKEY_KEY_ALIAS`、`DEEPKEY_KEY_PASSWORD`。
2. 执行构建并验签：
   ```bash
   tools/build-apk.sh release
   ```
   产物输出至 `dist/deepkey-v<version>-{arm64-v8a,x86_64}-release.apk`。

### 通过 GitHub Actions 自动发布（可选）

推送形如 `v1.0.0` 的 tag 会触发 [`.github/workflows/release.yml`](.github/workflows/release.yml)，自动构建签名 APK 并创建 GitHub Release。使用前需在仓库 **Settings → Secrets and variables → Actions** 中配置：

- `DEEPKEY_KEYSTORE_BASE64`：签名证书文件内容的 Base64（如 `base64 -w0 deepkey-release.jks`）
- `DEEPKEY_STORE_PASSWORD`、`DEEPKEY_KEY_ALIAS`、`DEEPKEY_KEY_PASSWORD`

未配置这些 Secrets 时，工作流会输出提示并跳过发布，不会失败。

### 重建 Native 库与预编译资源（可选）

仅在升级 `librime`、修改 `native/rime/` 或更新词库/资源数据时需要：

- **Native librime**：需要 Android NDK + CMake + Ninja（`tools/rime/build-android.sh` 会自动从 `$ANDROID_HOME/{ndk,cmake}` 探测，也可用 `ANDROID_NDK` 手动指定）
  ```bash
  DEEPKEY_ABIS="arm64-v8a x86_64" tools/rime/build-android.sh
  ```
- **预编译 rime-ice**：参考 `tools/rime/prebuild-rime-ice.py` 与 `RimeDeployBuildTest.kt`。
- **数据/图标脚本**：`tools/prediction/build_english_data.py`、`tools/emoji/build_emoji_data.py`、`tools/kaomoji/build_kaomoji_data.py`、`tools/icon/build_icon_assets.py`（图标脚本需 Python `Pillow` 依赖）。

---

## 开源许可与致谢

- 本项目源代码基于 **GNU General Public License v3.0** 开源，完整文本见 [LICENSE](LICENSE)。
- 第三方开源组件、词库与数据来源的完整署名与许可证列表见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 及 APK 内 `app/src/main/assets/licenses/`，亦可直接在应用内「关于 → 开源许可」离线阅读全文。
- **免责声明**：DeepKey 为独立的开源实现，与 Apple Inc. 无任何隶属、授权或背书关系。应用不包含任何 Apple 专有字体、音效、图片或代码资源；全部字体与 Emoji 字形均由设备系统提供。
