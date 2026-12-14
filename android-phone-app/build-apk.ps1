# TV Handoff Mobile — Portable APK Derleme Scripti
# $env:LOCALAPPDATA\tv-handoff-toolchain altindaki JDK 17, Android SDK 34 ve Gradle 8.7 ile derler.

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ToolchainDir = Join-Path $env:LOCALAPPDATA "tv-handoff-toolchain"
$JdkDir = Join-Path $ToolchainDir "jdk17"
$SdkDir = Join-Path $ToolchainDir "android-sdk"
$GradleDir = Join-Path $ToolchainDir "gradle-8.7"

$JavaExe = Get-ChildItem -Path $JdkDir -Filter "java.exe" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $JavaExe) { throw "JDK 17 bulunamadi. Once android-tv-app\build-apk.ps1 ile toolchain kurulmali." }
$env:JAVA_HOME = Split-Path (Split-Path $JavaExe.FullName -Parent) -Parent
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$env:ANDROID_HOME = $SdkDir
$env:ANDROID_SDK_ROOT = $SdkDir

$GradleBat = Join-Path $GradleDir "bin\gradle.bat"
if (-not (Test-Path $GradleBat)) { throw "Gradle 8.7 bulunamadi: $GradleBat" }

$EscapedSdk = $SdkDir -replace '\\', '/'
Set-Content -Path (Join-Path $ProjectDir "local.properties") -Value "sdk.dir=$EscapedSdk" -Encoding ASCII

Write-Host "TV Handoff Mobile APK derleniyor..." -ForegroundColor Yellow
Push-Location $ProjectDir
try {
    & $GradleBat assembleDebug --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle derlemesi basarisiz oldu." }
} finally {
    Pop-Location
}

$ApkPath = Join-Path $ProjectDir "app\build\outputs\apk\debug\app-debug.apk"
if (Test-Path $ApkPath) {
    $GradleText = Get-Content -Path (Join-Path $ProjectDir "app\build.gradle.kts") -Raw
    $VerMatch = [regex]::Match($GradleText, 'versionName\s*=\s*"([^"]+)"')
    $Ver = if ($VerMatch.Success) { $VerMatch.Groups[1].Value } else { "dev" }
    $OutApk = Join-Path (Split-Path $ProjectDir -Parent) "TV-Handoff-Mobile-v$Ver.apk"
    Copy-Item -Path $ApkPath -Destination $OutApk -Force
    Write-Host "`nBASARILI! Mobil APK hazir: $OutApk" -ForegroundColor Green
} else {
    throw "APK dosyasi olusmadi!"
}
