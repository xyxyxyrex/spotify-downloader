param(
    [switch]$Install,
    [switch]$Launch,
    [switch]$Release,
    [string]$Serial = ""
)

$ErrorActionPreference = "Stop"

# Prefer JDK 21 (Gradle 8.14 compatible) when JAVA_HOME is not already set
if (-not $env:JAVA_HOME) {
    $jdk21 = Get-ChildItem (Join-Path $env:USERPROFILE ".jdks") -Directory -Filter "jdk-21*" -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jdk21) { $env:JAVA_HOME = $jdk21.FullName }
}
if (-not $env:ANDROID_HOME) {
    $defaultSdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
    if (Test-Path $defaultSdk) { $env:ANDROID_HOME = $defaultSdk }
}
$env:PATH = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:PATH"

Push-Location $PSScriptRoot
try {
    $task = if ($Release) { "assembleRelease" } else { "assembleDebug" }
    Write-Host "Building native Kotlin Android app ($task)..." -ForegroundColor Cyan
    & .\gradlew.bat $task
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }

    $apk = if ($Release) {
        Join-Path $PSScriptRoot "app\build\outputs\apk\release\app-release-unsigned.apk"
    } else {
        Join-Path $PSScriptRoot "app\build\outputs\apk\debug\app-debug.apk"
    }
    Write-Host "APK built: $apk" -ForegroundColor Green

    if ($Install -or $Launch) {
        if (-not $Serial) {
            $firstDev = (& adb devices | Select-String "\tdevice$" | Select-Object -First 1)
            if ($firstDev) { $Serial = ($firstDev.ToString() -split "\s+")[0] }
        }
        $adbArgs = if ($Serial) { @("-s", $Serial) } else { @() }
        Write-Host "Installing APK via ADB ($Serial)..." -ForegroundColor Cyan
        & adb @adbArgs install -r $apk
        if ($LASTEXITCODE -ne 0) { throw "adb install failed" }
        if ($Launch) {
            Write-Host "Launching SpotDL..." -ForegroundColor Cyan
            & adb @adbArgs shell am start -n "com.spotdl.android/.MainActivity"
        }
    }
} finally {
    Pop-Location
}
