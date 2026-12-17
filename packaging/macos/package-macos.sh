#!/bin/sh
set -eu
VERSION="${1:-0.1.0}"
mkdir -p dist
jpackage \
  --type dmg \
  --name "EDX-Studio" \
  --app-version "$VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --input app/build/install/edx-studio/lib \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --java-options "-XstartOnFirstThread" \
  --java-options "-Xmx4G" \
  --mac-package-name "EDX-Studio" \
  --mac-package-identifier "xyz.etworks.edx-studio" \
  --dest dist
