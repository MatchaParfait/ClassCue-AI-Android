param([switch]$Create)
. "$PSScriptRoot\environment.ps1"
$secretDirectory = Join-Path $env:CLASSCUE_TOOL_ROOT 'secrets'
$credentialPath = Join-Path $secretDirectory 'classcue-signing.xml'
$keyPath = Join-Path $secretDirectory 'classcue-release.p12'
if ($Create -and -not (Test-Path -LiteralPath $credentialPath)) {
    if (Test-Path -LiteralPath $keyPath) { throw 'Existing signing key found. Restore its credentials; do not replace it.' }
    New-Item -ItemType Directory -Force -Path $secretDirectory | Out-Null
    $password = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(36))
    $credential = [PSCredential]::new('classcue', (ConvertTo-SecureString $password -AsPlainText -Force))
    $env:CLASSCUE_STORE_PASSWORD = $password
    & "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore $keyPath -storetype PKCS12 -alias classcue -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=ClassCue AI Android, O=ClassCue AI' -storepass:env CLASSCUE_STORE_PASSWORD -keypass:env CLASSCUE_STORE_PASSWORD
    if ($LASTEXITCODE -ne 0) { throw 'Signing key creation failed' }
    $credential | Export-Clixml -LiteralPath $credentialPath
}
if (-not (Test-Path -LiteralPath $credentialPath) -or -not (Test-Path -LiteralPath $keyPath)) {
    throw 'Release signing is not configured. Run scripts/signing.ps1 -Create once.'
}
$credential = Import-Clixml -LiteralPath $credentialPath
$env:CLASSCUE_KEYSTORE = $keyPath
$env:CLASSCUE_STORE_PASSWORD = $credential.GetNetworkCredential().Password
$env:CLASSCUE_KEY_PASSWORD = $env:CLASSCUE_STORE_PASSWORD
Write-Output "Release signing loaded from $secretDirectory (outside the repository)."
