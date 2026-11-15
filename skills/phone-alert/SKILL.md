---
name: phone-alert
description: "通过 PhoneReminder 服务向用户手机发送强提醒/警告：到点全屏响铃 + 震动 10 分钟，并可核对是否真的送达、是否真的响过。适用于服务器告警、任务失败、长任务完成、需要用户立即处理等场景；也支持查询、暂停、取消已发送的提醒。"
whenToUse: "当用户要求“提醒我 / 发警告 / 告警到我手机 / 到点叫我”，或发生需要用户立即知晓或处理的事件（服务宕机、部署或备份失败、构建失败、任务完成、等待人工确认）时。"
---

# 手机强提醒：给用户手机发警告

把一条警告变成用户手机上的**全屏响铃 + 震动（持续 10 分钟，可点“结束提醒”停止）**。

- 服务地址：`http://8.133.194.29:8800/api/reminder`
- 鉴权：写操作（POST / PUT / DELETE）请求头 `X-Api-Key: 01099b31cc604d8593d0010f596daf06`
- 编码：UTF-8 JSON；所有时间都是**北京时间** `YYYY-MM-DD HH:MM:SS`
- 手机端：APP `com.trae.reminder`（1.2.0+），实时通道开启且联网时**实测 0.3~1 秒**收到（服务器落库 → 手机回执到服务器 0.6 秒）；实时服务被系统冻结/被关时退回 5 分钟定时同步兜底

## 最短可用调用

```bash
curl -s -X POST http://8.133.194.29:8800/api/reminder/reminders \
  -H "Content-Type: application/json" \
  -H "X-Api-Key: 01099b31cc604d8593d0010f596daf06" \
  -d '{"title":"⚠️ 生产库连接失败，请立即处理","time":"2026-11-15 21:10:00","repeat":"once"}'
```

或使用随附脚本（自动用**服务器时间**加提前量，避免本机时钟误差）：

```bash
python scripts/send_alert.py --title "⚠️ 生产库连接失败，请立即处理" --in-minutes 8
# Windows PowerShell
powershell -ExecutionPolicy Bypass -File scripts/send_alert.ps1 -Title "⚠️ 生产库连接失败，请立即处理" -InMinutes 8
```

## 发送前必须确认

1. **提前量 ≥ 6 分钟（保守默认）。** APP 1.2.0 开启「后台实时监听」且手机联网时，实测 **0.3~1 秒**送达（示例：创建 21:37:42.616 → 手机回执 21:37:43.217，0.60 秒；到点响铃误差 ≤1 秒），此时提前 2~3 分钟也来得及（`--in-minutes 2 --force`）。但实时服务可能被系统冻结、被用户关闭或手机离线，那时退回 5 分钟轮询，所以默认仍用 `--in-minutes 8`；只有确认「实时监听中」才用 2~3 分钟。创建前先 `GET /health` 校准服务器时间（脚本已内置）。
2. **标题就是全部告警内容。** 响铃页只显示 `title`，限 1~100 字符、单行；写清“对象 + 发生了什么 + 要做什么”。可用 `⚠️` / `🚨` 前缀。
3. **一次性告警用 `repeat=once`。** 只有用户明确要周期提醒时才用 `weekly` / `monthly` / `yearly` / `every_n_days`（后者必须带 `interval_days`）。
4. **去重。** 发送前 `GET /reminders?enabled=1`：若已有同标题、且下次触发在 ±10 分钟内的提醒，复用它，不要重复创建。
5. **静音时段。** 用户可能在 APP 里开启“每日自动屏蔽”（例如 23:00–次日 08:30）。该时段内提醒**不响铃**，窗口结束后才补响；夜间告警必须把这一点告诉用户，必要时建议先关闭屏蔽。
6. **不要批量创建/压测。** 一次事件最多一条；多条告警合并成一条标题（如“3 个服务异常：A、B、C”）。
7. **不要发过去的时间。** `repeat=once` 且 `time` 已过的提醒不会报错，但永远不会触发。

## 发送后必须核对（如实汇报）

- 记下返回的 `id`，先等 **10~20 秒**再 `GET /reminders/{id}`：实时通道在线时此时 `report.received` 已是 `true`（实测 1 秒内到）；若仍是 `false`，说明实时通道可能断了（手机离线/服务被冻结/用户关了监听），需按 5 分钟周期等，**5 分钟后复查一次**再下结论。
- 判定字段：
  - `report.received=true`：手机已拿到该提醒；
  - `report.executed_count>0`：已实际响铃（到触发时间后再查，约 `time`+1 分钟）；
  - `report.last_received_at` / `last_executed_at`：送达/响铃的服务器时间戳。用 `last_received_at - created_at` 就是真实送达耗时。
- 脚本：`python scripts/send_alert.py --status <id>`（`--list` 也可看全部 enabled 提醒）。
- **未收到 ≠ 未送达**：手机可能离线或处于屏蔽时段。不要谎报“已提醒”；如实说“已创建，手机尚未确认收到”。
- **别把 HTTP 往返当送达耗时**：创建请求自身可能因本机网络慢而耗时数秒（实测过一次 4.6 秒），及时性看 `created_at → last_received_at`，那条才代表“服务器→手机”。

