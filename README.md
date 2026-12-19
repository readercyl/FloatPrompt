# FloatPrompt · 悬浮提词

安卓手机录视频用的悬浮提词器：把台词稿置顶显示在屏幕上，悬浮在**系统原生相机**上方，不改变相机录制、不遮挡底部录制按钮。

- 平台：Android 8.0+（API 26），targetSdk 34
- 包名：`com.readercyl.floatprompt`，应用名「悬浮提词」
- 当前版本：**0.3.0**（发布源：[GitHub Releases](https://github.com/readercyl/FloatPrompt/releases)）
- 技术栈：原生 Java + 系统框架 API，零第三方依赖，单 APK 约 45 KB

## 功能

| 位置 | 能力 |
| --- | --- |
| 主界面 | 台词输入框（自占满剩余空间、内部可上下滑动，自动保存）；顶部「清空」「检查更新」；速度 20–240 dp/秒、字号 14–44 sp、背景不透明度 0–90%、悬浮窗高度 25–70% 四个紧凑滑杆；「录制时自动滚动」开关；开始/关闭悬浮提词 |
| 悬浮条 | 拖动左侧 `≡` 上下移动悬浮窗；`▶ / Ⅱ` 播放暂停；`A− / A+` 字号；`速− / 速+` 速度；`✕` 关闭；台词区上下拖动可手动翻看（拖动即暂停自动滚动），轻点台词切换暂停/继续；`≡` 上实时显示当前速度与字号 |
| 录制联动 | 默认开：检测「宿主相机被占用 + 系统麦克风正在采集」判定录制中——开始录制自动从头滚动，停止录制/退出相机自动暂停；可在主界面关闭 |
| 联动 | 悬浮窗里的调整立即写回主界面滑杆，主界面的调整也实时作用到正在显示的悬浮窗 |
| 常驻 | 显示悬浮窗期间屏幕常亮；前台服务 + 通知（通知里可直接「关闭提词」或点按返回设置） |
| 应用内升级 | 启动自动检查、也可手动点「检查更新」；读 GitHub Release 最新版 → 弹更新说明 → 下载并校验包名/签名/版本号 → 调系统安装器覆盖安装（首次需允许「安装未知应用」） |

## 安装

首次安装需要允许未知来源应用（或 `adb install build/FloatPrompt-0.3.0.apk`）。第一次点「开始悬浮提词」会跳到系统「显示在其他应用上层」开关，打开后返回即自动开启悬浮窗并退到后台，接着打开系统相机录视频即可。

后续升级：打开应用会自动检查新版本，也可点主界面「检查更新」；点「立即更新」等下载完成后在系统安装页确认覆盖安装即可。**0.1.0 没有更新模块，需手动装一次 ≥0.2.0，之后才能应用内升级。**

## 代码结构

```text
app/src/main/
├── AndroidManifest.xml              权限、Activity、specialUse 前台服务
├── java/com/readercyl/floatprompt/
│   ├── MainActivity.java            设置界面、权限流程、升级交互
│   ├── PrompterService.java         悬浮窗、滚动引擎、通知
│   ├── Prefs.java                   台词与参数的唯一存储
│   ├── UpdateChecker.java           读 GitHub Release、下载与签名/版本校验
│   └── UpdateFileProvider.java      向系统安装器只读暴露缓存里的 APK
└── res/                             布局、配色、图形资源
scripts/build-apk.sh                 构建脚本（aapt2 → javac → d8 → zipalign → apksigner）
PRODUCT.md                           产品定义与范围
```

## 构建

```bash
bash scripts/build-apk.sh
# 产物：build/FloatPrompt-<版本>.apk（当前 0.3.0）
```

## 发版（应用内升级依赖以下约定）

1. 改 `scripts/build-apk.sh` 顶部的 `VERSION_NAME`（语义化 `X.Y.Z`）与 `VERSION_CODE`（每次递增）；清单版本号由构建脚本注入，不写死在 Manifest。
2. `bash scripts/build-apk.sh` 得到 `build/FloatPrompt-X.Y.Z.apk`，签名密钥必须与旧版一致（`~/.android/floatprompt.keystore`）。
3. 推送代码并打标签 `vX.Y.Z`，在 GitHub 创建同名 Release，上传 `FloatPrompt-X.Y.Z.apk` 为资产，正文写用户版更新说明（≤100 字）。
4. 应用通过 `https://api.github.com/repos/readercyl/FloatPrompt/releases/latest` 取最新 tag 与第一个 `.apk` 资产；下载后校验包名、签名与 `versionCode` 均通过才允许调起安装器。

依赖 JDK 17（`JAVA_HOME` 或 `~/Library/Android/jdk/*/Contents/Home`）与 Android SDK（`~/Library/Android/sdk`，含 `build-tools;34.0.0`、`platforms;android-34`）。签名密钥固定在本机 `~/.android/floatprompt.keystore`，不入库。

## 已知边界

- 悬浮窗只覆盖屏幕上部，拖到相机按钮上时会挡住该处点击，拖开即可。
- 部分厂商系统（如 MIUI/ColorOS/OriginOS）除「显示在其他应用上层」外还可能需要「后台弹出界面/自启动」类权限，否则前台服务可能被回收。
- 悬浮窗首次开启默认暂停，点 `▶` 或文字开始滚动；滚到末尾自动暂停，再点 `▶` 从头开始。
- 台词短于窗口高度时无需滚动，点播放会提示「台词已全部显示，无需滚动」。
- 应用内升级不能静默安装，必须由用户在系统安装页点一次确认；GitHub API 有匿名限流（每 IP 每小时 60 次），正常使用不受影响。
- 录制联动通过公开 API 推断（相机占用回调 + 活动录音配置回调），不是相机应用的录制状态接口：相机应用关闭录音的录像、或某些 ROM 对第三方隐藏活动录音配置时不会触发，此时照常用手点 `▶`；若相机在取景阶段就占用麦克风可能提前触发。
