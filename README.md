# Flipper Android Mod

> [!IMPORTANT]
> **声明**：本项目是基于官方开源仓库 [flipperdevices/Flipper-Android-App](https://github.com/flipperdevices/Flipper-Android-App) 修改的**非官方第三方衍生版本（Unofficial Modified Version）**，仅供个人学习与体验优化，**非 Flipper Devices Inc. 官方发布**。

## 核心改动概览

相比官方原版 `Flipper-Android-App`，本修改版包含以下核心优化与功能调整：

### 1. BLE 建连与 RPC 通信加速
- **并发建连策略**：将原本 `2500ms` 的直连流程重写为并发 `autoConnect` + 低延迟（Low-Latency）广播扫描，缩短首次与断线重连耗时。
- **消除无效退避与等待**：单次连接失败采用 `0ms` 退避立即重试；已配对（`BondState.BONDED`）设备跳过不必要的等待延迟，并缩短 `ATTACH` / `MTU` 等阶段超时，连接建立后优先请求 `BleGattConnectionPriority.HIGH`。
- **串口与 RPC 吞吐优化**：
  - 支持在设备特征允许时使用 `BleWriteType.NO_RESPONSE` 写入，并扩大 RX 接收流（`MutableSharedFlow`）缓冲容量。
  - `FZeroDeviceApiImpl` 改用按 Feature 粒度的 `CompletableDeferred` 并发就绪，消除全局互斥锁瓶颈。
  - `FRequestStorage` 使用 `Channel.CONFLATED` 替换 `100ms` 轮询等待，实现 `0ms` 唤醒响应。
  - 并发读取存储信息（`/ext/` 与 `/int/`）以及并发下载 FAP Manifests（`Semaphore(4)`），在不需要进度回调时跳过额外的 `StatRequest`。

### 2. 数据同步机制重写
- **断连卡死修复**：修复蓝牙未连接或连接断开时同步进度卡在 `Syncing 1%` 的问题。
- **同步链路提速**：在 `SynchronizationTask`、`KeysSynchronization`、`FolderKeySynchronization` 与 `ManifestStorage` 中引入内存缓存、并发下载/上传与文件哈希并发比对，并新增任务级预取缓存 `SyncPrefetchCache`。

### 3. Apps 页面重构
- **分类文件夹视图**：重构 `AppsScreen` 与 `AppsCategorizer`，新增自定义分类图标，支持按功能分类折叠展示应用。
- **图标与命名规范**：统一采用 Flipper 内置图标规范（如使用 `USB` 替代 `BadUSB`），消除旧版按钮按压时的异常边框闪烁。
- **索引与高速加载**：支持 A-Z 快速索引与搜索；通过 `FapAppsRepository` 对 SD 卡 FAP 目录进行并发扫描（`Semaphore(4)`）并结合本地缓存，大幅缩短进入 Apps 页面后的加载等待时间。

### 4. 主页、蓝牙状态与精简优化
- **蓝牙关闭状态识别**：新增系统蓝牙关闭检测（`BluetoothDisabled` / `FBluetoothDisabledException`），底栏状态展示 `Bluetooth Off`，主页提供一键开启蓝牙（`Turn On Bluetooth`）提示卡片，开启蓝牙后自动触发重连；连接中按钮显示 `Connecting…` 并禁用重复点击。
- **移除固件更新与异常弹窗**：移除主页固件更新/安装卡片（`updaterCardApi`），修复协议版本未就绪（`null`）时短暂误判为 `DEPRECATED_FLIPPER` 导致闪现 `Outdated firmware version` 弹窗的问题。
- **移除 iButton 模块**：完整移除 `IBUTTON` 相关密钥类型、解析器（`IButtonParser`）、存档分类、模拟发卡与详情界面。
- **文件管理器增强**：优化内置文件管理器传输、创建、列表与上传流程，并新增代码编辑器（`CodeEditor`）。

### 5. 独立包名共存
- 构建配置使用独立的 `applicationIdSuffix = ".mod"`，最终包名为 `com.flipperdevices.app.mod`，可与官方原版 Flipper App 在同一台 Android 设备上共存。

## 开源协议

本项目继续遵循原仓库的 **MIT License** 开源协议，详见 [LICENSE](LICENSE)。