## 接口一览

| 方法 | 路径 | 鉴权 | 说明 |
| --- | --- | --- | --- |
| GET | `/health` | 否 | 健康检查，返回服务器当前时间（用于校准） |
| GET | `/reminders` | 否 | 列表，可加 `?enabled=1` 只看启用中的 |
| POST | `/reminders` | 是 | 创建提醒，返回含 `id` 与 `next_trigger_at` |
| GET | `/reminders/{id}` | 否 | 单条详情（含 `report` 送达/执行摘要） |
| PUT | `/reminders/{id}` | 是 | 部分更新；`{"enabled": false}` 为暂停，`true` 为恢复 |
| DELETE | `/reminders/{id}` | 是 | 永久删除（送达/执行记录一并删除，不可恢复） |
| GET | `/reminders/{id}/reports` | 否 | 设备级明细（receipts / executions） |

> 另有 `GET /version`（当前变更版本号）与 `GET /watch?version=N&timeout=90`（长轮询，变更即返回），仅供手机端实时通道使用，手工发提醒不需要调用。

### 提醒字段

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `title` | string | 必填，1~100 字符，响铃页展示 |
| `time` | string | 必填，`YYYY-MM-DD HH:MM:SS`，北京时间 |
| `repeat` | string | 必填，`once` / `weekly` / `monthly` / `yearly` / `every_n_days` |
| `interval_days` | int | 仅 `every_n_days` 必填，1~3650 |
| `enabled` | bool | 默认 `true`；`false` 表示暂停（不触发） |

服务端还返回 `id`、`created_at`、`updated_at`、`next_trigger_at`、`report`：

```json
"report": {
  "received": true,
  "received_count": 1,
  "last_received_at": "2026-11-15 21:05:10",
  "executed_count": 1,
  "last_executed_at": "2026-11-15 21:10:02"
}
```

## 常用操作

```bash
# 查看启用中的提醒（发送前查重）
curl -s "http://8.133.194.29:8800/api/reminder/reminders?enabled=1"

# 查询单条（核对送达/响铃）
curl -s http://8.133.194.29:8800/api/reminder/reminders/{id}

# 暂停（以后可恢复；临时不用不要 DELETE）
curl -s -X PUT http://8.133.194.29:8800/api/reminder/reminders/{id} \
  -H "Content-Type: application/json" -H "X-Api-Key: 01099b31cc604d8593d0010f596daf06" \
  -d '{"enabled": false}'

# 取消/删除（不可恢复）
curl -s -X DELETE http://8.133.194.29:8800/api/reminder/reminders/{id} \
  -H "X-Api-Key: 01099b31cc604d8593d0010f596daf06"
```

## 随附脚本

`scripts/send_alert.py`（Python 3，仅标准库）与 `scripts/send_alert.ps1`（Windows PowerShell）行为一致：

| 参数 | 说明 |
| --- | --- |
| `--title` / `-Title` | 告警标题（必填） |
| `--in-minutes 8` / `-InMinutes 8` | 相对服务器时间的提前量（默认 8，最小 6） |
| `--at "2026-11-15 21:30:00"` / `-At` | 指定绝对时间（优先于 `--in-minutes`） |
| `--repeat` / `-Repeat` | 重复规则，默认 `once` |
| `--interval-days` / `-IntervalDays` | `every_n_days` 的间隔天数 |
| `--disabled` / `-Disabled` | 创建为已停用（只做测试，不会响铃） |
| `--force` / `-Force` | 允许 < 6 分钟的提前量（明确接受风险） |
| `--dry-run` / `-DryRun` | 只打印将要发送的 JSON，不创建 |
| `--status <id>` / `-Status <id>` | 查询送达/响铃情况 |
| `--list` / `-List` | 列出启用中的提醒（可配 `--limit`） |
| `--cancel <id>` / `-Cancel <id>` | 永久删除提醒 |

可用环境变量覆盖地址与密钥：`PHONE_REMINDER_BASE_URL`、`PHONE_REMINDER_API_KEY`。

## 错误处理

- 返回体统一为 `{"ok": true, "data": ...}` 或 `{"ok": false, "error": "中文说明"}`；判断结果以 `ok` 为准，不要只看 HTTP 状态码。
- 401：密钥错误；400：字段校验失败（`error` 会列出原因）；404：提醒不存在；500：服务器内部错误。
- 服务不可达：如实报告“发送失败”，可重试一次；仍失败就告诉用户未发送，不要伪造成功。
- 删除用户已有提醒前必须经用户明确确认；只清理自己创建的测试提醒。

## 与其他技能的关系

本技能只聚焦“**发警告并核对送达**”。项目的 `.trae/skills/phone-reminder/SKILL.md` 是同一服务的更完整 API 手册，二者可互换使用。