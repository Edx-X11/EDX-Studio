# Builds the Windows release assets into dist\:
#   EDX-Studio-<version>-windows-x64.exe           one-click installer (per-user, no admin)
#   EDX-Studio-<version>-windows-x64.msi           the same as an MSI for managed installs
#   EDX-Studio-<version>-windows-x64-portable.zip  unzip anywhere and run EDX-Studio.exe
# All three bundle their own Java runtime. Requires the WiX Toolset 3 on PATH (GitHub's
# Windows runners have it).
param(
    [string]$Version = "",
    [string]$OutDir = "dist"
)
$ErrorActionPreference = "Stop"
Set-Location (Resolve-Path "$PSScriptRoot\..\..")
if (-not $Version) {
    $Version = (Select-String -Path gradle.properties -Pattern '^releaseVersion=(.+)$').Matches[0].Groups[1].Value
}
$Arch = if ($env:PROCESSOR_ARCHITECTURE -eq "ARM64") { "arm64" } else { "x64" }
# MSI/EXE versions must be numeric; the file names keep the full version.
$PackageVersion = ($Version -split '-')[0]
$Work = "build\jpackage-windows"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
if (Test-Path $Work) { Remove-Item -Recurse -Force $Work }

& .\gradlew.bat --no-daemon installDist :app:generateStudioIcons :app:jlinkRuntime "-PreleaseVersion=$Version"
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
# jpackage input: the jars plus the licence texts, which then ship inside the app.
New-Item -ItemType Directory -Force -Path "$Work\input" | Out-Null
Copy-Item app\build\install\edx-studio\lib\*.jar, LICENSE, THIRD-PARTY-NOTICES.md "$Work\input\"

$common = @(
    "--name", "EDX-Studio",
    "--app-version", $PackageVersion,
    "--vendor", "RBIndustries (E_DX)",
    "--description", "Java 21 workstation for RBIScript, voxel worlds and RBI projects",
    "--copyright", "Copyright (c) Maddie/Matta (E_DX). MIT licence.",
    "--input", "$Work\input",
    "--main-jar", "app-$Version.jar",
    "--main-class", "xyz.etworks.studio.app.StudioApp",
    "--runtime-image", "app\build\jlink-runtime",
    "--icon", "app\build\generated\icons\edx-studio.ico",
    "--java-options", "-Xmx4G"
)
$installer = @(
    "--win-per-user-install",
    "--win-menu", "--win-menu-group", "EDX-Studio",
    "--win-shortcut", "--win-shortcut-prompt",
    "--win-dir-chooser",
    "--win-upgrade-uuid", "6f0c3f8e-2f4b-4d5a-9d7e-5e2d1c9b7a31",
    "--license-file", "LICENSE",
    "--file-associations", "packaging\associations\rbicrate.properties",
    "--file-associations", "packaging\associations\rbis.properties",
    "--file-associations", "packaging\associations\rbinbt.properties",
    "--file-associations", "packaging\associations\schem.properties"
)

foreach ($type in @("exe", "msi")) {
    jpackage --type $type @common @installer --dest "$Work\$type"
    if ($LASTEXITCODE -ne 0) { throw "jpackage $type failed" }
    Get-ChildItem "$Work\$type\*.$type" | ForEach-Object {
        Move-Item $_.FullName "$OutDir\EDX-Studio-$Version-windows-$Arch.$type" -Force
    }
}

jpackage --type app-image @common --dest "$Work\image"
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image failed" }
Compress-Archive -Path "$Work\image\EDX-Studio" -DestinationPath "$OutDir\EDX-Studio-$Version-windows-$Arch-portable.zip" -Force
Get-ChildItem $OutDir
