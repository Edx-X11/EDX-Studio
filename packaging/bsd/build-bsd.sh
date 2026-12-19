#!/bin/sh
# EDX-Studio for FreeBSD (and other BSDs/Unixes with OpenJDK 21).
#
# Works from a source checkout, or on its own as a downloaded release asset: it then fetches
# the matching source tag first. Builds with the Gradle wrapper and produces
#   build/dist/bsd/EDX-Studio-<version>-<os>-<arch>.tar.gz   (unpack into / or a PREFIX)
# and, with --install, installs straight into PREFIX (default /usr/local; needs root).
#
# Usage: sh build-bsd.sh [--install] [VERSION]
# Needs: pkg install openjdk21 git   (or fetch/curl instead of git)
set -eu

INSTALL=0
VERSION=""
for arg in "$@"; do
  case "$arg" in
    --install) INSTALL=1 ;;
    -h|--help) sed -n '2,13p' "$0"; exit 0 ;;
    *) VERSION="$arg" ;;
  esac
done
PREFIX="${PREFIX:-/usr/local}"

say() { printf '%s\n' "[edx-studio] $*"; }
die() { printf '%s\n' "[edx-studio] error: $*" >&2; exit 1; }

# --- Java 21 ---------------------------------------------------------------------------------
find_java_home() {
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then printf '%s\n' "$JAVA_HOME"; return 0; fi
  for candidate in /usr/local/openjdk21 /usr/local/openjdk22 /usr/local/openjdk23 /usr/local/openjdk24 \
                   /usr/local/openjdk25 /usr/pkg/java/openjdk21 /usr/lib/jvm/java-21-openjdk; do
    if [ -x "$candidate/bin/javac" ]; then printf '%s\n' "$candidate"; return 0; fi
  done
  return 1
}
JAVA_HOME=$(find_java_home) || die "OpenJDK 21 was not found. On FreeBSD run: pkg install openjdk21 (or set JAVA_HOME)."
export JAVA_HOME
JAVA_MAJOR=$("$JAVA_HOME/bin/java" -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.specification.version = //p')
case "$JAVA_MAJOR" in
  ''|1.*|[0-9]|1[0-9]|20) die "Java 21 or newer is required; $JAVA_HOME is Java ${JAVA_MAJOR:-unknown}." ;;
esac
say "Using Java $JAVA_MAJOR at $JAVA_HOME"

# --- Source ----------------------------------------------------------------------------------
SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if [ -f "$SCRIPT_DIR/../../gradlew" ] && [ -f "$SCRIPT_DIR/../../settings.gradle.kts" ]; then
  ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)
else
  [ -n "$VERSION" ] || die "Run this inside an EDX-Studio checkout, or pass the version to download, e.g. sh build-bsd.sh 0.6.0"
  ROOT="${TMPDIR:-/tmp}/edx-studio-src-$VERSION"
  if [ ! -f "$ROOT/gradlew" ]; then
    say "Downloading EDX-Studio v$VERSION source"
    rm -rf "$ROOT"
    if command -v git >/dev/null 2>&1; then
      git clone --depth 1 --branch "v$VERSION" https://github.com/Edx-X11/EDX-Studio.git "$ROOT"
    else
      ARCHIVE="${TMPDIR:-/tmp}/edx-studio-$VERSION.tar.gz"
      URL="https://github.com/Edx-X11/EDX-Studio/archive/refs/tags/v$VERSION.tar.gz"
      if command -v fetch >/dev/null 2>&1; then fetch -o "$ARCHIVE" "$URL"
      elif command -v curl >/dev/null 2>&1; then curl -fL -o "$ARCHIVE" "$URL"
      else die "Install git, fetch or curl to download the source"; fi
      mkdir -p "$ROOT"
      tar -xzf "$ARCHIVE" -C "$ROOT" --strip-components 1
    fi
  fi
fi
cd "$ROOT"
[ -n "$VERSION" ] || VERSION=$(sed -n 's/^releaseVersion=//p' gradle.properties)

# --- Build -----------------------------------------------------------------------------------
say "Building EDX-Studio $VERSION in $ROOT"
sh ./gradlew --no-daemon installDist :app:generateStudioIcons :app:allJar -PreleaseVersion="$VERSION"

OS=$(uname -s | tr '[:upper:]' '[:lower:]')
ARCH=$(uname -m)
STAGE="build/dist/bsd/stage"
rm -rf "$STAGE"
mkdir -p "$STAGE$PREFIX/lib/edx-studio" "$STAGE$PREFIX/bin" "$STAGE$PREFIX/share/applications" \
         "$STAGE$PREFIX/share/mime/packages" "$STAGE$PREFIX/share/licenses/edx-studio"
cp app/build/install/edx-studio/lib/*.jar "$STAGE$PREFIX/lib/edx-studio/"
for size in 16 24 32 48 64 128 256 512; do
  mkdir -p "$STAGE$PREFIX/share/icons/hicolor/${size}x${size}/apps"
  cp "app/build/generated/icons/edx-studio-${size}.png" "$STAGE$PREFIX/share/icons/hicolor/${size}x${size}/apps/edx-studio.png"
done
cp packaging/linux/edx-studio.desktop "$STAGE$PREFIX/share/applications/edx-studio.desktop"
cp packaging/linux/edx-studio-mime.xml "$STAGE$PREFIX/share/mime/packages/edx-studio.xml"
cp LICENSE THIRD-PARTY-NOTICES.md "$STAGE$PREFIX/share/licenses/edx-studio/"

# Launcher: finds Java 21 at run time and keeps every argument intact (spaces included).
cat > "$STAGE$PREFIX/bin/edx-studio" <<LAUNCHER
#!/bin/sh
LIB="$PREFIX/lib/edx-studio"
if [ -n "\${JAVA_HOME:-}" ] && [ -x "\$JAVA_HOME/bin/java" ]; then JAVA="\$JAVA_HOME/bin/java"
elif [ -x /usr/local/openjdk21/bin/java ]; then JAVA=/usr/local/openjdk21/bin/java
else JAVA=java; fi
exec "\$JAVA" -Xmx4G \${EDX_STUDIO_JAVA_OPTS:-} -cp "\$LIB/*" xyz.etworks.studio.app.StudioApp "\$@"
LAUNCHER
chmod 755 "$STAGE$PREFIX/bin/edx-studio"

mkdir -p build/dist/bsd
TARBALL="build/dist/bsd/EDX-Studio-${VERSION}-${OS}-${ARCH}.tar.gz"
tar -czf "$TARBALL" -C "$STAGE" .
cp "app/build/dist/EDX-Studio-${VERSION}-all.jar" build/dist/bsd/
say "Created $ROOT/$TARBALL"
say "Universal jar: $ROOT/build/dist/bsd/EDX-Studio-${VERSION}-all.jar (java -jar)"

if [ "$INSTALL" -eq 1 ]; then
  say "Installing into $PREFIX"
  (cd "$STAGE" && tar -cf - .) | (cd / && tar -xpf -)
  if command -v update-mime-database >/dev/null 2>&1; then update-mime-database "$PREFIX/share/mime" || true; fi
  if command -v update-desktop-database >/dev/null 2>&1; then update-desktop-database "$PREFIX/share/applications" || true; fi
  say "Installed. Start it with: edx-studio   (add --cpu-preview if 3D has no hardware OpenGL)"
fi
