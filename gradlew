#!/bin/sh
# Bootstrap the pinned Gradle 9.6.0 distribution without requiring a system install.
set -eu
VERSION="9.6.0"
BASE="${GRADLE_USER_HOME:-$HOME/.gradle}/aetheris-gradle"
DIST="$BASE/gradle-$VERSION"
BIN="$DIST/bin/gradle"
if [ -x "$BIN" ]; then exec "$BIN" "$@"; fi
mkdir -p "$BASE"
ZIP="$BASE/gradle-$VERSION-bin.zip"
if [ ! -f "$ZIP" ]; then
  if command -v curl >/dev/null 2>&1; then
    curl --fail --location --retry 3 --output "$ZIP" "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
  elif command -v wget >/dev/null 2>&1; then
    wget -O "$ZIP" "https://services.gradle.org/distributions/gradle-$VERSION-bin.zip"
  else
    echo "Aetheris Gradle bootstrap needs curl or wget." >&2
    exit 1
  fi
fi
command -v unzip >/dev/null 2>&1 || { echo "Aetheris Gradle bootstrap needs unzip." >&2; exit 1; }
unzip -q -o "$ZIP" -d "$BASE"
exec "$BIN" "$@"
