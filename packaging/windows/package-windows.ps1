param(
    [string]$Version = "0.5.0",
    [string]$OutDir = "dist"
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
& .\gradlew.bat :app:generateStudioIcons --no-daemon
if ($LASTEXITCODE -ne 0) { throw "Icon generation failed" }
$PackageVersion = $Version -replace '-ci\.\d+$', ''
jpackage --type exe --name EDX-Studio --app-version $PackageVersion --vendor "RBIndustries (E_DX)" `
    --input app/build/install/edx-studio/lib --main-jar "app-$Version.jar" `
    --main-class xyz.etworks.studio.app.StudioApp --icon app/build/generated/icons/edx-studio.ico --java-options "-Xmx4G" `
    --win-dir-chooser --win-menu --win-shortcut --dest $OutDir
jpackage --type msi --name EDX-Studio --app-version $PackageVersion --vendor "RBIndustries (E_DX)" `
    --input app/build/install/edx-studio/lib --main-jar "app-$Version.jar" `
    --main-class xyz.etworks.studio.app.StudioApp --icon app/build/generated/icons/edx-studio.ico --java-options "-Xmx4G" --dest $OutDir
Compress-Archive -Path app/build/install/edx-studio/* -DestinationPath "$OutDir/EDX-Studio-portable-$Version.zip" -Force
