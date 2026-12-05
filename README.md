# 口袋远程 PocketRDP

手机版 RDP 远程桌面工具 —— 为触屏而生，弥补微软官方 RD App 的种种不顺手。

**技术栈**：Kotlin + Jetpack Compose（LibChecker 式现代安卓 UI，非 Fluent 设计）+ FreeRDP 3.12 原生内核。

## 解决了微软 RD 客户端的哪些痛点

| 痛点 | 口袋远程的方案 |
| --- | --- |
| 屏幕无法横过来用 | 进入会话自动锁定横屏，一键切换；远程分辨率自动适配手机横屏 |
| 软键盘难用 | 支持输入法直接输入文字（含中文），粘贴一键同步到远程 |
| 右键/滚轮操作困难 | 单指=左键、长按=拖拽、双指=滚轮、双指捏合=缩放（0.4x–3x） |
| 常用快捷键够不着 | 底部按键栏：Ctrl/Alt/Shift/Win 点按组合，Ctrl+Alt+Del、Alt+F4、Win+D/E、F1–F12、方向键一键直达 |
| Win10 桌面只能左右二分屏 | 内置「窗口助手」：远程电脑跑一个小脚本，手机上勾选窗口一键排成 **左右双屏 / 上下双屏 / 真四象限**（见下文） |
| H264 高清 | 内核编译了 FFmpeg，支持 /gfx:AVC444 高清模式 |

## 目录结构

```
PocketRDP/
├── FreeRDP/                      # FreeRDP 3.12.0 源码（已打补丁，见下）
│   └── client/Android/Studio/    # ★ Gradle 工程根（就在这里构建）
│       ├── settings.gradle
│       ├── build.gradle          # 已改为阿里云/腾讯镜像源
│       ├── freeRDPCore/          # FreeRDP JNI 核心（含预编译好的 arm64 .so）
│       └── app/                  # ★ 口袋远程 App（Kotlin + Compose）
│           └── src/main/java/com/pocketrdp/app/
│               ├── MainActivity.kt
│               ├── data/RdpSession.kt      # 会话核心：渲染/输入/剪贴板/认证
│               ├── data/AgentClient.kt     # Windows 窗口助手客户端
│               ├── ui/HomeScreen.kt        # 连接管理
│               └── ui/SessionScreen.kt     # 会话界面 + 按键栏 + 窗口排列面板
└── windows-agent/
    └── WinSnapAgent.ps1          # Windows 端窗口助手脚本
```

## 构建要求

- JDK 17、Android SDK（API 35 + Build-Tools 35.0.0）、NDK 27.1.12297006、CMake ≥ 3.22（含 Ninja）
- 已预编译好 `freeRDPCore/src/main/jniLibs/arm64-v8a/` 下的全部原生库；如需重新编译原生库：
  ```bash
  # 在 FreeRDP 根目录（需先放好 cache/*.tar.gz 依赖包或可直连 GitHub）
  bash scripts/android-build-openssl.sh --src /tmp/ossl --dst client/Android/Studio/freeRDPCore/src/main/jniLibs \
      --sdk $ANDROID_SDK --ndk $ANDROID_NDK --arch arm64-v8a --target 21
  bash scripts/android-build-freerdp.sh --freerdp-src $(pwd) --openssl --release \
      --sdk $ANDROID_SDK --ndk $ANDROID_NDK --arch arm64-v8a --target 21
  ```

## 构建 APK

```bash
cd FreeRDP/client/Android/Studio
cp local.properties.example local.properties   # 把 sdk.dir 改成你的 SDK 路径
./gradlew assembleDebug                       # 产物: app/build/outputs/apk/debug/app-debug.apk
```

工程已全部改为国内镜像（阿里云 maven / 腾讯 gradle 发行包），无需科学上网。

## Windows 端窗口助手（真·四象限分屏）

Win10/11 自带贴靠不支持四分屏，本工具通过一个免安装脚本绕过系统限制：

1. 把 `windows-agent/WinSnapAgent.ps1` 拷到要远程的 Windows 电脑上，右键 →「使用 PowerShell 运行」；
2. 脚本窗口会显示本机局域网地址（如 `http://192.168.1.8:48952`）；
3. 在 App 主页 → 右上角设置 → 填入该地址并测试；
4. 进入会话 → 顶部工具条 →「窗口排列」→ 勾选窗口 → 一键左右双屏 / 上下双屏 / 四象限。

> 脚本不装服务、不写注册表、不需要管理员权限，关掉窗口即完全退出。
> 通信仅限局域网 HTTP，端口可用 `-Port` 参数自定义。

## 许可

- FreeRDP：Apache-2.0（JNI 部分 Mozilla-2.0），见 FreeRDP/COPYING
- 口袋远程 App 代码：Apache-2.0
