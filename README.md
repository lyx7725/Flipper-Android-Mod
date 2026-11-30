# Flipper Android Mod

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026%2B)-3DDC84.svg?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.0-7F52FF.svg?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Gradle](https://img.shields.io/badge/Gradle-9.7.0-02303A.svg?logo=gradle&logoColor=white)](https://gradle.org)
[![AGP](https://img.shields.io/badge/AGP-9.2.1-3DDC84.svg)](https://developer.android.com/build)
[![Compile SDK](https://img.shields.io/badge/compileSdk-37-orange.svg)](https://developer.android.com/tools/releases/platforms)

> [!IMPORTANT]
> **非官方衍生版本声明（Unofficial Modified Version）**
> 本项目是基于官方开源仓库 [flipperdevices/Flipper-Android-App](https://github.com/flipperdevices/Flipper-Android-App) 修改的**非官方第三方衍生版本**，仅供个人学习与连接/交互体验优化使用，**并非 Flipper Devices Inc. 官方发布版本**。

---

## 核心改进与特性（Features & Optimizations）

相比官方原版 `Flipper-Android-App`，本修改版围绕 **BLE 建连速度、RPC 吞吐、数据同步可靠性、Apps 分类管理、蓝牙状态交互与精简实用性** 进行了深度重构：

| 模块 | 核心改动与优化内容 |
| :--- | :--- |
| **BLE 建连与 RPC 通信** | • 重写建连策略（`BLEConnectionDeviceHelper` / `BleLinkEstablisher`）：将原 `2500ms` 直连切换为并发 `autoConnect` + 低延迟（Low-Latency）广播扫描<br>• 单次失败 `0ms` 退避立即重试；已配对设备（`BondState.BONDED`）跳过 `2000ms` 等待延迟，连接后优先请求 `BleGattConnectionPriority.HIGH`<br>• 缩短 `ATTACH`（`3500ms`）/ `MTU`（`1000ms`）等阶段超时，连接建立更迅捷<br>• 串口支持 `BleWriteType.NO_RESPONSE` 写入并扩大 RX 流缓冲；`FZeroDeviceApiImpl` 改用按 Feature 粒度的 `CompletableDeferred` 并发就绪<br>• `FRequestStorage` 用 `Channel.CONFLATED` 替换 `100ms` 轮询，实现 `0ms` 唤醒；并发读取存储（`/ext/` + `/int/`）与 FAP Manifest（`Semaphore(4)`） |
| **数据同步机制重写** | • 修复蓝牙未连接或中途断连时同步进度卡死在 `Syncing 1%` 的问题<br>• 在 `SynchronizationTask`、`KeysSynchronization`、`FolderKeySynchronization` 与 `ManifestStorage` 中引入内存缓存与并发下载/上传<br>• 新增任务级预取缓存 `SyncPrefetchCache`，显著缩短同步与哈希比对耗时 |
| **Apps 页面重构** | • 重构 `AppsScreen` 与 `AppsCategorizer`，新增自定义分类图标，按功能文件夹折叠展示应用<br>• 支持 A-Z 快速索引与关键词搜索，修复旧版按钮按压时显示过大矩形边框的视觉问题<br>• 统一采用 Flipper 内置图标规范（如 `USB` 替代 `BadUSB`）；`FapAppsRepository` 使用 `Semaphore(4)` 并发扫描 SD 卡 FAP 并结合本地缓存，大幅缩短页面加载时间 |
| **主页与蓝牙状态管理** | • 新增系统蓝牙关闭状态识别（`BluetoothDisabled` / `FBluetoothDisabledException`），底栏显示 `Bluetooth Off`<br>• 主页提供一键开启蓝牙卡片（`Turn On Bluetooth`），开启系统蓝牙后自动触发重连；连接中按钮显示 `Connecting…` 并禁用重复点击<br>• 移除固件更新/安装卡片（`updaterCardApi`），修复协议版本未就绪（`null`）时短暂误判为 `DEPRECATED_FLIPPER` 导致闪现 `Outdated firmware version` 弹窗的问题 |
| **精简与工具增强** | • 完整移除 **iButton** 相关密钥类型、解析器（`IButtonParser`）、存档分类、模拟发卡与详情页<br>• 增强内置文件管理器传输、创建、列表与上传流程，并新增代码编辑器 `CodeEditor` |
| **独立包名共存** | • `debug` 与 `release` 变体均配置 `applicationIdSuffix = ".mod"`（包名 `com.flipperdevices.app.mod`），可与官方原版 Flipper App 在同一台设备并存安装 |

---

## 环境要求（Prerequisites）

构建本项目前，请确保本地开发环境满足以下版本要求：

- **JDK**：**JDK 21**（`JavaVersion.VERSION_21` / Kotlin `JvmTarget.JVM_21`）
- **Android SDK**：
  - `compileSdk`：**37**
  - `targetSdk`：**36**
  - `minSdk`：**26**（Android 8.0+）
- **Gradle**：**9.7.0**（使用仓库自带 `./gradlew` Wrapper 自动拉取，无需手动安装）
- **Android Gradle Plugin (AGP)**：**9.2.1**
- **Kotlin / Compose Multiplatform**：Kotlin **2.4.0** / Compose Multiplatform **1.11.1**
- **内存建议**：`gradle.properties` 默认配置 `-Xmx8G` 并启用 Parallel 与 Configuration Cache，建议可用物理内存 ≥ 16 GB
- **网络与代理注意**：若处于受限网络环境，需确保 Gradle 可正常访问 Maven Central、Google Maven 及 GitHub；如需代理，请在全局 `~/.gradle/gradle.properties` 或终端环境变量中配置 `http(s).proxyHost` / `http(s).proxyPort`。

---

## 获取源码与构建指南（Build Instructions）

### 1. 克隆仓库与初始化 Submodule

本项目包含 3 个 Git Submodule（`nfc-tools`、`flipperzero-protobuf`、`flipperzero-protobuf-metric`），克隆时**必须**带上 `--recurse-submodules`：

```bash
git clone --recurse-submodules https://github.com/lyx7725/Flipper-Android-Mod.git
cd Flipper-Android-Mod
```

如果此前未使用 `--recurse-submodules` 克隆，请手动初始化并拉取子模块：

```bash
git submodule update --init --recursive
```

### 2. 配置 `local.properties`

确保项目根目录存在 `local.properties` 并指向本地 Android SDK 路径（Android Studio 打开项目时会自动生成）：

```properties
sdk.dir=C:\\Users\\<YourName>\\AppData\\Local\\Android\\Sdk
```

### 3. 编译 APK

#### Windows（PowerShell / CMD）

```powershell
# 编译 Debug 版（包名 com.flipperdevices.app.mod）
.\gradlew.bat :instances:android:app:assembleDebug

# 编译 Release 版（包名 com.flipperdevices.app.mod，默认使用 ~/.android/debug.keystore 的 modDebug 签名）
.\gradlew.bat :instances:android:app:assembleRelease

# 编译 Internal 版（包名 com.flipperdevices.app，不带 .mod 后缀）
.\gradlew.bat :instances:android:app:assembleInternal
```

#### Linux / macOS

```bash
# 编译 Debug 版
./gradlew :instances:android:app:assembleDebug

# 编译 Release 版
./gradlew :instances:android:app:assembleRelease

# 编译 Internal 版
./gradlew :instances:android:app:assembleInternal
```

> [!NOTE]
> **关于变体与签名说明**：
> - `debug` 与 `release` 在 `instances/android/app/build.gradle.kts` 中均设置了 `applicationIdSuffix = ".mod"`，可与官方原版共存。
> - `release` 变体默认配置了 `signingConfig = signingConfigs.getByName("modDebug")`，直接读取本机 `~/.android/debug.keystore`；如需使用正式签名发布，请自行在本地配置签名证书（`.jks` / `.keystore` 已在 `.gitignore` 中默认忽略，切勿提交到仓库）。
> - 可通过 `-Pcurrent_flavor_type=DEV|PROD|PERF` 指定 `BuildKonfig` 行为模式（默认 `DEV`）。

### 4. 构建产物路径与安装

编译完成后，APK 输出路径如下：

| Build Variant | 包名 (`applicationId`) | 输出 APK 路径 |
| :--- | :--- | :--- |
| **Debug** | `com.flipperdevices.app.mod` | `instances/android/app/build/outputs/apk/debug/app-debug.apk` |
| **Release** | `com.flipperdevices.app.mod` | `instances/android/app/build/outputs/apk/release/app-release.apk` |
| **Internal** | `com.flipperdevices.app` | `instances/android/app/build/outputs/apk/internal/app-internal.apk` |

使用 ADB 安装到已连接的手机或模拟器：

```bash
adb install -r instances/android/app/build/outputs/apk/debug/app-debug.apk
# 或安装 Release 版
adb install -r instances/android/app/build/outputs/apk/release/app-release.apk
```

---

## 项目结构与模块说明（Project Architecture）

```text
Flipper-Android-Mod/
├── instances/android/app/       # Android 主应用入口、Application、清单与变体/签名配置
├── build-logic/                 # Gradle Convention Plugins、ApkConfig（SDK/包名/常量）与工具链配置
├── gradle/                      # Gradle Wrapper (9.7.0) 与 libs.versions.toml 依赖目录
└── components/
    ├── bridge/                  # Flipper BLE 连接、GATT 传输、RPC 协议、Protobuf 与数据同步核心
    │   ├── connection/          # BLE 扫描/建连/重连、串口流控、RPC Feature 并发调度
    │   ├── synchronization/     # 存档密钥同步任务、Hash 比对与 SyncPrefetchCache 缓存
    │   └── pbutils/             # Protobuf 编解码与 flipperzero-protobuf 子模块
    ├── bottombar/impl/          # 底部导航栏与重构后的分类文件夹 Apps 页面
    ├── info/impl/               # 主页设备信息面板、蓝牙状态提示与连接控制卡片
    ├── connection/impl/         # 顶栏/底栏全局连接状态映射与蓝牙开关监听
    ├── filemngr/                # 内置文件管理器（目录浏览、上传/下载、CodeEditor 代码编辑）
    ├── archive/                 # 钥匙存档管理、导入与分类展示（已移除 iButton）
    ├── keyemulate/ & keyparser/ # 密钥模拟发卡与协议解析（已移除 iButton）
    └── core/                    # 公共 UI 组件、KTX 扩展、日志、权限、存储与分享工具
```

---

## 开源协议与致谢（License & Acknowledgments）

- 本项目遵循原仓库的 **MIT License** 开源协议，详见 [LICENSE](LICENSE)。
- 感谢 **Flipper Devices Inc.** 及 [flipperdevices/Flipper-Android-App](https://github.com/flipperdevices/Flipper-Android-App) 社区维护者提供优秀的开源基础架构。
