# PhoneReminder 手机提醒系统

手机端"接收提醒并执行"：外部系统通过 ECS 接口创建提醒，手机 APP 到点响铃+震动（持续 10 分钟，或点击"结束提醒"停止）。

## 架构与模块边界

```
外部 Agent ──HTTP──▶ ECS(8.133.194.29:8800)          手机 APP(com.trae.reminder)
                     ├─ nginx /api/reminder/ ─┐        ├─ 每5分钟同步提醒列表(ApiClient,精确闹钟自续期)
                     ▼                        │        ├─ SharedPreferences 本地缓存(ReminderStore)
                     reminder.service         │        ├─ AlarmManager 精确闹钟(AlarmScheduler)
                     127.0.0.1:8900  Flask    │        ├─ 到点响铃界面(RingActivity)
                     SQLite: /opt/reminder/   │        └─ 回执上报：received/executed(ReportQueue)
                     data/reminders.db        │
```

- **服务端**（`server/`）：提醒数据的唯一权威源。Python(Flask+waitress+SQLite WAL)，systemd 常驻，nginx 反代对外。

- **APK 端**（`app/`）：同步 + 本地调度 + 回执上报，并支持在手机上搜索提醒、暂停/恢复、删除提醒与批量清理历史。即使断网/重启手机，本地闹钟照常触发；到点由 `AlarmReceiver` 拉起全屏响铃页。同步到新提醒/有更新的提醒时上报 `received`，闹钟触发即上报 `executed`；上报失败会进入本地待发队列，下次同步/触发时自动重试。

## APP 功能（1.2.0）

- **提醒 / 历史双列表**：进行中的提醒在「提醒」页（按下次触发时间升序），已过期的一次性提醒与已停用的提醒在「历史」页（按原定时间倒序）。每条显示状态徽章、原定时间、重复规则、下次触发（相对时间）与累计响铃次数。
- **搜索**：顶部搜索框实时过滤，空格分隔多关键词（AND），可匹配标题、日期（如 `11-14`）、重复规则（`每周`）、状态（`已过期`）与提醒编号；两个列表共用同一个搜索词。
- **详情与操作**：点按条目查看完整信息（下次触发、执行次数/最近响铃时间、手机确认收到、创建时间、提醒编号）；可「暂停 / 恢复」提醒（服务端 `PUT enabled`），已过期的一次性提醒不显示恢复按钮。
- **删除提醒**：详情页「删除」或长按条目，二次确认后调用 `DELETE /reminders/{id}` 从服务器永久删除（送达/执行记录级联删除），并清理本地缓存与残留闹钟。
- **清理历史数据**：历史页底部「清理历史…」提供三种范围，均显示条数并要求确认：仅已过期的一次性提醒、30 天前已过期的提醒、全部历史（过期 + 已停用）。删除时显示进度、支持中途「停止」，失败条目会提示可重试；完成后刷新列表。
- **回执优化**：`received` 只对新增/服务端更新的提醒上报（避免每 5 分钟重复上报几百条）；回执按每批 100 条分批提交，避开服务端单次 200 条上限。
- **闹钟健壮性**：暂停/删除/过期后取消残留 AlarmManager 闹钟；闹钟触发时再次校验 `enabled`，避免已暂停的提醒仍然响铃。
- **常驻通知**：显示上次同步时间、进行中条数、最近一次下次提醒与错过条数。
- **实时通道（1.2.0，默认开启）**：前台服务对 `/watch` 发起长轮询，服务端提醒新建/修改/删除时版本号递增并立即返回；手机收到后马上同步并重排闹钟。实测创建提醒到手机确认收到约 **0.3~1 秒**（锁屏状态同样有效）。5 分钟定时同步与亮屏/打开 APP 立即同步保留为兜底。
- **后台运行引导**：首页「后台实时监听」开关；未允许忽略电池优化时提示授权，荣耀/华为还需在“应用启动管理”中允许自启动与后台活动，否则系统可能在深度休眠时冻结长连接（此时退回 5 分钟同步）。
- 界面统一为浅色主题（避免深色模式下文字对比度问题），包版本 `1.2.0`（versionCode 3）。

## 告警技能（给 vibe coding 工具 / DSH 用）

