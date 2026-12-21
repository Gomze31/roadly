param([Parameter(Mandatory)][string]$Apk,[Parameter(Mandatory)][string]$Serial)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
if ($Serial -notmatch '^emulator-\d+$'){throw 'Émulateur requis'}
$adb="$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
& $adb -s $Serial install -r $Apk
1..6 | ForEach-Object {
 & $adb -s $Serial shell am start -S -W -n fr.roadly.debug/fr.roadly.app.MainActivity | Select-String 'Status|TotalTime'
 Start-Sleep 2
 & $adb -s $Serial shell dumpsys meminfo fr.roadly.debug | Select-String 'TOTAL PSS'
}
