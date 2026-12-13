param([hashtable]$ExpectedState)
. (Join-Path $PSScriptRoot 'common.ps1')
$statePath = Join-Path $RuntimeDir 'processes.json'
if (-not (Test-Path -LiteralPath $statePath)) { Write-Host '没有本脚本记录的进程。'; exit 0 }
$saved = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
$remaining = @{}
foreach ($property in $saved.PSObject.Properties) { $remaining[$property.Name] = $property.Value }
foreach ($kind in @('backend','mysql')) {
    $entry = $remaining[$kind]
    if (-not $entry) { continue }
    if ($PSBoundParameters.ContainsKey('ExpectedState')) {
        $expected = $ExpectedState[$kind]
        if (-not $expected -or $expected.id -ne $entry.id -or $expected.startedAtTicks -ne $entry.startedAtTicks) { continue }
    }
    if (-not $entry.id -or -not $entry.executable -or -not $entry.startedAtTicks) {
        Write-Warning "${kind}进程记录不完整，保留记录且不结束任何进程。"
        continue
    }
    $process = Get-Process -Id ([int]$entry.id) -ErrorAction SilentlyContinue
    if ($process) {
        if ($process.Path -ne $entry.executable -or $process.StartTime.ToUniversalTime().Ticks -ne [long]$entry.startedAtTicks) {
            Write-Warning "${kind}进程身份已变化，保留记录且不结束该进程。"
            continue
        }
        if ($kind -eq 'mysql') {
            $admin = Join-Path (Split-Path -Parent $process.Path) 'mysqladmin.exe'
            $previousPassword = $env:MYSQL_PWD
            try {
                $env:MYSQL_PWD = if ($env:MYSQL_ROOT_PASSWORD) { $env:MYSQL_ROOT_PASSWORD } else { 'curriculum_root_dev_password' }
                & $admin --no-defaults --host=127.0.0.1 --port=3307 --user=root shutdown
                if ($LASTEXITCODE -ne 0) { throw 'MySQL正常关闭失败，请检查MYSQL_ROOT_PASSWORD；未强制结束数据库进程。' }
            } finally { $env:MYSQL_PWD = $previousPassword }
        } else { Stop-Process -Id $process.Id }
        $null = $process.WaitForExit(5000)
        Write-Host "已停止本项目${kind}进程。"
    }
    $remaining.Remove($kind)
    if ($remaining.Count) { $remaining | ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding UTF8 }
    else { Remove-Item -LiteralPath $statePath }
}
