#!/bin/sh
set -eu
VERSION="${1:-0.4.0}"
mkdir -p dist
./gradlew installDist --no-daemon -PreleaseVersion="$VERSION"
tar -czf "dist/EDX-Studio-portable-${VERSION}.tar.gz" -C app/build/install edx-studio
jpackage \
  --type deb \
  --name edx-studio \
  --app-version "$VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --input app/build/install/edx-studio/lib \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --java-options "-Xmx4G" \
  --linux-menu-group "Development;IDE;Game;" \
  --linux-shortcut \
  --dest dist
