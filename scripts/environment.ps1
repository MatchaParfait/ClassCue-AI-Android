$ErrorActionPreference = 'Stop'
$env:CLASSCUE_TOOL_ROOT = 'D:\AndroidDev'
$env:JAVA_HOME = Join-Path $env:CLASSCUE_TOOL_ROOT 'jdk'
$env:ANDROID_HOME = Join-Path $env:CLASSCUE_TOOL_ROOT 'sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = Join-Path $env:CLASSCUE_TOOL_ROOT 'gradle'
$env:ANDROID_USER_HOME = Join-Path $env:CLASSCUE_TOOL_ROOT 'android-user'
$env:ANDROID_AVD_HOME = Join-Path $env:CLASSCUE_TOOL_ROOT 'avd'
Remove-Item Env:ANDROID_SDK_HOME -ErrorAction SilentlyContinue
$env:npm_config_cache = Join-Path $env:CLASSCUE_TOOL_ROOT 'npm-cache'
$nodeDirectory = Join-Path $env:CLASSCUE_TOOL_ROOT 'node'
$env:Path = "$nodeDirectory;$env:JAVA_HOME\bin;$env:ANDROID_HOME\cmdline-tools\latest\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
