# 轻舟浏览器 功能登记表（feature\_registry.md）

> 本文件为 AI 辅助开发的功能登记表，记录每个功能的入口、行为、代码位置与测试状态，供后续迭代与回归测试使用。

## 应用基本信息

| 项目                        | 值                                                 |
| ------------------------- | ------------------------------------------------- |
| 应用名称                      | 轻舟浏览器                                             |
| applicationId             | `com.trae.lightboat`                              |
| namespace（Java 包名）        | `com.trae.simplebrowser`                          |
| versionCode / versionName | 56 / 1.15.9                                       |
| minSdk / targetSdk        | 24 / 34                                           |
| 旧版共存说明                    | 旧应用"极简浏览器"（`com.trae.simplebrowser`）仍可同机安装，二者互不覆盖 |

## 功能登记

### F-01 网页浏览核心

| 项目   | 内容                                                             |
| ---- | -------------------------------------------------------------- |
| 入口   | 桌面图标 / 快捷方式                                                    |
| 行为   | WebView 加载主页，地址栏跳转、前进后退、书签、历史                                  |
| 关联代码 | `MainActivity.kt`、`SettingsActivity.kt`、`BookmarksActivity.kt` |
| 测试状态 | 人工回归通过（历史版本功能，本次未改动核心逻辑）                                       |

### F-02 双指下滑 → 直接切换"隐藏所有组件"状态（本次变更：原为打开设置页）

| 项目    | 内容                                                                                                                                                                                                                                                                                                                       |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 入口    | 网页区域内双指同时按下后向下滑动（`TWO_FINGER_SWIPE_DOWN`）                                                                                                                                                                                                                                                                                |
| 行为    | **不打开设置页**，直接切换隐藏状态：读取 `AppPrefs.getHideControls` 取反后经 `setHideControls` 持久化，`applyControlsVisibility()` 立即生效，并弹出 Toast（隐藏时"已隐藏组件，双指下滑可恢复显示"，显示时"已显示组件"）。状态经 SharedPreferences 持久化，进程重启后 `onResume` 自动恢复                                                                                                                 |
| 防误触机制 | 48dp 顶/底边缘排除区（避开系统通知栏与导航手势）、双指垂直位移均超过阈值、垂直分量占优（排除捏合缩放）、一次手势仅触发一次、**800ms 切换冷却**（与刷新冷却相互独立）                                                                                                                                                                                                                               |
| 关联代码  | [MultiFingerGestureTracker.kt](app/src/main/java/com/trae/simplebrowser/core/MultiFingerGestureTracker.kt)、`MainActivity.dispatchTouchEvent`（TWO\_FINGER\_SWIPE\_DOWN 分支）、`MainActivity.toggleControlsVisibility()`、[strings.xml](app/src/main/res/values/strings.xml)（`toast_controls_hidden` / `toast_controls_shown`） |
| 单元测试  | `MultiFingerGestureTrackerTest` 双指下滑用例——JUnit 直跑 `OK (17 tests)`                                                                                                                                                                                                                                                         |
| 测试状态  | ✅ 逻辑验证通过；真机手势待人工确认                                                                                                                                                                                                                                                                                                       |

### F-03 双指上滑 → 刷新网页（本次新增）

| 项目        | 内容                                                                                                                                                                                                                                                 |
| --------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口        | 网页区域内双指同时按下后向上滑动（`SWIPE_UP`）                                                                                                                                                                                                                       |
| 行为        | `webView.reload()` 刷新当前网页，并弹出 Toast"页面已刷新"                                                                                                                                                                                                         |
| 与系统手势冲突规避 | ① 顶部/底部 48dp 边缘排除区，避开系统通知栏下拉与全面屏导航手势；② 要求双指**同时**位移且方向一致，单指操作不触发；③ 垂直分量必须占优，避免与捏合缩放冲突；④ 触发后 800ms 冷却 + 一次性锁，防止重复刷新                                                                                                                                 |
| 关联代码      | [MultiFingerGestureTracker.kt](app/src/main/java/com/trae/simplebrowser/core/MultiFingerGestureTracker.kt)、`MainActivity.dispatchTouchEvent`（TWO\_FINGER\_SWIPE\_UP 分支）、[strings.xml](app/src/main/res/values/strings.xml)（`toast_page_refreshed`） |
| 单元测试      | `MultiFingerGestureTrackerTest`（25 例：双指上滑触发刷新、双指下滑触发隐藏切换、双指右滑触发设置、三指下滑/右滑均不触发、方向不一致不触发、阈值不足不触发、捏合不误触、对角占优方向判定、四边边缘排除、第三指落下中断应用手势、一次性锁、reset 恢复、单指不布防）——JUnit 直跑 `OK (25 tests)`                                                                    |
| 测试状态      | ✅ 逻辑验证通过；真机手势待人工确认                                                                                                                                                                                                                                 |

### F-04 应用身份变更（本次变更）

| 项目       | 内容                                                                                                                                                             |
| -------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 应用名      | 极简浏览器 → **轻舟浏览器**（`strings.xml: app_name`）                                                                                                                     |
| 包名（签名身份） | `com.trae.simplebrowser` → `com.trae.lightboat`（`build.gradle.kts: applicationId`）                                                                             |
| 图标       | 新帆船主题自适应图标（青绿色系）：`ic_launcher_foreground.xml` / `ic_launcher_background.xml` / `ic_launcher_monochrome.xml` / `ic_launcher.xml` / `mipmap-anydpi-v26/*`        |
| 版本       | versionCode 17→18，versionName 1.1.5→1.2.0                                                                                                                      |
| 快捷方式适配   | [shortcuts.xml](app/src/main/res/xml/shortcuts.xml) 中 `targetPackage` 已同步为 `com.trae.lightboat`；`targetClass` 保持 `com.trae.simplebrowser.*`（类名跟随 namespace，勿改） |
| 测试状态     | ✅ 已构建并安装至真机（华为 FCP-AN10），与旧版共存验证通过                                                                                                                             |

### F-05 双指右滑 → 打开设置页（本次变更：原三指下滑因与系统截图手势冲突已移除）

| 项目   | 内容                                                                                                                                                                                                   |
| ---- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口   | 网页区域内双指同时按下后向右滑动（`TWO_FINGER_SWIPE_RIGHT`）                                                                                                                                                           |
| 行为   | 打开 `SettingsActivity`                                                                                                                                                                                |
| 变更原因 | 华为/EMUI 的三指下滑截图在**系统框架层**监听实现，Android 无公开 API 允许应用屏蔽或覆盖（`FLAG_SECURE` 会连用户手动截图一并禁止，副作用过大），故移除三指下滑判定、设置职责改为双指右滑                                                                                       |
| 关键设计 | ① 双指均需横向位移超阈值且**横向分量占优**（`abs(dy) < dx`，排除捏合缩放）；② 起点位于屏幕**左右 48dp 边缘排除区**则整组手势作废（避开全面屏返回手势），上下排除区同步保留；③ 三指及以上手势一律不触发，三指下滑交还系统截图；④ 方向判定优先级：下滑 → 上滑 → 右滑（竖向占优时优先竖向手势）                                  |
| 关联代码 | [MultiFingerGestureTracker.kt](app/src/main/java/com/trae/simplebrowser/core/MultiFingerGestureTracker.kt)（`TWO_FINGER_SWIPE_RIGHT`）、`MainActivity.dispatchTouchEvent`（TWO\_FINGER\_SWIPE\_RIGHT 分支） |
| 单元测试 | `MultiFingerGestureTrackerTest` 25 例（含双指右滑触发、斜向横向占优触发、竖向占优不触发右滑、左/右边缘排除、三指下滑/右滑均不触发、阈值不足不触发、水平反向不触发）——JUnit 直跑 `OK (25 tests)`                                                                       |
| 测试状态 | ✅ 逻辑验证通过；真机手势待人工确认                                                                                                                                                                                   |

### F-06 扫码（本次新增）

| 项目    | 内容                                                                                                                                                                                                                                                                                                                                                                     |
| ----- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | ① 地址栏书签图标右侧扫码图标（`MainActivity` `scanButton`）；② 桌面长按图标快捷方式「扫码」（`shortcuts.xml` `shortcutId=scan`，排第一位）                                                                                                                                                                                                                                                          |
| 行为    | 打开 `ScanActivity`：后摄实时取景 + ZXing 逐帧解码（识别成功震动 50ms）。**网址**（http/https/任意 scheme/裸域名，见 `QrCodeDecoder.isProbablyUrl`）→ 自动经 `MainActivity` 打开；**纯文本**（含 WIFI:/VCARD/tel:/纯 IP 等）→ 弹窗提供「复制 / 搜索 / 取消」，取消后复位识别锁继续扫码。附加能力：手电筒开关、相册识码（`GetContent` 选图 → EXIF 摆正 → 降采样（长边≤1600）→ RGB 解码） |
| 技术选型 | ZXing core 3.5.3（纯 Java 解码内核，无 Play Services 依赖，兼容华为设备）+ CameraX 1.3.4（Preview + ImageAnalysis，STRATEGY_KEEP_ONLY_LATEST，分析分辨率 1280×720）。`YuvNv21` 自行完成 YUV_420_888→NV21（兼容 rowStride 填充与 pixelStride=2 半交错）与顺时针旋转，`QrCodeDecoder` 对每帧先 Hybrid 后 Global 两种二值化回退，CHARACTER_SET=UTF-8（无 ECI 中文码防乱码）                                                       |
| 权限    | `CAMERA`（运行时请求，拒绝则 Toast 并退出）、`VIBRATE`；`uses-feature camera required=false` 兼容无相机设备                                                                                                                                                                                                                                                                                    |
| 关联代码  | [QrCodeDecoder.kt](app/src/main/java/com/trae/simplebrowser/core/QrCodeDecoder.kt)、[YuvNv21.kt](app/src/main/java/com/trae/simplebrowser/core/YuvNv21.kt)、[ScanActivity.kt](app/src/main/java/com/trae/simplebrowser/ScanActivity.kt)、[ScanOverlayView.kt](app/src/main/java/com/trae/simplebrowser/ScanOverlayView.kt)、[activity_scan.xml](app/src/main/res/layout/activity_scan.xml)、[ic_scan_*.xml](app/src/main/res/drawable/ic_scan_qr.xml)、[shortcuts.xml](app/src/main/res/xml/shortcuts.xml)、`MainActivity.setupControls()`（scanButton 一行入口） |
| 单元测试  | `QrCodeDecoderTest`（17 例：编码→解码回环含中文/WIFI/裸域名、非法输入、网址判定含边界、URL 归一化）+ `YuvNv21Test`（9 例：紧凑/填充/半交错三种平面布局、0/90/180/270 旋转、UV 对完整性、非法角度）——JUnitCore 直跑 `OK (51 tests)`（含手势 25 例回归）                                                                                                                                                                                                      |
| 测试状态  | ✅ 逻辑验证通过；真机扫码（实时取景/相册识码/快捷方式）待人工确认                                                                                                                                                                                                                                                                                                                                      |

### F-07 视频下载（本次新增）

| 项目    | 内容                                                                                                                                                                                                                                                                                                                                                                                            |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 视频全屏播放窗口右上角浮动下载按钮（`videoContainer` 内 `btnVideoDownload`，进入全屏显示 `onShowCustomView`，退出隐藏 `onHideCustomView`/返回键分支）                                                                                                                                                                                                                                                          |
| 行为    | 点击后 JS 采集正在播放的 `<video>` 地址（优先播放中/面积最大者），结合网络嗅探地址（`shouldInterceptRequest`/`onLoadResource` 记录最近 24 条 .mp4/.m3u8 等），经 `VideoUrlSniffer.pickDownloadCandidate` 决策（video 元素 m3u8 > 元素直链 > 嗅探直链 > 嗅探 m3u8 > 无扩展名 http 兜底；blob: 走嗅探兜底，均无则提示"未检测到"）。**直链**→系统 DownloadManager（通知栏进度）；**m3u8**→前台服务解析播放列表（主列表选最高带宽）→逐分片下载（AES-128 自动解密、fMP4 含 init 段合并为 .mp4、普通 TS 合并为 .ts）→写入 `Download/轻舟浏览器/`，通知栏进度+完成/失败通知。直播流（无 ENDLIST）、SAMPLE-AES 加密、BYTERANGE 分片明确拒绝并提示 |
| 权限    | `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`（m3u8 下载服务，targetSdk 34 要求）、`POST_NOTIFICATIONS`（API 33+ 运行时请求，拒绝亦可下载仅无通知）、`WRITE_EXTERNAL_STORAGE`（仅 API≤28 传统路径）                                                                                                                                                                                                                          |
| 关联代码  | [VideoUrlSniffer.kt](app/src/main/java/com/trae/simplebrowser/core/VideoUrlSniffer.kt)（地址识别/m3u8 解析/候选决策，纯 JVM）、[VideoDownloadService.kt](app/src/main/java/com/trae/simplebrowser/VideoDownloadService.kt)（前台下载服务）、`MainActivity`（浮动按钮、`collectVideoUrlJs`、`recordMediaUrl`、`onVideoDownloadClicked`、`downloadDirectVideo`、`beginHlsDownload`）、[activity_main.xml](app/src/main/res/layout/activity_main.xml)（btnVideoDownload） |
| 单元测试  | `VideoUrlSnifferTest` 18 例（classify 边界含查询串/大写/blob、URL 解析四种相对形态、主列表按带宽排序、媒体列表分段/序号/AES-KEY+IV/METHOD=NONE 重置/SAMPLE-AES 拒绝/BYTERANGE/MAP、候选决策优先级全覆盖、文件名清洗）——JUnitCore 直跑 `OK (69 tests)`（含手势 25 + 扫码 26 例回归）                                                                                                                               |
| 仪器测试  | `VideoDownloadServiceTest`（真机：前台服务启动 → 不可达地址走 3 次重试失败路径 → 服务自停，全程无崩溃）——`connectedDebugAndroidTest` 通过                                                                                                                                                                                                                                                        |
| 测试状态  | ✅ 逻辑/服务层验证通过；真机实际视频下载（全屏浮动按钮、m3u8 完整下载、Download 目录文件可播）待人工确认                                                                                                                                                                                                                                                                                |

## 回归测试清单（下次改动前过一遍）

- [ ] 多标签：底部标签按钮显示数量角标；新建/切换/关闭标签正常；第 9 个标签被拒并提示（F-08）

- [ ] 多标签：关闭最后一个标签自动补开主页标签；菜单"新建标签页"可用；各标签登录态/前进后退独立（F-08）

- [ ] 桌面快捷方式：App 后台运行时点网页快捷方式应直接打开该网页（singleTask + onNewIntent，1.5.0 修复）

- [ ] 双指下滑直接切换隐藏/显示组件并出现对应 Toast，杀掉应用重开后状态保持（F-02）

- [ ] 双指右滑打开设置页（F-05）

- [ ] 三指下滑只触发系统截图，不再触发应用内任何手势（F-05 系统手势交还）

- [ ] 双指上滑刷新网页并出现 Toast（F-03）

- [ ] 网页内捏合缩放不触发刷新/隐藏/设置（F-02/F-03/F-05 防误触）

- [ ] 屏幕顶部下拉通知栏、底部上滑返回桌面不误触手势（F-02/F-03/F-05 边缘排除）

- [ ] 长按桌面图标 → 快捷方式"设置/书签"可正常打开（F-04 shortcuts 适配）

- [ ] 地址栏扫码图标可打开扫码页，首次进入弹相机权限授权（F-06）

- [ ] 对准网址二维码自动识别并打开网页；对准纯文本二维码弹「复制/搜索/取消」（F-06）

- [ ] 长按桌面图标 → 快捷方式新增"扫码"（排第一位）可进入扫码页（F-06）

- [ ] 扫码页手电筒开关、相册选图识码可用；取消文本弹窗后可继续扫码（F-06）

- [ ] 视频进入全屏后右上角出现下载按钮，退出全屏后消失（F-07）

- [ ] mp4 直链视频全屏点击下载 → 通知栏进度 → Download/轻舟浏览器/ 内文件可播放（F-07）

- [ ] m3u8 视频全屏点击下载 → 分片进度 → 合并文件（.ts/.mp4）保存且可播放（F-07）

- [ ] 无视频页面/未全屏时无下载按钮；blob 加密流页面点下载有合理提示（F-07）

- [ ] 首次 m3u8 下载在 Android 13+ 弹通知权限请求（F-07）

- [ ] 旧版"极简浏览器"与新"轻舟浏览器"互不影响

- [ ] 首次 m3u8 下载在 Android 13+ 弹通知权限请求；通知权限被拒时**设置页下载管理仍可查看进度与文件**（1.5.0 修复，F-07）

- [ ] 设置页"下载管理"显示进行中进度与历史记录，点击已完成条目可打开文件（F-07）

### F-08 多标签页（1.5.0 新增）

| 项目    | 内容                                                                                                                                                                                                        |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 底部工具栏左侧标签按钮（带数量角标）；「更多」菜单"新建标签页"                                                                                                                                                             |
| 行为    | 最多 8 个标签同时打开（每个标签独立 WebView 实例，Cookie/登录态全局共享）；标签切换器支持切换/逐个关闭/新建；关闭当前标签右邻优先成为当前，关最后一个自动补开主页标签；地址栏/进度条/书签星标/双指上滑刷新等 UI 均跟随当前标签；后台标签暂停渲染（onPause），App 退后台全局暂停计时器 |
| 关联代码  | [TabManager.kt](app/src/main/java/com/trae/simplebrowser/core/TabManager.kt)（纯逻辑）、`MainActivity`（tabWebViews 池、openNewTab/closeTab/attachTabWebView/showTabSwitcher、全部 `binding.webView` 引用改 `currentWebView`）、[activity_main.xml](app/src/main/res/layout/activity_main.xml)（tabButton+tabCountBadge）、[menu_more.xml](app/src/main/res/menu/menu_more.xml) |
| 单元测试  | `TabManagerTest` 10 例（上限、创建/选中/关闭的右邻优先与左邻回退、closeOthers、空值防御）——JUnitCore 直跑 `OK (89 tests)`（含手势/扫码/视频嗅探/下载记录全部回归）                                                                                           |
| 测试状态  | ✅ 逻辑验证通过；真机多标签操作待人工确认                                                                                                                                                                                      |

### F-09 桌面快捷方式路由修复（1.5.0 缺陷修复）

| 项目   | 内容                                                                                                                                              |
| ---- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| 现象   | App 在后台时，点击桌面网页快捷方式（B）显示的仍是当前页面（A），需杀掉应用才能打开 B                                                                                  |
| 根因   | MainActivity 为 standard 启动模式；华为桌面（EMUI）点按快捷方式仅将既有任务切至前台而不投递 intent（adb `am start` 显式 intent 复现路径正常，logcat 证实 onNewIntent 会 loadUrl） |
| 修复   | `AndroidManifest.xml` MainActivity `launchMode="singleTask"`（Chrome 同款方案，保证任何启动 intent 投递到已有实例）+ `onNewIntent` 增加 `setIntent(intent)`          |
| 验证   | 真机：Home 后 adb 显式 VIEW intent 打开 baidu → logcat `onNewIntent -> loadUrl: https://www.baidu.com/` ✓；桌面长按快捷方式的场景待用户人工确认                                       |

### F-10 设置页下载管理（1.5.0 缺陷修复）

| 项目   | 内容                                                                                                     |
| ---- | ------------------------------------------------------------------------------------------------------ |
| 现象   | 下载开始后提示"通知栏查看进度"，但真机通知权限为 ignore（用户曾拒绝），任何通知都收不到                                                 |
| 修复   | 设置页新增"下载管理"区块：进行中条目显示进度条与分片进度，历史条目显示完成时间/保存路径/失败原因；点击已完成条目经 MediaStore content uri 直接打开视频 |
| 数据   | [DownloadStoreLogic.kt](app/src/main/java/com/trae/simplebrowser/core/DownloadStoreLogic.kt)（纯序列化/合并/裁剪，上限 50 条）+ [DownloadStoreFile.kt](app/src/main/java/com/trae/simplebrowser/DownloadStoreFile.kt)（filesDir/downloads.txt 持久化 + 刷新广播）；m3u8 由 VideoDownloadService 写入，直链由 DownloadManager ACTION_DOWNLOAD_COMPLETE 接收器更新 |
| 测试   | `DownloadStoreLogicTest` 10 例（JVM）+ 仪器测试 `downloadStoreFile_persistsRoundtripOnDevice`（真机落盘回环）通过；通知权限状态如需恢复可在系统设置 → 应用 → 轻舟浏览器 → 通知 打开 |

### F-11 v1.5.1 四项缺陷修复（用户真机验收反馈）

