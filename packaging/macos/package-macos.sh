#!/bin/sh
set -eu
VERSION="${1:-0.3.0}"
PACKAGE_VERSION=$(printf '%s' "$VERSION" | sed 's/-ci\.[0-9][0-9]*$//')
mkdir -p dist
jpackage \
  --type dmg \
  --name "EDX-Studio" \
  --app-version "$PACKAGE_VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --input app/build/install/edx-studio/lib \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --java-options "-XstartOnFirstThread" \
  --java-options "-Xmx4G" \
  --mac-package-name "EDX-Studio" \
  --mac-package-identifier "xyz.etworks.edx-studio" \
  --dest dist