- 源码：`skills/phone-alert/`（`SKILL.md` + Python / PowerShell 发送脚本）
- 安装包：`dist/phone-alert.skill`（ZIP，解压后为 `phone-alert/` 目录）
- 已安装到当前 DSH 用户技能目录：`C:\Users\Administrator\.dsh\skills\phone-alert`，新会话或刷新后技能目录可见 `phone-alert`
- 用途：让 Agent 按规范给手机发“到点全屏响铃 + 震动 10 分钟”的警告，并核对 `received` / `executed_count`
- 关键规则：提前量 ≥ 6 分钟（未开启实时监听时手机每 5 分钟同步一次；开启实时监听后理论可做到 1~2 分钟，但技能默认仍按保守值）、标题即告警内容（1~100 字）、一次性告警用 `repeat=once`、发送前查重、夜间注意“每日自动屏蔽”会推迟响铃
- 用法：

```bash
python skills/phone-alert/scripts/send_alert.py --title "⚠️ 生产库连接失败，请立即处理" --in-minutes 8
python skills/phone-alert/scripts/send_alert.py --status <id>
python skills/phone-alert/scripts/send_alert.py --cancel <id>
```

- 其他 vibe coding 工具：把 `phone-alert/` 目录放进其 skills 目录即可；纯 HTTP 接口，任何能执行命令的工具都能用。
- 注意：技能内含服务地址与个人 API Key，请勿公开；`.skill` 是 ZIP 包。

## 每日自动屏蔽（手机端本地设置）

- 入口：APP 首页"每日自动屏蔽"设置行。可设生效日（周一~周日多选）+ 开始/结束时间（支持跨零点，如 22:00–次日 08:00）。配置只存手机本地（SharedPreferences），不走服务器。
- 屏蔽期内提醒到点不响铃、不上报 `executed`；窗口结束后自动反推哪些触发点落在屏蔽窗口内并立即补响（响铃页标题带"错过提醒"与原定时间），并按原定触发时间补报 `executed`（服务端按触发时间去重）。
- 补响时机：窗口结束时刻的精确闹钟即时触发；每 5 分钟同步 / 开机 / 打开 APP 兜底。修改配置或关闭开关时会立即释放已错过的提醒。
- 常驻通知里的"错过 N 条" = 到点未执行 + 屏蔽期内待补响。

## 对外 API（外部 Agent 使用）

- 基地址：`http://8.133.194.29:8800/api/reminder`

- 认证：请求头 `X-Api-Key: 01099b31cc604d8593d0010f596daf06`

- 编码：UTF-8 JSON

### 提醒字段

| 字段              | 类型     | 说明                                                        |
| --------------- | ------ | --------------------------------------------------------- |
| `title`         | string | 标题（响铃页展示）                                                 |
| `time`          | string | 提醒时间点，`YYYY-MM-DD HH:MM:SS`，精确到秒，北京时间                     |
| `repeat`        | string | `once` / `weekly` / `monthly` / `yearly` / `every_n_days` |
| `interval_days` | int    | 仅 `every_n_days` 时必填                                      |
| `enabled`       | bool   | 默认 true                                                   |
| `remark`        | string | 可选备注                                                      |

### 接口

| 方法     | 路径                        | 说明                     |
| ------ | ------------------------- | ---------------------- |
| GET    | `/health`                 | 健康检查（无需认证）             |
| GET    | `/version`                | 当前提醒变更版本号（无需认证）        |
| GET    | `/watch?version=N&timeout=90` | 长轮询实时通道：版本变化立即返回，否则挂起至 timeout（≤110s，无需认证） |
| GET    | `/reminders`              | 列表，支持 `?enabled=1` 过滤  |
| POST   | `/reminders`              | 创建，返回含 `id`            |
| GET    | `/reminders/{id}`         | 详情                     |
| PUT    | `/reminders/{id}`         | 更新（部分字段亦可）             |
| DELETE | `/reminders/{id}`         | 删除                     |
| GET    | `/reminders/{id}/reports` | 送达/执行明细（无需认证）          |
| POST   | `/reports`                | 回执上报（手机 APP 专用，外部无需调用） |

创建示例：

```bash
curl -X POST http://8.133.194.29:8800/api/reminder/reminders \
  -H "Content-Type: application/json" \
  -H "X-Api-Key: 01099b31cc604d8593d0010f596daf06" \
  -d '{"title":"开会提醒","time":"2026-09-05 09:30:00","repeat":"weekly"}'
```

周期语义：以创建时的 `time` 为锚点推算下一次触发；月末自动截断（如 1 月 31 日每月提醒 → 2 月 28 日、3 月 31 日，锚点不漂移）。

## 执行情况追踪

每个提醒对象内嵌 `report` 摘要字段，供外部系统直接判断实际执行情况：

