param(
    [string]$Avd = 'Pixel_9a',
    [ValidateRange(320,2160)][int]$Height = 960,
    [switch]$StopEmulator,
    [switch]$Server
)
$ErrorActionPreference = 'Stop'
$sdk = $env:ANDROID_HOME
if (!$sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (!$sdk) { $sdk = "$env:LOCALAPPDATA\Android\Sdk" }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$emulator = Join-Path $sdk 'emulator\emulator.exe'
$jbr = "$env:ProgramFiles\Android\Android Studio\jbr"
if (Test-Path "$jbr\bin\java.exe") { $env:JAVA_HOME = $jbr }

function Get-MeroViewer {
    $tools = Join-Path $env:LOCALAPPDATA 'Mero\tools'
    $viewer = Join-Path $tools 'scrcpy-win64-v5.2\scrcpy.exe'
    if (!(Test-Path -LiteralPath $viewer)) {
        Write-Host 'Downloading scrcpy 5.2 for the compact phone window...'
        $ProgressPreference = 'SilentlyContinue'
        New-Item -ItemType Directory -Force -Path $tools | Out-Null
        $zip = Join-Path $tools 'scrcpy-5.2.zip'
        Invoke-WebRequest -UseBasicParsing -Uri 'https://github.com/Genymobile/scrcpy/releases/download/v5.2/scrcpy-win64-v5.2.zip' -OutFile $zip
        if ((Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash -ne 'f5f70ed1f7fa09577f1b6d79743623bfd52f325c5e4d3c37eec6771d8234e0fa') {
            throw 'Invalid scrcpy archive checksum.'
        }
        Expand-Archive -LiteralPath $zip -DestinationPath $tools -Force
    }
    return $viewer
}

function Show-MeroPhone([string]$serial) {
    $title = "Mero-$serial"
    $existing = Get-Process -Name scrcpy -ErrorAction SilentlyContinue |
        Where-Object { $_.MainWindowTitle -eq $title }
    if ($existing) {
        (New-Object -ComObject WScript.Shell).AppActivate($title) | Out-Null
        return
    }
    # scrcpy uses physical pixels, while Windows PowerShell normally sees scaled dimensions.
    if (!('MeroDisplay' -as [type])) {
        Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class MeroDisplay {
    [DllImport("user32.dll")] public static extern IntPtr SetThreadDpiAwarenessContext(IntPtr context);
}
'@
    }
    $previous = [MeroDisplay]::SetThreadDpiAwarenessContext([IntPtr](-4))
    try {
        Add-Type -AssemblyName System.Windows.Forms
        $area = [Windows.Forms.Screen]::PrimaryScreen.WorkingArea
        $h = [Math]::Min($Height, [int]($area.Height * 0.82))
    } finally {
        [void][MeroDisplay]::SetThreadDpiAwarenessContext($previous)
    }
    $env:ADB = $adb
    $options = @("--serial=$serial", "--window-title=$title", "--window-height=$h",
        '--max-size=1440', '--max-fps=60', '--no-audio', '--mouse=sdk', '--stay-awake')
    $viewerLog = Join-Path $env:LOCALAPPDATA "Mero\$title.log"
    $phone = Start-Process -FilePath $viewer -ArgumentList $options -PassThru -WindowStyle Hidden -RedirectStandardError $viewerLog
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Milliseconds 250
        $phone.Refresh()
        if ($phone.HasExited) { throw "Phone window failed. Check $viewerLog" }
        if ($phone.MainWindowHandle -ne 0) { return }
    }
    throw "Phone window timed out. Check $viewerLog"
}

function Test-MeroBackend {
    try {
        $health = Invoke-RestMethod 'http://127.0.0.1:8080/health' -TimeoutSec 3
    } catch { return $false }
    if ($health.service -ne 'mero-backend') { throw 'Another service is using port 8080.' }
    return ($health.status -eq 'ok' -and $health.database -eq 'ok')
}

function Read-MeroAdb([string]$serial, [string]$command, [switch]$AllowTimeout) {
    # A stalled guest can leave both "emu avd name" and getprop blocked.
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $adb
    $info.Arguments = "-s $serial $command"
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $client = [Diagnostics.Process]::Start($info)
    try {
        if (!$client.WaitForExit(5000)) {
            $client.Kill()
            if ($AllowTimeout) { return }
            throw "$serial stopped responding to ADB. Restart the emulator and try again."
        }
        if (!$client.ExitCode) { $client.StandardOutput.ReadLine() }
    } finally { $client.Dispose() }
}

function Get-MeroAndroidState([string]$serial) {
    # sys.boot_completed stays set even if Android's system_server crashes.
    if (!$serial -or (Read-MeroAdb $serial 'shell getprop sys.boot_completed' -AllowTimeout) -ne '1') { return 'Starting' }
    $package = Read-MeroAdb $serial 'shell service check package' -AllowTimeout
    $activity = Read-MeroAdb $serial 'shell service check activity' -AllowTimeout
    if ($package -eq 'Service package: not found' -and $activity -eq 'Service activity: not found') {
        return 'ServicesMissing'
    }
    if ($package -eq 'Service package: found' -and $activity -eq 'Service activity: found' -and
        (Read-MeroAdb $serial 'shell cmd package path android' -AllowTimeout) -like 'package:*') { return 'Ready' }
    return 'Starting'
}

function Find-MeroDevice {
    foreach ($line in (& $adb devices)) {
        if ($line -match '^(emulator-\d+)\s+device\b') {
            $id = $Matches[1]
            if ((Read-MeroAdb $id 'emu avd name') -eq $Avd) { return $id }
        }
    }
}

if (!(Test-Path $adb) -or !(Test-Path $emulator)) { throw "Android SDK not found: $sdk" }
if ($Avd -notin (& $emulator -list-avds)) { throw "AVD not found: $Avd" }
if ($StopEmulator) {
    $device = Find-MeroDevice
    if ($device) { & $adb -s $device emu kill }
    return
}
$viewer = Get-MeroViewer
$backend = Join-Path $PSScriptRoot 'backend'
if (!$Server -and !(Test-MeroBackend)) {
    Write-Host 'Starting Mero backend...'
    $log = Join-Path $backend 'build\launcher'
    New-Item -ItemType Directory -Force -Path $log | Out-Null
    $env:PORT = '8080'
    $backendProcess = Start-Process -FilePath $env:ComSpec -ArgumentList '/d /c gradlew.bat run --console=plain' `
        -WorkingDirectory $backend -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput "$log\server.log" -RedirectStandardError "$log\error.log"
}
function Start-MeroEmulator {
    Write-Host "Starting $Avd..."
    Start-Process -FilePath $emulator -ArgumentList '-avd', $Avd, '-qt-hide-window', '-no-snapshot', '-no-boot-anim', '-gpu', 'host', '-feature', '-Vulkan' -WindowStyle Hidden -PassThru
}
if (!(Find-MeroDevice)) { $androidProcess = Start-MeroEmulator }

Push-Location (Join-Path $PSScriptRoot 'android')
try {
    $api = if ($Server) { 'https://mero.171-22-238-106.sslip.io/api/v1' } else { 'http://10.0.2.2:8080/api/v1' }
    Write-Host "Mero API: $api"
    & .\gradlew.bat assembleDebug "-PAPI_BASE_URL=$api" -q
    if ($LASTEXITCODE) { throw 'Android build failed.' }
    $deadline = (Get-Date).AddMinutes(4)
    $missingSince = $null
    $installAttempts = 0
    $restarted = $false
    Write-Host 'Waiting for Android package and activity services...'
    do {
        $ready = $Server -or (Test-MeroBackend)
        if (!$ready -and $backendProcess -and $backendProcess.HasExited) { throw "Backend stopped. Check $log" }
        $device = Find-MeroDevice
        if (!$device -and $androidProcess -and $androidProcess.HasExited) { throw "Emulator stopped: $Avd" }
        if ((Get-Date) -gt $deadline) { throw "Startup timed out. Backend ready: $ready. Check Android services on $Avd." }
        $state = Get-MeroAndroidState $device
        if ($state -ne 'ServicesMissing') { $missingSince = $null }
        if ($state -eq 'ServicesMissing' -and !$restarted) {
            if (!$missingSince) { $missingSince = Get-Date }
            if ((Get-Date) -ge $missingSince.AddSeconds(30)) {
                Write-Host "Android system services stopped. Restarting $Avd once..."
                & $adb -s $device emu kill
                if ($LASTEXITCODE) { throw "Could not stop $Avd." }
                Start-Sleep -Seconds 5
                $androidProcess = Start-MeroEmulator
                $restarted = $true
                $deadline = (Get-Date).AddMinutes(4)
            }
        } elseif ($ready -and $state -eq 'Ready') {
            $installAttempts++
            & $adb -s $device install -r 'app\build\outputs\apk\debug\app-debug.apk'
            if (!$LASTEXITCODE) { break }
            if ($installAttempts -ge 3 -or (Get-MeroAndroidState $device) -eq 'Ready') { throw 'APK installation failed.' }
            Write-Host 'Android services disconnected during installation. Waiting to retry...'
        }
        Start-Sleep -Seconds 2
    } while ($true)
    Write-Host "$Avd ($device) ready."
    & $adb -s $device shell input keyevent KEYCODE_WAKEUP
    & $adb -s $device shell wm dismiss-keyguard
    & $adb -s $device shell am start -S --display 0 -n app.mero/.MainActivity
    if ($LASTEXITCODE) { throw 'Mero launch failed.' }
    Show-MeroPhone $device
    Write-Host 'Close the phone window to disconnect. Run Start-Mero.cmd -StopEmulator to shut down Android.'
} finally {
    Pop-Location
}
