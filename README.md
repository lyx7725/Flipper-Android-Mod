# Flipper Android Mod

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84.svg)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.0-7F52FF.svg)](https://kotlinlang.org)
[![Gradle](https://img.shields.io/badge/Gradle-9.7.0-02303A.svg)](https://gradle.org)

## 项目简介

Flipper Android Mod 是基于官方开源项目 [flipperdevices/Flipper-Android-App](https://github.com/flipperdevices/Flipper-Android-App) 修改的第三方衍生 Android 客户端，面向 Flipper Zero 设备提供 BLE 建连、RPC 通信、数据同步与 Apps 管理等方面的体验优化与功能精简。

> 本项目为独立维护的非官方衍生版本，与 Flipper Devices Inc. 官方无任何关联，亦非官方发布产品。

## 主要特性

- **BLE 建连与串口通信优化**：重写 BLE 链路建立与重连策略，支持 `BleWriteType.NO_RESPONSE` 写入、特征粒度并发就绪以及 `Channel.CONFLATED` 请求唤醒。
- **数据同步重构**：修复断连时同步进度停留在 `Syncing 1%` 的问题，并在密钥同步流程中引入内存缓存、并发传输与 `SyncPrefetchCache`。
- **Apps 分类文件夹视图**：按功能分类折叠展示应用，支持 A-Z 索引、搜索、并发扫描 SD 卡 FAP 与本地缓存。
- **蓝牙状态感知**：识别系统蓝牙关闭状态，底栏展示 `Bluetooth Off`，主页提供 `Turn On Bluetooth` 卡片并在开启蓝牙后自动重连；连接中按钮状态为 `Connecting…`。
- **内置文件管理器增强**：改进文件列表、创建、上传与传输流程，并新增代码编辑器 `CodeEditor`。
- **独立包名共存**：使用 `com.flipperdevices.app.mod` 包名，可与官方原版 Flipper App 在同一台设备上同时安装。

## 与上游的区别

相比上游 `flipperdevices/Flipper-Android-App`，本仓库包含以下具体改动：

| 模块 | 改动说明 |
| :--- | :--- |
| **BLE 传输与链路建立** | `BLEConnectionDeviceHelper` / `BleLinkEstablisher` / `AndroidBleLinkOps` 将 `2500ms` 直连与并发 `autoConnect` + 低延迟扫描（`SCAN_MODE_LOW_LATENCY`）结合；已配对设备跳过 `2000ms` `waitForBonding` 延迟，建连后优先请求 `BleGattConnectionPriority.HIGH`；缩短 `MTU_TIMEOUT_MS`（`1000ms`）与 `DISCOVER_SERVICES_TIMEOUT_MS`（`10000ms`）；加入 `FBluetoothDisabledException` 状态识别。 |
| **RPC 与串口吞吐** | `FSerialUnsafeApiImpl` 在特征支持时使用 `BleWriteType.NO_RESPONSE` 并扩大 RX `MutableSharedFlow` 容量（`64`）；`FSerialOverflowThrottler` 合并等待窗口设为 `2ms`；`FZeroDeviceApiImpl` 改用按 `FDeviceFeature` 粒度的 `CompletableDeferred` 并发创建；`FRequestStorage` 采用 `Channel.CONFLATED` 替换 `100ms` 轮询；`FStorageInfoFeatureApiImpl` 并发查询 `/ext/` 与 `/int/`；`FapManifestsLoader` 使用 `Semaphore(4)` 并发下载。 |
| **数据同步** | `SynchronizationTask`、`KeysSynchronization`、`FolderKeySynchronization`、`ManifestStorage` 与 `SyncPrefetchCache` 重写同步流程，避免未就绪时卡在 `1%`，支持并发校验与传输。 |
| **Apps 页面** | `components/bottombar/impl` 新增 `AppsScreen`、`AppsCategorizer` 与 `FapAppsRepository`（`Semaphore(4)` 并发扫描 SD 卡），统一采用 Flipper 图标命名（如 `USB` 替代 `BadUSB`），支持分类折叠、A-Z 索引与搜索。 |
| **主页与精简项** | `components/info/impl` 移除固件更新/安装卡片（`updaterCardApi`），修复协议版本 `null` 时短暂误判为 `DEPRECATED_FLIPPER` 导致闪现 `Outdated firmware version` 弹窗的问题；完整移除 **iButton** 相关解析、存档、模拟与详情模块。 |
| **应用配置与签名** | `instances/android/app/build.gradle.kts` 为 `debug` 与 `release` 添加 `applicationIdSuffix = ".mod"`，并为 `release` 配置基于本机 `~/.android/debug.keystore` 的 `modDebug` 签名。 |

## 系统要求

- **运行环境**：Android 8.0（API Level 26）及以上设备
- **开发环境（从源码构建）**：
  - **JDK**：JDK 21（`JavaVersion.VERSION_21` / `JvmTarget.JVM_21`）
  - **Android SDK**：`compileSdk 37`、`targetSdk 36`、`minSdk 26`
  - **Gradle / AGP / Kotlin**：Gradle 9.7.0（Wrapper 自动拉取）、AGP 9.2.1、Kotlin 2.4.0
  - **内存建议**：`gradle.properties` 配置 `-Xmx8G`，建议物理内存 ≥ 16 GB

## 安装

1. 从本仓库的 GitHub Releases 页面下载 `Flipper-Android-Mod-<version>-release.apk`。
2. 在 Android 设备上允许安装未知来源应用，或通过 ADB 安装：

```bash
adb install -r Flipper-Android-Mod-1.0.0-release.apk
```

由于使用了独立的 `com.flipperdevices.app.mod` 包名，安装不会覆盖官方原版 Flipper App。

## 从源码构建

### 1. 克隆仓库与子模块

本项目包含 3 个 Git Submodule（`nfc-tools`、`flipperzero-protobuf`、`flipperzero-protobuf-metric`），克隆时需包含子模块：

```bash
git clone --recurse-submodules https://github.com/lyx7725/Flipper-Android-Mod.git
cd Flipper-Android-Mod
```

若已克隆但未拉取子模块，可执行：

```bash
git submodule update --init --recursive
```

### 2. 配置 Android SDK 路径

在仓库根目录创建或检查 `local.properties`：

```properties
sdk.dir=C:\\Users\\<YourName>\\AppData\\Local\\Android\\Sdk
```

### 3. 执行构建命令

使用 JDK 21 运行 Gradle 构建（需附加 `--no-isolated-projects` 参数）：

#### Windows (PowerShell)

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :instances:android:app:assembleDebug --no-isolated-projects
.\gradlew.bat :instances:android:app:assembleRelease --no-isolated-projects
```

#### Linux / macOS

```bash
./gradlew :instances:android:app:assembleDebug --no-isolated-projects
./gradlew :instances:android:app:assembleRelease --no-isolated-projects
```

### 4. 构建产物路径

| Build Variant | 包名 | 输出路径 |
| :--- | :--- | :--- |
| `debug` | `com.flipperdevices.app.mod` | `instances/android/app/build/outputs/apk/debug/app-debug.apk` |
| `release` | `com.flipperdevices.app.mod` | `instances/android/app/build/outputs/apk/release/app-release.apk` |
| `internal` | `com.flipperdevices.app` | `instances/android/app/build/outputs/apk/internal/app-internal.apk` |

## 常见构建问题

### 1. Wire 编译 `proto` 文件时报 `no syntax may follow trailing comment`

新版 Wire 编译器（`6.2.0`）无法解析 `components/bridge/pbutils/src/main/proto` 子模块（`flipper.proto`、`gui.proto`、`system.proto`）中的 Doxygen 尾随块注释 `/**< ... */`。若构建在 `:components:bridge:connection:pbutils:generateCommonMainProtos` 失败，可在构建前将该子模块内的 `/**< ... */` 临时替换为单行注释 `// ...`：

```powershell
Get-ChildItem "components\bridge\pbutils\src\main\proto\*.proto" | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $u = $c -replace '/\*\*<\s*(.*?)\s*\*/', '// $1'
    if ($u -ne $c) { [System.IO.File]::WriteAllText($_.FullName, $u) }
}
```

构建完成后，如需恢复子模块干净状态可执行：

```bash
git -C components/bridge/pbutils/src/main/proto checkout -- .
```

### 2. Gradle 9.7 Isolated Projects 报错

`:components:bridge:connection:sample:desktop` 在启用 `isolated-projects` 时会触发跨项目访问错误。请在执行 Gradle 命令时加上 `--no-isolated-projects`。

## 项目结构简述

```text
Flipper-Android-Mod/
├── instances/android/app/       # Android 应用入口、Manifest、变体与签名配置
├── build-logic/                 # Gradle Convention Plugins、ApkConfig 与 JDK 21 工具链配置
├── gradle/                      # Gradle Wrapper (9.7.0) 与 libs.versions.toml
└── components/
    ├── bridge/connection/       # BLE 建连、GATT 传输、串口流控与 RPC Feature 调度
    ├── bridge/synchronization/  # 密钥同步任务、Hash 比对与 SyncPrefetchCache
    ├── bridge/pbutils/          # Protobuf 编解码与 flipperzero-protobuf 子模块
    ├── bottombar/impl/          # 底部导航栏与分类文件夹 Apps 页面
    ├── info/impl/               # 主页设备状态卡片与蓝牙提示面板
    ├── connection/impl/         # 全局连接状态映射与蓝牙开关监听
    ├── filemngr/                # 内置文件管理器与 CodeEditor 代码编辑器
    ├── archive/ & keyparser/    # 密钥存档与协议解析（已移除 iButton）
    └── core/                    # 公共 UI、KTX 扩展、日志、权限与存储工具
```

## 致谢与上游声明

- 感谢 **Flipper Devices Inc.** 及 [flipperdevices/Flipper-Android-App](https://github.com/flipperdevices/Flipper-Android-App) 全体贡献者提供的开源代码与协议基础。
- 本项目与 Flipper Devices Inc. 官方无任何隶属、赞助或背书关系。

## 许可证

本项目继续遵循上游仓库的 **MIT License** 开源协议（`Copyright (c) 2020 Flipper Zero`），完整条款见 [LICENSE](LICENSE)。
