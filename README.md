# Flipper Android Mod

基于 [flipperdevices/Flipper-Android-App](https://github.com/flipperdevices/Flipper-Android-App) 改的安卓客户端，主要给自用，跟 Flipper 官方没关系。

改了什么：

- BLE 连接重写了一下：先直连 2.5 秒，不行就并发 autoConnect 加低延迟扫描；已配对的设备跳过等待绑定，连上后优先高连接优先级，MTU 和服务发现的超时也缩短了。
- 串口/RPC 方面用上 NO_RESPONSE 写，RX 缓冲加大，部分请求从轮询改成 Channel.CONFLATED，文件信息和 FAP 清单改成并发查。
- 同步流程重写了，之前断线偶尔会卡在 Syncing 1%，现在带一个 SyncPrefetchCache 做并发传输。
- Apps 页加了分类文件夹、A-Z 索引和搜索；首页在蓝牙关闭时显示 Bluetooth Off 和提示卡片。
- 文件管理器改了一些列表/上传/传输问题，加了个简单的代码编辑器。
- 固件更新卡片去掉了，iButton 相关代码也删了。
- 包名改成 `com.flipperdevices.app.mod`，可以和官方版一起装。

## 构建

环境：JDK 21、Android SDK（compileSdk 37 / minSdk 26）、Gradle 9.7.0（wrapper 会自己下）。

仓库带 3 个 submodule，clone 的时候记得带：

```bash
git clone --recurse-submodules https://github.com/lyx7725/Flipper-Android-Mod.git
cd Flipper-Android-Mod
```

在根目录放好 `local.properties`（`sdk.dir=...`），然后：

```powershell
.\gradlew.bat :instances:android:app:assembleDebug --no-isolated-projects
```

Linux/macOS 把 `.\gradlew.bat` 换成 `./gradlew` 就行。

注意：必须带 `--no-isolated-projects`，不然 sample 模块会报跨项目访问错误。

另外 Wire 6.2.0 解析 pbutils 子模块里的 `/**< ... */` 尾随注释会挂。如果 `:components:bridge:connection:pbutils:generateCommonMainProtos` 失败，把那些注释临时换成 `//` 再编译：

```powershell
Get-ChildItem "components\bridge\pbutils\src\main\proto\*.proto" | ForEach-Object {
    $c = Get-Content $_.FullName -Raw
    $u = $c -replace '/\*\*<\s*(.*?)\s*\*/', '// $1'
    if ($u -ne $c) { [System.IO.File]::WriteAllText($_.FullName, $u) }
}
```

编译完可以用 `git -C components/bridge/pbutils/src/main/proto checkout -- .` 恢复子模块。

Release 包目前用的是本机 `~/.android/debug.keystore` 签名（`modDebug`），只适合自己装。

## 其他

一共 3 个包名变体：debug 和 release 用 `com.flipperdevices.app.mod`，internal 还是原来的 `com.flipperdevices.app`。

原项目是 MIT 协议，这份修改同样按 MIT 发布，见 [LICENSE](LICENSE)。
