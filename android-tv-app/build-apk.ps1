# TV Handoff — Portable APK Derleme Scripti
# JDK 17, Android SDK Command-Line Tools ve Gradle 8.7'yi sistem ayarlarini bozmadan
# $env:LOCALAPPDATA\tv-handoff-toolchain altina indirip debug APK uretir.

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"

$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ToolchainDir = Join-Path $env:LOCALAPPDATA "tv-handoff-toolchain"
$JdkDir = Join-Path $ToolchainDir "jdk17"
$SdkDir = Join-Path $ToolchainDir "android-sdk"
$GradleDir = Join-Path $ToolchainDir "gradle-8.7"

New-Item -ItemType Directory -Force -Path $ToolchainDir | Out-Null

# 1) Portable Temurin JDK 17
$JavaExe = Get-ChildItem -Path $JdkDir -Filter "java.exe" -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $JavaExe) {
    Write-Host "[1/4] Portable OpenJDK 17 indiriliyor..." -ForegroundColor Cyan
    $JdkZip = Join-Path $ToolchainDir "jdk17.zip"
    $JdkUrl = "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse?project=jdk"
    & curl.exe -L --fail --silent --show-error -o $JdkZip $JdkUrl
    if ($LASTEXITCODE -ne 0) { throw "JDK indirilemedi." }
    New-Item -ItemType Directory -Force -Path $JdkDir | Out-Null
    Expand-Archive -Path $JdkZip -DestinationPath $JdkDir -Force
    Remove-Item $JdkZip -Force
    $JavaExe = Get-ChildItem -Path $JdkDir -Filter "java.exe" -Recurse | Select-Object -First 1
}
$env:JAVA_HOME = Split-Path (Split-Path $JavaExe.FullName -Parent) -Parent
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
Write-Host "JAVA_HOME = $env:JAVA_HOME" -ForegroundColor Green

# 2) Android Command-Line Tools
$SdkManager = Join-Path $SdkDir "cmdline-tools\latest\bin\sdkmanager.bat"
if (-not (Test-Path $SdkManager)) {
    Write-Host "[2/4] Android SDK Command-Line Tools indiriliyor..." -ForegroundColor Cyan
    $CmdZip = Join-Path $ToolchainDir "cmdline-tools.zip"
    $CmdUrl = "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip"
    & curl.exe -L --fail --silent --show-error -o $CmdZip $CmdUrl
    if ($LASTEXITCODE -ne 0) { throw "Android cmdline-tools indirilemedi." }
    $TempExtract = Join-Path $ToolchainDir "cmdline-temp"
    if (Test-Path $TempExtract) { Remove-Item $TempExtract -Recurse -Force }
    Expand-Archive -Path $CmdZip -DestinationPath $TempExtract -Force
    New-Item -ItemType Directory -Force -Path (Join-Path $SdkDir "cmdline-tools") | Out-Null
    Move-Item -Path (Join-Path $TempExtract "cmdline-tools") -Destination (Join-Path $SdkDir "cmdline-tools\latest") -Force
    Remove-Item $TempExtract -Recurse -Force
    Remove-Item $CmdZip -Force
}
$env:ANDROID_HOME = $SdkDir
$env:ANDROID_SDK_ROOT = $SdkDir

# 3) Android Platform 34 & Build-Tools 34.0.0
$PlatformJar = Join-Path $SdkDir "platforms\android-34\android.jar"
if (-not (Test-Path $PlatformJar)) {
    Write-Host "[3/4] Android SDK 34 ve Build-Tools kuruluyor..." -ForegroundColor Cyan
    $yesInput = ("y`n" * 20)
    $yesInput | & $SdkManager --sdk_root=$SdkDir --licenses | Out-Null
    & $SdkManager --sdk_root=$SdkDir "platform-tools" "platforms;android-34" "build-tools;34.0.0"
}

# 4) Portable Gradle 8.7
$GradleBat = Join-Path $GradleDir "bin\gradle.bat"
if (-not (Test-Path $GradleBat)) {
    Write-Host "[4/4] Gradle 8.7 indiriliyor..." -ForegroundColor Cyan
    $GradleZip = Join-Path $ToolchainDir "gradle-8.7.zip"
    & curl.exe -L --fail --silent --show-error -o $GradleZip "https://services.gradle.org/distributions/gradle-8.7-bin.zip"
    if ($LASTEXITCODE -ne 0) { throw "Gradle indirilemedi." }
    Expand-Archive -Path $GradleZip -DestinationPath $ToolchainDir -Force
    Remove-Item $GradleZip -Force
}

# local.properties yaz
$EscapedSdk = $SdkDir -replace '\\', '/'
Set-Content -Path (Join-Path $ProjectDir "local.properties") -Value "sdk.dir=$EscapedSdk" -Encoding ASCII

# APK Derle
Write-Host "APK derleniyor..." -ForegroundColor Yellow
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
    $OutApk = Join-Path (Split-Path $ProjectDir -Parent) "TV-Handoff-v$Ver.apk"
    Copy-Item -Path $ApkPath -Destination $OutApk -Force
    Write-Host "`nBASARILI! APK hazir: $OutApk" -ForegroundColor Green
} else {
    throw "APK dosyasi olusmadi!"
}
