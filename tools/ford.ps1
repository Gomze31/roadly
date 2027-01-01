[CmdletBinding()]
param([string]$Serial, [switch]$Map, [switch]$CheckOnly)
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA/Android/Sdk" }
$auto = "$sdk/extras/google/auto"
$adb = "$sdk/platform-tools/adb.exe"
$dhu = "$auto/desktop-head-unit.exe"
$config = @('-c', "$PSScriptRoot/ford.ini")
if ($Map) { $config += @('-c', "$auto/config/cluster.ini") }
foreach ($path in @($adb,$dhu) + ($config | Where-Object { $_ -ne '-c' })) {
    if (!(Test-Path -LiteralPath $path)) { throw "Fichier absent $path" }
}
if ($CheckOnly) { Write-Output "DHU et configuration disponibles"; return }
if (!$Serial) { throw 'Spécifier le téléphone de test avec -Serial.' }
$port = & $adb -s $Serial forward --no-rebind tcp:0 tcp:5277
if ($LASTEXITCODE -ne 0 -or $port -notmatch '^\d+$') { throw 'Échec de la redirection ADB' }
try {
    & $dhu --adb="127.0.0.1:$port" @config
} finally {
    & $adb -s $Serial forward --remove "tcp:$port"
}
