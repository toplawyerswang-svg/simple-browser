# phone-alert

给用户手机发送**强提醒/警告**的 DSH skill：到点全屏响铃 + 震动 10 分钟，并核对是否送达、是否真的响过。

## 安装（DSH）

把 `phone-alert/` 目录放到用户技能目录。`.skill` 是 ZIP 压缩包，Windows 下可用：

```powershell
Add-Type -AssemblyName System.IO.Compression.FileSystem
[System.IO.Compression.ZipFile]::ExtractToDirectory("$PWD\phone-alert.skill", "$env:USERPROFILE\.dsh\skills")
```

或先改名再解压（`Expand-Archive` 只认 `.zip` 扩展名）：

```powershell
Copy-Item phone-alert.skill phone-alert.zip
Expand-Archive phone-alert.zip -DestinationPath "$env:USERPROFILE\.dsh\skills" -Force
Remove-Item phone-alert.zip
```

macOS / Linux：

```bash
unzip phone-alert.skill -d ~/.dsh/skills
```

也可以直接解压到：

- 用户级：`<DSH_HOME>/skills/phone-alert/`（所有项目可用）
- 项目级：`<项目>/.dsh/skills/phone-alert/`（仅该项目可用）

安装后新开一个 DSH 会话，技能目录里会出现 `phone-alert`；也可用 `skill` 工具直接加载。

## 其他 vibe coding 工具

把 `phone-alert/` 目录放进对应工具的 skills 目录即可（Trae / Claude Code / Cursor 等均支持 `SKILL.md` 目录）。核心用法是纯 HTTP 接口，任何能执行命令的工具都能用：

```bash
python scripts/send_alert.py --title "⚠️ 生产库连接失败，请立即处理" --in-minutes 8
```

## 目录

```
phone-alert/
├── SKILL.md                  # 技能说明（发送规则、接口、错误处理）
├── README.md                 # 本文件
└── scripts/
    ├── send_alert.py         # Python 3 标准库实现
    └── send_alert.ps1        # Windows PowerShell 实现
```

## 安全提示

- 技能内含服务地址与个人 API Key；请勿把该目录公开到公共仓库。
- `DELETE` 会永久删除服务器上的提醒（含送达/执行记录），删除用户已有提醒前必须确认。
- 告警前注意“每日自动屏蔽”时段：屏蔽期间不会响铃，窗口结束才补响。