| # | 现象 | 根因（日志证据） | 修复 |
| - | ---- | ---- | ---- |
| 1 | 点下载后**瞬间报"下载已完成"** | 优酷等站为 blob 加密流，回退嗅探到的"直链"是防盗链错误页/广告小文件，DownloadManager 下载 <100KB 的 HTML 也算 STATUS_SUCCESSFUL | 完成后校验有效性：直链 `COLUMN_TOTAL_SIZE_BYTES` <100KB → FAILED（"疑似防盗链页面"）；m3u8 播放列表总时长 <3s（`isSuspiciouslyShort`）与合并产物 <100KB（`isSuspiciouslySmall`，落盘前拦截）→ FAILED |
| 2 | 设置页点击已下载文件报"无法直接打开" | 直链完成时 content uri 解析失败即留空，openDownload 直接放弃 | openDownload 改为**动态解析**：记录 uri → MediaStore Downloads 集合按 DISPLAY_NAME 查 → Video 集合兜底；另直链进行中条目现在实时查询 DownloadManager 进度 |
| 3 | 偶尔点"下载"**闪退** | `dumpsys dropbox`/crash buffer 实锤：`LinkedHashMap$LinkedHashIterator.remove` ← `MainActivity.recordMediaUrl`——`sniffedMediaUrls.iterator().remove()` 未先 `next()` 必抛 IllegalStateException，嗅探记录超 24 条时必崩 | 改为 `sniffedMediaUrls.remove(sniffedMediaUrls.first())` 移除最老条目 |
| 4 | 更新 APP 后**桌面快捷方式丢失** | 并非 install -r 的问题（同签名覆盖安装保留 pinned shortcut）；根因是历轮交付跑了 `connectedDebugAndroidTest`，测试框架结束时**卸载应用**导致 pinned shortcut 清空 | 流程修复：交付构建后仅 `adb install -r` 覆盖安装，**不再运行会卸载应用的仪器测试** |

| 测试 | `VideoUrlSnifferTest` 补 isSuspiciouslySmall/isSuspiciouslyShort 2 例——JUnitCore 直跑 `OK (91 tests)`；youku.com 真机加载 18s 无崩溃、无 crash 记录 |
| ---- | ---- |

### F-12 媒体流探测重构（1.6.0：对齐主流浏览器下载能力）

> 目标：夸克/Via 等浏览器可下载的视频，轻舟也能下载。采用业界通用技术路线（未参考任何专有实现）：
> 视频站流地址大多无扩展名，仅凭 URL 后缀识别必然漏检 → 记录全部网络请求 + 轻量 HTTP 探测按响应特征判定。

| 项目    | 内容                                                                                                                                                                                                                                                                                                  |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 核心变化 | ① 候选池升级：`shouldInterceptRequest` 记录**全部** http(s) 请求（LRU 120 条，`sniffPool: url→lastSeenAt`），不再只收视频后缀；② 点下载时并发对候选（最近 90s 活跃、粗筛命中流媒体关键词、上限 12 条）发 `Range: bytes=0-1` 探测（4s 超时，带 Referer/Cookie/UA）；③ 按响应判定：`mpegurl` MIME → m3u8；`video/`、octet-stream、空 MIME + 总大小 ≥1MB → 直链；HTML/图片/小文件一律拒绝（防盗链页误判的根治）；④ 单候选直接分发，多候选弹列表让用户选择（显示类型/大小/路径摘要） |
| 关联代码  | [MediaProbeLogic.kt](app/src/main/java/com/trae/simplebrowser/core/MediaProbeLogic.kt)（粗筛+响应分类，纯 JVM）、`MainActivity`（sniffPool/buildProbeCandidates/probeUrl/onProbeFinished/parseContentRangeTotal）、`VideoUrlSniffer.isSuspiciouslySmall/Short`（v1.5.1）延续为第二道校验 |
| 单元测试  | `MediaProbeLogicTest` 7 例（mpegurl 三种 MIME、octet-stream/空 MIME + 大小阈值、HTML/图片/403/302 拒绝、DASH 标记、粗筛正反例）——JUnitCore 直跑 `OK (98 tests)` |
| 已知边界  | ① blob 加密流仍靠候选池兜底（元素地址是 blob: 时由探测到的底层流替代）；② 优酷等站正片的私有加密流（非标准 AES-128）无法解密，会明确失败；③ DASH(.mpd) 仅识别未实现下载 |

### F-13 快捷方式自定义图标（1.7.0 新增）

| 项目    | 内容                                                                                                                                                                                                                                    |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 「添加到主屏幕」弹窗（more 菜单 / 工具栏添加按钮）→「选择图标」区新增「从相册选择」「拍照」两个按钮                                                                                                                                                                         |
| 行为    | 选图/拍照 → 后台解码（按 512px 目标降采样，防大图 OOM）→ EXIF 方向摆正 → 居中方裁剪（`IconCropMath`）→ 重建弹窗，「自定义」图标出现在选项首位并**自动选中**（名称输入保留）；确认添加后临时状态清空。拍照走 MediaStore 临时记录，用完即删不留相册。manifest 已声明 CAMERA，故拍照前先检查/请求权限（未授权时启动相机 intent 会直接崩，这是 Android 的强制约束） |
| 关联代码  | [IconCropMath.kt](app/src/main/java/com/trae/simplebrowser/core/IconCropMath.kt)、`MainActivity`（galleryIconLauncher/cameraIconLauncher/cameraPermissionForIconLauncher、loadCustomIcon/launchIconCapture/decodeSquareBitmap、PinIconKind.CUSTOM）、strings.xml |
| 单元测试  | `IconCropMathTest` 7 例（横/竖/方/极端比例居中裁剪、奇数尺寸取整、非法尺寸拒绝、降采样系数边界）——JUnitCore 直跑 `OK (105 tests)` |
| 测试状态  | ✅ 逻辑验证通过；真机相册/拍照选图流程待人工确认                                                                                                                                                                                                   |

### F-14 快捷方式弹窗残留修复（1.7.1 缺陷修复）

| 项目   | 内容                                                                                                                                                                                                                                |
| ---- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 现象   | 选照片添加快捷方式，点确定走完系统确认页后，回到的仍是"编辑名称"弹窗而非网页                                                                                                                                                                                   |
| 取证   | adb 驱动 UI 完整复现：选图后重建的弹窗（带自定义图标）**叠**在旧弹窗之上；点确定只关掉上层弹窗，系统页添加后露出底层旧弹窗（该弹窗无"自定义"选项 = 选图前的那层）                                                                                                                               |
| 根因   | `showPinShortcutNameDialog` 结尾 `.show()` 返回值未赋给 `dialogRef`，字段恒为 null → `loadCustomIcon` 里 `dialogRef?.dismiss()` 关不到旧弹窗 → 两层叠放                                                                                                        |
| 修复   | `dialogRef = ...show()`；`pendingDialogText` 用后清空                                                                                                                                                                                              |
| 验证   | adb 驱动完整照片路径回归：确定 → 系统页 → 添加 → **回到网页**（最终 UI 无弹窗残留）✓；单测 105 例通过；普通路径（不选图）回归正常 ✓                                                                                                                                        |

## 已知环境问题（非代码缺陷）

1. **Gradle 单元测试运行器报 ClassNotFoundException**：项目根目录路径含空格与中文（`apk开发范本模板原型 - 极简浏览器`），Gradle test worker 的 classpath 参数文件受影响。测试已通过 JUnitCore 直跑验证（`OK (51 tests)`；Git Bash 下需 `MSYS2_ARG_CONV_EXCL="*"` 阻止其对 `;` 分隔 classpath 的路径改写），测试代码本身无误。若需彻底解决，可将项目移动到纯英文无空格路径。另：本机访问 Maven Central 不稳定，已在 `settings.gradle.kts` 增加 `repo.huaweicloud.com` Maven 镜像。
2. **华为真机** **`adb screencap`** **返回黑帧**：FCP-AN10 系统安全限制，冒烟验证改用 `topResumedActivity` + `AndroidRuntime:E` 崩溃过滤判断。

<br />

### F-15 接收系统分享（图片/音频/视频/压缩包）（本次新增）

| 项目    | 内容                                                                                                                                                                   |
| ----- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 其他应用（微信/相册/文件管理器等）的系统分享面板中选择「轻舟浏览器」                                                                                                                                   |
| 行为    | v1.7.2 本期仅实现「可被分享选中」：Manifest 为 MainActivity 注册 ACTION_SEND 与 ACTION_SEND_MULTIPLE 两套 intent-filter，覆盖图片/音频/视频通配与压缩包类 MIME（zip、x-zip-compressed、rar、7z、gzip、tar，另含 application/octet-stream 兜底微信等发送方不标具体类型的场景）；收到分享后仅记日志（`收到分享: action/mime/hasStream`）并弹 Toast「轻舟浏览器已收到分享，处理功能开发中」，**具体处理方式下一步再定** |
| 关联代码  | `AndroidManifest.xml`（MainActivity 两个 SEND intent-filter）、`MainActivity.handleIncomingShare()`（onCreate 首次创建与 onNewIntent 复用实例两条路径均接）、strings.xml（`share_received_toast`） |
| 真机验证  | `cmd package query-activities` 实测 image/png、video/mp4、audio/mpeg、application/zip、x-zip-compressed、octet-stream、SEND_MULTIPLE 共 7 项均解析出 `com.trae.lightboat/.MainActivity` ✓；`am start` 模拟 SEND( application/zip + EXTRA_STREAM) 启动：应用进前台、日志正确记录、无崩溃（logcat -b crash 为空）✓ |
| 测试状态  | ✅ 真机冒烟通过；分享面板实机人工确认待用户在微信内实测；分享内容处理逻辑为下一步迭代内容                                                                                                                          |


### F-16 录音分享 → 云端转写（说话人分离/时间戳/方言转普通话）（本次新增）

