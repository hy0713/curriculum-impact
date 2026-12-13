param([switch]$SkipTests)
. (Join-Path $PSScriptRoot 'common.ps1')
Set-Location -LiteralPath $ProjectRoot
$null = Set-ProjectJava
if (-not (Get-Command npm.cmd -ErrorAction SilentlyContinue)) { throw '请安装Node.js 22.12或更高版本。' }
$lock = (Get-FileHash -LiteralPath 'frontend\package-lock.json').Hash
$stamp = Join-Path $RuntimeDir 'frontend.lock'
if (-not (Test-Path 'frontend\node_modules\.bin\vite.cmd') -or -not (Test-Path $stamp) -or (Get-Content $stamp) -ne $lock) {
    & npm.cmd ci --prefix frontend --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { throw '前端依赖安装失败。' }
    $lock | Set-Content -LiteralPath $stamp -Encoding ASCII
}
if (-not $SkipTests) {
    & npm.cmd test --prefix frontend
    if ($LASTEXITCODE -ne 0) { throw '前端单元测试失败。' }
}
& npm.cmd run build --prefix frontend
if ($LASTEXITCODE -ne 0) { throw '前端构建失败。' }
# Clear stale hashed assets left by incremental Maven resource copying.
$static = Join-Path $ProjectRoot 'backend\target\classes\static'
if (Test-Path -LiteralPath $static) {
    if ((Resolve-Path -LiteralPath $static).Path -ne $static -or (Get-Item -LiteralPath $static).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw '静态文件目录异常，请检查 backend/target/classes/static。'
    }
    Remove-Item -LiteralPath $static -Recurse -Force
}
$goals = @('-q', 'package')
if ($SkipTests) { $goals += '-DskipTests' }
Invoke-ProjectMaven -Goals $goals
Write-Host "构建完成：$ProjectRoot\backend\target\curriculum-impact-0.1.0.jar"
