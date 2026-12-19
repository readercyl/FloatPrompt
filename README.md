# FloatPrompt · 悬浮提词

安卓手机录视频用的悬浮提词器：把台词稿置顶显示在屏幕上，悬浮在**系统原生相机**上方，不改变相机录制、不遮挡底部录制按钮。

- 平台：Android 8.0+（API 26），targetSdk 34
- 包名：`com.readercyl.floatprompt`，应用名「悬浮提词」
- 当前版本：**0.1.0**
- 技术栈：原生 Java + 系统框架 API，零第三方依赖，单 APK 约 33 KB

## 功能

| 位置 | 能力 |
| --- | --- |
| 主界面 | 输入/粘贴台词稿（自动保存）、清空；滚动速度 20–240 dp/秒、字号 14–44 sp、背景不透明度 0–90%、悬浮窗高度 25–70% 四个滑杆；开始/关闭悬浮提词 |
| 悬浮条 | 拖动左侧 `≡` 上下移动悬浮窗；`▶ / Ⅱ` 播放暂停；`A− / A+` 字号；`速− / 速+` 速度；`✕` 关闭；点文字区域也可暂停/继续；`≡` 上实时显示当前速度与字号 |
| 联动 | 悬浮窗里的调整立即写回主界面滑杆，主界面的调整也实时作用到正在显示的悬浮窗 |
| 常驻 | 显示悬浮窗期间屏幕常亮；前台服务 + 通知（通知里可直接「关闭提词」或点按返回设置） |

## 安装

首次安装需要允许未知来源应用（或 `adb install build/FloatPrompt-0.1.0.apk`）。第一次点「开始悬浮提词」会跳到系统「显示在其他应用上层」开关，打开后返回即自动开启悬浮窗并退到后台，接着打开系统相机录视频即可。

## 代码结构

```text
app/src/main/
├── AndroidManifest.xml              权限、Activity、specialUse 前台服务
├── java/com/readercyl/floatprompt/
│   ├── MainActivity.java            设置界面与权限流程
│   ├── PrompterService.java         悬浮窗、滚动引擎、通知
│   └── Prefs.java                   台词与参数的唯一存储
└── res/                             布局、配色、图形资源
scripts/build-apk.sh                 构建脚本（aapt2 → javac → d8 → zipalign → apksigner）
PRODUCT.md                           产品定义与范围
```

## 构建

```bash
bash scripts/build-apk.sh
# 产物：build/FloatPrompt-0.1.0.apk
```

依赖 JDK 17（`JAVA_HOME` 或 `~/Library/Android/jdk/*/Contents/Home`）与 Android SDK（`~/Library/Android/sdk`，含 `build-tools;34.0.0`、`platforms;android-34`）。签名密钥固定在本机 `~/.android/floatprompt.keystore`，不入库。

## 已知边界

- 悬浮窗只覆盖屏幕上部，拖到相机按钮上时会挡住该处点击，拖开即可。
- 部分厂商系统（如 MIUI/ColorOS/OriginOS）除「显示在其他应用上层」外还可能需要「后台弹出界面/自启动」类权限，否则前台服务可能被回收。
- 悬浮窗首次开启默认暂停，点 `▶` 或文字开始滚动；滚到末尾自动暂停，再点 `▶` 从头开始。
- 台词短于窗口高度时无需滚动，点播放会提示「台词已全部显示，无需滚动」。
