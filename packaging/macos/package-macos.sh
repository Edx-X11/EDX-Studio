#!/bin/sh
set -eu
VERSION="${1:-0.6.0}"
PACKAGE_VERSION=$(printf '%s' "$VERSION" | sed 's/-ci\.[0-9][0-9]*$//')
# Apple's package tooling rejects a zero major version. Keep the release tag and
# asset name unchanged while mapping a 0.x release to a valid 1.x bundle version.
case "$PACKAGE_VERSION" in
  0.*) PACKAGE_VERSION="1.${PACKAGE_VERSION#0.}" ;;
esac
mkdir -p dist
./gradlew :app:generateStudioIcons --no-daemon
jpackage \
  --type dmg \
  --name "EDX-Studio" \
  --app-version "$PACKAGE_VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --input app/build/install/edx-studio/lib \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --icon app/build/generated/icons/edx-studio.icns \
  --java-options "-XstartOnFirstThread" \
  --java-options "-Xmx4G" \
  --mac-package-name "EDX-Studio" \
  --mac-package-identifier "xyz.etworks.edx-studio" \
  --dest dist
if [ "$PACKAGE_VERSION" != "$VERSION" ]; then
  mv "dist/EDX-Studio-${PACKAGE_VERSION}.dmg" "dist/EDX-Studio-${VERSION}.dmg"
fi
