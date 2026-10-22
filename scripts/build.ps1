param([switch]$Release, [switch]$SkipWeb, [switch]$Tests)
. "$PSScriptRoot\environment.ps1"
if ($Release -and -not $env:CLASSCUE_KEYSTORE) { . "$PSScriptRoot\signing.ps1" }
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
    if (-not $SkipWeb) {
        & "$env:CLASSCUE_TOOL_ROOT\node\npm.cmd" run build
        if ($LASTEXITCODE -ne 0) { throw 'Web build failed' }
    }
    & "$env:CLASSCUE_TOOL_ROOT\node\node.exe" node_modules/@capacitor/cli/bin/capacitor sync android
    if ($LASTEXITCODE -ne 0) { throw 'Capacitor sync failed' }
    Push-Location android
    try {
        $task = if ($Release) { 'assembleRelease' } else { 'assembleDebug' }
        $tasks = @($task)
        if ($Tests) { $tasks += 'testDebugUnitTest' }
        & .\gradlew.bat @tasks --console=plain --max-workers=4
        if ($LASTEXITCODE -ne 0) { throw 'Android build failed' }
    } finally { Pop-Location }
} finally { Pop-Location }
