param(
    [string]$Base = "http://127.0.0.1:18900",
    [string]$ApiKey = "01099b31cc604d8593d0010f596daf06",
    [switch]$Cleanup
)

$ErrorActionPreference = "Stop"
$pass = 0; $fail = 0
function Check($name, $cond, $detail = "") {
    if ($cond) { $script:pass++; Write-Host "PASS  $name" -ForegroundColor Green }
    else { $script:fail++; Write-Host "FAIL  $name  $detail" -ForegroundColor Red }
}

$h = @{ "X-Api-Key" = $ApiKey }

$health = Invoke-RestMethod "$Base/api/reminder/health"
Check "health" ($health.status -eq "ok") ($health | ConvertTo-Json -Compress)

$noKey = $null
try { Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -ContentType "application/json" -Body '{"title":"x","time":"2026-09-05 08:00:00","repeat":"once"}' } catch { $noKey = $_.Exception.Response.StatusCode.value__ }
Check "create without key -> 401" ($noKey -eq 401) "got $noKey"

$bad = $null
try {
    Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"bad","time":"2026-09-05 08:00","repeat":"daily"}'
} catch { $bad = $_.Exception.Response.StatusCode.value__ }
Check "create invalid -> 400" ($bad -eq 400) "got $bad"

$bad2 = $null
try {
    Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"bad2","time":"2026-09-05 08:00:00","repeat":"every_n_days"}'
} catch { $bad2 = $_.Exception.Response.StatusCode.value__ }
Check "every_n_days without interval -> 400" ($bad2 -eq 400) "got $bad2"

$r1 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"once-future","time":"2026-09-05 08:00:00","repeat":"once"}'
Check "create once -> id+next" ($r1.ok -and $r1.data.next_trigger_at -eq "2026-09-05 08:00:00") ($r1 | ConvertTo-Json -Compress)

$r2 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"weekly-past","time":"2026-09-03 08:00:00","repeat":"weekly"}'
Check "weekly next=+7d" ($r2.data.next_trigger_at -eq "2026-09-10 08:00:00") ($r2.data.next_trigger_at)

$r3 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"monthly-clamp","time":"2026-01-31 08:00:00","repeat":"monthly"}'
Check "monthly clamp Jan31->Sep30" ($r3.data.next_trigger_at -eq "2026-09-30 08:00:00") ($r3.data.next_trigger_at)

$r4 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"yearly-leap","time":"2024-02-29 09:00:00","repeat":"yearly"}'
Check "yearly Feb29->Feb28" ($r4.data.next_trigger_at -eq "2027-02-28 09:00:00") ($r4.data.next_trigger_at)

$r5 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"every3","time":"2026-09-04 07:00:00","repeat":"every_n_days","interval_days":3}'
Check "every_n_days next=+3d" ($r5.data.next_trigger_at -eq "2026-09-07 07:00:00") ($r5.data.next_trigger_at)

$oncePast = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reminders" -Headers $h -ContentType "application/json" -Body '{"title":"once-expired","time":"2025-01-01 00:00:00","repeat":"once"}'
Check "once expired -> next=null" ($null -eq $oncePast.data.next_trigger_at) ($oncePast.data.next_trigger_at)

$list = Invoke-RestMethod "$Base/api/reminder/reminders"
Check "list count>=6" ($list.count -ge 6) ("count=" + $list.count)

$one = Invoke-RestMethod "$Base/api/reminder/reminders/$($r1.data.id)"
Check "get by id" ($one.data.title -eq "once-future")

$nf = $null
try { Invoke-RestMethod "$Base/api/reminder/reminders/nonexist99" } catch { $nf = $_.Exception.Response.StatusCode.value__ }
Check "get missing -> 404" ($nf -eq 404) "got $nf"

$up = Invoke-RestMethod -Method Put -Uri "$Base/api/reminder/reminders/$($r1.data.id)" -Headers $h -ContentType "application/json" -Body '{"time":"2026-09-06 09:30:15","title":"once-updated"}'
Check "update time+title" ($up.data.time -eq "2026-09-06 09:30:15" -and $up.data.title -eq "once-updated") ($up | ConvertTo-Json -Compress)

$dis = Invoke-RestMethod -Method Put -Uri "$Base/api/reminder/reminders/$($r2.data.id)" -Headers $h -ContentType "application/json" -Body '{"enabled":false}'
Check "disable -> next=null" ($dis.data.enabled -eq $false -and $null -eq $dis.data.next_trigger_at) ($dis | ConvertTo-Json -Compress)

$del = Invoke-RestMethod -Method Delete -Uri "$Base/api/reminder/reminders/$($r5.data.id)" -Headers $h
Check "delete" ($del.deleted -eq $true)

# ---------- 上报（received/executed）相关 ----------
$repNoKey = $null
try { Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -ContentType "application/json" -Body '{"reminder_id":"x","device_id":"d1","event":"received"}' } catch { $repNoKey = $_.Exception.Response.StatusCode.value__ }
Check "report without key -> 401" ($repNoKey -eq 401) "got $repNoKey"

