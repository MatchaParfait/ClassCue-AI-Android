. "$PSScriptRoot\environment.ps1"

$root = $env:CLASSCUE_TOOL_ROOT
New-Item -ItemType Directory -Force -Path $root, "$root\downloads", $env:ANDROID_HOME | Out-Null
if (-not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $asset = @(Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/21/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse')[0]
    $archive = "$root\downloads\jdk21.zip"
    Invoke-WebRequest $asset.binary.package.link -OutFile $archive
    if ((Get-FileHash $archive -Algorithm SHA256).Hash.ToLowerInvariant() -ne $asset.binary.package.checksum) {
        throw 'JDK checksum mismatch'
    }
    Expand-Archive -LiteralPath $archive -DestinationPath "$root\jdk-extract" -Force
    $source = Get-ChildItem "$root\jdk-extract" -Directory | Select-Object -First 1
    Move-Item -LiteralPath $source.FullName -Destination $env:JAVA_HOME
}
if (-not (Test-Path "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat")) {
    [xml]$repository = (Invoke-WebRequest 'https://dl.google.com/android/repository/repository2-1.xml').Content
    $package = $repository.SelectSingleNode("//*[local-name()='remotePackage' and @path='cmdline-tools;latest']")
    $archiveNode = $package.SelectSingleNode(".//*[local-name()='archive'][*[local-name()='host-os']='windows']/*[local-name()='complete']")
    $url = $archiveNode.SelectSingleNode("*[local-name()='url']").InnerText
    $checksumNode = $archiveNode.SelectSingleNode("*[local-name()='checksum']")
    $archive = "$root\downloads\commandline-tools.zip"
    Invoke-WebRequest "https://dl.google.com/android/repository/$url" -OutFile $archive
    $algorithm = if ($checksumNode.GetAttribute('type') -eq 'sha256') { 'SHA256' } else { 'SHA1' }
    if ((Get-FileHash $archive -Algorithm $algorithm).Hash.ToLowerInvariant() -ne $checksumNode.InnerText.Trim()) {
        throw 'Android tools checksum mismatch'
    }
    Expand-Archive -LiteralPath $archive -DestinationPath "$root\tools-extract" -Force
    New-Item -ItemType Directory -Force -Path "$env:ANDROID_HOME\cmdline-tools" | Out-Null
    Move-Item -LiteralPath "$root\tools-extract\cmdline-tools" -Destination "$env:ANDROID_HOME\cmdline-tools\latest"
}
if (-not (Test-Path "$root\node\node.exe")) {
    $index = Invoke-RestMethod 'https://nodejs.org/dist/index.json'
    $version = ($index | Where-Object { $_.version -match '^v24\.' } | Select-Object -First 1).version
    $file = "node-$version-win-x64.zip"
    Invoke-WebRequest "https://nodejs.org/dist/$version/$file" -OutFile "$root\downloads\$file"
    $sums = (Invoke-WebRequest "https://nodejs.org/dist/$version/SHASUMS256.txt").Content
    $expected = (($sums -split "`n" | Where-Object { $_ -match "  $([regex]::Escape($file))$" }) -split ' ')[0]
    if ((Get-FileHash "$root\downloads\$file" -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) {
        throw 'Node checksum mismatch'
    }
    Expand-Archive "$root\downloads\$file" -DestinationPath "$root\node-extract" -Force
    Move-Item -LiteralPath "$root\node-extract\node-$version-win-x64" -Destination "$root\node"
}
& "$env:JAVA_HOME\bin\java.exe" -version
& "$root\node\node.exe" --version
Write-Output 'Tool archives installed. Review/accept Android SDK licenses with sdkmanager before installing SDK packages.'
