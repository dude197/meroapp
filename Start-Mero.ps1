param([string]$Avd = 'Pixel_9a')
$ErrorActionPreference = 'Stop'
$sdk = $env:ANDROID_HOME
if (!$sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (!$sdk) { $sdk = "$env:LOCALAPPDATA\Android\Sdk" }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$emulator = Join-Path $sdk 'emulator\emulator.exe'
$jbr = "$env:ProgramFiles\Android\Android Studio\jbr"
if (Test-Path "$jbr\bin\java.exe") { $env:JAVA_HOME = $jbr }

function Test-MeroBackend {
    try {
        $health = Invoke-RestMethod 'http://127.0.0.1:8080/health' -TimeoutSec 3
    } catch { return $false }
    if ($health.service -ne 'mero-backend') { throw 'Another service is using port 8080.' }
    return ($health.status -eq 'ok' -and $health.database -eq 'ok')
}

function Find-MeroDevice {
    foreach ($line in (& $adb devices)) {
        if ($line -match '^(emulator-\d+)\s+device\b') {
            $id = $Matches[1]
            if ((& $adb -s $id emu avd name | Select-Object -First 1) -eq $Avd) { return $id }
        }
    }
}

if (!(Test-Path $adb) -or !(Test-Path $emulator)) { throw "Android SDK not found: $sdk" }
if ($Avd -notin (& $emulator -list-avds)) { throw "AVD not found: $Avd" }
$backend = Join-Path $PSScriptRoot 'backend'
if (!(Test-MeroBackend)) {
    Write-Host 'Starting Mero backend...'
    $log = Join-Path $backend 'build\launcher'
    New-Item -ItemType Directory -Force -Path $log | Out-Null
    $env:PORT = '8080'
    $server = Start-Process -FilePath $env:ComSpec -ArgumentList '/d /c gradlew.bat run --console=plain' `
        -WorkingDirectory $backend -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$log\server.log" -RedirectStandardError "$log\error.log"
}
if (!(Find-MeroDevice)) {
    Write-Host "Starting $Avd..."
    Start-Process -FilePath $emulator -ArgumentList '-avd', $Avd
}

Push-Location (Join-Path $PSScriptRoot 'android')
try {
    & .\gradlew.bat assembleDebug '-PAPI_BASE_URL=http://10.0.2.2:8080/api/v1' -q
    if ($LASTEXITCODE) { throw 'Android build failed.' }
    $deadline = (Get-Date).AddMinutes(4)
    do {
        $ready = Test-MeroBackend
        if (!$ready -and $server -and $server.HasExited) { throw "Backend stopped. Check $log" }
        $device = Find-MeroDevice
        if ($ready -and $device -and ((& $adb -s $device shell getprop sys.boot_completed) -eq '1')) { break }
        if ((Get-Date) -gt $deadline) { throw "Startup timed out. Backend ready: $ready. Device: $device" }
        Start-Sleep -Seconds 2
    } while ($true)
    Write-Host "Mero backend and $Avd ($device) ready."
    & $adb -s $device install -r 'app\build\outputs\apk\debug\app-debug.apk'
    if ($LASTEXITCODE) { throw 'APK installation failed.' }
    & $adb -s $device shell am start -W -n app.mero/.MainActivity
    if ($LASTEXITCODE) { throw 'Mero launch failed.' }
} finally {
    Pop-Location
}
