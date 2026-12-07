param(
    [switch]$Build,
    [switch]$PushOnly,
    [switch]$NoServe,
    [string]$ConnectIP = "",
    [int]$Port = 8765,
    [string]$Notes = "Updated GX Player build"
)

$ErrorActionPreference = "Stop"
$AppDir = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$WorkspaceRoot = (Resolve-Path (Join-Path $AppDir "..")).Path
$DistDir = Join-Path $AppDir "dist"
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

$PlayxDistApk = Join-Path $DistDir "GX-Player.apk"
$PlayxRootApk = Join-Path $WorkspaceRoot "GX-Player.apk"

if ($Build -or (-not (Test-Path $PlayxDistApk))) {
    if (-not $env:JAVA_HOME) {
        $jdk = "C:\Program Files\Microsoft\jdk-21.0.13.21-hotspot"
        if (Test-Path $jdk) { $env:JAVA_HOME = $jdk }
    }
    Write-Host "Building signed GX Player APK..." -ForegroundColor Cyan
    Push-Location $AppDir
    try {
        & .\gradlew.bat assembleRelease
        if ($LASTEXITCODE -ne 0) { throw "Gradle assembleRelease failed." }
    } finally {
        Pop-Location
    }

    $releaseApk = Join-Path $AppDir "app\build\outputs\apk\release\app-release.apk"
    if (-not (Test-Path $releaseApk)) {
        throw "Expected signed release APK at $releaseApk"
    }
    Copy-Item $releaseApk $PlayxDistApk -Force
    Copy-Item $releaseApk $PlayxRootApk -Force

    $gradleFile = Get-Content (Join-Path $AppDir "app\build.gradle.kts") -Raw
    $verCode = if ($gradleFile -match 'versionCode\s*=\s*(\d+)') { [int]$Matches[1] } else { 1 }
    $verName = if ($gradleFile -match 'versionName\s*=\s*"([^"]+)"') { $Matches[1] } else { "1.0.0" }
    $hash = (Get-FileHash $PlayxDistApk -Algorithm SHA256).Hash.ToLower()
    $size = (Get-Item $PlayxDistApk).Length

    $manifest = @{
        app = "GX Player"
        packageId = "com.playx.player"
        versionCode = $verCode
        versionName = $verName
        sizeBytes = $size
        sha256 = $hash
        apkUrl = "/GX-Player.apk"
        builtAt = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ss")
        notes = $Notes
    } | ConvertTo-Json -Depth 3
    $manifest | Set-Content -Path (Join-Path $DistDir "version.json") -Encoding UTF8
    Write-Host "Created $PlayxDistApk ($([math]::Round($size / 1MB, 2)) MB)" -ForegroundColor Green
    Write-Host "Copied  $PlayxRootApk" -ForegroundColor Green
}

if ($ConnectIP) {
    Write-Host "Connecting Wireless ADB to $ConnectIP..." -ForegroundColor Cyan
    & adb connect $ConnectIP
}

$adbLines = (& adb devices) | Select-String "\tdevice$"
foreach ($line in $adbLines) {
    $serial = ($line.Line -split "\s+")[0]
    Write-Host "Configuring USB reverse & pushing GX Player APK to $serial..." -ForegroundColor Cyan
    & adb -s $serial reverse "tcp:$Port" "tcp:$Port" | Out-Null
    & adb -s $serial install -r $PlayxDistApk
}

if ($PushOnly -or $NoServe) {
    exit 0
}

python (Join-Path $PSScriptRoot "bridge_server.py") --apk $PlayxDistApk --port $Port