```json
"report": {
  "received": true,               // 是否已有设备确认收到（手机同步到该提醒）
  "received_count": 1,            // 确认收到的设备数
  "last_received_at": "2026-09-04 14:26:49",
  "executed_count": 1,            // 累计执行次数（闹钟触发次数）
  "last_executed_at": "2026-09-04 14:23:34"
}
```

- `received=true`：手机 APP 已拉取到该提醒（创建后约需等待下一次同步，App 启动/前台切换也会同步）

- `executed_count>0`：闹钟已实际触发响铃

需要明细（哪台设备、何时收到、何时执行）时调 `GET /reminders/{id}/reports`：

```json
{"ok": true, "data": {
  "reminder_id": "f306b928deed",
  "receipts":   [{"device_id": "0d7d4a6af48b32f4", "received_at": "...", "reported_at": "..."}],
  "executions": [{"device_id": "0d7d4a6af48b32f4", "occurred_at": "...", "reported_at": "..."}]
}}
```

- `receipts`：每个设备一条（重复确认会 UPSERT 更新时间）

- `executions`：按触发时间追加，同一设备同一时刻的重复上报自动去重

- 删除提醒时其回执记录级联删除

## 服务端部署

- 运行位置：ser8（`100.100.19.0:8900`，systemd `reminder.service`），ECS `8.133.194.29:8800` 的 nginx `location /api/reminder/` 反代到 ser8；`proxy_read_timeout 180s` 以适配 `/watch` 长轮询。
- 目录：`/opt/reminder/`（app.py、config.json、venv、data/）
- 实时通道：`GET /watch` 最多挂起 110s；提醒表增删改时 `meta.version` 递增，长轮询立即返回。`threads=16` 以容纳挂起连接。
- 部署验证：`server/test_watch.sh`（需在 ser8 本机运行，验证创建/删除唤醒与超时）；`server/patch_nginx.py` 用于给 reminder location 补超时配置。
- 测试脚本：`server/test_api.ps1 -Base http://8.133.194.29:8800 -ApiKey <key> -Cleanup`
- 注意：ser8 侧服务绑定 tailnet IP（config.json `host=100.100.19.0`），本机验证勿 curl 127.0.0.1。

## APP 自更新（2026-11-22 上线）

- 接口（与提醒同步同一 BASE_URL + X-Api-Key）：`GET /api/reminder/app/version`（版本清单 JSON，未发布时 `data:null`）、`GET /api/reminder/app/apk`（APK 文件流，mime `application/vnd.android.package-archive`）。
- 存储：ser8 `/opt/reminder/apk/`（`manifest.json` + 安包文件）；服务端只读清单文件，**发布无需重启服务**；清单 `file` 字段仅取 basename，防路径穿越。
- 发布新版本（在开发机仓库根执行）：`D:\python\python.exe server\publish_apk.py <apk路径> --notes "更新说明"`——自动 aapt2 读版本、算 sha256、scp（/tmp 中转 sudo 落位）、原子写清单、公网回读清单+全量下载逐一校验后才报成功。
- 客户端交互：主界面「检查更新」行，手动点击触发；发现新版（versionCode 更大）弹窗展示版本/大小/更新说明 → 下载进度 → sha256 校验 → FileProvider 拉起系统安装器；Android 8+ 首次安装需授权「安装未知应用」，授权返回自动续装。
- ⚠️ 更新包必须与已装包**同签名**才能覆盖安装：现役包全部由开发机 debug keystore 签名，**换电脑构建前先迁移 `~/.android/debug.keystore`**，否则用户端更新会被系统拒装（客户端会捕获并提示走软件站手动下载兜底）。
- 版本台账：清单当前 = v1.4.1 (code 7)（2026-12-02 发布，修复免打扰退出补响穿透每日屏蔽时段）；软件站下载项同步为 1.4.1。发布安装包时建议先把 APK 复制为规范文件名（如 `phone-reminder-v1.4.2.apk`）再喂给发布脚本，避免远端落成 app-debug.apk。

## APK 构建与安装

```powershell
# 中文路径会破坏 aapt2/测试进程编码，用 subst 映射 ASCII 盘符构建
subst R: "d:\trae\apk开发范本模板原型 - 手机端提醒"
cd R:\
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
.\android-tools\sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

APK 首次启动：授权通知权限 → 点右上角「同步」拉取提醒列表。首次创建精确闹钟如系统弹窗，需允许"闹钟和提醒"。

## 本地快速验证服务端

```powershell
cd server
D:\python\python.exe -m venv venv
.\venv\Scripts\pip install -r requirements.txt
.\venv\Scripts\python app.py    # 默认 127.0.0.1:18900（本地测试配置见 config.json）
```

