param([switch]$Release, [switch]$Build, [string]$Serial)
. "$PSScriptRoot\environment.ps1"
$root = Split-Path $PSScriptRoot -Parent
if ($Build) { & "$PSScriptRoot\build.ps1" -Release:$Release }
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
if (-not $Serial) {
    $devices = @(& $adb devices | Select-String '^(\S+)\s+device$' | ForEach-Object { $_.Matches[0].Groups[1].Value })
    if ($devices.Count -ne 1) { throw 'Specify -Serial when no device or more than one device is connected.' }
    $Serial = $devices[0]
}
$kind = if ($Release) { 'release' } else { 'debug' }
$appId = 'io.github.matchaparfait.classcue.android' + $(if ($Release) { '' } else { '.debug' })
$apk = Join-Path $root "android\app\build\outputs\apk\$kind\app-$kind.apk"
if (-not (Test-Path -LiteralPath $apk)) { throw 'APK not found. Run with -Build first.' }
& $adb -s $Serial shell am force-stop $appId
& $adb -s $Serial install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'APK installation failed. Existing data was not cleared.' }
$installedPath = ((& $adb -s $Serial shell pm path $appId) | Select-Object -First 1).Trim().Replace('package:', '')
$installedHash = ((& $adb -s $Serial shell sha256sum $installedPath) -split '\s+')[0]
$builtHash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
if ($installedHash -ne $builtHash) { throw 'Installed APK does not match the local build.' }
Write-Output "Verified installed APK SHA-256: $installedHash"
& $adb -s $Serial shell am start -n "$appId/io.github.matchaparfait.classcue.android.MainActivity"
if ($LASTEXITCODE -ne 0) { throw 'Installed APK could not start.' }
