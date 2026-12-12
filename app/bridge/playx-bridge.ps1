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

    $apkDir = Join-Path $AppDir "app\build\outputs\apk\release"
    $universalApk = Join-Path $apkDir "app-universal-release.apk"
    if (-not (Test-Path $universalApk)) {
        $universalApk = Join-Path $apkDir "app-release.apk"
    }
    if (-not (Test-Path $universalApk)) {
        throw "Expected signed release APK in $apkDir"
    }
    Copy-Item $universalApk $PlayxDistApk -Force
    Copy-Item $universalApk $PlayxRootApk -Force

    $abiEntries = @{}
    foreach ($abi in @("arm64-v8a", "armeabi-v7a", "x86_64")) {
        $abiSrc = Join-Path $apkDir "app-$abi-release.apk"
        if (Test-Path $abiSrc) {
            $abiDst = Join-Path $DistDir "GX-Player-$abi.apk"
            Copy-Item $abiSrc $abiDst -Force
            $abiEntries[$abi] = @{
                sizeBytes = (Get-Item $abiDst).Length
                sha256 = (Get-FileHash $abiDst -Algorithm SHA256).Hash.ToLower()
                apkUrl = "/GX-Player-$abi.apk"
            }
        }
    }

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
        apkAbis = $abiEntries
        builtAt = (Get-Date).ToString("yyyy-MM-ddTHH:mm:ss")
        notes = $Notes
    } | ConvertTo-Json -Depth 4
    $manifest | Set-Content -Path (Join-Path $DistDir "version.json") -Encoding UTF8
    Write-Host "Created $PlayxDistApk ($([math]::Round($size / 1MB, 2)) MB universal)" -ForegroundColor Green
    foreach ($abi in $abiEntries.Keys) {
        Write-Host "Created GX-Player-$abi.apk ($([math]::Round($abiEntries[$abi].sizeBytes / 1MB, 2)) MB)" -ForegroundColor Green
    }
    Write-Host "Copied  $PlayxRootApk" -ForegroundColor Green
}

if ($ConnectIP) {
    Write-Host "Connecting Wireless ADB to $ConnectIP..." -ForegroundColor Cyan
    & adb connect $ConnectIP
}

$adbLines = (& adb devices) | Select-String "\tdevice$"
foreach ($line in $adbLines) {
    $serial = ($line.Line -split "\s+")[0]
    $devAbi = ((& adb -s $serial shell getprop ro.product.cpu.abi) 2>$null | Out-String).Trim()
    $abiApk = if ($devAbi) { Join-Path $DistDir "GX-Player-$devAbi.apk" } else { "" }
    $targetApk = if ($abiApk -and (Test-Path $abiApk)) { $abiApk } else { $PlayxDistApk }
    Write-Host "Configuring USB reverse & pushing $(Split-Path -Leaf $targetApk) to $serial..." -ForegroundColor Cyan
    & adb -s $serial reverse "tcp:$Port" "tcp:$Port" | Out-Null
    & adb -s $serial install -r $targetApk
}

if ($PushOnly -or $NoServe) {
    exit 0
}

python (Join-Path $PSScriptRoot "bridge_server.py") --apk $PlayxDistApk --port $Port
