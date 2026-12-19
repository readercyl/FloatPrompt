# FloatPrompt · 代码仓库规则

- 纯 Android 原生应用：Java + 系统框架 API，不引第三方库、AndroidX 或 Gradle。构建一律用 `bash scripts/build-apk.sh`，产物 `build/FloatPrompt-<版本>.apk`（`build/` 不入库）。
- 本机构建依赖：JDK 17（`JAVA_HOME`，或放在 `~/Library/Android/jdk/<版本>/Contents/Home`）；Android SDK 在 `~/Library/Android/sdk`（`build-tools;34.0.0`、`platforms;android-34`）；`adb` 在 SDK 的 `platform-tools/`。本机不依赖 Xcode。
- 签名密钥在 `~/.android/floatprompt.keystore`（别名 `floatprompt`，storepass/keypass 均为 `android`），不入库、不更换：换密钥会让已安装用户无法覆盖升级。脚本首次运行会自动生成。
- 版本号唯一真源是 `scripts/build-apk.sh` 顶部的 `VERSION_NAME`/`VERSION_CODE`（清单不写死，由 aapt2 link 注入）；临时构建可用同名环境变量覆盖。升版本改脚本顶部两值，保证 APK 文件名、清单与标签一致，且 `VERSION_CODE` 每次递增。
- 悬浮窗触摸：台词区由 `ScrollView` 的 `OnTouchListener` 自管——拖动即暂停并 1:1 `scrollBy`，轻点切换播放；不要再给 `tvScript` 挂点击，也不要让 ScrollView 原生触摸/fling 抢事件。主界面不套外层 ScrollView，输入框用 `weight=1` 自高度并靠原生内部滚动。录制联动＝`CameraManager` 占用回调 + `AudioManager` 录音回调（均 try/catch 容错，失败降级为手动），开关存 `Prefs.KEY_AUTO_LINK` 默认开；改动联动判定或触发动作需同步 README「已知边界」。
- 悬浮窗硬约束：`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE`（不抢焦点、不弹键盘）；窗口只占屏幕上部、底部给原生相机录制按钮留空间；服务必须是 `specialUse` 前台服务并带常驻通知。
- 参数唯一真源是 `SharedPreferences`（`Prefs.java`）：Activity 与 `PrompterService` 都通过监听实时双向同步，不得各存一份。滚动由 `Choreographer` 按帧驱动，速度单位 dp/秒，字号 sp，背景不透明度与窗高为百分比。
- 最低支持 Android 8.0（API 26），targetSdk 34。改动涉及权限、前台服务类型或窗口标志时，同步核对 `AndroidManifest.xml` 与 `PrompterService.startInForeground()`。
- 发布与应用内升级：公开仓库 `readercyl/FloatPrompt`；升版本必须同时递增 `versionCode` 与 `versionName` 并先用同名 `VERSION_NAME`/`VERSION_CODE` 构建；发版打 `vX.Y.Z` 标签、同名 Release 上传 `FloatPrompt-X.Y.Z.apk`（应用取第一个 `.apk` 资产），签名密钥不得更换，否则 `UpdateChecker` 的签名校验会拒绝安装。改更新源、资产命名或校验规则属于公共契约，需青城确认。发版后**不再用飞书发送安装包**（2026-12-19 起）：青城手机已能应用内升级，发布 Release 即完成交付；只有青城明确要求时才发飞书/其他渠道。
- 涉及 `miniprogram`/桌面平台规范不适用；真机行为（悬浮窗在相机上方、旋转、录制）只能在安卓设备或模拟器上验证，未验证的改动不得写成“已验证”。
- 小修小改按根宪法自行合并；涉及权限模型、窗口行为、数据结构或正式发布需青城确认。
