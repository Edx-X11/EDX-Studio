#!/bin/sh
# Builds dist/EDX-Studio-<version>-mac-apple-silicon.dmg or -mac-intel.dmg (matching the
# machine it runs on) with a bundled Java runtime and file associations.
# Usage: packaging/macos/package-macos.sh [VERSION]
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
VERSION="${1:-$(sed -n 's/^releaseVersion=//p' gradle.properties)}"
case "$(uname -m)" in
  arm64|aarch64) FLAVOUR=apple-silicon ;;
  *) FLAVOUR=intel ;;
esac
# Apple bundle versions must be numeric with a non-zero first number. The file name keeps the
# real version; only CFBundleVersion maps 0.x to 1.x.
PACKAGE_VERSION=$(printf '%s' "$VERSION" | sed 's/-.*$//')
case "$PACKAGE_VERSION" in
  0.*) PACKAGE_VERSION="1.${PACKAGE_VERSION#0.}" ;;
esac
WORK="build/jpackage-mac"

mkdir -p dist
rm -rf "$WORK"
./gradlew --no-daemon installDist :app:generateStudioIcons :app:jlinkRuntime -PreleaseVersion="$VERSION"
# jpackage input: the jars plus the licence texts, which then ship inside the app.
mkdir -p "$WORK/input"
cp app/build/install/edx-studio/lib/*.jar LICENSE THIRD-PARTY-NOTICES.md "$WORK/input/"

# No --license-file: a click-through licence on opening a dmg only gets in the way (MIT needs
# no acceptance; LICENSE and the third-party notices ship inside the app). No -XstartOnFirstThread: EDX-Studio is a Swing app using an AWT OpenGL canvas, and that flag
# would block the AWT event thread on macOS.
jpackage \
  --type dmg \
  --name "EDX-Studio" \
  --app-version "$PACKAGE_VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --description "Java 21 workstation for RBIScript, voxel worlds and RBI projects" \
  --copyright "Copyright (c) Maddie/Matta (E_DX). MIT licence." \
  --input "$WORK/input" \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --runtime-image app/build/jlink-runtime \
  --icon app/build/generated/icons/edx-studio.icns \
  --java-options "-Xmx4G" \
  --java-options "-Dapple.awt.application.name=EDX-Studio" \
  --mac-package-name "EDX-Studio" \
  --mac-package-identifier "xyz.etworks.edx-studio" \
  --mac-app-category "public.app-category.developer-tools" \
  --file-associations packaging/associations/rbicrate.properties \
  --file-associations packaging/associations/rbis.properties \
  --file-associations packaging/associations/rbinbt.properties \
  --file-associations packaging/associations/schem.properties \
  --dest "$WORK"
for dmg in "$WORK"/*.dmg; do
  mv "$dmg" "dist/EDX-Studio-${VERSION}-mac-${FLAVOUR}.dmg"
done
ls -l dist