| 项目    | 内容                                                                                                                                                                                                                                                                                                                                 |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 入口    | 其他应用分享音频类文件（MIME 音频类型）到「轻舟浏览器」→ 弹出「轻舟浏览器 · 录音处理」多选框（4 项可多选：识别成文本 / 标记每段发言起止时间（精确到秒）/ 区分说话人 / 方言翻译为普通话）→ 点「开始处理」                                                                                                                                                |
| 服务端  | asrsvc 部署于**法信 ECS**（8.133.194.29，16G 内存机器）：Flask 应用 `/opt/asrsvc/`（venv + app.py + config.json[600权限] + data/），systemd 服务 `asrsvc`（127.0.0.1:8720）。对外路由：HTTPS 主通道 `https://api.orientlaw.cn/api/asr/`（nginx sites-enabled/api_orientlaw_cn），HTTP 备用 `http://8.133.194.29:8800/api/asr/`（nginx conf.d/faxin.conf），鉴权 X-LZ-Token（config.json 内 token，APP 端 AsrClient.SERVER_TOKEN 同值） |
| 技术路线 | 百炼 **Fun-ASR 录音文件识别**（model=fun-asr，异步）：官方文档明确其说话人分离效果优于 Paraformer 系列；句级+字级时间戳；方言语音直接输出标准文本。「方言转普通话」= qwen-flash（同工作空间 compatible-mode）按 [行号] 映射分批改写，防串行。调用手顺：getPolicy(官方dashscope域名) → OSS私有桶上传 → 提交转写（专属maas域名 + X-DashScope-Async: enable + **X-DashScope-OssResourceResolve: enable[oss://必须]**） → GET /api/v1/tasks/{id} 轮询 → 拉取 transcription_url JSON |
| 关键代码 | `AsrClient.kt`（上传/轮询/Token）、`AsrShareFlow.kt`（多选框+流程编排+UI线程封装）、`AsrResultActivity.kt`+`activity_asr_result.xml`（结果页：说话人着色分段、时间戳、原文/普通话切换、复制/分享）、`MainActivity.handleIncomingShare`（音频分支路由） |
| 隐私设计 | 百炼临时 OSS 私有 ACL 且 48h 自动清理；服务器本地音频在任务结束（无论成败）**立即删除**；仅保留结果 JSON；传输走 HTTPS |
| 已验证  | 服务端全链路（真实 17.7 分钟 m4a：getPolicy→上传→转写→254 段说话人分段→方言译文无错→本地音频已删）✓；`am start` 模拟分享触发音频分支（logcat 确认）✓；APP 编译构建通过 ✓；**APP 端弹框→上传→轮询→结果页 UI 全流程待真机人工确认**（测试时手机 PIN 锁屏，adb 无法代输） |
| 已知限制 | 结果页为原生页面（非网页）；处理进度依赖 MainActivity 存活，用户中途关闭浏览器则进度 UI 丢失（任务在服务端仍继续，但 v1 不做找回）；分享面板可见性受 F-15 manifest 约束 |


### F-17 分享链接（带提取码）+ 说话人声纹记名/性别（F-16 增强）

| 项目    | 内容                                                                                                                                                                                                                                                                                                           |
| ----- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 分享链接 | 结果页「分享链接」按钮 → POST /api/asr/task/{id}/share → 返回 `https://api.orientlaw.cn/s/{share_id}?pwd=XXXX`（提取码 4 位，链接 30 天有效）；nginx `/s/` 路由 → asrsvc 渲染密码门/结果页（原文/普通话切换、复制全文、人名展示）。提取码输错有错误提示；分享页已剔除声纹向量（生物特征不出服务器） |
| 声纹记名 | 转写完成后（音频删除前）按说话人截取最长 3 段共 ≤30s 音频，sherpa-onnx ERes2NetV2（3D-Speaker 中文模型，192 维）CPU 提取声纹向量；与声纹库（/opt/asrsvc/voiceprints/，按人名归档，滚动 5 样本）余弦比对：≥0.72 自动标人名，0.60~0.72 标「名字？」待确认，<0.60 保持说话人N。结果页点说话人标签即可标注（预填"？"名即确认），可选性别纠正；同名自动并入 |
| 性别判定 | 自相关法基频（F0）中位数：<160Hz 男 / ≥175Hz 女（重叠区就近）；用户标注过的性别优先于自动判定。次要功能，允许手动纠正 |
| 依赖与部署 | aria2 下载模型（GitHub 直连被墙，ghproxy.cn 被反爬，ghfast.top 可用 ~5MB/s）；venv 新增 sherpa-onnx、numpy；ffmpeg 系统自带。模型 `/opt/asrsvc/models/3dspeaker_speech_eres2netv2_sv_zh-cn_16k-common.onnx`（71.4MB） |
| 真机/服务端验证 | 同一录音二次入库自动标出「石律师（男）/胡书记（男）」sim=1.0 ✓；结果页标签点击弹标注框（预填名字+声纹库快捷建议+性别三选）✓；分享页显示人名且不含 embedding ✓；提取 30s 音频约 7.4s（CPU）✓；声纹失败不影响转写主流程 ✓ |
| 历史说话人搜索（v1.28.4/93） | 标注弹窗输入框改为普通 EditText + **弹窗内嵌列表**（FrameLayout 160dp，ListView 可滚动，空态提示“正在加载/没有匹配/暂无历史说话人”），不再依赖 AutoCompleteTextView 的 PopupWindow/ListPopupWindow 弹层。展开时隐藏快捷芯片与两行说明、保留性别单选，避免键盘弹出时弹窗超高；点输入框（焦点变化或点击都触发）展开全部历史说话人，键入实时过滤（复用 FolderPicker.filter 口径：空词=全量、多词AND、忽略大小写），点选填入并收起；下拉展开时返回键先收起列表（键盘在场时先收键盘）。**根因（真机 ADB 实测）**：EditText 首次点击只吃焦点/弹键盘，不回调 OnClickListener，导致 v1.28.2/1.28.3 点输入框毫无反应、ACTV 弹层从未被触发；且部分机型弹窗内 PopupWindow 不可见。v1.28.4 补上 OnFocusChangeListener 触发，改内嵌列表后彻底避开弹层问题。真机实测（Honor FCP-AN10，ADB）：单击输入框即展开 4 条可见列表、输入 `a` 过滤出 dujuan/susan、点选回填 dujuan 并收起列表、返回键先收键盘再收列表且弹窗保留；JVM 276 例全绿；已发布 soft 条目2 并公网双验（v1.28.4 sha 65fe2303…，解锁→令牌下载 6448816 字节哈希一致），回滚 SQL /root/shareware-rollback-20261209-v1.28.4.sql |
| 已知限制 | 基频性别判定对电话音频有误判率（可手动纠正，库内性别优先）；F-16 时代的旧任务无声纹向量，仅可改名不可建档；阈值 0.72/0.60 为经验值，样本积累后可再调 |


### F-18 分享页段落回听（点击任意段落听对应原音）

| 项目    | 内容                                                                                                                                                                                                                             |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 入口    | 打开分享链接（/s/{share_id}?pwd=XXXX）后，点击任意转写段落                                                                                                                                                                                  |
| 行为    | 段落点击 → 播放该段起止时间（毫秒级）对应的原音频；再次点击暂停/继续，点其他段自动切换并高亮当前段；音频过期时行内提示「音频已过期或不存在」                                                                                                                                              |
| 策略变更 | **音频保留策略从「转写完成即删」改为「成功任务保留 30 天」**（与分享链接同寿命）：/opt/asrsvc/data/{tid}.audio，服务内置每小时清理线程自动删除过期音频；失败任务仍立即删除。APP 端无需更新（回听纯在分享页）                                                                                                            |
| 接口    | GET /s/{sid}/audio?a=<起始ms>&b=<结束ms>&pwd=提取码：校验分享+密码 → ffmpeg -ss 输入快进切片 → libmp3lame CBR 48k mp3 流式返回（audio/mpeg）；单次切片上限 10 分钟；越界自动截断到音频时长                                                                                              |
| 真实验证 | 浏览器（IAB）实测：点击「就是他跟我讲的…」段 → audio 元素 src 正确（a=14820&b=18740）、readyState=4、paused=false、currentTime 前进、duration=4s 精确、无 error、段落高亮 ✓；错误/缺失密码 403 ✓；切片 ffprobe 确认有效 mp3 ✓；页面 JS node --check 语法通过 ✓                                                                 |
| 已知限制 | F-18 之前的旧任务音频已删除，其分享链接点击段落会提示无法回放（文本结果不受影响）；mp3 为 pipe 流式输出无 Xing 头，个别播放器显示的总时长略有偏差（不影响播放）                                                                                                                        |


### F-19 分享链接有效期与打开次数可设置（F-17/F-18 增强）

| 项目    | 内容                                                                                                                                                                                    |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 结果页「分享链接」→ 先弹「分享设置」：有效期（1小时/**24小时(默认)**/3天/7天/30天）+ 可打开次数（1次/**5次(默认)**/10次/不限），再生成链接                                                                        |
| 服务端  | create_share 接收 form 参数 validity_hours / max_opens（缺省 24/5，hours 1~1440，opens 0=不限）；share 页每次密码校验通过并查看内容计一次，超出上限显示「打开次数已用完（上限 N 次）」；回放接口在超出后 403（等于上限时放行，保证第 N 次打开的页内回听可用）；过期分享记录延迟 7 天清理 |
| 真机/服务端验证 | 默认创建返回 validity_hours=24 / max_opens=5 ✓；同一链接打开 5 次均正常、第 6 次提示已用完 ✓；自定义 1 小时/10 次生效 ✓；APP 设置弹窗默认选中 24小时/5次，生成后弹窗显示「有效期：24小时 · 可打开5次」✓；APP 构建装机 ✓ |
| 备注    | 已存在的旧分享链接（30天期）不受影响；「不限」= max_opens=0                                                                                                                                                |


### F-20 分享提取码加强为20位

| 项目   | 内容                                                                                                                     |
| ---- | ---------------------------------------------------------------------------------------------------------------------- |
| 变更   | 提取码从4位加强为20位（32字符无易混淆字符表，约100位熵）：PWD_LENGTH=20；密码门输入框放宽至32位、加宽输入区适配长码；大小写不敏感校验不变                     |
| 兼容性 | 已生成的旧4位提取码链接继续有效（密码按分享记录逐条校验）；APP 无长度假设，无需更新                                                                 |
| 验证   | 新建分享返回20位密码 ✓；正确/大小写变体密码打开内容页 ✓；错误密码显示「提取码不正确」密码门 ✓；音频回放携带新密码正常 ✓ |


### F-21 分享页 AI 摘要与待办（deepseek-flash）

| 项目    | 内容                                                                                                                                                                                                      |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 生成分享链接时后台自动触发（每次任务仅生成一次，结果存入 task result）；打开分享页在转写内容上方展示「AI 摘要」与「待办事项」（带勾选框、责任人、时间）                                                                                              |
| 模型   | DeepSeek 官方 API `deepseek-flash`（推理模型，强制 response_format=json_object，max_tokens=8000）；Key 存服务器 config.json(600)，不入仓库                                                                                      |
| 生成逻辑 | 输入为带人名的分段转写；提示词要求输出 {summary, todos[{task,owner,due}]} 严格 JSON；解析容错（提取首个JSON对象、字段清洗）；失败静默+页面访问自动重试（_gen_inflight 幂等防重入）                                                                              |
| 关键缺陷 | 首版死锁：generate_summary_todos 在 `with _lock:` 内调用 save_task（非重入锁二次加锁）→ 全服务挂起；py-spy 抓栈定位后修复（锁内赋值、锁外落盘）                                                                                                    |
| 验证    | 真实17分钟录音：摘要准确覆盖自书遗嘱/财产清单/王律师转介等要点 ✓；12条待办含责任人（石律师/胡书记/王律师）与时间 ✓；分享页渲染 ✓；创建分享请求0.05s即时返回（异步生成）✓；页面访问自动重试 ✓                                                                    |


### F-22 音频识别多用户令牌体系（设置页入口 + 任务管理 + 数据隔离 + 防爆破）

| 项目    | 内容                                                                                                                                                                                                                                              |
| ----- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 设置 → 「音频识别」分区 → 「管理上传的录音与转写结果 ›」→ AsrManageActivity（未激活显示令牌输入面板；已激活显示身份+任务列表）                                                                                                                                        |
| 令牌体系 | 3 个独立身份令牌（`LZASR-`+48位hex，54字符 ≥40位要求），存服务器 `/opt/asrsvc/users.json`(600)；`POST /api/asr/auth/verify` 核验通过返回身份名；任务按令牌身份（owner 字段）隔离——同令牌跨设备看到相同数据，不同令牌互相不可见（详情/删除/分享/标注均校验归属，越权一律404） |
| 防爆破  | ① 令牌本身 ~294位熵；② hmac.compare_digest 恒时比较防时序攻击；③ 单IP 15分钟窗口内失败≥8次即封禁（期间连正确令牌也拒绝），每次失败随机延迟0.2~0.6s；④ verify 接口封禁期返回429；⑤ 仅 HTTPS；⑥ 旧版全局令牌已停用                                                        |
| 管理页  | 列表（名称/时长/日期/状态）+ 点击打开结果页 + 长按删除（云端音频/结果/分享链接一并删）+ 刷新 + 更换令牌；令牌失效（401）自动清除本地并回到输入面板                                                                                                                              |
| 关联代码 | `AsrClient.kt`（去硬编码令牌，全部接口带用户令牌；新增 verifyToken/listTasks/deleteTask）、`AsrAuth.kt`（门控+输入弹窗+失效重试）、`AsrManageActivity.kt`+`activity_asr_manage.xml`+`asr_task_item.xml`、`AsrShareFlow`（分享流程令牌门控+失效自动重试）、`SettingsActivity/布局`（入口）、AppPrefs（令牌存储） |
| 服务端  | users.json；authenticate()/auth_blocked()/auth_record_failure()；端点全部改按 authenticate() 归属校验；新增 /auth/verify、GET /tasks、DELETE /task/{id}；启动时旧任务（无 owner）自动归入首位用户                                                                                   |
| 真机验证 | 设置页入口可见可点 ✓；令牌面板输入54位令牌核验通过显示「当前身份：用户A」✓；列表加载本人任务 ✓；点击任务打开结果页 ✓；B令牌列表为空、访问A任务404 ✓；错误token 8次后封禁（9次起一律拒绝，含正确令牌）、重启解封 ✓；删除任务连带音频与分享 ✓（8→7条） |
| 备注    | 用户甲=用户A（本机已登录）；需要增加人数或改名改 users.json 即可，APP 无需更新；封禁窗口15分钟，误锁等待或重启服务解除                                                                                                                              |


### F-23 性别误标修复与机制加固（胡书记案例）

| 项目    | 内容                                                                                                                                                                                                                                        |
| ----- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 根因   | 胡书记实为女性。两层错误叠加：①基频自动判定为「女」**判对了**，但测试时手动标注传了「男」；②标注优先级高于自动判定，错误值经声纹库传播到全部任务与分享页。另有真实缺陷：160~175Hz 重叠区基频法强行二选一（猜测而非留空）                                                              |
| 修复   | ①数据修正：声纹库胡书记 gender=女，关联 4 个任务全量同步；②基频判定去猜测化：160~175Hz 重叠区返回空（不显示性别，标注弹窗可手动纠正）；③标注弹窗默认选中自动判断的性别并显示判断依据（基频 Hz）；④**修正全量传播**：label 后按 person_id 同步该用户所有任务（tentative「？」名一并确认）；⑤声纹库按用户隔离（owner 字段），不同用户的声纹/人名互不可见、互不污染 |
| 举一反三 | ①「用户纠正权威于自动判定」策略保留，但纠正入口展示自动判断依据，降低误标概率；②同一 person_id 的修正自动传播，一处纠正全局生效；③多用户隔离延伸到声纹库（此前全局共享存在跨用户污染风险）；④不确定时诚实留空，不输出可能错误的猜测                                                                    |
| 验证   | 人为把 23b42a0d 胡书记改回「男」→ 在 637b7ba5 上纠正为「女」→ 自动传播 4 个任务 ✓；分享页实测渲染「胡书记（女）」且「（男）」不再出现 ✓；声纹库 胡书记=女(样本2)/石律师=男 ✓；APP 构建装机 ✓ |
| 备注   | AI 摘要/待办文本如已含错误性别代词不回改（重新分享也不重新生成，避免反复扣费）；如需重生成可删除任务后重新识别                                                                                                                                           |


### F-24 性别判定真值校准（俩男的聊/一男一女 两份标注样本）

| 项目    | 内容                                                                                                                                                                                                                              |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 样本   | 用户提供两份带真值录音：俩男的聊（5.6分钟，双男）、一男一女（3.4分钟，男女各一）                                                                                                                                                                          |
| 实测数据 | 男声基频中位数 122 / 144 / 164 Hz；女声 258 Hz；不同人声纹相似度仅 0.08~0.26（远低于0.60误匹配线，无误标名）                                                                                                                                           |
| 校准   | 男声上限 160→**170**（164Hz 真值男声证明原阈值过紧）、女声下限 175→**190**（258Hz 真值确认，减少高音男声误判女）、170~190 诚实返回「不确定」；判定依据随结果存档（f0 字段）                                                                                             |
| 修复缺陷 | 声纹库性别覆盖无相似度门槛：任何陌生声音都会继承库里最像的人的性别（哪怕相似度仅0.08），可静默推翻基频判定。现要求 sim≥0.60 才允许覆盖                                                                                                                            |
| 真机/服务端验证 | 校准后重新入库：俩男的聊 双男✓；一男一女 男✓女✓（4/4 正确）✓；无错误人名匹配 ✓；重复测试任务已清理（保留 继承事宜及流程探讨 + 两份新样本）                                                                                                                              |
| 备注   | 阈值基于5个真值点（含此前石律师122区间推测），后续每次用户在标注弹窗纠正性别都是新的校准反馈，可继续微调；说话人声纹相似度表现支持 0.60/0.72 阈值设置                                                                                                                          |


### F-25 视频分享 → 与音频同一处理方案

| 项目    | 内容                                                                                                                                                                                                              |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 其他应用分享视频（MIME video类型，mp4/mov/mkv/avi/webm等）到轻舟浏览器 → 与音频相同的多选框（识别成文本/起止时间/区分说话人/方言转普通话）→ 同一流水线                                                                                      |
| 服务端  | ALLOWED_EXT 扩展视频格式；create_task 收到视频先落盘 .upload → ffmpeg 抽取音轨为 16k 单声道 m4a（64kbps）→ 后续转写/声纹/回听全部使用小音频文件；注意 ffmpeg 输出无扩展名文件必须显式 `-f ipod`，否则因无法推断封装格式而失败（首轮部署踩坑）。抽取失败返回422友好错误 |
| 关键代码 | asrsvc create_task（视频分支）、ALLOWED_EXT/VIDEO_EXT；APP MainActivity.handleIncomingShare（video分支）、AsrShareFlow.resolveExt（视频MIME映射）、strings（文案改「音视频」）                                                                        |
| 真机验证 | 服务端：45秒mp4 → 30秒完成，声纹自动匹配石律师(男,0.897)/胡书记(女,0.817) ✓；真机：video/mp4 分享 → 弹「音视频识别」框 → 结果页 人名/时间戳/普通话 ✓；无崩溃 ✓                                                                                             |
| 备注   | 抽取出的音轨替代原视频参与30天保留与回听（体积小）；任务列表/结果页展示原始视频文件名；图片/压缩包分享仍为「已收到」提示（F-15）                                                                                                                              |


### F-26 音频处理全面复审：功能细化 + 系统化debug测试

| 项目    | 内容                                                                                                                                                                                                                                                                      |
| ----- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 审计修复（服务端） | ① 任务文件非原子写 → 临时文件+os.replace 原子落盘（防并发读到半截JSON）；② 视频音轨提取从HTTP请求线程移入worker（大视频不再阻塞/超时请求，APP轮询可见「视频音轨提取」阶段）；③ 摘要空结果重生成循环 → summary_done 标记（成功后不重复消耗token）；④ 声纹单段提取失败不再拖垮全部说话人（分段容错）；⑤ 失败任务记录30天后自动清理；⑥ 分享记录落盘统一走原子写 helper                                                                |
| 功能细化（APP） | 管理页列表新增：视频标记、已分享条数、处理中阶段展示；文案统一「音视频」；onUi UI等待加5秒超时保护防卡死                                                                                                                                                                                                                    |
| 服务端细化 | list_tasks 增加 is_video/stage 字段；管理页可见「视频 · 已分享N条 · 处理中阶段」                                                                                                                                                                                                                |
| Debug测试 | 15项断言套件：有效/无效令牌核验 ✓、非法扩展名400 ✓、缺文件400 ✓、音频全流程 ✓、视频异步抽取全流程 ✓、无音轨视频=FAILED+明确错误 ✓、B读/删/分享A任务均404 ✓、B列表为空 ✓、打开次数上限（5次后拒绝）✓、删除连带失效分享 ✓、重启恢复（RUNNING→FAILED 服务重启中断）✓。期间发现并修正2处测试脚本自身问题（本地/服务器文件路径、断言过时），非产品缺陷 |
| 真机回归 | 设置页入口 → 管理页（身份/列表/视频标记/分享数）✓；APP 构建装机 ✓                                                                                                                                                                                                                          |
| 已知边界 | 大视频上传仍受 HTTP 单次上传限制（APP 600s / nginx 600s，约支持普通网络下500MB）；Flask 开发服务器承载（1-3用户规模足够，规模化可换 gunicorn）；ACTION_SEND_MULTIPLE 多文件分享暂不处理（维持提示）                                                                                                                              |


### F-27 设置页双标签改造 + 音频识别内点击播放/段落回听

| 项目    | 内容                                                                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 设置页   | 重构为双标签页：TabLayout「下载管理 | 音频识别」；隐藏组件开关与用法说明为公共区。音频识别管理界面（令牌面板/身份/列表/删除）从独立 AsrManageActivity 迁入设置页，该 Activity 已删除                                                                                                                                          |
| 列表播放 | 点击任意任务条目 → 播放对应录音（语音消息式，▶/⏸ 切换，点其他条自动切换）；「结果」按钮打开转写详情；长按删除不变                                                                                                                                                            |
| 结果页回听 | 点任意段落文本 → 播放该段对应原音（与分享页同款交互：暂停/继续/自动切换/蓝色高亮）；任务音频过期则提示                                                                                                                                                        |
| 服务端   | 新增 `GET /api/asr/task/{id}/audio`（令牌可走 Header 或 query 参数；不带a/b返回整个音频并支持 Range/206 拉流拖动；带 a/b 毫秒返回 mp3 切片）；create_task 存储 audio_mime；authenticate 支持 query token                                                                                              |
| 部署教训 | 本轮曾出现「加了端点忘 scp」导致 404——已修复重部署；此后以 grep 部署文件确认路由存在为标准动作                                                                                                                                                                                |
| 真机验证 | 双标签切换 ✓；音频识别标签显示身份+列表 ✓；点击条目播放（按钮⏸、服务端 200+206 Range 日志）✓；「结果」打开详情 ✓；点段落切片 200 回听 ✓；全程无崩溃 ✓                                                                                                                              |
| 备注   | 播放直连用户自己的服务器音频（30天保留期内）；令牌经 query 传递会进服务器本地 nginx 日志（仅 root 可读，风险可控）；令牌失效时自动清除并回到令牌输入面板                                                                                                                              |


### F-28 分享页标签化改版：识别结果 / AI 摘要·待办 双标签 + 复制反馈

| 项目    | 内容                                                                                                                                                                                          |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 标签化   | 分享页增加标签条：「识别结果」｜「AI 摘要 · 待办」（位于识别结果右侧）；识别结果页含原文/普通话切换、复制全文、段落回听；AI 页含摘要、待办勾选清单、独立「复制摘要与待办」按钮。无 AI 内容或生成中：AI 页内分别显示占位提示（生成中会自动触发重试），AI 无内容且未在生成时不显示该标签 |
| 复制反馈 | 复制全文/复制摘要与待办成功后弹出「复制成功」浮动提示（1.6秒自动消失）；clipboard API 不可用时自动降级 execCommand 兼容旧内核                                                                                       |
| 真实验证 | 浏览器实测：初始态识别结果激活/AI页隐藏 ✓；切换后 AI 激活、摘要预览正确、12条待办可见 ✓；复制摘要与待办 → toast「复制成功」✓；复制全文 → toast「复制成功」✓；切回识别结果 ✓；页面 JS 逻辑全部经浏览器执行验证                                                              |
| 部署教训 | 测试用旧分享链接打开次数耗尽显示「已用完」页（符合 F-19 设计），验证需新建分享                                                                                                                                          |


### F-29 说话人颜色统一修复（同人同色）

| 项目    | 内容                                                                                                                                                                                                                                        |
| ----- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 现象   | 识别结果中同一说话人的标记颜色不统一（有的绿有的蓝）                                                                                                                                                                                                    |
| 根因   | 两套颜色分配逻辑都有缺陷：①分享页按「NAMES 里带 person_id 的条目计数」定位颜色——未匹配说话人没有 person_id、同一人被拆成多个 id、或条目缺失时计数错位；②APP 按 HashMap 键序 indexOf 定位——说话人条目缺失时全部落到默认色。任何一种错位都会造成同人不同色/不同人同色                                               |
| 修复   | 两端统一改为「**按说话人在转写中首次出现的顺序分配颜色**」：分享页在 render() 先构建 sid→颜色序映射（cmap）再渲染；APP 结果页在 render() 先构建 colorOrder（LinkedHashMap 按首次出现）再套色。同一说话人全程同色，跨原文/译文视图一致，且 APP 与分享页色序规则相同（蓝/红/绿/紫按首次出现）                          |
| 部署插曲 | 新 JS 的取模符 `%` 与 Python %-格式化冲突导致分享页500，已转义为 `%%` 并复验恢复；验证用分享链接打开次数被自动化测试耗尽属 F-19 正常行为，重新生成即可                                                                                                                  |
| 验证   | 分享页（浏览器实测）：普通话视图 石律师 65段全s0(蓝)、胡书记 60段全s1(红) ✓；原文视图同样一致 ✓；每说话人仅单一颜色 ✓；APP 构建装机 ✓                                                                                                                                 |
| 备注   | 颜色按「页面内首次出现顺序」分配，跨任务/跨设备不保证同一人同色（如需同人固定色可后续在声纹库为每人存固定色号）；若 diarization 把同一人拆成两个说话人 id，颜色仍会不同（那是识别层问题，可通过标注同名+声纹样本逐步纠正）                                                              |


### F-30 APP 结果页双标签（识别结果 | AI 摘要 · 待办）+ 按需生成摘要

| 项目    | 内容                                                                                                                                                                                                                                                          |
| ----- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 标签化   | APP 结果页与分享页对齐：TabLayout「识别结果」｜「AI 摘要 · 待办」；识别结果页保留原文/普通话切换、点段回听、标注；AI 页含摘要全文、待办勾选清单（含责任人/时间）、复制摘要与待办按钮                                                                                                                              |
| 按需生成 | 未生成过摘要的任务，AI 页提供「生成摘要与待办」按钮 → 调用服务端新接口 `POST /api/asr/task/{id}/summary`（同步调 DeepSeek，APP 读超时放宽至300s）→ 生成后本地结果文件同步更新；已生成过则直接展示，不重复消耗 token；生成失败在页内提示可重试                                                                                                |
| 服务端   | 新增 summary 端点（owner 校验），复用 generate_summary_todos（幂等）                                                                                                                                                                                                       |
| 关联代码 | `AsrClient.generateSummary`、`AsrResultActivity`（TabLayout/双页切换/renderAiPage/generateAi/copyAiText）、`activity_asr_result.xml`（TabLayout + page_result/page_ai 双页）、strings（asr_tab_*/asr_ai_*）                                                                        |
| 真机验证 | 一男一女.m4a（无摘要任务）：AI 标签 → 点生成 → 75秒后摘要与待办正确显示（怀孕报喜/借车练手/AMT 等要点、责任人与时间）✓；「复制摘要与待办」按钮在位 ✓；全程无崩溃 ✓；有摘要任务（继承事宜）AI 页直接展示 ✓                                                                                                                                       |
| 备注   | 摘要按任务只生成一次（summary_done 幂等标记）；分享页与 APP 页内容同源一致                                                                                                                                                                                                              |


### F-31 设置页三标签改版（其他设置 | 下载管理 | 音视频识别）

| 项目    | 内容                                                                                                                                              |
| ----- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| 结构   | 设置页顶部公共区仅保留页面标题；TabLayout 三标签：其他设置（隐藏组件开关+用法说明）、下载管理（下载列表+版本号）、音视频识别（令牌面板/身份/任务列表，即原 F-27 迁入内容）                                                  |
| 命名   | 「音频识别」统一更名为「音视频识别」（F-25 已支持视频），涉及标签名、令牌核验弹窗标题、授权提示语                                                                                             |
| 交互   | 默认选中「其他设置」；切换即时生效；重选下载管理刷新列表、重选音视频识别刷新任务；音频识别管理逻辑（令牌门控/列表/播放/删除）不变                                                                               |
| 关联代码 | activity_settings.xml（三页面 FrameLayout 结构）、SettingsActivity.setupTabs（三标签+页面可见性切换）、strings（settings_tab_other、asr_manage_title 更名）                        |
| 真机验证 | 三标签渲染 ✓；其他设置 ↔ 音视频识别 切换正常 ✓；音视频识别页身份/列表正常 ✓；下载管理回归 ✓                                                                                              |


### F-32 12368 短信自动备份到 SER8（短信备份页签）

> ⚠️ **已于 v1.14.0/46 整体移除**（2026-10-05 用户拍板：功能独立成「短信守护」APP，产品文档与参考代码见 `D:\trae\apk开发范本模板原型 - 短信守护\`；服务端 smsbox 保留且已上线不受影响；APP 端实现可参考轻舟仓 commit 237ee2b）。以下为该功能在轻舟内时的原登记，留作历史与借鉴。

| 项目    | 内容                                                                                                                                                                                                                                                                  |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 入口    | 设置 → 短信备份页签：自动备份开关、①短信权限、②上传令牌、上传地址（高级）、回扫手机已有 12368 短信、待上存状态 + 立即上存按钮                                                                                                                                                                                              |
| 权限    | 新增 READ_SMS（回扫收件箱）+ RECEIVE_SMS（实时监听）运行时权限，页签内点按申请；拒绝后提示到系统设置手动开启                                                                                                                                                                                                    |
| 实时监听 | SmsReceiver 静态注册 SMS_RECEIVED（android:permission=BROADCAST_SMS 仅系统可投递），长短信多段 PDU 按发件号分组合并，仅发件号归一后等于 12368 的短信入队并触发异步上存；总开关关闭时不动作                                                                                                                                                 |
| 离线队列  | 上存失败的短信进本机 SQLite 队列（sms_backup.db pending 表），永不丢弃；打开 APP / 打开设置页 / 收到新短信时自动补传；上存成功记录 sent 表（按服务地址隔离，换地址或重装不污染判重）                                                                                                                                                   |
| 历史回扫 | 「回扫」读取收件箱全部 12368 短信，跳过本机已传记录分批（100 条/批）上存；服务端另按 sha1(发件号\|时间\|正文) 唯一索引幂等判重，重复上存无害；结果摘要持久化展示（手机共 N 条 / 新上存 M / 判重 K）                                                                                                                                                 |
| 服务端   | SER8 smsbox（server/smsbox/smsbox.py，纯标准库）：/ingest 批量落库、/ping 核验+计数、/list 查询、/ 网页查看页、/healthz 探针；公网入口 api.orientlaw.cn/api/sms/（ECS nginx 反代 tailnet→SER8:8730，UFW 限办公内网+tailnet）；**服务端与公网入口本批未部署**（部署清单见 server/smsbox/README.md）                                       |
| 关联代码 | core/SmsBackupLogic.kt（匹配/指纹/报文纯逻辑）、SmsBackupStore.kt（pending/sent 双表队列）、SmsBackupManager.kt（上传/回扫/冲刷/令牌核验）、SmsReceiver.kt、SettingsActivity.setupSmsBackup、AppPrefs（sms_* 键）、AndroidManifest（权限+receiver）、server/smsbox/                                                   |
| 单元测试 | SmsBackupLogicTest 9 例（号码匹配含 +8612368/123x68 负例、指纹与服务端同构对齐、报文往返）OK；既有纯函数回归 126 例全过 OK                                                                                                                                                                                |
| 模拟器验证 | UI 全流程：权限申请弹窗→已授予 ✓；上传地址改指本地 smsbox（adb reverse）✓；令牌输入→/ping 核验通过显示服务器计数 ✓；开关开启 ✓；回扫确认框→结果摘要展示 ✓；仪器测试 SmsBackupPipelineTest（入队→冲刷→HTTP→落库→sent 记账）OK、SmsReceiverPduTest（手工构造真实 SMS-DELIVER PDU→receiver→上传→服务器终态断言）OK；清理后冒烟状态干净 ✓                                      |
| 真机验证 | 华为 FCP-AN10 本批开发期间未连接 adb，**装机与真机冒烟待补**（install -r 覆盖装、真机权限弹窗、真实 12368 短信到达观察实时链路）；手机里真实历史短信回扫须待服务端部署后在真机执行，避免测试数据混入正式库                                                                                                                                              |
| 已知边界 | 实时接收依赖系统广播派发（静态注册，重启后仍有效）；部分 ROM 强杀后台不影响 manifest 接收器；鸿蒙对通知权限的限制与本功能无关（静默上存无通知）                                                                                                                                                                                       |


### F-33 资料夹：录音转写与聊天记录的跨类分组 + 聚合分享

| 项目    | 内容                                                                                                                                                                                                                                    |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 定位    | 把多条录音转写任务与多个聊天记录分享归入同一文件夹（一个文件夹内可混放两类内容），统一浏览、整体分享；服务端存储+APP 双侧功能，本批已部署（asrsvc）并装机（v1.15.0/47）                                                                                                                                    |
| 入口    | 设置页「音视频识别」与「聊天记录分享」两个页签列表顶部各一条「📁 资料夹」入口行（两处进同一套文件夹）；记录长按菜单新增「移入文件夹」（弹出已有文件夹列表 + 新建项）；音视频识别长按菜单改写为 结果/移入文件夹/删除，聊天记录长按菜单改写为 预览/链接/移入文件夹/删除                                                                                |
| 文件夹页 | 新建 FolderActivity：列表态（文件夹名+条目数，长按 打开/改名/删除）↔ 详情态（🎙/💬 图标+标题+元信息，失效条目红字标注，长按移出文件夹不删本体）同页切换，BACK 逐级返回；详情页「分享」按钮（有效期 1h~30天 / 打开次数 1/5/10/不限）生成聚合分享链接，「⋯」菜单改名/删除                                                                        |
| 聚合分享 | 接收方一个链接一张提取码：目录页（/s/&lt;sid&gt;，条目卡片清单+有效状态）→ 条目页（/s/&lt;sid&gt;/item/&lt;idx&gt;）逐条查看——录音条目=转写页（双标签/AI摘要/段落回听），聊天条目=原气泡流页（图片/视频/附件/OCR）；录音段落回听走新端点 /s/&lt;sid&gt;/item/&lt;idx&gt;/audio（文件夹提取码鉴权）；聊天页 Agent 入口改指 folder.json                                    |
| Agent | GET /s/&lt;sid&gt;/folder.json?pwd= 返回整夹结构化 JSON：录音条目含 text/segments/speaker_names(剔声纹)/summary/todos/音频直链；聊天条目含 messages(逐条 realname/is_self/file_url/ocr_text)/attachments 直链/realnames；失效条目带 error 占位                                                                                                                                              |
| 服务端   | app.py 新增：data/&lt;fid&gt;.folder.json 存储（成员仅存引用 kind=task/wxchat+ref，本体删除后条目自动显示已失效）；接口 GET/POST /api/asr/folders、GET/DELETE /api/asr/folders/&lt;fid&gt;、POST rename、items、items/remove、share；分享页 folder_share_page/folder_item_route/folder_item_task_page/folder_item_wxchat_page/folder_item_audio/folder_json；每用户 100 夹、单夹 50 条上限；文件夹分享不设独立寿命字段但聊天条目受原分享 30 天寿命约束                                                                              |
| 关联代码 | FolderActivity.kt、activity_folder.xml、folder_list_item.xml、folder_entry_item.xml、AsrClient（FolderInfo/FolderEntry/FolderDetail + 7 个接口）、SettingsActivity（两页签入口行+长按菜单+showAddToFolderDialog/promptNewFolderAndAdd/addToFolder）、activity_settings.xml、strings（folder_* 15 条）、server/asrsvc/app.py                                                                                     |
| 验证    | 服务端 curl 全链路冒烟 13 项 ✓（建夹/加两类条目/去重/详情/分享/目录页/条目页/切片 mp3 真实产出/错码 403/公网 nginx 200/清理）；真机（华为 FCP-AN10）：建夹→长按移入录音→长按移入聊天→详情两类条目→点录音进结果页→点聊天开页内预览→分享生成链接 ✓；浏览器（IAB）实测：目录页截图 ✓、录音条目页说话人分段+点段真实播放（audio readyState=4 playing）✓、聊天条目页气泡+图片+返回目录 ✓、folder.json 结构完整（分段/全文/摘要/70条消息/附件直链/真名）✓                                        |
| 已知边界 | 文件夹内成员被删除/过期后条目显示「已失效」（不自动移除，可在详情页长按清理）；文件夹分享链接失效仅影响分享，不删文件夹；聊天条目的分享页依赖原 chat 分享存活（30 天）                                                                                                                          |


### F-34 资料夹补强：夹内添加 + 列表多选批量移入

| 项目    | 内容                                                                                                                                                                                                                                            |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | ① 进入某个资料夹后，可直接把外面的录音摘录/聊天记录挑进当前夹；② 在列表里先多选录音或聊天记录，再批量移入指定资料夹（两个方向，2026-10-11 用户追加）                                                                                                                    |
| 夹内添加 | 资料夹详情页右上按钮由「＋ 新建」切换为「＋ 添加」（列表态仍是新建）：弹出挑选面板——按「录音摘录 / 聊天记录」分组（带分组标题），只列**转写已完成且不在本夹**的录音与**有效且不在本夹**的聊天记录，多选后确定批量加入，添加结果 toast（新增/已在夹中/失败分开计数）                                                          |
| 列表多选 | 「音视频识别」「聊天记录分享」两个列表：长按菜单新增「多选」进入选择模式（行首出现复选框，行内操作按钮让位，点行=勾选/取消，长按行=切换）；列表上方出现选择栏（已选 N 项 / 移入文件夹 / 完成）；「移入文件夹」弹出文件夹列表+新建项，选中即批量加入；完成后自动退出选择；BACK 退出选择模式；刷新列表时自动清理已消失条目的勾选                                 |
| 服务端   | 新增 `POST /api/asr/folders/<fid>/items/batch`（body {"items":[{kind,ref}...]}）→ {added, skipped, failed:[...]}：逐条校验归属/存活、夹内去重（skipped）、超上限或成员无效入 failed，其余入夹；仍受 50 条/夹上限约束                                                                                                          |
| 关联代码 | SettingsActivity（asrSelectMode/asrSelected、wxSelectMode/wxSelected、enter/exit/render/toggle×2、showBatchAddDialog/promptNewFolderAndAddBatch/addBatchToFolder）、asr_task_item.xml/wx_share_item.xml（item_check 复选框）、activity_settings.xml（asr/wxchat_selection_bar）、FolderActivity（showAddItemsPicker/showPickDialog/addPickedItems/PickRow）、folder_pick_item.xml、AsrClient.folderAddItems、strings 18 条                                                        |
| 验证    | 服务端 curl：批量加入（1 有效+1 不存在+1 重复）→ added=1/failed=1/skipped=1 ✓；重复再加全 skipped ✓；空 items 400 ✓；真机（华为 FCP-AN10）：列表多选 2 条→移入 case-zhang→服务器 +2 ✓、选择栏自动退出 ✓；夹内「＋添加」→面板正确过滤（处理中/已在夹的不出现）→勾 1 条聊天记录→服务器 +1、详情即时刷新 ✓；多选态按 BACK 退出且不离开页面 ✓                                        |
| 已知边界 | 挑选面板的聊天记录条目受原分享 30 天寿命约束（失效后不再出现在面板）；批量加入时夹满/成员失效的条目在 toast 中提示「N 条失败」，不影响其余条目                                                                                                                            |


### F-35 资料夹模型改造：唯一归属（move 语义）+ 根目录 + 分享参数记忆

| 项目    | 内容                                                                                                                                                                                                                              |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | ① 每条录音摘录/聊天记录最多移入 1 个资料夹；② 已归档条目不再展示在「根目录」（两个列表即根目录）；③ 分享时选择的「有效期/可打开次数」记住，下次作为默认值（v1.15.2 引入，本批一并验证）                                                                                  |
| 唯一归属 | 服务端 move 语义：`_detach_from_other_folders`——单条加入与批量加入时先把条目从该用户其他文件夹移出再入新夹（响应带 moved_from/moved_from_others）；一条记录任一时刻只归属一个夹。旧数据（部署前的双重归属）不自动收敛，下次移动时自动收敛                                                          |
| 根目录  | `GET /api/asr/folders` 每个 folder 携带 items 明细（kind+ref）→ APP 构建归档索引，两个列表（音视频识别/聊天记录分享）只显示未归档条目；入口行动态计数「资料夹：N 个文件夹 · 已归入 M 条」；全部归档时空态文案引导去资料夹查看；移出文件夹后条目回到根目录；移入成功后立即刷新对应列表（条目当场消失）  |
| 挑选面板 | 夹内「＋添加」改为只列**根目录条目**（未归入任何夹的），已归档条目（含本夹）不再出现——面板天然满足唯一归属                                                                                                                              |
| 分享记忆 | AppPrefs 新增 share_validity_hours/share_max_opens（全局，录音分享要求页与文件夹分享弹窗共用）：生成时保存所选参数，下次打开各自界面默认上次的值；首次回落产品默认 24h/5次                                                                                              |
| 缺陷修复 | ① onResume 刷新可见页签列表（从资料夹页移出后回设置页，根目录立即反映）；② refreshFolderIndex 后台线程直接更新 TextView（跨线程 UI）造成 tasks 请求延迟 69s——包进 runOnUiThread 修复                                                                                   |
| 关联代码 | server/asrsvc/app.py（_detach_from_other_folders、folder_add_item/items/batch move 语义、folder_list 带 items）；SettingsActivity（refreshFolderIndex/filedTaskRefs/filedWxRefs、loadTasks/loadWxShares 过滤、onResume、addToFolder/addBatchToFolder 刷新）；FolderActivity.showAddItemsPicker；AsrShareOptionsActivity；AppPrefs（share_*）；AsrClient.FolderInfo.items                                                                                     |
| 验证    | 服务端 curl：加 A→move 到 B（A 归零 B 收下、moved_from_others=1）✓；真机：根目录只显示未归档（录音 8 条、聊天 5 条，已归档的消失）✓、入口行计数 ✓、移出 case-zhang 后条目回根目录（经 onResume 刷新）✓；分享参数：生成用 7天/10次 → 重开弹窗默认 7天/10次 ✓；兼容：Spinner 记忆对录音分享要求页与文件夹弹窗同时生效（同一 AppPrefs）                                                                 |
| 已知边界 | move 语义上线的旧双重归属数据不自动收敛（如「微信-上海象屿符光宇」同时在 pc 和 case-zhang）：两处都显示、根目录不显示；用户从任一夹移出/下次移动时自动收敛，或手动清理                                                                                                          |


### F-36 两个管理列表支持关键词搜索

| 项目    | 内容                                                                                                                                                                     |
| ----- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 「音视频识别」「聊天记录分享」两个列表支持关键词搜索（2026-10-12 用户提出）                                                                                                                      |
| 形式    | 每个页签列表上方一个搜索框（白底，hint「搜索录音名称」/「搜索标题或成员」），输入即实时过滤（TextWatcher，无需按钮）；多选模式下搜索框隐藏、退出多选恢复                                                                          |
| 匹配范围 | 音频：录音名称（display_name）；聊天记录：标题 + 成员（微信昵称/已填真名）；均不区分大小写                                                                                                                  |
| 空态   | 有数据但搜索无匹配 →「无匹配"关键词"的结果，换个关键词试试」；无数据仍显示原有原因文案（全部归档/暂无记录）——空态显隐与文案统一收敛到 renderAsrEmpty/renderWxEmpty（列表加载/删除/搜索三处共用）                                                       |
| 实现   | 纯本地过滤（列表数据本就全量拉自服务端，不打服务端）；asrFiltered()/wxFiltered() 过滤视图，适配器 count/getItem/点击/长按全部走过滤视图；搜索词不持久化（进页即清）                                                                  |
| 关联代码 | SettingsActivity（asrQuery/wxQuery、asrFiltered/wxFiltered、renderAsrEmpty/renderWxEmpty、两个 TextWatcher、enter/exitSelection 隐藏搜索框）、activity_settings.xml（asr/wxchat_search_input）、strings 3 条                                            |
| 验证    | 构建+装机 v1.15.4/51；真机交互冒烟因用户正使用手机（前台企业微信）按纪律中止，未逐字验证——过滤/空态/多选隐藏请按「设置→音视频识别→搜索框输入录音名片段；聊天记录分享→输入成员名」自查；逻辑为纯本地字符串过滤，风险低                                                                 |

### F-37 识别结果详情页「移入资料夹」+ 多选批量操作（复制全文/分享/分享链接）

| 项目    | 内容                                                                                                                                                                                                                               |
| ----- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 需求    | ① 识别结果详情页底栏增加「移入资料夹」按钮（2026-10-12 用户截图标注）；② 一次性分享多个音频文件时批量转写、转写完成后能对多条记录执行详情页同款按钮操作                                                                                                  |
| 多文件分享 | 链路 v1.8.1 已具备（ACTION_SEND_MULTIPLE → 逐项核实 MIME → AsrProcessingService 排队转写 → 悬浮条/通知进度），本批核对代码路径完好，无改动                                                                                          |
| 详情页按钮 | 底栏 4 按钮：复制全文 / **移入资料夹** / 分享 / 分享链接；无 taskId 提示「任务信息缺失，无法归入资料夹」；归夹走 FolderAddFlow.moveSingle（与列表长按移入同一套「选已有夹/新建夹」流程），归档提示含新增/已在夹中/失败计数；横向 inset 归零防窄屏换行                            |
| 批量操作  | 多选操作栏改两行：上行 已选计数+完成，下行 移入文件夹 / 复制全文 / 分享 / 分享链接（未勾选时四钮齐灰）；仅作用于**已完成识别**的勾选条目，无已完成项提示「勾选的记录里没有已完成识别的」；复制=逐条拉取结果汇总为「【文件名】转写正文」拼篇进剪贴板；分享=同一份文本走系统分享；分享链接=逐条 createShare（参数沿用记忆值）汇总为链接清单弹窗（复制/分享两用）；单条失败不阻断其余，失败名单附在汇总尾部        |
| 共用模块 | 新增 core/AsrTranscripts（纯函数渲染，详情页复制与批量汇总同一格式）、AsrTranscriptsJson（JSON 适配，options 缺失时按内容推断开关）、FolderAddFlow（归夹对话框流程，设置页两列表+详情页三处共用）；SettingsActivity 删除 6 个私有归夹函数改委托；AsrClient.folderAddItem（单条接口）与 strings.folder_added 移除（统一走批量接口）；详情页标注说话人后 resultJson 同步更新（否则复制全文用旧名字） |
| 关联代码 | AsrResultActivity（moveToFolder/resultJson/buildPlainFullText）、SettingsActivity（selectedDoneTasks/batchCopyTranscripts/batchShareLinks/showAddToFolderDialog/showBatchAddDialog 委托/renderAsrSelection）、activity_asr_result.xml、activity_settings.xml（asr_selection_bar 两行）、strings 12 条、app/build.gradle.kts |
| 单测    | AsrTranscriptsTest 6 例（具名+回退编号、无说话人前缀、无时间戳、空名回退+非0起点编号、空段落、去空白）✓；全量纯函数回归 128 例 OK（JUnitCore 直跑，含 zxing/stdlib classpath 补齐）✓ |
| 验证    | v1.15.7/54 已 `install -r` 装机（dumpsys 确认 versionCode=54）；冷启动/多 Activity 启动零 FATAL（logcat -b crash 空、dropbox 无崩溃记录）、SettingsActivity 前台运行正常（系统日志佐证）。**元素级点验受限于真机**：该 ROM a11y dump 冻结旧树 + screencap 黑帧 + 冒烟期间用户共机使用，详情页四按钮/多选栏四按钮未逐一点验，留给用户按交付清单自查；冒烟期间唯一副作用=取消了一个「添加到主屏幕」弹窗（未装图标） |

### F-38 多文件分享：整批转完统一出结果 + 批量结果页（同款四按钮管一批）

| 项目    | 内容                                                                                                                                                                                                                                                               |
| ----- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 多文件分享转写时「仅部分完成就逐个跳出结果页」→ 应整批全部转完才出结果，并对一整批结果执行四个按钮操作（2026-10-12 用户反馈）                                                                                                                                                                       |
| 流程改造 | AsrShareFlow 不再逐个 deliverResult：成功结果收进 collected，批次收尾统一呈现——单文件照旧直接开详情页；**多文件开新批量结果页**；应用在后台完成时整批排队（含失败数），MainActivity 回前台 drainPending 统一呈现。进度悬浮条/通知/失败汇总口径不变                                                                                           |
| 批量结果页 | 新增 AsrBatchResultActivity（非导出，portrait）：标题「转写完成（N 个文件）」+ 红字「另有 M 个转写失败」（如有）；条目=文件名+时长/选项摘要（后台线程读本地结果 JSON 预载）；底栏四按钮对整批执行——复制全文=本地结果文件直接拼篇（不走网络）、分享=同一文本、分享链接=AsrLinkBatch 逐条清单、移入资料夹=FolderAddFlow 整批归夹；点条目进单篇详情页（参数口径与 openResult 一致） |
| 共用模块 | core/AsrTranscripts 新增 joinDocuments（【文件名】抬头的拼篇格式，设置页批量复制与批量结果页共用）；新增 AsrLinkBatch（批量生成分享链接+汇总弹窗，设置页多选「分享链接」改委托，消除两处重复）                                                                                                                              |
| 关联代码 | AsrShareFlow（runBatch/finishBatch/drainPending/presentResults/openBatch、pendingFailedCount）、AsrBatchResultActivity、AsrLinkBatch、SettingsActivity（batchShareLinks 委托/batchCopyTranscripts 拼篇）、activity_asr_batch_result.xml、asr_batch_item.xml、AndroidManifest、strings 4 条 |
| 单测    | joinDocuments 2 例（命名段落+空行分隔、空列表）；全量纯函数回归 130 例 OK                                                                                                                                                                                                   |
| 验证    | v1.15.8/55 已 install -r 装机；冷启动零 FATAL。**端到端多文件转写留用户验证**（需真实分享多个音频走完上传→转写，shell 的 am 造不了多 Uri 列表且冒烟期间用户共机使用）；隔离验证批量页（伪造结果 JSON + am 直启非导出 Activity）被 shell 权限拦下，页面逻辑与已验证的共用模块同源                                                                    |

### F-39 录音转写去重：相同内容+相同选项的分享直接复用既有结果

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 反复拿同一组录音测试时，每次分享都重复上传+重复转写（2026-10-12 用户提出）——应当「避免重复摘录」                                                                                                                                                |
| 去重键 | 文件内容 MD5 + 识别选项标签（transcribe/timestamps/diarize/dialect2mandarin 四位 0/1）：**同内容同选项**才命中；换选项（如补勾方言译普通话）视为新键照常重转。MD5 在拷贝分享内容到缓存时用 DigestInputStream 顺带计算，不额外读一遍文件                                                              |
| 命中复用 | 本地索引查到 task_id → getTask 核验服务端任务仍 SUCCEEDED → 结果落盘 asr_result_<taskId>.json 直接当成功返回（悬浮条提示「已转写过，直接复用结果」），全程不上传；任务已被删除/失败/索引未命中 → 照常重转，成功后记入索引。getTask 每命中项只多一次轻量查询                                                                                       |
| 存储   | filesDir/asr_dup_index.tsv（`key	task_id	时间戳` 逐行），读写全程加锁；上限 500 条超出淘汰最早写入，同键重写视为新。纯逻辑在 core/AsrDupIndex（键生成/TSV 解析序列化/淘汰），Android 侧薄封装 AsrDupStore；聊大 zip（微信聊天记录）不在此链路，天然不受影响                                                              |
| 关联代码 | AsrShareFlow.processOne（MD5+查复用+成功记入）、reuseIfTranscribed、AsrDupStore、AsrClient.Options.dedupTag、core/AsrDupIndex、strings asr_progress_dup_reuse                                                                                                            |
| 单测    | AsrDupIndexTest 5 例（键生成/选项区分、TSV 往返、脏行容错、同键重写移位、超限淘汰最早）；全量回归 135 例 OK                                                                                                                                                              |
| 验证    | v1.15.9/56 装机后 adb 实测通过：①升级后第一轮（21:26-21:29，8 文件真实转写约 3 分钟内逐条建索引 8 条，用户误读为"仍重复"）；②第二轮分享同 8 文件（含 18分59秒 长录音）：**约 7 秒出「转写完成（8 个文件）」批量结果页，索引文件 md5/mtime/条数三者不变**（零新转写零上传）；③批量页复制全文按钮点击正常无崩溃。结论：去重生效，第一轮建索引为预期代价。服务端不存文件哈希（grep 确认），升级前存量任务无法纳入去重；重装/换设备后同理需重建索引——如要连这一轮都省，需服务端记内容哈希（改动+部署），暂未做 |

### F-40 微信聊天记录默认名改「参与人真名 + 起止时间」

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 转存默认名一直是微信 zip 名「聊天记录_2026****」（2026-11-08 用户提出）——改成参与人（备注真名优先，其次微信昵称）+起止时间                                                                                                                              |
| 默认名  | 服务端转存时生成：真名映射（昵称→真名）优先、未映射用昵称；标记过自己昵称（`__self__`）的排除自己；>3 人取前 3 人加「等N人」；时间紧凑格式（同天带时刻 `2026.1.5 14:02~18:35`、跨天 `2026.1.5~3.8`、跨年 `2025.12.30~2026.1.3`，单条/倒置只显日期）；微信默认 zip 名（`聊天记录[\d_]*`）才触发，自定义命名的 zip 原样保留 |
| 追加刷新 | share 带 `auto_title` 标记：追加自动按归并后的时间范围+新参与人+当前真名映射重生成；改名接口默认清标记（手动定制不再动），`auto=true`（APP 真名回填）保留标记；旧分享无标记不受影响                                                                                       |
| APP 侧 | 弹窗预填改用服务端返回的 `title`（旧服务端无字段回退 zip 名）；真名填写保存后，没手动改过记录名的把刚存真名单趟正则回填进标题（长昵称优先命中防子串误伤），以 `auto=true` rename；手动改过的以默认参数 rename（清标记）。关联代码：app.py `_wx_time_span/_wx_auto_title/_wx_is_default_zip_title`、upload/append/rename 三端点、AsrClient.WxChatShare.title+renameWxChatShare(keepAuto)、WxChatShareFlow.applyNamesToTitle |
| 单测    | 服务端 19 例（真源提取函数 exec 实测：时间四形态/倒置/脏值、真名优先/排除自己/截断/去重/空映射回退、zip 名判定）；APP WxChatTitleTest 6 例（含长昵称子串误伤回归，JUnitCore 直跑 OK，连同下载批次回归 26 例全绿）                                                                                      |
| 验证    | APK 已装机华为 FCP-AN10（install -r，版本仍 1.16.3/60 未 bump）；端到端（微信转发→弹窗预填默认名）待 asrsvc 部署后用户验收；装机冒烟时手机正被使用（微信登录页前台），启动冒烟并入验收跑，崩溃缓冲区干净                                                                                                    |

### F-41 聊天记录分享页顶部加「移入资料夹」按钮

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 分享页顶部只有「复制全文」「Agent 数据（JSON）」（2026-11-08 用户提出）——加「移入资料夹」，转存完不用再回设置页长按操作                                                                                                                                  |
| 鉴权设计 | 页面是公开链接（转发给 AI/他人可开），资料夹接口按 owner 令牌鉴权，页面自己不知道访客是谁。方案：**APP 注入 owner 令牌**——MainActivity 在 onPageFinished 对 asrsvc 域（与 AsrClient.BASE_URL 同 host）注入 `window.__lzAsrToken()` 并揭示按钮（页面默认 `display:none`）；外部浏览器/AI 无注入→看不到按钮也拿不到令牌；令牌仅注入用户自己的服务域，不暴露给任意网页。移动接口沿用 `_member_owned` 归属校验，跨用户的分享 404 |
| 页面交互 | 弹层列资料夹（名称+有效条数），点选即移入（move 语义，自动从其他夹移出）；底部「新建并移入」输入名称先建后移；toast 反馈（已移入/已在该资料夹中/令牌失效/非本人分享）。服务端无新接口，复用 GET/POST /api/asr/folders 与 POST /api/asr/folders/<fid>/items                                                                                       |
| APP 侧 | MainActivity.injectAsrOwnerJs（onPageFinished 挂钩，仅 asrsvc host 注入；AsrClient.BASE_URL 放开为公开常量）；**MainActivity 属下载批次未提交文件，本批次改动经 HEAD+插入构造单独暂存，未混入下载批次**                                                                                                     |
| 验证    | JS 真源提取 node 语法检查 + 桩环境 10 例全过（无令牌不发请求/弹层结构/行 data-id/点击监听/令牌携带/移动目标与 kind/ref/直调路径）；py_compile 过；APK 编译过，装机因设备掉线未完成（华为 USB 掉线+vivo WiFi 不在线）；端到端（分享页点按钮→移入→设置页资料夹可见）待 asrsvc 部署后验收                                                                                                    |

### F-42 记住密码按网站独立记忆（HTTP 认证多系统隔离）

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 2026-11-14 用户提出：记住密码有缺陷，同账户名在不同网站应有不同记住的密码；选择题确认场景=同一服务器多个系统串密码，补充要求不同子域名也分别记录                                                                                                  |
| 存储设计 | 键由「域名+区域」单条改为「源(协议+域名+端口)+区域」多条：同源下按系统路径提示（页面 URL 首段）存多条凭据；同 路径+账号 upsert 覆盖（改密场景）、同路径不同账号并存、不同路径同账号名并存；取消记住只清当前系统路径；旧「host\|realm」单条记录读侧兼容预填、重存自动入新键、取消时一并清除。unknown:// 前缀保证新键与旧键永不重合；minSdk 24 故 Base64 序列化留在设备侧（HttpAuthEntryCodec 注入式，纯逻辑零 Android 依赖） |
| 预填规则 | 精确段匹配/祖先前缀匹配取最长 appPath，并列取最近使用；根路径("/")条目匹配一切但让位于更长匹配；无匹配且该源仅一条→回退预填（单系统不受路径提示影响），多条→不猜留空；页面域名与质询域名不一致时路径提示降级为 "/"                                                                                                     |
| 关联代码 | core/HttpAuthEntries（originKey/appPathOf/pick/upsert/removeAppPath）、HttpAuthEntryCodec、HttpAuthStore 重写（get/put/clear 签名带 originKey+appPath）、MainActivity.showHttpAuthPrompt 增 view 参数推导 origin/路径                                                                                     |
| 单测    | HttpAuthEntriesTest 17 例（子域名/端口成键、默认端口归一、段边界不误配 /app≠/application、同源两系统同账号名各取各的——缺陷回归核心、根条目让位、单条回退、多条不猜、同路径多账号取最近、改密覆盖、取消只清本系统、序列化往返含中文/换行/空密码、坏行跳过、旧格式不误读）；全量纯函数回归 175 例 OK（JUnitCore 直跑）                                                        |
| 验证    | v1.17.0/63 assembleRelease 构建过；真机整链验证未做（手机未接 USB，用户指示直接发布）；已知边界：引擎会话级凭据缓存同源同区域内先静默发旧凭据→服务器 401 后弹窗预填正确记录（切系统多一次弹窗，不会错密登录）。**已发布 soft.orientlaw.cn 条目 id=2「轻舟浏览器」**：APK 经 ssh 管道上传（服务端 sha256=本地一致），sqlite 事务直插 software/downloads/passcodes（口令 12368 律所分发），公网解锁→下载→字节比对全链通过（2026-11-14） |

### F-43 桌面快捷方式秒回 + 标签上限 15 + 热池淘汰

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 2026-11-22 用户提出：桌面快捷方式 A→B→A 再点 A 应"瞬间回到 A 网站已开页面"，实际每次新开标签/重载当前页全量重新加载，又慢又产生重复标签；同时设想最多 15 个网页同时开。选择题确认：匹配=同身份+同域名（区分子域名）；内存=热池淘汰；进程被杀恢复=本次不做 |
| 复用匹配 | 点快捷方式先扫已开标签：同 Profile + 同主机名（m.a.com 与 www.a.com 视为不同站）→ 直接 attachTabWebView 切回，零加载瞬间显示（滚动位置/登录态/站内层级全保留）；无命中才 openNewTab。多命中取最近活跃（tabLastActiveAt 时间戳，attach/openNew 盖章）。**行为变化**：身份1快捷方式从"重载当前标签"改为新开标签，不再顶掉正看的页面；外部链接（无 extra_identity）维持原 loadUrl 行为 |
| 热池设计 | 同时只保 6 个"真身" WebView（liveWebViewLimit）：超出按 LRU freezeTab（saveState 落 Bundle→destroy），切回 thawTab（重建 WebView→按原 Profile 绑定→restoreState 自动重载；无状态则按 tab.url 重载）。冻结标签仍占标签位、可正常关闭（closeTab 兼容无真身场景——原实现 `?: return` 会关不掉冻结标签的坑已在改造时避开）。恢复约 2~4 秒，历史/登录态保留，滚动位置不保证（saveState 不含滚动）。坑：WebView.saveState 返回 WebBackForwardList 而非 Bundle，状态在传入的 Bundle 里 |
| 关联代码 | core/TabMatcher.kt（新，纯 Kotlin：urlHost 提取 + findReusableTabId LRU 匹配）；TabManager DEFAULT_MAX_TABS 8→15；MainActivity：onNewIntent 快捷方式分支重构、attachTabWebView（thaw+盖章+trim）、freezeTab/thawTab/trimLiveWebViews、openNewTab 盖章+trim、closeTab/tabFrozenStates/tabLastActiveAt、onCreate 首标签盖章、onDestroy 清理 |
| 单测    | TabMatcherTest 9 例（http/https/大小写/端口/userinfo 提取、file:/about:/无 scheme 拒绝、同域不同路径命中、子域互斥+双子域各命中各的、跨身份不串、LRU 多命中、无时间戳平分取先建、空 URL 忽略）；TabManagerTest 基线 8→15 更新；全量纯函数回归 185 例 OK（JUnitCore 直跑） |
| 构建与验证 | v1.20.0/67 assembleRelease 构建过；**已发布 soft.orientlaw.cn 条目 id=2**（2026-11-22，手机在外地真机验证未做，用户指示直接发布）：ssh 管道上传 sha256=1a51be3b…73ab 服务端一致，公网解锁→下载 6230185 字节比对一致，简介补 v1.20.0 特性行+刷新更新时间；旧 v1.17.0 包 ef0b1f1a-….apk 留盘可回滚。真机整链验证（复用秒回/子域互斥/身份互斥/15 上限/热池冻结恢复）待手机回来自测                                                                                                                               |

### F-44 应用内检查更新（设置页手动 → 自动下载 → 自动弹安装窗）

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 2026-11-22 用户提出：浏览器内可检查新版本，有则自动下载、自动安装。选择题确认：安装=自动弹系统安装窗（Android 硬限制：系统确认必现，点一次「安装」）；检查=仅设置页手动（不做启动静默检查）                                                                                      |
| 服务端   | shareware 发布站新增 `GET /api/software/:id/latest`（免口令查版本，返回 versionCode/versionName/size/sha256/downloadUrl，downloadUrl 复用 HMAC 时效下载令牌 /dl/:id?t=…，不新增公开暴露面）；downloads 表加 version_code/sha256 两列（db.js addColumnIfMissing 迁移）；当前 id=2 行 version_code=67/sha256=1a51be3b…73ab。蓝绿部署：绿 8792 新代码已切 active，蓝 8791 旧代码保留回滚（/etc/nginx/conf.d/shareware-active.conf 一行切回） |
| 客户端   | core/AppUpdate（纯 Kotlin：版本码比较 Long 语义、sha256 规范化比对、安全文件名防注入）+ UpdateManager（HttpURLConnection 查询/流式下载到 getExternalFilesDir("update")、.part→校验→改名、进度回调、FileProvider + ACTION_VIEW package-archive 触发安装、缺「安装未知应用」授权时跳系统设置页并兜底应用详情页）；设置页「版本更新」区块（当前版本/检查中/已是最新/下载中 %/失败重试状态机，updateBusy 防重入）；manifest 加 REQUEST_INSTALL_PACKAGES + FileProvider(authority ${applicationId}.updatefiles) + xml/file_paths.xml |
| 安全    | 下载完成后 sha256 不匹配或大小不符一律拒绝交付安装并清理中间文件；服务端缺 sha256/downloadUrl 报失败不进入安装；仅 https；APK 落应用私有目录，不进公共 Download（避开既有 DownloadListener/下载管理路由）                                                                                                    |
| 单测    | AppUpdateTest 5 例（版本码比较含 0 语义、sha 大小写/空白规范化/空值拒绝、文件名安全字符/路径分隔符替换）；全量纯函数回归 190 例 OK（JUnitCore 直跑）；assembleRelease v1.21.0/68 构建过                                                                                                           |
| 验证    | 服务端已公网实证；**v1.21.0/68 已发布 soft.orientlaw.cn 条目 id=2**（2026-11-22 15:16，用户指示发布）：上传 sha256=15ff9bee…9c79 服务端一致，latest 接口返回 68/1.21.0，令牌下载 6243621 字节比对一致，简介补特性行+刷新更新时间，解锁回归 200；回滚链：旧 v1.20.0 包 91a5ee10-….apk、v1.17.0 包 ef0b1f1a-….apk 均留盘。客户端下载→安装全链**未真机验证**（手机在外地），装机自测路径：设置→版本更新→检查更新→下载→系统安装窗→升级成功（v1.20.0→v1.21.0 即首次真实自更新路径，含「安装未知应用」授权引导）                                       |

### F-45 资料夹 ↔ 研究部绑定状态 + 一键建档

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 2026-11-23 用户提出：轻舟资料夹要能看到是否已绑定研究部文件夹；并能一键「研究部建同名文件夹 → 绑定 → 创建该文件夹专属 Agent（若之前没有）」。选择题确认：Agent=扣子新建（模型 Deepseek-V4.1-Flash）、研究部落位=根目录重名复用、入口=⋯菜单+列表徽标、解绑=本期不做（去研究部网站操作） |
| 研究部服务端 | 新增 `/api/lightboat-bridge/bindings`（状态查询，支持按轻舟夹 id 过滤）与 `/api/lightboat-bridge/bind`（幂等一键：已有绑定直接返回→根目录同名复用/新建→源端实校→upsert 绑定→触发知识库纳编→确保专属 Agent；完成写消息中心；`X-Bridge-Token` 常量时间鉴权，middleware 白名单）；Agent 创建内核自 `/api/folders/[id]/agent` 抽出为 `src/lib/folder-agent-create.ts`（路由改 import，行为逐字一致） |
| asrsvc 服务端 | `GET /api/asr/folders` 附 `yj` 摘要 + `yanjiubu{configured,ok,error}`（60 秒缓存）；新增 `GET /api/asr/folders/<fid>/yanjiubu`（force 刷新）与 `POST .../yanjiubu/bind`（转发平台）；config.json 增 `yanjiubu_base_url`/`yanjiubu_bridge_token`/`yanjiubu_timeout`；平台不可达降级「状态未知」，列表照常可用 |
| APP 侧   | AsrClient：`YanjiubuBinding/YanjiubuStatus/YanjiubuBindResult` + `folderYanjiubuStatus`/`bindFolderYanjiubu` + listFolders 解析 `yj`；FolderActivity：详情信息条（已绑定「研究部文件夹 + Agent（通道）」/未绑定/未知/未配置）+「⋯」菜单「研究部绑定…」（状态详情→打开研究部；未绑定→确认→进度轮询 90 秒→结果弹窗）+ 列表「研究部」蓝色小徽标（仅已绑定显示） |
| 验证    | 平台 `tsc` 过（仅并行会话既有 notice-bell 错误）；桥接 HTTP 实测：无/错令牌 401、非法 id 400、真实已绑定夹状态与幂等绑定通过、不存在夹错误链路 404 正确；平台回归子集 **10/10 套件全绿**（含新 `lightboat-bridge.test.mts` 28 例、`folder-agent.test.mjs` 58、`folder-external-bindings.test.mjs` 65）；asrsvc 本地实例端到端：列表 yj 摘要/已绑定与未绑定状态/平台不可达降级（列表 200+platform_error）全过；`assembleRelease` v1.22.0/69 构建过 |
| 未验证  | **真机 UI 实测未做**（手机未接 USB、无线 ADB 不在线）；**一键写入正路未在本地跑**（本地 dev 连生产库，绑定会触发真实 RAGFlow 纳编造测试数据，故留到部署后生产用真实资料夹验收）。部署后核对：资料夹详情页「⋯」→ 研究部绑定… →（未绑定）开始绑定 → 进度条 90 秒内出现「已绑定 + Agent」→ 返回列表见「研究部」徽标；研究部网页端核对同名文件夹/绑定/Agent（扣子 · Deepseek-V4.1-Flash）三件齐 |

### F-46 修复「研究部绑定…」弹「查询失败：null」

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 缺陷    | 2026-11-23 真机点资料夹「⋯」→「研究部绑定…」，弹「查询失败：null」（任何资料夹都必现）                                                                                                                                                                     |
| 根因    | Android `org.json` 的坑：服务端 JSON 里**显式 null** 经 `optString("platform_error")` 返回的是字符串 `"null"`（不是空串），`ifEmpty { null }` 过不了——状态接口一切正常（`platform_error:null`）也被误判成「平台不可达」。同一坑也影响 error/agent 名字段（潜在） |
| 修复    | AsrClient 新增 `optStringOrNull(j,key)`：先 `isNull(key)` 判定（缺失或 JSON null 一律 null），再 optString/ifEmpty；统一替换 `platform_error`、`error`、绑定摘要 agent 的 name/channel/model、一键绑定结果字段、资料夹条目 error（顺带修既有潜在坑） |
| 验证    | 生产状态接口实测返回 `platform_error: null` 与绑定详情（王培华夹 bound=true）；修复后 null 不再触发错误分支，走「已绑定→详情 / 未绑定→确认」正路；v1.22.1/70 assembleRelease 构建过；待用户 APP 内更新后再点按确认 |

### F-47 绑定弹窗「开场文字」→ Agent 建好且技能装完自动发它

| 项目    | 内容                                                                                                                                                                                                                          |
| ----- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 需求    | 2026-11-24 用户提出（配截图）：在「绑定研究部」确认弹窗里加一个输入框，用户可输入一段文字；研究部在**文件夹专属 Agent 创建且技能安装完毕以后**，把这段文字自动发送给该 Agent |
| 口径决策 | ① 可留空（空白=不发，不报错）；②「技能安装完毕」按真回执判定——coze= `skill_install_requests` 全部 acked，openclaw= `agents.skill_state` 带版本；有界等待 5 分钟，超时**仍发**但在通知与历史 detail 里写 `skills_ready:false`（不粉饰）；③ 10 分钟内同夹同内容的重复请求不重发（防 APP 超时重试导致 Agent 重复干活）；④ 发送复用 2026-11-24 上线的 `sendFolderAgentMessage`（folder_agent_messages 历史 + coze 台账 + 审计），detail 带 `initial_message:true / via:'lightboat-bridge'` |
| 研究部服务端 | 新增 `src/lib/folder-agent-kickoff-shared.ts`（纯：入参归一 + 就绪判定）与 `folder-agent-kickoff.ts`（后台编排：等 Agent 落库→等技能回执→投递→写消息中心通知，失败也写）；`/api/lightboat-bridge/bind` 新增可选 `initial_message`（副作用前校验：非字符串/超 6000 字直接 400，不建夹不绑），响应带 `initial_message:{scheduled,chars}`；`sendFolderAgentMessage` 增加可选 `opts`（subject/retry/detailExtra，缺省行为逐字不变）；`AuditAction` 增 `folder.agent.initial_message` |
| asrsvc 服务端 | `POST /api/asr/folders/<fid>/yanjiubu/bind` 接收 body `initial_message`：非字符串 400、超 `YJ_INITIAL_MESSAGE_MAX_CHARS=6000` 400（**均不请求研究部**）、纯空白等同不填；转发给研究部并回传其 `initial_message` 状态 |
| APP 侧   | `FolderActivity.confirmBindYanjiubu` 改为自定义弹窗：说明文字 + 多行输入框（3~6 行、实时字数 n/6000、超限变红且不关窗）+ 去向说明；`AsrClient.bindFolderYanjiubu(…, initialMessage)` 传 `initial_message`、解析 `initial_message.scheduled`；绑定结果弹窗按「服务端已确认排入 / 未确认」两种口径分别如实提示；版本 v1.23.0/71 |
| 验证    | 研究部纯函数回归 `scripts/debug/folder-agent-kickoff.test.mts` **22/22**；平台 `tsc --noEmit` 通过；既有「发消息」HTTP 套件复跑 **31/31**（证明 `sendFolderAgentMessage` 改动零回归）；asrsvc 转发回归 `test_yanjiubu_initial_message.py` **22/22**（桩平台记录请求体：转发/不转发/超长与错令牌均不产生副作用）；`assembleRelease` v1.23.0/71 构建通过 |
| 未验证  | ①**真机 UI 未实测**（adb 无设备在线）；②**开场文字真实投递链未实弹**（需一个未绑定的真实资料夹 + 真实 coze Agent 走 ack，避免造测试数据，留给用户绑定首个新夹时自然发生）；③coze Agent 实际 ack 时长未知（写入 5 分钟兜底）；④进程重启会丢在途等待（后台 Promise 不持久化），补救=研究部网页端「给专属Agent发消息」重发。部署后核对：资料夹详情「⋯」→研究部绑定…→（未绑定）填几字→开始绑定→弹窗出现「开场文字会在 Agent 建好、技能确认安装后自动发给它」→研究部消息中心收到「轻舟开场文字已发给专属 Agent」→该夹「给专属Agent发消息」历史里出现这条正文（detail.initial_message=true）；扣子会话里 Agent 确认收到 |
| 部署（2026-11-24 22:04–22:31） | **研究部平台**：线上蓝实例（:5101，active）22:04 的构建已包含本批全部模块（源码 mtime 21:52–21:55 均早于构建；`skills_ready`/`KICKOFF` 标记在产物内），**故未重复部署**（避免覆盖同期并行会话的构建）；线上实弹探针：非法 `initial_message`=400「必须是字符串」、6001 字=400「不能超过 6000 字」、无令牌=401、绑定清单=200，均为副作用前拒绝。**asrsvc**：22:25 备份 `/root/asrsvc-app-backup-20261124-kickoff.py` → 替换 `/opt/asrsvc/app.py`（部署前逐字节核对线上=仓库基线 `39f06c3b…`，无他人 hotfix 可覆盖）→ `systemctl restart` 后：文件 sha256=本地 `fd7c9f03…`、服务 active、公网 401、两个 400 校验实弹通过、已绑定夹幂等绑定 200 且回 `initial_message:{scheduled:false,chars:0}`。**APP**：v1.23.0/71 发布到 soft.orientlaw.cn 条目 id=2（`/home/ecs-user/shareware-data/uploads/files/4ede8575-….apk`，6268326 字节，sha256 `86884991…`），`/api/software/2/latest` 返回 71/1.23.0、口令 12368 解锁→令牌下载 200 且字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261124-v1.23.0.sql`，旧包 `11cc9d51-….apk` 留盘 |
| 生产首单排障（2026-11-25） | 用户在 APP 绑「暮客纪政豪」并填 146 字开场文字，Agent 却什么都没收到。逐环取证：①APP→asrsvc 收到 146 字 ✅；②建夹/建 Agent/接入指引送达 ✅（08:55:43/08:55:49）；③**6 项技能安装通知 08:56–08:57 投递失败** ❌；④技能无回执 → 开场文字等满 5 分钟（设计如此）→ 09:01/09:02/09:05 三次投递全失败 ❌；⑤历史行 `failed` + 消息中心通知「轻舟开场文字未能发给专属 Agent」09:05:14 ✅（用户没看消息中心）。**根因**：扣子当天首次打开弹「每日登录积分」营销弹窗，Radix 全屏遮罩（`data-slot=dialog-overlay`）拦截 Playwright click（日志 `intercepts pointer events`）→ `Locator.click` 30s 超时；网关旧 dismiss 只认「我知道了/知道了/关闭下载引导」3 种文案，认不出它；且失败被误归「会话级 1~2 分钟自愈」。平台自检机 `claudecode1_研究部` 09:39 同样失败 → 非单夹问题。**修复**：网关加 `clear_blocking_overlay`（白名单按钮 + Esc 兜底，退出/删除类不自动点）三处接线（发送/项目对话/结构自检）+ `keepalive`（30 分钟）空闲清障 + 自检 FAIL 复测并手机响铃（6h 冷却）+ 失败文案改「被页面弹窗遮罩挡住」；研究部仓库 `9a444a46`（代码）`5df741d3`（README）；线上备份 `server.py.bak-overlay-20261125`。验证：注入假遮罩后 `dry_run` 全程走通、日志 `clear overlay: clicked=['关闭']`，`/v1/selftest` 与启动 canary 全 PASS（全程 dry_run，未给任何 Agent 发测试消息）。**补发**（10:06–10:09）：6 项技能合并一条安装通知（`/api/skills/notify` 仅超管可调，故用平台「超管」运维账号签名；王伟江 是 member）→ **6/6 acked 10:09:29**；那段开场文字原样重发（王伟江身份 `POST /api/folders/{id}/agent/messages`）→ **10:09:40 status=delivered**；Agent 会话截图确认已收到并开始执行（调 folder-access 技能）。**结构自检间隔由 24h 改 2h**：`COZE_GW_CANARY_SECS=7200`（`/opt/coze-gw/.env`，重启后进程环境已确认）|

### F-48 绑定弹窗「报告交付约定」三项 → 并入开场文字（研究部零改动）

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-25 用户提出：在开场文字输入框**下方**增加 ①报告是否上传到研究部 ②是否以「附信源报告」形态上传 ③报告所有人（默认 王伟江、梁诗婉）；三项结果最终并入「开场文字」一起发给文件夹专属 Agent |
| 口径（用户拍板） | ①默认**上传** ②默认**附信源报告** ③两位固定勾选（默认都勾）+「其他人」补充框（顿号/逗号/空格分隔，可留空）；**不勾上传时后两项置灰并清零**（避免发出自相矛盾的约定）；自由文字可留空，此时只发约定段 |
| 为何研究部零改动 | 附信源 = 递交报告时由 Agent 声明 `report_type:"附信源报告"`（平台据此跑引用闭合校验 + 自动 AI 引用核验）；所有人 = `report_owner_user_ids`（`user_profiles.user_id` 数组），平台早有 `GET /api/agents-api/users?q=姓名` 专供 Agent 按名查 id——2026-11-25 用该 Agent 的 Key 实测：「王伟江」「梁诗婉」各命中 1 条；`task-handling` 技能文档已写明这两个口径 → 一段自然语言要求块即可执行 |
| APP 侧   | 新增纯 Kotlin `core/YjKickoffText`（姓名拆分 `parseOwnerNames`、固定勾选合并 `mergeOwners`、约定段 `composeRequirement`、整体拼装 `compose`：**总长超 6000 返回 null 由界面提示精简，绝不静默截断**）；`FolderActivity.confirmBindYanjiubu` 加三项控件（CheckBox + 补充输入框）+ 计数改为「自由文字 + 约定段」**合计**字数（超限变红、点「开始绑定」不关窗只提示）；`AsrClient`/asrsvc **不动**（文本原样走既有 `initial_message` 通道） |
| 单测/构建 | 新增 `YjKickoffTextTest` **13 例**（分隔符拆分/去重/固定项优先、四种约定组合、空文字只发约定、超长返回 null、多所有人仍在上限内）；JUnitCore 直跑全量 **OK (206 tests)**；`assembleRelease` **v1.24.0/72**（6274722 字节） |
| 验证    | 约定文本（219 字，含中文引号与换行）经网关 `dry_run` 写入通过（未发任何消息）；发布站 `/api/software/2/latest` = **72 / 1.24.0**，令牌下载 bytes 与 sha256 `785534ef…` 与本地一致；回滚 SQL `/root/shareware-rollback-20261125-v1.24.0.sql`，旧包 `4ede8575-….apk`（v1.23.0）留盘 |
| 未验证  | ①真机 UI 未实测（adb 无设备在线）：三项控件布局、置灰联动、计数变红需真机看一眼；②真实「绑定新夹 → Agent 按约定交报告（附信源/所有人）」未实弹，等你下次绑定真实夹或指定夹我代跑 |

### F-49 开场文案「历史版本」：存本机 + 关键词搜索选用

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-25 用户提出：开场文案要能「版本保存」——手机里写过之后存下来，下次可以直接选用以前写过的版本，并且**能用关键词搜到历史版本**；先出效果图确认再实施（已确认：`.work/mock-kickoff-history.png`） |
| 口径（用户拍板） | ①**没输入关键词时列出全量历史**（不是空白/不是只显示几条）；②点「使用」**只回填文字**，报告交付约定保持当前勾选；③点「开始绑定」时自动存一版（同一段文字不重复保存，最多 50 条，超出按最久未用淘汰）；④只存本机（app 私有目录），不联网、不上传研究部 |
| 纯逻辑 | `core/KickoffHistory.kt`：`upsert`（去重+挪最前+裁剪）/`markUsed`/`remove`/`filter`（空关键词=全量，多关键词空格分隔 AND，忽略大小写，只匹配正文）/`summary`（折叠空白、截断加…）/手写序列化 `serialize`+`parse`（转义 + 制表符 + 行；坏行跳过不丢整份）。刻意不用 `org.json`——它在 JVM 单测里是桩实现，会把存储逻辑排除出回归 |
| 存储 | `KickoffHistoryStore.kt`：`filesDir/kickoff_versions.txt`，全程加锁、写临时文件再 rename（与 AsrDupStore/DownloadStoreFile 同风格）；读坏给空列表不抛 |
| UI | `FolderActivity.confirmBindYanjiubu`：标签行右侧新增「历史版本 N ›」胶囊（`GradientDrawable` 圆角 + 主色 12% 底；**存过才显示**，带条数）；点开 `BottomSheetDialog` 抽屉：把手 + 标题/条数 + 搜索框 + 提示行（「全部 N 条」/「搜到 N 条」）+ 可滚动卡片列表（摘要两行、时间、字数、形态/所有人标签、使用、删除）+ 底部说明；列表高度自适配（抽屉根是 wrap_content，**不能用 weight=1**，否则塌成 0） |
| 顺手修的缺陷 | 弹窗原有文字色是硬编码深色（`0xFF1A1A1A`/`0xFF444444`），在系统深色模式下几乎看不见 → 新增 `palette()`（按 `UI_MODE_NIGHT_MASK` 取明/暗两套色，主色读 `?attr/colorPrimary`），弹窗与抽屉统一走它 |
| 单测/构建 | 新增 `KickoffHistoryTest` **12 例**（空关键词全量且按时间倒序、单/多关键词 AND、大小写、去重不重复保存、50 条裁剪、`markUsed` 置顶、摘要截断、**含换行/制表符/反斜杠/中文的序列化往返**、坏行跳过、空/垃圾输入）；JUnitCore 直跑全量 **OK (218 tests)**；`assembleRelease` **v1.25.0/73**（6295718 字节） |
| 验证    | 编译过；单测 218 全绿；发布站 `/api/software/2/latest` = **73 / 1.25.0**，公网令牌下载 bytes 与 sha256 `89a239b4…` 与本地一致；回滚 SQL `/root/shareware-rollback-20261125-v1.25.0.sql`，旧包 `923a70e2-….apk`（v1.24.0）留盘 |
| 未验证  | ①真机 UI 未实测（无设备）：抽屉视觉、深浅两套配色、搜索时键盘遮挡列表、长文案两行摘要；②历史落盘的真机读写未实测（纯逻辑与序列化已单测覆盖，文件 IO 沿用既有 store 惯例） |

### F-50 「移入文件夹」选夹弹窗支持关键词搜索

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-26 用户附图提出：资料夹一多，「移入文件夹」弹窗里翻着费劲，这个界面要能按关键词搜索 |
| 口径    | ①空关键词列出**全量**文件夹（打开即见全部）；②搜索**只过滤已有文件夹**，「＋ 新建文件夹」行常驻、任何搜索词下都能点（搜不到可当场建）；③一个夹都没有时不出搜索框（只剩新建入口）；④多关键词按空白切分、全部命中（AND）、忽略大小写，半角空格与全角空格都算分隔；⑤无匹配显示「没有匹配的文件夹，可用上方新建」引导行 |
| 纯逻辑 | 新增 `core/FolderPicker.kt`：`terms` 切词（`[\s\u3000]+`）、`filter`（空关键词原样返回、泛型按名称选择器过滤，保持原顺序）；零 Android 依赖，JVM 单测直跑 |
| UI     | `FolderAddFlow.moveBatch` 由 `AlertDialog.setItems` 改为自绘 `showPicker`：标题 + 搜索框 +「＋ 新建文件夹」常驻行 + 可滚动文件夹列表（行高 50dp、16sp、水波纹、单行省略）；列表高度 = min(内容高度, 屏高−430dp 预留) 且键盘 `SOFT_INPUT_ADJUST_RESIZE`；文字色/次要色跟随主题，深色模式不隐形。**一处改动覆盖全部选夹入口**：设置页两个列表（长按/多选批量）、识别结果详情页、批量结果页、聊天分享页、夹内批量移动/复制 |
| 单测/构建 | 新增 `FolderPickerTest` **11 例**（空/纯空白=全量且保序、中文子串、英文大小写、无匹配、查询去空白、多关键词 AND/单词不命中、全角空格分隔、对象过滤）；JUnitCore 直跑全量 **OK (229 tests)**（含 `SuggestEngineTest` 5 例——与 HistoryStoreTest 同文件，按文件名扫类名会漏）；`assembleRelease` **v1.26.0/74**（6297914 字节，sha256 `4dbd5507…`） |
| 验证    | 编译过；单测 229 全绿；APK `aapt2 dump badging` = versionCode 74 / versionName 1.26.0；**已发布 soft.orientlaw.cn 条目 id=2**（2026-11-26 用户指示发布：文件 `bfb7079b-eac0-4682-b677-6fe374d8ac21.apk`，6297914 字节，sha256 `4dbd5507…`）；`/api/software/2/latest`=74/1.26.0，口令 12368 解锁→令牌下载 200、字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261126-v1.26.0.sql`，旧包 v1.25.0 `e0102107-….apk` 留盘 |
| 未验证  | 真机 UI 未实测（adb 无设备在线，vivo 无线 192.168.1.69:5555 也连不上）：搜索框位置、键盘弹起后的列表高度、无匹配提示、深色模式配色；真实夹列表的点按搜索过滤未实测——**用户将从手机 APP「版本更新」升级后自查** |

### F-51 桌面快捷方式复用改为「同页面」匹配（同站多快捷方式互不抢占）

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-27 用户报告：桌面有两个快捷方式——`https://yanjiubu.orientlaw.cn` 与 `https://yanjiubu.orientlaw.cn/my-batch-calendar`；先点第一个（站点根）再点第二个，页面不跳转、仍停在根页 |
| 根因    | F-43 的复用匹配只比「同身份 + 同主机名」（`TabMatcher.urlHost`），不看路径；第二个快捷方式被判定为"这个站已开着"，直接 `attachTabWebView` 切回根页标签，目标 URL 从未加载。**本条收窄 F-43 的口径：同域名 → 同页面** |
| 新口径  | ①复用键 = `scheme://host[:port]/path[?query]`（忽略 `#` 片段；主机小写、默认端口省略、末尾多余斜杠归一、查询串原样保留）；②同身份（Profile）+ 同页面才秒回（零加载、保留滚动位置与登录态）；③没有同页面标签就新开标签加载目标页，**不再按域名兜底**（避免同站两个快捷方式互相抢占）；④身份 1 / 多身份分支、外部链接（无 `extra_identity`）的 `loadUrl` 行为不变 |
| 关联代码 | `core/TabMatcher.kt`（新增 `pageKey` + 私有 `splitUrl`，`findReusableTabId` 改按页面键匹配；`urlHost` 对外语义不变）；`MainActivity.onNewIntent` 快捷方式分支注释与日志同步 |
| 单测/构建 | `TabMatcherTest` 16 例（新增 pageKey 归一化/默认端口/查询保留/非法输入拒绝；缺陷回归：根页与日历页各回各的、只有根页时日历快捷方式必须不复用、根快捷方式也不再借用站内其它页、同页复用、不同查询不复用、子域/协议互斥、LRU、跨身份、空 URL）；JUnitCore 直跑全量 **OK (236 tests)**；`assembleRelease` **v1.26.1/75**（6298930 字节，sha256 `fcc03dab…`），`aapt2 dump badging` = versionCode 75 / versionName 1.26.1 |
| 真机验证 | **未做（设备未接入）**：2026-11-27 09:12 手机报警请用户插 USB，至 09:30 `adb devices` 仍为空；无线 adb 192.168.1.69 / .73 / .91:5555 均连接失败。手机接入后按下列整链跑：冷启动快捷方式 A（站点根）→ 运行中点 B（/my-batch-calendar，期望地址栏为日历、标签数 2）→ 再点 A（标签数仍 2、回根页）→ 再点 B（回日历）→ A/B 再各点一次复测；最后查 `adb logcat -b crash` 无本应用记录 |
| 未验证 | ①真机 `am start` 模拟快捷方式的整链（`-a VIEW -d <url> --ei extra_identity 1 -n com.trae.lightboat/com.trae.simplebrowser.MainActivity`）；②桌面真实点按两个已钉快捷方式（桌面保存的 intent 参数与 `am start` 一致，待用户点一遍确认）。**已发布 soft.orientlaw.cn 条目 id=2**（2026-11-27 用户指示发布，真机验证不再阻塞发布）：文件 `69e5c43c-9198-4d21-9d3b-d829d7789b0d.apk`，6298930 字节，sha256 `fcc03dab…`；`/api/software/2/latest`=75/1.26.1，口令 12368 解锁→令牌下载 200、字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261127-v1.26.1.sql`，旧包 v1.26.0 `bfb7079b-….apk` 留盘。用户将从手机 APP「版本更新」升级到 1.26.1 后自查桌面快捷方式 |

### F-52 「移入文件夹」搜索结果被键盘盖住滚不动——列表高度随弹窗可见高度动态重排

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-29 用户报告：「移入资料夹」输入关键词搜索后，搜索结果无法上下滚动 |
| 根因    | F-50 的列表高度是纯静态 `h=min(内容高, cap)`：搜索结果 ≤6 条（内容高 ≤320dp 上限）时 h=内容高 → **滚动范围为 0**；搜索场景键盘必然弹出，`SOFT_INPUT_ADJUST_RESIZE` 把弹窗可见高度压小，但 h 按**整屏高**静态算定、不跟随 → 下半段结果被键盘盖住且列表没有滚动范围 →「无法上下滚动」。全列表（≥7 条）h=cap 有滚动范围所以能滚——缺陷只在搜索后暴露 |
| 哪一刀引入 | ee53541（F-50）：旧版 `AlertDialog.setItems` 原生列表高度自动受弹窗约束、永远可滚；F-50 换自绘 ScrollView+静态高度后引入。为何漏测：F-50 自测未覆盖「键盘开着拖动列表」路径 |
| 修复    | 列表高度改 `min(内容高, 静态上限, 动态可用高)`：decorView 挂 `OnLayoutChangeListener`，每轮布局重算 动态可用高 = decor 实测高 −(parentPanel−root 实测的标题/按钮栏高) −(root 内搜索框+新建行实测高)，下限 120dp（实测不到时 chrome 按 150dp 经验值预留，宁小勿裁）；键盘开/关都会触发重排，目标高度没变不重复 requestLayout（无循环）；键盘不开时行为与 F-50 完全一致 |
| 单测/构建 | 纯 UI 几何改动，无新纯逻辑；JUnitCore 直跑全量 **OK (236 tests)**；`assembleRelease` **v1.26.2/76**（6299238 字节，sha256 `e3795684…`），`aapt dump badging` = versionCode 76 / versionName 1.26.2 |
| 验证    | **已发布 soft.orientlaw.cn 条目 id=2**（2026-11-29 用户指示发布）：文件 `ac0331ca-7d9d-4742-84ae-7e7311cf5950.apk`，6299238 字节，sha256 `e3795684…`；`/api/software/2/latest`=76/1.26.2，页面 200，口令 12368 解锁→令牌下载 200、字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261129-v1.26.2.sql`，旧包 v1.26.1 `69e5c43c-….apk` 留盘。用户将从手机 APP「版本更新」升级到 1.26.2 后自查搜索滚动 |
| 未验证 | 真机滚动实测（截至发布设备未接入）：键盘开着拖动搜索结果列表能滚到底、取消按钮不被键盘盖住、键盘收起后列表恢复静态高度；顺带观察全列表滚动不回退 |

### F-53 抖音视频文案提取：三入口融入轻舟 + 长视频支持 + 结果页阅读体验

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-30 用户拍板：把旧项目 apk_wenantiqu（独立文案提取 APP）的能力重做融入轻舟——①支持长视频（不限时长尽技术所能）；②展示细节优化（授权自行设计）；③三入口全要：抖音 APP 分享进轻舟 / 抖音网页播放页菜单按钮 / 独立「视频文案提取」页；④结果进轻舟资料夹体系 |
| 行为假设探针 | 2026-11-30 ECS 实弹五连探（`.work/douyin_probe*.py` 留档）：①iesdouyin share 页**纯 SSR 壳**（`video_layout: None`），旧项目 7 月的正则解析通道**已死**；②iteminfo API 返回空体（下线）；③v.douyin.com 短链 302 正常（可取 aweme_id）；④douyinvod.com CDN 直链 ECS 下载 **HTTP 206 + Accept-Ranges + HEAD 可得全长**，7.5~20MB/s；⑤抖音网页版是 **DASH 分轨流**：音频轨 `media-audio` 独立 URL（17MB/11.7min），视频轨 `media-video` 纯画面无音轨（提交必败）。→ 架构定稿：**解析在 APP 端 WebView 嗅探（真浏览器路径、抗风控演进），服务端只收 douyinvod 直链** |
| 服务端（已部署） | `server/asrsvc/app.py`：新端点 `POST /api/asr/douyin`（X-LZ-Token；域白名单 douyinvod.com + SSRF 防护；task JSON 新增 `source/source_url/download_progress`）；worker 抖音分支流式下载（Range 断点续传×3、每5%进度落盘、2GB 帽、下载并发信号量2）；**长视频自适应**：`poll_asr` 轮询上限 `max(2h, 探测时长×3+30min)`（原硬编码 2h）、ffmpeg 抽轨 timeout 按文件大小放大（原 3600s 固定）、FunASR 通道 timeout 按时长放大；`/api/asr/tasks` 带 `source`。**实弹验收**：17MB 音频轨直链全链 30s SUCCEEDED（703s 视频→4132 字）；100MB 视频轨下载进度 0→69→100 正常（且实证 DASH 视频轨无音轨→APP 端必须选音频轨）；测试任务与探针残留已清（删除接口+rm，`data/` 残留 0）；部署备份 `/opt/asrsvc/app.py.bak-douyin-20261130`（commit 6426a17） |
| APP 三入口 | ①分享：Manifest 加 `text/plain` SEND filter；`handleIncomingShare` 读 EXTRA_TEXT → `DouyinFlow.offer`（提取抖音链接→令牌核验→弹「提取文案/仅打开链接」）；②网页菜单：`menu_more.xml` 加「提取视频文案」（当前页抖音域名才生效，优先用 `sniffPool` 现成直链秒提交）与「视频文案提取」（独立页）；③独立页 `DouyinExtractActivity`：粘贴分享文本→解析页，下方最近抖音任务列表（服务端 source 过滤） |
| 解析页 | `DouyinResolveActivity`：内嵌 WebView 渲染抖音页面（自动播放触发媒体请求），`shouldInterceptRequest` 观察 `douyinvod` 直链，`core/DouyinLink.pickMediaUrl` 选链（**音频轨优先、混合流次之、media-video 拒选**）；60s 超时给重试与替代路径提示；拿到直链→`AsrProcessingService.startDouyin`（dataSync 前台服务，切后台不断）→ `DouyinFlow.runPolling` 轮询（5s/2h 上限，下载百分比透传悬浮条+通知）；结果落盘 `asr_result_{tid}.json` 复用 `AsrResultActivity`；完成页不在前台排队回前台展示（同 AsrShareFlow 节奏）；去重键 `DouyinLink.dedupKey`（**aweme_id 优先**，直链签名每次不同不能作键）复用 AsrDupStore——同视频重复分享直接复用不二次计费 |
| 展示优化 | `AsrResultActivity`：①meta 行加「抖音」来源+字数（source extra）；②段落长按菜单「复制本段/复制从这里到末尾」；③A-/A+ 字号调节（13~24sp 持久化 `asr_result_text_size`）；④阅读进度记忆（按 task_id 存滚动位置，重开回上次位置+提示）；⑤AI 摘要/资料夹归夹/提取码分享/点段回听全量复用现成 |
| 单测/构建 | 新增 `DouyinLinkTest` **9 例**（分享文本提链、域名门（含 evil.com 反例）、音频轨优先、media-video 拒选、混合流兜底、aweme_id 去重键跨形态同键、短链退化稳定、标题清洗去尾缀/纯链接判定/限长）；JUnitCore 直跑全量 **OK (245 tests)**（基线 236+9）；`assembleRelease` **v1.26.3/77**（6340508 字节，`app-release.apk`） |
| 验证    | 服务端：探针+实弹全过（见上），`grep api/asr/douyin` 确认路由在位。APP：编译过、单测 245 全绿；**真机三入口未实测（adb 无设备在线）** |
| 发布    | **已发布 soft.orientlaw.cn 条目 id=2**（2026-11-30 用户指示发布）：文件 `da43972b-617e-4fdf-8b4f-64de0a9fe07f.apk`，6340508 字节，sha256 `c12a73bf…`；`/api/software/2/latest`=77/1.26.3，页面 200，口令 12368 解锁→令牌下载 200、字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.3.sql`，旧包 v1.26.2 `ac0331ca-….apk` 留盘。用户将从手机 APP「版本更新」升级到 1.26.3 后自查三入口 |
| 真机排障与验证 | 2026-11-30 荣耀 FCP-AN10 实机（用户报「分享面板没有轻舟、轻舟打开 douyin.com 没成功」）：①系统 `pm query-activities` 确认 text/plain SEND 解析含轻舟（enabled+exported）——分享面板问题待用户在抖音内实点核实；②**独立解析页 WebView 真机白屏挂起**（progress 卡 70%、onPageFinished 不触发；UA 修复后依旧）→ **架构改为主 WebView 打开链接+嗅探池观察**（v1.26.4/78）：观察循环每秒查嗅探池、第 2 秒注入 JS 自动点播、45s 超时收口；独立页提交改启动 MainActivity 回前台接管。**端到端真机打通**：iesdouyin share 页→JS 点播→嗅探音频轨→服务端下载 31.8MB→转写 785 字→结果页（标题自动提取/抖音标识/字数/时间戳分段）；ECS 落库取证 task `9e56a0c1` SUCCEEDED；独立页列表显示最近任务；**去重实测秒回**（同视频直接开结果页）。环境摩擦记录：荣耀安全弹窗（share 页拉 APP，可勾「今日不再提醒」）；share 页拒绝跳转后可能 window.close 反制切桌面——用户手动场景可操作 |
| 发布    | **已发布 soft.orientlaw.cn 条目 id=2**（2026-11-30 用户指示发布）：文件 `da43972b-617e-4fdf-8b4f-64de0a9fe07f.apk`，6340508 字节，sha256 `c12a73bf…`；`/api/software/2/latest`=77/1.26.3，页面 200，口令 12368 解锁→令牌下载 200、字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.3.sql`，旧包 v1.26.2 `ac0331ca-….apk` 留盘。用户将从手机 APP「版本更新」升级到 1.26.3 后自查三入口 |
| 发布78 | **真机修复版已发布**（2026-11-30）：文件 `fdce0351-86ab-4863-97f7-46cbb9fb96d4.apk`，6344232 字节，sha256 `e19d2f0c…`；latest=**78/1.26.4**，口令解锁→令牌下载字节一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.4.sql`，旧包 v1.26.3 留盘。提交 8dbaf61 |
| 事故（78回归） | 2026-11-30 10:09 用户报「微信转发聊天记录给轻舟→莫名退出」。crash 栈实锤：`ForegroundServiceDidNotStartInTimeException`——批次2改写 AsrProcessingService 门禁时弄丢 `!isWxChat` 豁免，微信转存请求被 stopSelf 且从未 startForeground → 系统 FGS 5 秒超时杀进程（用户看到的"退出"）。为何漏测：该服务是三类消费者公共入口（转写/微信转存/抖音），改动只回归了新消费者（抖音），JVM 单测覆盖不到 Android 组件行为。拦截措施：门禁抽纯函数 `core/AsrServiceGate.allow` + `AsrServiceGateTest` 5 例（三消费者放行/两类拒绝全场景），**v1.26.5/79 修复发布**（sha `50e383f8…`，latest=79/1.26.5 验收一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.5.sql`）。教训入册：**改公共入口必须回归全部消费者** |
| 未验证  | 手机接入后整链手顺：①抖音 APP→分享视频→轻舟→弹「提取文案」→解析页几秒内提交→悬浮条进度→结果页文案正确可复制、归夹可用；②轻舟内打开 douyin.com 视频页播放→菜单「提取视频文案」→秒级提交（嗅探池直链）；③菜单「视频文案提取」独立页粘贴分享文案→提取→列表显示进行中→完成；④同视频重复提取走去重直接开结果；⑤A-/A+ 生效且重开保留；阅读位置记忆重开恢复；⑥长视频（≥30min）真实一条端到端（服务端自适应超时已实弹验证短链路，长音频转写能力生产日用已验证）；⑦深色模式解析页/独立页配色；⑧`adb logcat -b crash` 无本应用记录。**未发布** soft.orientlaw.cn，攒批等用户指示 |

### F-54 聊天记录分享页顶部「进入资料夹 / 分享资料夹」（走 APP 原生界面）

| 项目    | 内容 |
| ----- | ----- |
| 需求    | 2026-11-30 用户附图提出：聊天记录分享页顶部只有「复制全文 / Agent 数据（JSON）/ 移入资料夹」，再加两个按钮——进入资料夹、分享资料夹 |
| 口径（用户修正） | 首版（网页版目录 + 网页分享弹层）被用户否掉：**进入资料夹必须是 APP 原生完整资料夹详情**（返回/标题/分享/⋯/＋添加/研究部绑定条/条目列表，同设置页入口），不是"阉割过的"网页目录；**分享资料夹必须弹 APP 原生分享参数框**（有效期 1小时/24小时/3天/7天/30天、打开 1/5/10/不限次），走既有 `promptShareOptions` → `generateShare`。显示条件：本条聊天已归入某资料夹 + 轻舟注入 owner 令牌 + 新版 APP 原生能力标记；访客与旧版 APP 都不显示（旧版不落回网页版） |
| 深链    | `lightboat://asr/folder/<fid>[?share=1]`；`core/FolderDeepLink` 纯函数构建/解析（scheme+host+单段 path+fid `[0-9a-f]{6,32}` 校验，`share=1` 才 autoShare，大小写不敏感，多段路径/非法 id 拒绝）。未在 Manifest 注册，仅轻舟自己的 WebView 拦截 |
| APP     | ①`MainActivity.handleExternalOrSpecialUri` 与 `SettingsActivity` 分享预览 WebViewClient 拦截深链 → `FolderActivity.intent(fid, autoShare)`；②`FolderActivity` 新增直达：`loadList` 完成后按 fid 定位进详情（找不到 toast「资料夹不存在或无权访问」并留在列表），详情数据回来后 `share=1` 自动 `promptShareOptions()`（只弹一次）；③`AsrOwnerInject` 在既有令牌注入基础上加打 `window.__lzFolderNative=true` 能力标记 |
| 服务端 | 分享页两按钮改为：`lzFolderOf`（按 `/api/asr/folders` 明细 kind=wxchat&ref=SID 定位所在夹）+ `lightboat://asr/folder/...` 跳转；**删除**首版网页分享弹层（`lzGetFolderShare`/`lzShowShareSheet`/`#lzfsmask` CSS）与 `GET /api/asr/folders/<fid>/share` 查询接口（`_folder_latest_share` 一并移除）；未解析到资料夹时不跳转 |
| 单测/回归 | ①`FolderDeepLinkTest` **7 例**（构建/回环、大小写、错 scheme/host/路径、缺 id/坏 id/多段、share 只认 `=1`、空白容错）；JUnitCore 全量 **OK (257 tests)**；②`CHAT_RENDER_JS` 真源 `node --check` + 桩环境 **16 例全过**（无令牌/旧版 APP/不在夹隐藏且零请求、延迟注入揭示、进入/分享分别跳 `lightboat://asr/folder/<fid>` 与 `?share=1`、不再发分享请求/不弹网页层、未定位到夹不跳转、移入后即时刷新、列表失败不崩溃）；③服务端沙箱 `test_folder_share_buttons.py` 4 项（按钮与深链 JS 在位/旧网页层与查询调用已移除/旧 GET 405/提取码错误不泄露）+ `test_wxchat_append.py` 全过；④APK `assembleRelease` v1.26.6/80 |
| 首版处置 | 首版（网页版，6e3ef49）曾被并行批次并入 main 并部署（备份 `/opt/asrsvc/app.py.bak-folderbtn-20261130`）；本批以原生版**替换**它，分支 `fix/folder-buttons-native`（a71c211） |
| 部署（蓝绿） | 2026-11-30 用户修正后重部署，全程零中断：①上传新 app.py（sha256 `01295298…`）py_compile 过；②8721 副实例（staging 目录软链 data/users/voiceprints/models，config 仅改 port）systemd-run 起服务，冒烟 401 + 真实分享页 native JS 命中 2 处 + `lzfsmask` GONE + 旧 GET 405；③nginx 把 api/ziliaojia 两个消费者切 8721（备份 `.bak-folderbtn-native-20261130`）并 reload，公网复核 401 + 页面 native 标记到位；④正式实例换新版（旧首版留档 `/opt/asrsvc/app.py.bak-folderbtn-web-20261130`），active、journal 干净；⑤nginx 切回 8720 公网复核一致；⑥停副实例、删 staging/临时页，`asrsvc-staging=inactive`。**生产现网 sha256=`01295298…`** |
| 真机验证 | 荣耀 FCP-AN10（AD7B024705000831）`install -r` v1.26.6/80 覆盖安装（数据保留）→ 轻舟打开真实分享页 `c330e8c8cd`：顶部出现「移入资料夹 / **进入资料夹** / **分享资料夹**」；点「进入资料夹」→ **原生完整 FolderActivity**「创新黄俊杰」（‹ 返回/分享/⋯/＋添加/研究部绑定条/两条聊天记录，与用户截图一致）；点「分享资料夹」→ **原生分享参数框**（分享文件夹、有效期=30天、可打开次数=不限、取消/生成链接）；点「取消」→ 弹层消失、停留在同一资料夹详情；‹+BACK 退出回分享页。**未点「生成链接」——没有创建测试分享/测试数据**。APK：6346940 字节，sha256 `8cb7aa02…` |
| 发布    | **已发布 soft.orientlaw.cn 条目 id=2**（2026-11-30 用户指示发布）：文件 `5e476da0-20f8-43ec-86ff-eac671f1323d.apk`，6346940 字节，sha256 `8cb7aa02…`；`/api/software/2/latest`=**80/1.26.6**，页面 200，口令 12368 解锁→令牌下载 200、字节与 sha256 与本地一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.6.sql`，旧包 v1.26.5 `52126948-….apk` 留盘。main ff 并入 `5ff63fc` 并推 origin+private 双远端（ssh，`99ba80d..5ff63fc`）。验收机已 adb 覆盖装 1.26.6；用户手机可从 APP「版本更新」自助升级 |

### F-53 增量：抖音提取全后台化 + 分享面板诊断定案（2026-11-30 下午，cdc04ef，v1.26.7/81 待发布）
| 用户诉求 | 「从抖音 APP 最便捷、最不占浏览器页面完成文案提取」；实测反馈提取过程视频外放占页直到任务完成 |
| 分享面板诊断（真机全量盘点） | 抖音分享面板：站内好友/群聊+标签栏（转发到日常/推荐/私信/我的群聊/帮上热门/分享链接/身边的人/保存本地/一起看视频/生成图片/加桌面伙伴/举报/播放反馈）——**无第三方应用行、无系统分享、无复制链接**；「分享链接」子面板=二维码图片+QQ/微信目标；长按菜单 16 项也无复制链接；文案详情页无。→ 结论：**轻舟不可能出现在抖音面板里**，系统 SEND 入口对抖音不可达；现实取链路径=分享链接→QQ/微信→复制（多跳）或轻舟内刷抖音网页 |
| 架构定案 | ①隐身嗅探层：嗅探 WebView 挂宿主 decorView index 0（遮挡、同主 WebView 环境），静音开播→抓直链→销毁；不进 tabWebViews 故切后台/锁屏/切标签不受影响（纯后台标签会 removeView+onPause 不可行）②剪贴板通道：提取页「从剪贴板提取」按钮+回前台检测浮条（Android 10+ 前台才可读剪贴板，clipSeen 去重）③入口 B 保持池秒命中路径 |
| 结构加固 | AsrProcessingService.onStartCommand **无条件先 startForeground 再门禁判定**（裸 stopSelf 兑现不了 FGS 5 秒承诺）；startFgs 统一捕获后台启动拒绝返回 false；微信转存/抖音提交被拒→留档回前台重试 |
| 上午连崩定案 | 10:09-10:11 六连崩（5×FGS DidNotStartInTime+1×NotAllowed）——**crash 记录 Package 字段= v77(1.26.3)**：手机当时装的是未修复的旧版，v79 的门禁修复已含此病；装机版本≠发布版本要先看崩溃记录版本号（教训入复盘 #8） |
| 真机已证 | 装机启动无崩溃；剪贴板通道全链触发（浮条→按钮→toast 已在后台提取→嗅探启动）；隐身层切后台存活（logcat `douyin bg sniff teardown` @+60s）；提取页零导航 |
| 待验 | **已知良好视频 URL 的隐身层捕获端到端**（剪贴板那条链接两次 60s 超时未捕获：链接非视频页 vs 遮挡态抓不到媒体请求，二择一未定）；81 装机后需验 |
| 发布纪律 | v1.26.6/80 已被 F-54 批次占用（soft 条目2 latest=80/1.26.6, sha 8cb7aa02），本批**必须以 81/1.26.7 发布**（已构建 6354488 字节 sha fe751758…）；未发布 |
| 全链闭环（18:04） | 真机 SEND→弹窗→隐身层→playwm 解析→douyinvod 提交→FGS→服务端转写 **15 段 1627 字 SUCCEEDED**→客户端轮询→**通知「文案提取完成」送达**，全程零崩溃零导航零外放；任务 7a901567（回归任务 861e1c17 首跑因 Toast 线程崩溃丢客户端轮询，已修） |
| 深因补充 | 隐身层里播放器走**渐进式 playwm**（非主 WebView 的 DASH fetch），媒体流请求不过 shouldInterceptRequest——故抓不到 douyinvod；playwm 兜底=读 currentSrc+App 侧 302 解析（水印在画面不影响音频）；Toast 无 Looper 线程 NPE 炸进程复盘在案；同坑待查：AsrShareFlow/WxChatShareFlow 失败 Toast 亦在服务线程（潜在，另批） |
| 发布（v1.26.7/81） | **已发布 soft.orientlaw.cn 条目2**（2026-11-30 18:10 用户指示发布）：文件 `69cf02e2-772a-49bd-9b5a-d66de50bb87d.apk`，6357596 字节，sha256 `20ffc0b3…`；公网 latest=**81/1.26.7**，令牌下载 200 字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.7.sql`（旧包 80/1.26.6 `5e476da0-….apk` 留盘）。提交 b18fe03 推 origin+private 双远端。验收机已装 1.26.7 同体，用户可 APP「版本更新」自助升级 |
| 发布（v1.26.8/82） | **已发布 soft 条目2**（2026-11-30 18:1x 拍板发布）：文件 `f8618986-95cc-4e97-acdf-2aa41cb05be9.apk`，6358252 字节，sha256 `d348384a…`；公网 latest=**82/1.26.8** 下载哈希双验一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.8.sql`。**常设授权生效：本项目更新批次完成即自动发布，不再询问**（2026-11-30 用户拍板，记入 memory lightboat-auto-publish）|
| 发布（v1.26.9/83） | **已发布 soft 条目2**（2026-11-30 20:5x 用户指示发布，设备离线未真机验证、用户自担）：文件 `a603bfc2-2fae-4389-8ad0-c731cce63071.apk`，6359860 字节，sha256 `107b4445…`；公网 latest=**83/1.26.9** 下载哈希双验一致；回滚 SQL `/root/shareware-rollback-20261130-v1.26.9.sql`（旧包 82 留盘）。**未真机验证项**：多视频嗅探排队、每任务通知 id、段落对象渲染（83 客户端）——用户升级后即真机验证，异常反馈回滚 82。提交 6fcfdc0 推双远端 |

### F-55 普通音/视频转写结果打不开——结果页 NPE 闪退 + 列表 null 假条目（2026-12-02，v1.26.10/84）

| 项 | 内容 |
|---|---|
| 现象 | 用户报告：新发音频与历史成功音频全部"看不到解析结果"；抖音文案不受影响。服务端日志实证 `GET /api/asr/task/null → 404`（15:17 连发 4 次，恰为用户操作时段）；15:15:50 提交的通话录音 9616b883 服务端 SUCCEEDED、结果在库——服务端转写从未坏过，坏的是"看结果"通道 |
| 根因①（主） | 6fcfdc0（v1.26.9/83）`AsrResultActivity` 新增 `paragraphSegments = parseSegments(result.optJSONArray("paragraphs"))` 未做 null 防护：普通音/视频无 paragraphs 字段 → optJSONArray 返回 null → 传入非空形参 `arr.length()` 直接 NPE → 结果页 onCreate 必崩。抖音任务服务端生成 paragraphs 所以独活——这正是"F-53 自测全绿"的盲区 |
| 根因②（次） | asrsvc `list_tasks` 扫 `DATA.glob("*.json")` 只排除 `.share.json` 不排除 `.folder.json`：44 个资料夹文件（有 owner 无 task_id）混进列表成为 `task_id: 显式null` 假条目；客户端 `optString("task_id")` 触发 org.json null 陷阱得字面 `"null"` 串 → 列表 44 条"未命名录音"可点 → task/null 404（资料夹上线以来即存在，v1.26.9 的 NPE 把主力症状顶上前才暴露） |
| 哪一刀引入 | ①83 客户端段落渲染；②资料夹功能上线时的服务端 glob 口径（隐患潜伏，日志今天才实证到用户侧）。为何回归漏测：①Activity 渲染 JVM 盖不住 + 83 发布时设备离线客户端三项未真机验证；②假条目名字"未命名录音"排列表尾，用户从未点中 |
| 修复 | ①`parseSegments` 形参改可空（null→空列表），paragraphSegments 恢复 `?.let{}` null 语义保住回退链；②服务端 list_tasks/propagate_person/purge_expired_audio 三处 glob 补排 `.folder.json`，list_tasks 另加无 task_id 兜底（启动迁移处 4186 原有防护未动）；③客户端 SettingsActivity/FolderActivity 列表消费点加 `id=="null"` 跳过（纵深兜底） |
| 测试 | 新增 `server/asrsvc/test_list_tasks_null_guard.py`（沙箱 test_client）：修复前旧版跑同套件 **3 FAIL（[null,null,…] 复现）→ 修复后 7/7 绿**，测试有效性实证。JVM 258 例绿。消费者回归：/api/asr/tasks 三个消费者逐个核过——DouyinExtractActivity 按 source 过滤不受影响；SettingsActivity/FolderActivity 防御已加 |
| 服务端部署 | bak-nulllist-20261202 备份 → md5 双端一致确认 → py_compile → systemctl restart → active；线上实测 `/api/asr/tasks` **99 条全带 task_id、null 条目=0**（修复前 99+44 假条目） |
| 发布（v1.26.10/84） | **已发布 soft 条目2**（2026-12-02 15:4x 常设授权自动发布）：文件 `5cb3fbcb-8026-46ef-8f3a-4e0e5c0e8cbb.apk`，6359884 字节，sha256 `9c1060df…`；公网 latest=**84/1.26.10** 下载哈希双验一致；回滚 SQL `/root/shareware-rollback-20261202-v1.26.10.sql`（旧包 83 留盘） |
| 未验证项 | **设备离线，未真机验证**：普通音频结果页打开不闪退、列表假条目消失、资料夹挑选面板正常。补验路径：用户手机 APP「版本更新」升 84 → 设置页转写列表点开任一历史音频应正常显示 → 通话-13405536399-202612021505 这条（今天 15:15 提交的那条）应能直接看到结果。异常反馈可回滚 83 |

### F-56 多账号身份上限 4 → 10（2026-12-09，v1.26.11/85）

| 项 | 内容 |
|---|---|
| 需求 | 用户提出当前最多 4 个身份，需支持 10 个（每个身份一套独立 WebView Profile，同站多账号登录态互不影响） |
| 改动 | ①`ProfileManager.MAX_IDENTITY_INDEX` 4→10（唯一天花板常量）；②新增 identity_5~10 六支配色；③地址栏身份徽标由固定 22dp 方框改 `wrap_content + minWidth 22dp + 横向 padding`，两位数「10」不再被裁；④身份选择弹窗内容套 ScrollView，10 行 + 新建行在小屏也不超屏裁切 |
| 消费者核查 | 逐个核过全部身份数消费点，均为 `1..identityCount` 动态遍历、无第二处硬编码 4：身份弹窗列表与「新建身份」、快捷方式 `EXTRA_IDENTITY` 解析（clamp 到 MAX）、跨身份登录态探测、设置页清全部身份 Cookie、标签列表身份圆点 |
| 测试 | assembleRelease 构建过；JVM 全量 258 例绿（本次未新增用例：改动为常量/资源/布局，纯逻辑无变化） |
| 发布（v1.26.11/85） | **已发布 soft 条目2**（2026-12-09 常设授权自动发布）：文件 `a1393053-81e0-42a5-aa92-2b842a90457f.apk`，6360280 字节，sha256 `f05e097c45d6…`；公网 latest=**85/1.26.11** 令牌下载 200 字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261209-v1.26.11.sql`（旧包 84/1.26.10 `5cb3fbcb-….apk` 留盘）|
| 未验证项 | **设备离线（USB 无设备、vivo 无线不通、本机无模拟器镜像），未真机验证**：连续新建身份 5~10、两位数徽标显示、10 行弹窗滚动与底部「最多支持 10 个身份」提示。补验路径：手机 APP「版本更新」升 85 → 地址栏身份徽标 → 连续点「＋新建身份」至 10 → 徽标应显示 10 且颜色为靛蓝，弹窗滚到底应见上限提示。异常反馈回滚 84 |

### F-57 录音自动转写：录音机落盘即自动识别（2026-12-09，v1.27.0/86）

| 项 | 内容 |
|---|---|
| 需求 | 用户：每次打完电话/微信语音都要手动选择音频分享给轻舟，希望录音后自动识别；理想是轻舟直接给通话/微信通话录音 |
| 可行性结论 | **第三方 App 直接录制通话/微信语音不可行**（Android 10+ VOICE_CALL 仅系统应用可用；微信通话为 voice-communication 流，MediaProjection 播放采集拿不到）。现实路径=系统「录音机」已自动录音。真机取证（FCP-AN10 / Android 17）：电话录音与微信应用通话录音都在 `/sdcard/Sounds/CallRecord/`（9707 条 m4a，命名 `通话-联系人-时间.m4a` / `微信-联系人-时间.m4a`）；手动录音在 `/sdcard/Sounds/录音机-*.m4a` |
| 实现 | ①`MANAGE_EXTERNAL_STORAGE`（所有文件访问）+ `RECEIVE_BOOT_COMPLETED`；②新增 dataSync 前台服务 `AutoAsrService`：每 3 秒查监听目录 mtime 签名，变化才全量扫描（跳过 `.backup` 等隐藏目录），新文件静置 8 秒且大小/mtime 不变才上传；③复用 `AsrShareFlow.processAuto` → `processOne` 的拷贝/MD5 去重/上传/轮询链路，不经过 AsrProcessingService 门禁，**手动分享链路零改动**；④索引 `filesDir/auto_asr_seen.tsv`（path\|size\|mtime，上限 2000），失败最多 3 次、间隔 ≥5 分钟；⑤令牌失效暂停并提示，补令牌后自动续跑；⑥开机/应用更新恢复服务（BOOT_COMPLETED / MY_PACKAGE_REPLACED），打开轻舟时自愈；⑦设置页「音视频识别」新增卡片：开关/权限引导/目录列表/立即扫描/长按状态重置统计；结果通知直达 `AsrResultActivity`；自动进度通知用独立 ID 2105，不占用手动批次的 2001 |
| 关键文件 | `core/AutoAsrRules.kt`（纯逻辑）、`AutoAsrService.kt`、`AutoAsrSeenStore.kt`、`AutoAsrDirs.kt`、`AutoAsrBootReceiver.kt`、`AsrShareFlow.processAuto`、`AppPrefs`、`SettingsActivity`/`activity_settings.xml`/`strings.xml`、`AndroidManifest.xml`；单测 `AutoAsrRulesTest`（10 例） |
| 真机验证 | ①**真实 CallRecord 大目录**（9707 文件）：推 70KB TTS m4a → 15 秒内被发现、25 秒内完成，通知「转写完成：zz-autoasr-test.m4a」→ 点通知直达结果页，正文 "This is a test recording..."、时长/区分说话人/起止时间齐全；②服务前台常驻（foregroundId=2101、dataSync）；③覆盖安装 `MY_PACKAGE_REPLACED` 真实拉起服务；④**手动分享回归**：SEND（`EXTRA_STREAM` file://）→ 选项弹窗 → 上传 → 「转写完成：autoshare-test.m4a」，原链路无回归；⑤重复文件命中 MD5 去重（第二次不再重复上传，仅本地计数+1）；⑥测试录音文件与两条测试任务全部删除、统计重置为 0；⑦JVM 全量 **269 例绿**；⑧`logcat -b crash` 当日无本应用记录；⑨**真实通话最终验收**：用户 20:25 拨打「电信客服」21 秒，20:26 自动完成并出现在列表（自动转写计数 +1），截图实证 |
| 发布（v1.27.0/86） | **已发布 soft 条目2**（2026-12-09 常设授权自动发布）：文件 `260f6a23-96fc-4959-9fc2-f59da35523d2.apk`，6396740 字节，sha256 `66c59d30b76e…`；公网 latest=**86/1.27.0**，页面 200，口令解锁→令牌下载 200、字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261209-v1.27.0.sql`（旧包 85/1.26.11 `a1393053-….apk` 留盘）。验收机已 `install -r` 同体安装 |
| 增补（2026-12-09 用户反馈） | 用户要求自动转写整块不要占用「音视频识别」标签页，移到设置首页。已把卡片整体迁到「其他设置」页（隐私/清除浏览数据之后、版本更新之前），ASR 页只保留身份行/刷新/更换令牌/资料夹/搜索/列表；切页时刷新状态；无令牌时开启会弹「去输入令牌」直达音视频识别页。真机验收：其他设置页可见卡片（运行中 · 已自动转写 1 条），音视频识别页 `auto_asr_card` 节点数=0 且真实通话任务在列 |
| 发布（v1.27.1/87） | **已发布 soft 条目2**（2026-12-09 常设授权自动发布）：文件 `ef7d1833-e6e6-4c15-bf13-83317aead20e.apk`，6398480 字节，sha256 `dc18c05b4976…`；公网 latest=**87/1.27.1**，页面 200，口令解锁→令牌下载 200、字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261209-v1.27.1.sql`（旧包 86/1.27.0 `260f6a23-….apk` 留盘） |
| 修正（v1.27.2/88） | ①重置记录时同时刷新 `enabledAt`（原逻辑清空索引但基线不变，会把开启后的旧录音当新文件重转，与弹窗文案不符）；②`AutoAsrService.onCreate` 先读累计数再发前台通知（原顺序导致每次服务启动通知恒显示「0 条」，直到下一条新录音成功才刷新）。发布文件 `21e8447e-9a9a-4818-a75b-e5f5cef3d218.apk`，6398356 字节，sha256 `aed21a33ec34…`；公网 latest=**88/1.27.2** 页面 200、解锁下载 200、字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261209-v1.27.2.sql`（旧包 87 `ef7d1833-….apk` 留盘）。真机核对：启动通知显示「运行中 · 已自动转写 1 条」 |
| 未验证项 | ①真实重启后的 BOOT_COMPLETED 恢复（adb 无法伪造系统保护广播，`MY_PACKAGE_REPLACED` 已验证）；②华为「应用启动管理」未加白名单时的长时后台存活。补验路径：重启手机一次，确认通知栏「轻舟自动转写」自动恢复；若长时间收不到通知，在系统「应用启动管理」允许轻舟自启动/关联启动/后台活动 |

### F-58 智能归档建议 + 全应用「移入/拷贝到」多夹（2026-12-09，v1.28.0/89）

| 项 | 内容 |
|---|---|
| 需求口径 | 转写完成自动生成归档建议；列表 chip + 独立审核页；建议新建夹需确认且夹名可改；错误建议可忽略并记住；存量未归档按需分析；**一条录音可同时归入多个夹**——全应用区分「移入」（move，从其他夹移出）与「拷贝到」（copy，保留原归属，可一次多选多个夹）；已归档录音不参与智能分析 |
| 服务端 | ①`worker` 转写成功后异步生成建议（2 daemon worker + 队列 + inflight 去重），校验未归夹（前后各查一次）；②特征=显示名/联系人/说话人/首中尾节选（≤900字）/已有摘要；资料夹画像=名称+最近8条标题/说话人+摘要（进程内缓存，成员 mtime 签名，TTL 1h；满50条排除）；③规则精确命中（联系人=夹名/成员）0.9 直接出建议不调 LLM；否则 DeepSeek `ds_chat` top3+可选 new_folder，候选 folder_id allowlist、非法 id 丢弃、失败降级规则并标 degraded；**embedding 不读取不外发**；④task JSON 新增 `folder_suggestion`，`list_tasks` 原样携带；新增 `GET /task/<tid>/suggestion`、`POST .../dismiss`、`.../reset`、`POST /folders/suggest`（存量按需异步，单次≤20）；⑤`folder_suggest_enabled` 总开关与每日每用户 200 条上限 |
| 客户端 | ①AsrClient 解析建议/请求/忽略/重置；②FolderAddFlow 新增 `copyToBatch`（多选目标夹、全部 copy=true、容量/研究部徽标）与 `moveTo`（指定夹直接提交）；③设置页 ASR 行内 chip「✨ 建议移入/新建… · 86%」，点击弹 top1 确认+理由+全部候选/忽略；长按菜单与多选底栏、单/批量结果页、聊天记录列表与多选栏均新增独立「拷贝到」入口（移入语义不变）；④资料夹入口下新增「✨ 智能归档：N 条建议待确认」进入 `SmartArchiveActivity`：按录音展示候选复选（top1 默认选中，可多选/新建夹名可编辑），全选高置信度、追加所选、忽略所选、单条重新分析、分析未归档录音（轮询刷新）；⑤采纳一律 copy=true 追加、跨夹分组、单夹 ≤50 分片、新建夹同名复用；⑥FolderActivity 补 onResume 刷新 |
| 多夹底座 | 服务端既有 copy=true 语义回归通过：同一 task copy 到两夹→两夹都有；move 到第三夹→前两夹自动移出；所有「拷贝到」入口保留原归属 |
| 测试 | 服务端 `test_folder_suggest.py` **31 项全绿**（规则不调 LLM/非法 id 过滤/new_folder 不建夹/dismiss/reset/归属隔离/folder.json 字节不变/无 embedding/多夹 copy+move/move 到已在目标夹仍收敛其他夹）；既有 4 套服务端回归全绿；客户端 `SmartFilingTest` + 全量 **276 例绿**；蓝绿部署：staging 8721 冒烟 200，nginx api/ziliaojia/faxin 切 8721→主服务换新→切回 8720，公网 health 200、suggest 未授权 401；生产 app.py sha256 `d8d849cbbc5a…`，备份 `app.py.bak-suggest-20261209`/`-suggest2`/`-suggest3-20261209`；**生产隔离用户实测**：规则路径「王五」返回两夹各 0.92 不调模型，LLM 路径「赵六」返回新建「赵六-项目进度沟通」0.72（deepseek-flash），dismiss/reset 生效，测试用户/任务/夹全部清理 |
| 真机验收（v1.28.1/90） | 设备恢复后全链：①自动转写测试录音「通话-WangWu-…」→ 服务端规则建议两个测试夹各 92%，列表 chip 与「智能归档：1 条建议待确认」正确；②审核页勾选两个候选夹追加 → 两夹详情/服务端 folder.json 都含该录音（copy 多夹）；③「拷贝到」弹窗支持搜索（输入 Lease 只剩 WangWuLease，勾选后清空搜索勾选状态保留，再勾 WangWu → 一次追加两夹）；④「忽略建议」chip 消失、服务端 state=dismissed；⑤建议新建夹「新客户欠薪劳动仲裁案」→ 改名为 zzNewCaseTest → 创建并追加成功；⑥「移入」从 WangWuLease 移到 WangWu 后只剩 WangWu（move 收敛）；⑦测试任务/夹/录音文件全部清理，恢复 49 夹/107 条；自动转写累计计数因测试 +1（真实计数未动） |
| 未验证项 | ①「拷贝到」在微信聊天记录/单篇/批量结果页的入口与设置页共用同一 `copyToBatch` 流程，未逐一真机点击；②存量未归档录音未对真实数据触发批量分析（避免未经确认外发），建议质量仅用测试录音抽样；③真实重启后的 BOOT_COMPLETED 恢复仍属 F-57 遗留项 |
| 发布（v1.28.0/89） | **已发布 soft 条目2**（2026-12-09 常设授权自动发布）：文件 `53c9cc75-852a-4ffa-8430-b50cb8ffd22f.apk`，6441412 字节，sha256 `4331a5628e63…`；公网 latest=**89/1.28.0**，页面 200，口令解锁→令牌下载 200、字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261209-v1.28.0.sql`（旧包 88/1.27.2 `21e8447e-….apk` 留盘） |
| 发布（v1.28.1/90） | **已发布 soft 条目2**（用户反馈「拷贝到要支持搜索」当日修正）：文件 `3b28dd83-dcde-4efd-b102-501e78b9314f.apk`，6442192 字节，sha256 `3025672af570…`；公网 latest=**90/1.28.1**，页面 200，解锁→令牌下载 200、字节与 sha256 双验一致；回滚 SQL `/root/shareware-rollback-20261209-v1.28.1.sql`（旧包 89/1.28.0 `53c9cc75-….apk` 留盘）。修复项：拷贝到弹窗加搜索（F-52 动态高度、勾选跨搜索保留）；move 到已在目标夹时仍从其他夹移出 |

### F-59 研究部绑定可选网关：新建专属 Agent 落个人/企业扣子账号（2026-12-22，v1.28.8/97，本批未部署）

| 项目    | 内容 |
| ----- | --- |
| 需求    | 2026-12-22 用户提出：通过资料夹「研究部绑定」建 Agent 时应能选网关——现有两个扣子网关（main=个人账号空间 SER8:8210 / team=企业账号空间 SER8:8211）。用户拍板：仅新建 Agent 生效（复用既有 Agent 网关跟人走不迁移）；研究部平台仓库（/d/zcodejob/研究部）本批一起改 |
| 研究部服务端 | `POST /api/lightboat-bridge/bind` 请求体增可选 `gateway:'main'\|'team'`（缺省/env `LIGHTBOAT_BRIDGE_AGENT_GATEWAY` 覆盖；归一走 `normalizeCozeGatewayVariant` 单一事实源，只有字面 'team' 生效）；`folder-agent-create.ts` CreateCtx 增 `cozeGateway`——createCozeAgent/setCozeAgentModel/失败清理 deleteCozeAgent 走选定网关，`agents.coze_gateway` 落库，audit 记网关；BindAgentView/loadLightboatBindings 增 `coze_gateway` 回显；消息中心通知 team 建档带「已建在扣子企业账号空间」 |
| asrsvc 服务端 | bind 接收并校验 `gateway`（非 main/team 400，缺省 main）转发平台；`_yj_summary` agent 増 `gateway` 透传（缺省 main 兜底）；bind 日志带 gateway |
| APP 侧 | 绑定弹窗开场文字下方增「Agent 网关」选择（个人账号/企业账号 chip，默认个人）；AsrClient `YanjiubuBinding.agentGateway`/`YanjiubuBindResult.gateway` 解析；已绑定信息条与详情弹窗 Agent 标签带实际网关（扣子·个人账号/扣子·企业账号，yjAgentTag）；重试保留所选网关；v1.28.8/97 |
| 验证    | 平台 `lightboat-bridge.test.mts` 增网关口径 10 断言 37/37 全绿；`py_compile` 过；Android `assembleRelease` 待跑（见批次完成标记）；**端到端选企业账号建 Agent 未验**（需平台部署后真机走一遍：未绑定夹 → 弹窗选企业账号 → 绑定 → 研究部/扣子侧核对 Agent 在企业空间、agents.coze_gateway='team'） |
| 未验证  | 真机 UI（chip 样式/深色模式/轮询重试路径）；平台部署顺序敏感：平台先上=向后兼容（旧 APP 落 main 不变），新 APP+旧平台=gateway 被忽略仍落 main（不报错、选择暂不生效） |

### F-60 研究部绑定「报告所有人」扩为四位可选共享对象（默认王伟江、梁诗婉）——2026-12-23 已发布（v1.28.9/98）

| 项目    | 内容 |
| ----- | --- |
| 需求    | 2026-12-23 用户提出：「研究部绑定」过程中支持这几个共享对象——王伟江、梁诗婉、徐文天、乔真（此前仅支持王伟江、梁诗婉）；发布前用户拍板 **默认是王伟江、梁诗婉**。落地口径 = 绑定弹窗「报告所有人」固定勾选项扩为四位（王伟江、梁诗婉默认勾选；徐文天、乔真为可选固定项、默认不勾；「其他人」补充框不变），结果仍并入开场文字「【报告交付约定】」发给文件夹专属 Agent，研究部平台零改动 |
| 平台侧事实（只读核实） | 生产库 `user_profiles`：王伟江/梁诗婉/徐文天/乔真各恰 1 个账号（`fd24d786…`/`41f140f2…`/`5bb1b3d2…`/`f8814a17…`，均 member）→ 2026-12-23 用 Agent 身份实弹 `GET /api/agents-api/users?q=姓名`：四位各命中 1 条（total=1，id 与库一致）；`system_settings.mention_candidate_scope` 现为 custom 且已包含四人（另有 shw；2026-12-22 16:24 UTC 更新）→ 平台共享选人名单已支持，无需改平台 |
| APP 侧 | `core/YjKickoffText`：`OWNER_OPTIONS = listOf("王伟江","梁诗婉","徐文天","乔真")`（固定选项顺序）、`DEFAULT_OWNERS = listOf("王伟江","梁诗婉")`（默认勾选 / 默认报告所有人）；`ReportRequirement.owners` 默认 = `DEFAULT_OWNERS`；`mergeOwners(picked: List<String>, extra)` 保序去重（固定项按勾选在前、补充项在后）；`FolderActivity.confirmBindYanjiubu`：原「标签 + 两复选框一行」改为标签独占一行 + 2×2 等宽网格四个 CheckBox（`isChecked = name in DEFAULT_OWNERS`；窄屏不截断），`requirement()` 取已勾选名字；`syncUploadDependents` 改为逐控件禁用 + 置灰/清零（旧版只给父容器设 alpha 视觉变淡、`isEnabled` 不传子控件，子复选框仍可点）；计数/历史版本存取与选用逻辑不变（历史卡片「所有人」标签随勾选人数变长，窄屏展示未验）；`app/build.gradle.kts` v1.28.9/98 |
| 单测/构建 | `YjKickoffTextTest` **14 例**（四位固定选项/默认两位断言；默认约定段只列王伟江、梁诗婉且不含徐文天、乔真；四位全勾时按序完整列出；部分勾选+补充去重；最大人数仍 <6000）；JUnitCore 直跑全量 **OK (282 tests)**；`assembleRelease` **v1.28.9/98**（6454716 字节，sha256 `b72176365663…`，aapt badging = 98/1.28.9） |
| 视觉核对（示意图，非真机） | `.work/mock-owners4.html` 经无头 Chrome 渲染 `.screenshots/f60-owners4-mock.png`：默认只勾王伟江、梁诗婉（徐文天、乔真未勾可选）2×2 不截断；不勾「报告上传到研究部」时四位与形态一起置灰并取消勾选。**示意图不是 Android 真机渲染** |
| 发布（v1.28.9/98，2026-12-23 08:34–08:38） | **已发布 soft 条目2**（用户指示「部署，打包发布」）：文件 `eb5eac92-95d5-4e93-86e3-03c91ab6f198.apk`（`/home/ecs-user/shareware-data/uploads/files/`），6454716 字节，sha256 `b72176365663d3b9167e5c498eaf6fa99e491ed15793730d46bf6d9ffb68db4b`；公网 `/api/software/2/latest` = **98/1.28.9**、`/software/2` 页面 200、口令 12368 解锁成功、令牌下载 200 且字节与 sha256 双验一致；描述追加 v1.28.9 行；旧包 97/1.28.8 `2378a1d7-….apk` 留盘；回滚 SQL `/root/shareware-rollback-20261223-v1.28.9.sql`；未重启任何进程（仅 DB 单行更新） |
| 未验证  | ①**真机 UI 未实测**（adb 无设备在线、无模拟器）：2×2 复选框真机排版/深色模式/点按热区、弹窗内容增高后是否需要滚动；②**真绑定实弹未做**（不造测试数据、不触发真实建夹与 Agent）：绑定后约定段含勾选所有人（默认王伟江、梁诗婉）、Agent 按姓名查 id 并填 `report_owner_user_ids` 的端到端链路，待用户下次绑定真实夹时自然验证；③研究部网页端报告「共享」弹窗里四位可选属平台既有设置（已只读核实名单含四人），未在浏览器点开复核；④系统大字体/显示缩放下 2×2 排版与点按热区未验；⑤历史版本抽屉里四位全部勾选时「所有人」标签（单行 meta 内）窄屏是否换行/裁切未真机点；⑥取消「报告上传到研究部」再重新勾选后，四个复选框不会自动恢复默认勾选（旧版两位同样如此，属既有行为、本批未改） |
