#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
cd "$ROOT"
VERSION="${1:-$(sed -n 's/^releaseVersion=//p' gradle.properties)}"
ARCH=$(uname -m)
APPDIR="build/dist/appimage/EDX-Studio.AppDir"
mkdir -p "$APPDIR/usr/bin" "$APPDIR/usr/lib" "$APPDIR/usr/share/icons/hicolor/512x512/apps" dist
./gradlew installDist :app:generateStudioIcons --no-daemon -PreleaseVersion="$VERSION"
cp -r app/build/install/edx-studio/lib/* "$APPDIR/usr/lib/"
cp app/build/generated/icons/edx-studio-512.png "$APPDIR/edx-studio.png"
cp app/build/generated/icons/edx-studio-512.png "$APPDIR/usr/share/icons/hicolor/512x512/apps/edx-studio.png"
cp packaging/linux/edx-studio.desktop "$APPDIR/edx-studio.desktop"
cat > "$APPDIR/usr/bin/edx-studio" <<'EOF'
#!/bin/sh
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then JAVA="$JAVA_HOME/bin/java"; else JAVA=java; fi
exec "$JAVA" -Xmx4G -cp "$SCRIPT_DIR/../lib/*" xyz.etworks.studio.app.StudioApp "$@"
EOF
chmod 755 "$APPDIR/usr/bin/edx-studio"
ln -sf usr/bin/edx-studio "$APPDIR/AppRun"
if command -v appimagetool >/dev/null 2>&1; then
  appimagetool "$APPDIR" "dist/EDX-Studio-${ARCH}-${VERSION}.AppImage"
else
  echo "appimagetool is not installed; AppDir staged at $APPDIR"
fi
