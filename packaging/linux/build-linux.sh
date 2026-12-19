#!/bin/sh
# Builds the Linux release assets into dist/:
#   edx-studio_<version>_amd64.deb      (installs to /opt/edx-studio with a bundled Java runtime)
#   EDX-Studio-<version>-linux-x64.tar.gz (portable: unpack anywhere, run edx-studio/bin/edx-studio)
# Usage: packaging/linux/build-linux.sh [VERSION]
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
VERSION="${1:-$(sed -n 's/^releaseVersion=//p' gradle.properties)}"
case "$(uname -m)" in
  x86_64|amd64) ARCH=x64; DEB_ARCH=amd64 ;;
  aarch64|arm64) ARCH=arm64; DEB_ARCH=arm64 ;;
  *) ARCH=$(uname -m); DEB_ARCH=$ARCH ;;
esac
LIB="app/build/install/edx-studio/lib"
ICONS="app/build/generated/icons"
RUNTIME="app/build/jlink-runtime"
WORK="build/jpackage-linux"

mkdir -p dist
rm -rf "$WORK"
./gradlew --no-daemon installDist :app:generateStudioIcons :app:jlinkRuntime -PreleaseVersion="$VERSION"
# jpackage input: the jars plus the licence texts, which then ship inside the app.
mkdir -p "$WORK/input"
cp "$LIB"/*.jar LICENSE THIRD-PARTY-NOTICES.md "$WORK/input/"

set -- \
  --name edx-studio \
  --app-version "$VERSION" \
  --vendor "RBIndustries (E_DX)" \
  --description "Java 21 workstation for RBIScript, voxel worlds and RBI projects" \
  --copyright "Copyright (c) Maddie/Matta (E_DX). MIT licence." \
  --input "$WORK/input" \
  --main-jar "app-$VERSION.jar" \
  --main-class xyz.etworks.studio.app.StudioApp \
  --runtime-image "$RUNTIME" \
  --icon "$ICONS/edx-studio-512.png" \
  --java-options "-Xmx4G"

# Portable app image (bundled runtime): EDX-Studio-<version>-linux-<arch>.tar.gz
jpackage --type app-image "$@" --dest "$WORK/image"
tar -czf "dist/EDX-Studio-${VERSION}-linux-${ARCH}.tar.gz" -C "$WORK/image" edx-studio

# Debian package with menu entry and file associations.
jpackage --type deb "$@" \
  --linux-package-name edx-studio \
  --linux-deb-maintainer "matt@etworks.xyz" \
  --linux-menu-group "Development;IDE;" \
  --linux-app-category devel \
  --linux-shortcut \
  --license-file LICENSE \
  --file-associations packaging/associations/rbicrate.properties \
  --file-associations packaging/associations/rbis.properties \
  --file-associations packaging/associations/rbinbt.properties \
  --file-associations packaging/associations/schem.properties \
  --dest "$WORK/deb"
for deb in "$WORK"/deb/*.deb; do
  mv "$deb" "dist/edx-studio_${VERSION}_${DEB_ARCH}.deb"
done
ls -l dist
