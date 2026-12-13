param([ValidateSet('mysql','demo')][string]$Profile='mysql',[switch]$PrepareOnly,[switch]$Rebuild)
. (Join-Path $PSScriptRoot 'common.ps1')
Set-Location -LiteralPath $ProjectRoot
$javaPath = Set-ProjectJava
$jar = Join-Path $ProjectRoot 'backend\target\curriculum-impact-0.1.0.jar'
if ($Rebuild -and -not $PrepareOnly) { & (Join-Path $PSScriptRoot 'stop.ps1') }
if ($Rebuild -or -not (Test-Path -LiteralPath $jar)) { & (Join-Path $PSScriptRoot 'build.ps1') -SkipTests }
if ($PrepareOnly) { Write-Host '构建及环境检查完成，未启动服务。'; exit 0 }
$statePath = Join-Path $RuntimeDir 'processes.json'
$state = @{}
if (Test-Path -LiteralPath $statePath) {
    $previous = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
    foreach ($property in $previous.PSObject.Properties) { $state[$property.Name] = $property.Value }
}
$requestedPort = 0
if ($env:SERVER_PORT -and (-not [int]::TryParse($env:SERVER_PORT, [ref]$requestedPort) -or $requestedPort -lt 1 -or $requestedPort -gt 65535)) {
    throw 'SERVER_PORT 需为1到65535之间的整数。'
}
$ports = if ($requestedPort) { @($requestedPort) } else { @(8080, 8186) }
if ($state.backend) {
    $entry = $state.backend
    $running = Get-Process -Id ([int]$entry.id) -ErrorAction SilentlyContinue
    if ($running -and $running.Path -eq $entry.executable -and $running.StartTime.ToUniversalTime().Ticks -eq [long]$entry.startedAtTicks) {
        $runningPorts = if ($entry.port) { @([int]$entry.port) } else { @(8186, 8080) + $ports | Select-Object -Unique }
        foreach ($runningPort in $runningPorts) {
            try { $health = Invoke-RestMethod "http://127.0.0.1:$runningPort/api/health" -TimeoutSec 2 } catch { continue }
            if ($health.application -ne 'curriculum-impact') { continue }
            if (($entry.profile -and $entry.profile -ne $Profile) -or ($requestedPort -and $requestedPort -ne $runningPort)) {
                throw "项目已在端口 $runningPort 运行。切换启动模式或端口前，请先运行停止项目.cmd。"
            }
            Write-Host "项目已运行：http://127.0.0.1:$runningPort"
            exit 0
        }
        throw '项目后端进程已存在，但健康接口尚不可用，请查看.runtime/backend.stdout.log。'
    }
}
$port = 0
foreach ($candidate in $ports) {
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $candidate)
    try {
        $listener.ExclusiveAddressUse = $true
        $listener.Start()
        $port = $candidate
        break
    } catch [System.Net.Sockets.SocketException] {
        continue
    } finally {
        $listener.Stop()
    }
}
if (-not $port) { throw "端口 $($ports -join '、') 无法绑定，请设置可用的 SERVER_PORT。" }
$env:SERVER_PORT = [string]$port
if ($Profile -eq 'mysql' -and -not $env:DB_URL) {
    if (-not (Test-LocalPort 3307)) {
        $mysqlRoot = if ($env:MYSQL_HOME) { $env:MYSQL_HOME } else {
            (Get-ChildItem -LiteralPath (Join-Path $env:ProgramFiles 'MySQL') -Directory -Filter 'MySQL Server 8*' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
        }
        if (-not $mysqlRoot -or -not (Test-Path -LiteralPath (Join-Path $mysqlRoot 'bin\mysqld.exe'))) { throw '未找到本机MySQL 8。可设置MYSQL_HOME，或运行docker compose up -d，或使用-Profile demo启动。' }
        $dataDir = Join-Path $RuntimeDir 'mysql-data'
        $fresh = -not (Test-Path -LiteralPath (Join-Path $dataDir 'mysql'))
        New-Item -ItemType Directory -Force -Path $dataDir | Out-Null
        if ($fresh) {
            & (Join-Path $mysqlRoot 'bin\mysqld.exe') --no-defaults --initialize-insecure "--basedir=$mysqlRoot" "--datadir=$dataDir" --console
            if ($LASTEXITCODE -ne 0) { throw '独立MySQL数据目录初始化失败。' }
        }
        $mysqlArgs = @('--no-defaults', "--basedir=`"$mysqlRoot`"", "--datadir=`"$dataDir`"", '--port=3307', '--bind-address=127.0.0.1', '--mysqlx=0', '--console')
        $process = Start-Process -FilePath (Join-Path $mysqlRoot 'bin\mysqld.exe') -ArgumentList $mysqlArgs -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $RuntimeDir 'mysql.stdout.log') -RedirectStandardError (Join-Path $RuntimeDir 'mysql.stderr.log')
        $state.mysql = @{ id=$process.Id; executable=(Join-Path $mysqlRoot 'bin\mysqld.exe'); startedAtTicks=$process.StartTime.ToUniversalTime().Ticks }
        $state | ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding UTF8
        $deadline = (Get-Date).AddSeconds(45)
        while (-not (Test-LocalPort 3307)) {
            if ($process.HasExited -or (Get-Date) -gt $deadline) { throw 'MySQL未能启动，请查看.runtime/mysql.stderr.log。' }
            Start-Sleep -Milliseconds 400
        }
        if ($fresh) {
            $sql = "CREATE DATABASE curriculum_impact CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; CREATE USER 'curriculum'@'127.0.0.1' IDENTIFIED BY 'curriculum_dev_password'; GRANT ALL ON curriculum_impact.* TO 'curriculum'@'127.0.0.1'; ALTER USER 'root'@'localhost' IDENTIFIED BY 'curriculum_root_dev_password';"
            & (Join-Path $mysqlRoot 'bin\mysql.exe') --no-defaults --host=127.0.0.1 --port=3307 --user=root "--execute=$sql"
            if ($LASTEXITCODE -ne 0) { throw '开发数据库初始化失败。' }
        }
    }
}
$jvm = @('-XX:TieredStopAtLevel=1','-XX:+UseSerialGC','-Xms16m','-Xmx256m')
$javaArgs = $jvm + @('-jar', "`"$jar`"", "--spring.profiles.active=$Profile")
$process = Start-Process -FilePath $javaPath -ArgumentList $javaArgs -WorkingDirectory $ProjectRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $RuntimeDir 'backend.stdout.log') -RedirectStandardError (Join-Path $RuntimeDir 'backend.stderr.log')
$state.backend = @{ id=$process.Id; executable=$javaPath; startedAtTicks=$process.StartTime.ToUniversalTime().Ticks; port=$port; profile=$Profile }
$state | ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding UTF8
$deadline = (Get-Date).AddSeconds(60)
while ($true) {
    try { $health = Invoke-RestMethod "http://127.0.0.1:$port/api/health" -TimeoutSec 2; if ($health.status -eq 'UP') { break } } catch {}
    if ($process.HasExited -or (Get-Date) -gt $deadline) { throw '后端未能启动，请查看.runtime/backend.stdout.log。' }
    Start-Sleep -Milliseconds 500
}
Write-Host "已启动（$Profile）：http://127.0.0.1:$port"
