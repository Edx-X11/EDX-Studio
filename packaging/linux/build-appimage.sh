#!/bin/sh
set -eu
VERSION="${1:-0.1.0}"
ARCH=$(uname -m)
APPDIR="build/dist/appimage/EDX-Studio.AppDir"
mkdir -p "$APPDIR/usr/bin" "$APPDIR/usr/lib" dist
./gradlew installDist --no-daemon -PreleaseVersion="$VERSION"
cp -r app/build/install/edx-studio/lib/* "$APPDIR/usr/lib/"
cat > "$APPDIR/usr/bin/edx-studio" <<'EOF'
#!/bin/sh
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec java -Xmx4G -cp "$SCRIPT_DIR/../lib/*" xyz.etworks.studio.app.StudioApp "$@"
EOF
chmod 755 "$APPDIR/usr/bin/edx-studio"
ln -sf usr/bin/edx-studio "$APPDIR/AppRun"
if command -v appimagetool >/dev/null 2>&1; then
  appimagetool "$APPDIR" "dist/EDX-Studio-${ARCH}-${VERSION}.AppImage"
else
  echo "appimagetool is not installed; AppDir staged at $APPDIR"
fi
