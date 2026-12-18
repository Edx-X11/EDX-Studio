#!/bin/sh
set -eu
VERSION="${1:-0.3.0}"
OS=$(uname -s | tr '[:upper:]' '[:lower:]')
ARCH=$(uname -m)
STAGE="build/dist/bsd/stage"
mkdir -p "$STAGE/usr/local/lib/edx-studio" "$STAGE/usr/local/bin"
cp -r app/build/install/edx-studio/lib/* "$STAGE/usr/local/lib/edx-studio/"
cat > "$STAGE/usr/local/bin/edx-studio" <<'EOF'
#!/bin/sh
exec java -Xmx4G -Dorg.lwjgl.librarypath=/usr/local/lib \
  -cp "/usr/local/lib/edx-studio/*" xyz.etworks.studio.app.StudioApp "$@"
EOF
chmod 755 "$STAGE/usr/local/bin/edx-studio"
mkdir -p build/dist/bsd
tar -czf "build/dist/bsd/EDX-Studio-${OS}-${ARCH}-${VERSION}.tar.gz" -C "$STAGE" .
