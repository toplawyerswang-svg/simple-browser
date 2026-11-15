---
name: "手机强提醒"
description: "手机强提醒：管理用户手机上的定时提醒（响铃+震动）。当用户要求设置手机提醒、定时响铃、周期提醒（每周/每月/每年/每隔N天），或查询、修改、暂停、取消已有提醒、核实提醒是否送达/执行时调用本技能。"
---

# 手机强提醒（Phone Reminder API）

通过云端 API 管理用户手机上的提醒。创建提醒后，用户手机 APP 会在指定时间点**响铃+震动**（持续 10 分钟，或用户点击"结束提醒"停止）。数据以服务端为准，手机端自动同步。

## 接入信息

- **Base URL**: `http://8.133.194.29:8800/api/reminder`

- **认证**: 写操作（POST/PUT/DELETE）需带请求头 `X-Api-Key: 01099b31cc604d8593d0010f596daf06`；GET 与 health 无需认证

- **编码**: 请求/响应均为 UTF-8 JSON

- **时区**: 全部时间均为**北京时间**（`YYYY-MM-DD HH:MM:SS`，精确到秒）

- 健康检查: `GET {BASE_URL}/health` → `{"status":"ok","service":"reminder","time":"..."}`（可先调它确认服务可达并校准当前时间）

## 提醒字段

| 字段              | 类型     | 必填                 | 说明                                                        |
| --------------- | ------ | ------------------ | --------------------------------------------------------- |
| `title`         | string | 是（创建时）             | 1\~100 字符，响铃页展示                                           |
| `time`          | string | 是（创建时）             | 首次提醒时间点，`YYYY-MM-DD HH:MM:SS` 北京时间                        |
| `repeat`        | string | 是（创建时）             | `once` / `weekly` / `monthly` / `yearly` / `every_n_days` |
| `interval_days` | int    | `every_n_days` 时必填 | 1\~3650 的整数                                               |
| `enabled`       | bool   | 否                  | 默认 `true`；`false` 时暂停（不触发）                                |
| `remark`        | —      | —                  | 服务端**不支持**该字段，请勿发送                                        |

提醒对象还包含服务端生成的：`id`（12 位十六进制）、`created_at`、`updated_at`、`next_trigger_at`（下一次触发时间；已禁用或一次性提醒已过期时为 `null`），以及 `report`（执行情况摘要）：

```json
"report": {
  "received": true,                // 手机 APP 是否已确认收到该提醒
  "received_count": 1,             // 确认收到的设备数
  "last_received_at": "2026-09-04 14:26:49",
  "executed_count": 1,             // 累计执行次数（闹钟实际触发响铃的次数）
  "last_executed_at": "2026-09-04 14:23:34"
}
```

## 接口一览

| 方法     | 路径                        | 认证 | 说明                           |
| ------ | ------------------------- | -- | ---------------------------- |
| GET    | `/reminders`              | 否  | 列表，可加 `?enabled=1` 过滤启用中的    |
| POST   | `/reminders`              | 是  | 创建，返回 201 + 完整对象（含 `id`）     |
| GET    | `/reminders/{id}`         | 否  | 查询单条                         |
| PUT    | `/reminders/{id}`         | 是  | 部分更新（只传要改的字段即可）              |
| DELETE | `/reminders/{id}`         | 是  | 删除（物理删除，不可恢复）                |
| GET    | `/reminders/{id}/reports` | 否  | 送达/执行明细（receipts+executions） |

## 响应格式

- 成功统一为 `{"ok": true, ...}`，核心数据在 `data` 字段

- 失败为 `{"ok": false, "error": "中文错误说明"}`，HTTP 状态码：401（密钥错误）、400（校验失败，多条错误用"；"连接）、404（提醒/接口不存在）、405（方法不允许）、500（服务器内部错误）

- 判断结果**以** **`ok`** **字段为准**，不要只看 HTTP 状态码

## 使用示例

创建一次性提醒（bash/curl）：

