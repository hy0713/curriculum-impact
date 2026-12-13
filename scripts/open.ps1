param([ValidateSet('mysql','demo')][string]$Profile = 'mysql')
. (Join-Path $PSScriptRoot 'common.ps1')

$statePath = Join-Path $RuntimeDir 'processes.json'
$managedKinds = if ($Profile -eq 'mysql' -and -not $env:DB_URL) { @('backend','mysql') } else { @('backend') }

function Read-StartupState {
    $state = @{}
    if (Test-Path -LiteralPath $statePath) {
        $saved = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
        foreach ($property in $saved.PSObject.Properties) { $state[$property.Name] = $property.Value }
    }
    return $state
}

$browserPath = & {
    foreach ($relative in @('Microsoft\Edge\Application\msedge.exe', 'Google\Chrome\Application\chrome.exe')) {
        foreach ($parent in @(${env:ProgramFiles(x86)}, $env:ProgramFiles, $env:LOCALAPPDATA)) {
            if (-not $parent) { continue }
            $candidate = Join-Path $parent $relative
            if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
        }
    }
}
if (-not $browserPath) { throw '请安装 Microsoft Edge 或 Google Chrome，供启动器打开系统窗口。' }

try {
    $sessionLock = [System.IO.File]::Open((Join-Path $RuntimeDir 'browser-session.lock'),
        [System.IO.FileMode]::OpenOrCreate, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
} catch [System.IO.IOException] {
    $failure = $_.Exception
    while ($failure.InnerException) { $failure = $failure.InnerException }
    if (($failure.HResult -band 0xffff) -ne 32) { throw }
    Write-Host '系统窗口已由启动器管理，请使用已打开的窗口。'
    exit 0
}

try {
    $initialState = Read-StartupState
    $launchState = $null
    $windowOpened = $false
    try {
        & powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $PSScriptRoot 'start.ps1') -Profile $Profile
        $startResult = $LASTEXITCODE
        $launchState = Read-StartupState
        if ($startResult -ne 0 -or -not $launchState.backend.port) {
            throw '系统未能启动，请查看控制台提示和 .runtime 下的服务日志。'
        }

        $url = "http://127.0.0.1:$($launchState.backend.port)"
        $browserProfile = Join-Path $RuntimeDir "browser-$Profile"
        $arguments = @("--user-data-dir=`"$browserProfile`"", "--app=$url", '--no-first-run',
            '--no-default-browser-check', '--disable-background-mode')
        $browser = Start-Process -FilePath $browserPath -ArgumentList $arguments -WindowStyle Normal -PassThru
        $deadline = (Get-Date).AddSeconds(30)
        while ($true) {
            $browser.Refresh()
            if ($browser.HasExited -or (Get-Date) -ge $deadline) {
                throw '系统窗口未能打开。若已有打开的专用浏览器窗口，请关掉后再启动。'
            }
            if ($browser.MainWindowHandle -ne [IntPtr]::Zero) { break }
            Start-Sleep -Milliseconds 250
        }
        $windowOpened = $true
        Write-Host '关闭系统浏览器窗口即可退出。'

        while (-not $browser.WaitForExit(500)) {
            $browser.Refresh()
            if ($browser.MainWindowHandle -eq [IntPtr]::Zero) { break }
        }
    } finally {
        if ($null -eq $launchState) { $launchState = Read-StartupState }
        $owned = @{}
        foreach ($kind in $managedKinds) {
            $entry = $launchState[$kind]
            $initial = $initialState[$kind]
            if ($entry -and ($windowOpened -or -not $initial -or $entry.id -ne $initial.id -or
                    $entry.startedAtTicks -ne $initial.startedAtTicks)) {
                $owned[$kind] = $entry
            }
        }
        if ($owned.Count) { & (Join-Path $PSScriptRoot 'stop.ps1') -ExpectedState $owned }
    }
} finally {
    $sessionLock.Dispose()
}
