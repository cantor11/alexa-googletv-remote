<#
.SYNOPSIS
    Instala y configura Control TV Alexa en un televisor Google TV / Android TV via ADB.
.DESCRIPTION
    Conecta al televisor por Wi-Fi (ADB), instala app-debug.apk evitando la restriccion de
    "Ajustes restringidos" de Android 12-14, concede permisos de notificaciones, superposicion
    (Background Activity Launch), exclusion de bateria y opcionalmente habilita el
    TvControlAccessibilityService automaticamente.
.EXAMPLE
    # ADB TCP clasico (puerto 5555)
    .\tools\install_tv.ps1 -TvIp 192.168.1.50
.EXAMPLE
    # Android 11-14 Depuracion inalambrica (tras ejecutar: adb pair 192.168.1.50:<PUERTO_EMPAREJAMIENTO>)
    .\tools\install_tv.ps1 -TvIp 192.168.1.50 -Port 37123
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $false)]
    [string]$TvIp,

    [Parameter(Mandatory = $false)]
    [int]$Port = 5555,

    [Parameter(Mandatory = $false)]
    [string]$ApkPath = "android-tv-app\app\build\outputs\apk\debug\app-debug.apk",

    [Parameter(Mandatory = $false)]
    [switch]$SkipEnableAccessibility
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$PackageName = "com.panasonictv.remote"
$AccessibilityComponent = "$PackageName/$PackageName.service.TvControlAccessibilityService"
$MainActivityComponent = "$PackageName/.ui.MainActivity"

function Invoke-Adb {
    param([string[]]$Arguments)
    Write-Host "[ADB] adb $($Arguments -join ' ')" -ForegroundColor Cyan
    & adb @Arguments | Out-Host
    return $LASTEXITCODE
}

if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    Write-Error "No se encontro 'adb' en el PATH. Instala Android Platform-Tools o agrega platform-tools al PATH."
    exit 1
}

if (-not (Test-Path $ApkPath)) {
    Write-Error "No existe el APK en '$ApkPath'. Compila primero con: cd android-tv-app; .\gradlew.bat assembleDebug"
    exit 1
}

if ([string]::IsNullOrWhiteSpace($TvIp)) {
    $TvIp = Read-Host "Ingresa la IP local del televisor Panasonic (ej. 192.168.1.50)"
}

$target = "${TvIp}:${Port}"

Write-Host "1/6 Conectando con el televisor en $target ..." -ForegroundColor Yellow
Write-Host "    Acepta el dialogo 'Permitir depuracion por USB/red' en la pantalla del TV si aparece." -ForegroundColor Gray
$rc = Invoke-Adb @("connect", $target)
if ($rc -ne 0) {
    Write-Error "No se pudo conectar a $target. Verifica que Depuracion USB/Red este activa en el televisor."
    exit $rc
}

Write-Host "2/6 Instalando APK ($ApkPath)..." -ForegroundColor Yellow
$rc = Invoke-Adb @("-s", $target, "install", "-r", "-g", $ApkPath)
if ($rc -ne 0) {
    Write-Host "Reintentando instalacion sin -g..." -ForegroundColor DarkYellow
    $rc = Invoke-Adb @("-s", $target, "install", "-r", $ApkPath)
    if ($rc -ne 0) {
        Write-Error "Fallo la instalacion del APK."
        exit $rc
    }
}

Write-Host "3/6 Desbloqueando ajustes restringidos y permisos Android 12-14..." -ForegroundColor Yellow
Invoke-Adb @("-s", $target, "shell", "appops", "set", $PackageName, "ACCESS_RESTRICTED_SETTINGS", "allow") | Out-Null
Invoke-Adb @("-s", $target, "shell", "appops", "set", $PackageName, "SYSTEM_ALERT_WINDOW", "allow") | Out-Null
Invoke-Adb @("-s", $target, "shell", "pm", "grant", $PackageName, "android.permission.POST_NOTIFICATIONS") | Out-Null

Write-Host "4/6 Agregando app a la lista blanca de bateria (Doze)..." -ForegroundColor Yellow
Invoke-Adb @("-s", $target, "shell", "dumpsys", "deviceidle", "whitelist", "+$PackageName") | Out-Null

if (-not $SkipEnableAccessibility) {
    Write-Host "5/6 Activando TvControlAccessibilityService de forma segura (preservando servicios existentes)..." -ForegroundColor Yellow
    $currentRaw = (& adb -s $target shell settings get secure enabled_accessibility_services 2>$null) -join ""
    $currentClean = $currentRaw.Trim()
    if ($currentClean -eq "null" -or [string]::IsNullOrWhiteSpace($currentClean)) {
        $newValue = $AccessibilityComponent
    }
    elseif ($currentClean -like "*$AccessibilityComponent*") {
        $newValue = $currentClean
    }
    else {
        $newValue = "${currentClean}:${AccessibilityComponent}"
    }
    Invoke-Adb @("-s", $target, "shell", "settings", "put", "secure", "enabled_accessibility_services", $newValue) | Out-Null
    Invoke-Adb @("-s", $target, "shell", "settings", "put", "secure", "accessibility_enabled", "1") | Out-Null
}
else {
    Write-Host "5/6 Omitiendo activacion automatica de Accesibilidad (-SkipEnableAccessibility)." -ForegroundColor Gray
}

Write-Host "6/6 Abriendo Control TV Alexa en el televisor..." -ForegroundColor Yellow
Invoke-Adb @("-s", $target, "shell", "am", "start", "-n", $MainActivityComponent) | Out-Null

Write-Host "Instalacion y configuracion finalizadas. Revisa la pantalla del Panasonic para confirmar estado MQTT: Conectado." -ForegroundColor Green
