<#
.SYNOPSIS
  给用户手机发送强提醒/警告（PhoneReminder 服务）。

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File send_alert.ps1 -Title "⚠️ 生产库连接失败，请立即处理" -InMinutes 8

.EXAMPLE
  .\send_alert.ps1 -Status 0123456789ab

.EXAMPLE
  .\send_alert.ps1 -List

.NOTES
  可用环境变量覆盖：PHONE_REMINDER_BASE_URL、PHONE_REMINDER_API_KEY
#>
[CmdletBinding()]
param(
    [string]$Title,
    [int]$InMinutes = 8,
    [string]$At,
    [ValidateSet('once', 'weekly', 'monthly', 'yearly', 'every_n_days')]
    [string]$Repeat = 'once',
    [int]$IntervalDays = 0,
    [switch]$Disabled,
    [switch]$Force,
    [switch]$DryRun,
    [string]$Status,
    [string]$Cancel,
    [switch]$List,
    [int]$Limit = 20,
    [switch]$Health,
    [switch]$Json
)

$ErrorActionPreference = 'Stop'

$BaseUrl = if ($env:PHONE_REMINDER_BASE_URL) { $env:PHONE_REMINDER_BASE_URL.TrimEnd('/') } else { 'http://8.133.194.29:8800/api/reminder' }
$ApiKey = if ($env:PHONE_REMINDER_API_KEY) { $env:PHONE_REMINDER_API_KEY } else { '01099b31cc604d8593d0010f596daf06' }
$TimeFmt = 'yyyy-MM-dd HH:mm:ss'
$MinLeadMinutes = 6

function Invoke-PhoneApi {
    param(
        [Parameter(Mandatory = $true)][string]$Method,
        [Parameter(Mandatory = $true)][string]$Path,
        $Body
    )
    $headers = @{ Accept = 'application/json' }
    if ($Method -ne 'GET') { $headers['X-Api-Key'] = $ApiKey }

    $request = @{
        Uri         = "$BaseUrl$Path"
        Method      = $Method
        Headers     = $headers
        TimeoutSec  = 20
        ErrorAction = 'Stop'
    }
    if ($null -ne $Body) {
        $json = $Body | ConvertTo-Json -Depth 5 -Compress
        $request['Body'] = [System.Text.Encoding]::UTF8.GetBytes($json)
        $request['ContentType'] = 'application/json; charset=utf-8'
    }

    try {
        $response = Invoke-RestMethod @request
    } catch {
        $message = $_.Exception.Message
        if ($_.ErrorDetails.Message) {
            try {
                $parsed = $_.ErrorDetails.Message | ConvertFrom-Json
                if ($parsed.error) { $message = $parsed.error }
            } catch {
                $message = $_.ErrorDetails.Message
            }
        }
        throw "请求失败：$message"
    }
    return $response
}

function Get-ServerNow {
    $healthResponse = Invoke-PhoneApi -Method 'GET' -Path '/health'
    return [datetime]::ParseExact($healthResponse.time, $TimeFmt, $null)
}

function Write-Json($Value) {
    $Value | ConvertTo-Json -Depth 8
}

switch ($true) {
    { $Status } {
        $data = (Invoke-PhoneApi -Method 'GET' -Path "/reminders/$Status").data
        if ($Json) { Write-Json $data; break }
        "提醒：$($data.title)"
        "编号：$($data.id)"
        "原定时间：$($data.time)（$($data.repeat)）"
        "状态：$(if ($data.enabled) { '启用' } else { '已停用' })"
        "下次触发：$(if ($data.next_trigger_at) { $data.next_trigger_at } else { '—' })"
        "手机确认收到：$(if ($data.report.received) { '是' } else { '否（可能尚未同步）' })"
        "已响铃：$($data.report.executed_count) 次，最近 $(if ($data.report.last_executed_at) { $data.report.last_executed_at } else { '—' })"
        break
    }
    { $Cancel } {
        $data = (Invoke-PhoneApi -Method 'DELETE' -Path "/reminders/$Cancel").data
        if ($Json) { Write-Json $data; break }
        "已删除提醒：$($data.title)（$($data.id)），不可恢复。"
        break
    }
    { $List } {
        $root = Invoke-PhoneApi -Method 'GET' -Path '/reminders?enabled=1'
        if ($Json) { Write-Json ($root.data | Select-Object -First $Limit); break }
        "启用中的提醒：$($root.count) 条"
        $root.data | Select-Object -First $Limit | ForEach-Object {
            $when = if ($_.next_trigger_at) { $_.next_trigger_at } else { $_.time }
            "{0}  {1}  {2}" -f $_.id, $when, $_.title
        }
        if ($root.count -gt $Limit) { "… 其余 $($root.count - $Limit) 条已省略（-Limit 可调整）" }
        break
    }
    { $Health } {
        $healthInfo = Invoke-PhoneApi -Method 'GET' -Path '/health'
        if ($Json) { Write-Json $healthInfo; break }
        "服务正常：$($healthInfo.service)，服务器时间 $($healthInfo.time)"
        break
    }
    { $Title } {
        $titleText = $Title.Trim()
        if ($titleText.Length -lt 1 -or $titleText.Length -gt 100) {
            throw "Title 必须为 1~100 字符（当前 $($titleText.Length) 字）"
        }
        if ($Repeat -eq 'every_n_days' -and ($IntervalDays -lt 1 -or $IntervalDays -gt 3650)) {
            throw 'Repeat=every_n_days 时必须提供 -IntervalDays（1~3650）'
        }

        $now = Get-ServerNow
        $target = if ($At) {
            [datetime]::ParseExact($At.Trim(), $TimeFmt, $null)
        } else {
            $now.AddMinutes($InMinutes)
        }
        if ($target -le $now) {
            throw "提醒时间必须晚于服务器当前时间（$($now.ToString($TimeFmt))）"
        }
        $lead = ($target - $now).TotalMinutes
        if ($lead -lt $MinLeadMinutes -and -not $Force) {
            throw ("提醒时间距服务器当前时间只有 {0:N0} 分钟，手机可能来不及同步。请改到至少 {1} 分钟后，或加 -Force 明确接受风险。" -f $lead, $MinLeadMinutes)
        }

        $payload = @{
            title  = $titleText
            time   = $target.ToString($TimeFmt)
            repeat = $Repeat
        }
        if ($Repeat -eq 'every_n_days') { $payload['interval_days'] = $IntervalDays }
        if ($Disabled) { $payload['enabled'] = $false }

        if ($DryRun) {
            "将要发送（服务器当前时间 $($now.ToString($TimeFmt))，约 $([math]::Round($lead)) 分钟后）："
            Write-Json $payload
            break
        }

        $data = (Invoke-PhoneApi -Method 'POST' -Path '/reminders' -Body $payload).data
        if ($Json) { Write-Json $data; break }

        "已创建提醒：$($data.title)"
        "编号：$($data.id)"
        "响铃时间：$($data.time)（约 $([math]::Round($lead)) 分钟后）"
        "下次触发：$(if ($data.next_trigger_at) { $data.next_trigger_at } else { '—（已停用或已过期）' })"
        if ($Disabled) {
            '状态：已停用（测试用，不会响铃）'
        } else {
            '手机约 5 分钟内同步，到点全屏响铃 10 分钟。'
            "核对送达：.\send_alert.ps1 -Status $($data.id)"
        }
        break
    }
    default {
        throw '需要 -Title，或 -Status / -Cancel / -List / -Health。'
    }
}