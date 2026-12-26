$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path -Parent $PSScriptRoot
$ProjectVersion = ([xml](Get-Content -LiteralPath (Join-Path $ProjectRoot 'backend\pom.xml') -Raw -Encoding UTF8)).project.version
$ProjectJar = Join-Path $ProjectRoot "backend\target\curriculum-impact-$ProjectVersion.jar"
$RuntimeDir = Join-Path $ProjectRoot '.runtime'
New-Item -ItemType Directory -Force -Path $RuntimeDir | Out-Null
$env:TEMP = Join-Path $RuntimeDir 'temp'
$env:TMP = $env:TEMP
New-Item -ItemType Directory -Force -Path $env:TEMP | Out-Null
function Set-ProjectJava {
    $candidates = @($env:JAVA_HOME, (Join-Path $env:ProgramFiles 'Java\jdk-17')) | Where-Object { $_ }
    foreach ($candidate in $candidates) {
        $binary = Join-Path $candidate 'bin\java.exe'
        if (Test-Path -LiteralPath $binary) {
            $env:JAVA_HOME = $candidate
            $env:Path = "$candidate\bin;$env:Path"
            return $binary
        }
    }
    throw '请安装JDK 17，并将JAVA_HOME指向JDK目录。'
}
function Invoke-ProjectMaven {
    param([string[]]$Goals)
    $mavenCommand = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    $mavenPath = if ($mavenCommand) { $mavenCommand.Source } else { $null }
    if (-not $mavenPath) {
        $cached = Get-ChildItem -LiteralPath (Join-Path $env:USERPROFILE '.m2\wrapper\dists') -Recurse -Filter mvn.cmd -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($cached) { $mavenPath = $cached.FullName }
    }
    if (-not $mavenPath) {
        $env:MAVEN_USER_HOME = Join-Path $RuntimeDir 'maven-home'
        $mavenPath = Join-Path $ProjectRoot 'mvnw.cmd'
    }
    & $mavenPath -f (Join-Path $ProjectRoot 'backend\pom.xml') "-Dmaven.repo.local=$RuntimeDir\m2" @Goals
    if ($LASTEXITCODE -ne 0) { throw "Maven执行失败：$LASTEXITCODE" }
}
function Test-LocalPort {
    param([int]$Port)
    $client = New-Object System.Net.Sockets.TcpClient
    try { $task = $client.ConnectAsync('127.0.0.1', $Port); return ($task.Wait(500) -and $client.Connected) } catch { return $false } finally { $client.Dispose() }
}