```bash
curl -s -X POST http://8.133.194.29:8800/api/reminder/reminders \
  -H "Content-Type: application/json" \
  -H "X-Api-Key: 01099b31cc604d8593d0010f596daf06" \
  -d '{"title":"给用户倒水","time":"2026-09-05 09:30:00","repeat":"once"}'
```

PowerShell：

```powershell
Invoke-RestMethod -Uri 'http://8.133.194.29:8800/api/reminder/reminders' -Method Post `
  -ContentType 'application/json; charset=utf-8' `
  -Headers @{'X-Api-Key'='01099b31cc604d8593d0010f596daf06'} `
  -Body (@{title='晨会'; time='2026-09-06 09:00:00'; repeat='weekly'} | ConvertTo-Json)
```

其他常用调用：

```bash
# 列出启用中的提醒
curl -s "http://8.133.194.29:8800/api/reminder/reminders?enabled=1"

# 查询单条
curl -s http://8.133.194.29:8800/api/reminder/reminders/{id}

# 暂停（不删除，以后可恢复）
curl -s -X PUT http://8.133.194.29:8800/api/reminder/reminders/{id} \
  -H "Content-Type: application/json" -H "X-Api-Key: $KEY" \
  -d '{"enabled": false}'

# 修改时间
curl -s -X PUT http://8.133.194.29:8800/api/reminder/reminders/{id} \
  -H "Content-Type: application/json" -H "X-Api-Key: $KEY" \
  -d '{"time": "2026-09-05 10:00:00"}'

# 删除
curl -s -X DELETE http://8.133.194.29:8800/api/reminder/reminders/{id} \
  -H "X-Api-Key: $KEY"

# 查询某次提醒的实际执行情况（送达/执行明细）
curl -s http://8.133.194.29:8800/api/reminder/reminders/{id}/reports
# 返回：data.receipts = 哪台设备何时收到；data.executions = 哪台设备何时触发执行
```

## 重要语义（务必遵守）

1. **提前量**：APP 1.2.0 起默认开启「后台实时监听」（长轮询），手机联网且服务存活时**实测 0.3~1 秒**送达，提前 2~3 分钟即可；但实时服务被系统冻结、用户关闭监听或手机离线时会退回 **5 分钟**定时同步。因此稳妥默认仍取 **≥ 6 分钟**（不确定状态时取 8 分钟）。先调 `/health` 拿到服务器当前时间再计算。
2. **周期锚点不漂移**：周期提醒始终以创建时的 `time` 为锚点推算。月末自动截断（如 1 月 31 日每月提醒 → 2 月 28 日、3 月 31 日…）。若要"每月最后一个周五"这类复杂规则，本 API 不支持，请自行算出具体 `time` 用 `once`。
3. **过去时间的一次性提醒**：创建 `repeat=once` 且 `time` 已过期的提醒不会报错，但永远不会触发（`next_trigger_at=null`）。创建前务必校验 `time` 在未来。
4. **暂停 vs 删除**：临时不用一律 `PUT {"enabled": false}`，不要 DELETE；只有用户明确要求取消/删除时才 DELETE。
5. **查询先于修改**：PUT/DELETE 前先 GET 列表确认 `id` 存在，把 `id`、标题、时间念给用户确认后再执行删除。
6. **禁止压测**：不要批量连续创建提醒或高频请求；一次创建后用返回的 `data` 确认即可。
7. **测试数据自清理**：为验证而创建的提醒，验证完必须 DELETE 掉。
8. **核实实际执行情况**：用户问"提醒有没有响/手机收到没有"时，直接 GET 单条提醒看 `report` 字段（`received=true` 表示手机已拿到，`executed_count>0` 表示已响铃）；需要设备级明细时 GET `/reminders/{id}/reports`。实时通道在线时创建后约 1 秒即 `received=true`（实测 0.6 秒）；创建后立即查为 false 时，先等 10~20 秒，仍为 false 再按 5 分钟周期等，不要急着判失败。`last_received_at - created_at` 即真实送达耗时。