$rep1 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -Headers $h -ContentType "application/json" -Body ('{"reminder_id":"' + $r1.data.id + '","device_id":"test-dev","event":"received"}')
Check "report received single" ($rep1.ok -and $rep1.data.accepted -eq 1 -and $rep1.data.rejected -eq 0) ($rep1 | ConvertTo-Json -Compress)

$one2 = Invoke-RestMethod "$Base/api/reminder/reminders/$($r1.data.id)"
Check "reminder embeds report.received" ($one2.data.report.received -eq $true -and $one2.data.report.received_count -eq 1) ($one2.data.report | ConvertTo-Json -Compress)

$rep2 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -Headers $h -ContentType "application/json" -Body ('{"reminder_id":"' + $r1.data.id + '","device_id":"test-dev","event":"executed","at":"2026-09-06 09:30:15"}')
Check "report executed single" ($rep2.ok -and $rep2.data.accepted -eq 1) ($rep2 | ConvertTo-Json -Compress)

$rep3 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -Headers $h -ContentType "application/json" -Body ('{"reminder_id":"' + $r1.data.id + '","device_id":"test-dev","event":"executed","at":"2026-09-06 09:30:15"}')
Check "executed duplicate idempotent" ($rep3.ok -and $rep3.data.accepted -eq 1) ($rep3 | ConvertTo-Json -Compress)

$one3 = Invoke-RestMethod "$Base/api/reminder/reminders/$($r1.data.id)"
Check "executed_count==1 after dup" ($one3.data.report.executed_count -eq 1 -and $one3.data.report.last_executed_at -eq "2026-09-06 09:30:15") ($one3.data.report | ConvertTo-Json -Compress)

Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -Headers $h -ContentType "application/json" -Body ('{"reminder_id":"' + $r1.data.id + '","device_id":"test-dev","event":"received","at":"2026-09-06 09:31:00"}') | Out-Null
$one4 = Invoke-RestMethod "$Base/api/reminder/reminders/$($r1.data.id)"
Check "received upsert keeps count=1" ($one4.data.report.received_count -eq 1 -and $one4.data.report.last_received_at -eq "2026-09-06 09:31:00") ($one4.data.report | ConvertTo-Json -Compress)

$batchBody = @(
    @{ reminder_id = $r1.data.id; device_id = "test-dev"; event = "executed"; at = "2026-09-06 09:30:20" },
    @{ reminder_id = "nonexist99"; device_id = "test-dev"; event = "received" },
    @{ reminder_id = $r1.data.id; device_id = "test-dev"; event = "opened" }
) | ConvertTo-Json
$rep5 = Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -Headers $h -ContentType "application/json" -Body $batchBody
Check "batch mixed accept/reject" ($rep5.ok -and $rep5.data.accepted -eq 1 -and $rep5.data.rejected -eq 2) ($rep5 | ConvertTo-Json -Compress)

$repBad = $null
try { Invoke-RestMethod -Method Post -Uri "$Base/api/reminder/reports" -Headers $h -ContentType "application/json" -Body '[]' } catch { $repBad = $_.Exception.Response.StatusCode.value__ }
Check "reports empty -> 400" ($repBad -eq 400) "got $repBad"

$detail = Invoke-RestMethod "$Base/api/reminder/reminders/$($r1.data.id)/reports"
Check "reports detail receipts" ($detail.ok -and @($detail.data.receipts).Count -eq 1 -and @($detail.data.receipts)[0].device_id -eq "test-dev") ($detail | ConvertTo-Json -Compress)
Check "reports detail executions" (@($detail.data.executions).Count -eq 2) ("executions=" + @($detail.data.executions).Count)

$repList = Invoke-RestMethod "$Base/api/reminder/reminders"
$repItem = $repList.data | Where-Object { $_.id -eq $r1.data.id }
Check "list embeds report too" ($null -ne $repItem -and $repItem.report.executed_count -eq 2) ($repItem.report | ConvertTo-Json -Compress)

if ($Cleanup) {
    foreach ($id in @($r1.data.id, $r2.data.id, $r3.data.id, $r4.data.id, $oncePast.data.id)) {
        try { Invoke-RestMethod -Method Delete -Uri "$Base/api/reminder/reminders/$id" -Headers $h | Out-Null } catch {}
    }
    $detailAfter = $null
    try { Invoke-RestMethod "$Base/api/reminder/reminders/$($r1.data.id)/reports" } catch { $detailAfter = $_.Exception.Response.StatusCode.value__ }
    Check "reports detail after delete -> 404" ($detailAfter -eq 404) "got $detailAfter"
    Write-Host "cleanup done"
}

Write-Host ""
Write-Host "RESULT: $pass passed, $fail failed" -ForegroundColor $(if ($fail -eq 0) { "Green" } else { "Red" })
if ($fail -gt 0) { exit 1 }
