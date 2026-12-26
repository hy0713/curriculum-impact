param(
    [Parameter(Mandatory=$true)][string]$Runtime,
    [switch]$UseBuiltJar
)
. (Join-Path $PSScriptRoot 'common.ps1')
Set-Location -LiteralPath $ProjectRoot
$null = Set-ProjectJava
$runtimeHome = (Resolve-Path -LiteralPath $Runtime).Path
if (!(Test-Path -LiteralPath "$runtimeHome\bin\server\jvm.dll")) { throw '请指定已解压的 Windows x64 Java 17 运行环境目录。' }
if (!$UseBuiltJar) { & "$PSScriptRoot\build.ps1" }

$work = Join-Path $RuntimeDir ("package-" + [guid]::NewGuid().ToString('N'))
$inputDir = "$work\input"
$classes = "$work\classes"
$out = "$work\output"
$release = Join-Path $ProjectRoot 'release'
New-Item -ItemType Directory -Force -Path $inputDir,$classes,$out,$release | Out-Null
Copy-Item -LiteralPath $ProjectJar -Destination "$inputDir\curriculum.jar"
& javac.exe -encoding UTF-8 --release 17 -cp "$inputDir\curriculum.jar" -d $classes scripts/desktop/Launcher.java
if ($LASTEXITCODE) { throw '启动器编译失败' }
'Class-Path: curriculum.jar' | Set-Content -LiteralPath "$work\manifest" -Encoding ASCII
& jar.exe --create --file "$inputDir\desktop.jar" --manifest "$work\manifest" --main-class Launcher -C $classes .
if ($LASTEXITCODE) { throw '启动器打包失败' }
& jpackage.exe --type app-image --name '课序' --dest $out --input $inputDir --main-jar desktop.jar --main-class Launcher `
    --runtime-image $runtimeHome --icon scripts/desktop/Book.ico --app-version $ProjectVersion --vendor '课序' `
    --description '毕业设计 · 课程变更影响分析系统' --java-options '-Dfile.encoding=UTF-8' `
    --java-options '-XX:TieredStopAtLevel=1' --java-options '-XX:+UseSerialGC' --java-options '-Xms16m' --java-options '-Xmx256m'
if ($LASTEXITCODE) { throw 'Windows EXE 生成失败' }
$app = "$out\课序"
Copy-Item -LiteralPath scripts/desktop/使用说明.txt -Destination "$app\请先阅读.txt"

# Limit the source bundle to tracked files and explicitly named release inputs.
$source = "$app\项目源码"
if (Test-Path -LiteralPath .git) {
    $encoding = [Console]::OutputEncoding
    try {
        [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
        $files = & git -c "safe.directory=$($ProjectRoot.Replace('\','/'))" -c core.quotePath=false ls-files
        if ($LASTEXITCODE) { throw '无法读取版本管理文件清单' }
    } finally {
        [Console]::OutputEncoding = $encoding
    }
} else {
    $files = Get-Content -LiteralPath 'source-files.txt' -Encoding utf8
}
$files = @($files) + @(
    'scripts/package-windows.ps1','scripts/desktop/Launcher.java','scripts/desktop/Book.ico','scripts/desktop/使用说明.txt',
    'backend/src/main/java/cn/edu/curriculum/SeedInstaller.java',
    'backend/src/test/java/cn/edu/curriculum/WorkflowRegressionTest.java',
    'frontend/src/components/TrialDraftDialog.vue','frontend/tests/e2e/review.spec.js','scripts/verify_analysis.py'
) | Sort-Object -Unique
foreach ($file in $files) {
    if ($file -match '(^|/)(\.\.?|\.git|\.runtime|node_modules|target|release|\.env)(/|$)' -or [IO.Path]::IsPathRooted($file)) {throw "无效文件路径 $file"}
    $dest = Join-Path $source $file
    New-Item -ItemType Directory -Force -Path (Split-Path $dest) | Out-Null
    Copy-Item -LiteralPath $file -Destination $dest
}
$files | Set-Content -LiteralPath "$source\source-files.txt" -Encoding utf8
$name = "课序-课程变更影响分析系统-v$ProjectVersion-Windows-x64"
if ((Test-Path -LiteralPath "$release\$name") -or (Test-Path -LiteralPath "$release\$name.zip")) {
    $name += '-' + (Get-Date -Format 'yyyyMMdd-HHmmss')
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::CreateFromDirectory($out, "$release\$name.zip", [IO.Compression.CompressionLevel]::Optimal, $false, [Text.Encoding]::UTF8)
[IO.Compression.ZipFile]::ExtractToDirectory("$release\$name.zip", "$release\$name")
Write-Host "$release\$name.zip"
