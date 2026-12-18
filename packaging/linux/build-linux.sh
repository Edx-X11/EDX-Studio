#!/bin/sh
set -eu
VERSION="${1:-0.5.0}"
mkdir -p dist
./gradlew installDist :app:generateStudioIcons --no-daemon -PreleaseVersion="$VERSION"
tar -czf "dist/EDX-Studio-portable-${VERSION}.tar.gz" -C app/build/install edx-studio
jpackage \
  --type deb \
  --name edx-studio \
  --app-version "$VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --input app/build/install/edx-studio/lib \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --icon app/build/generated/icons/edx-studio-512.png \
  --java-options "-Xmx4G" \
  --linux-menu-group "Development;IDE;Game;" \
  --linux-shortcut \
  --dest dist
