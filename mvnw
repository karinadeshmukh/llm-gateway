#!/usr/bin/env sh
# Minimal POSIX Maven Wrapper (only-script) for Linux/macOS/CI
set -eu

MAVEN_USER_HOME="${MAVEN_USER_HOME:-$HOME/.m2}"
SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
DIST_URL="$(grep '^distributionUrl=' "$SCRIPT_DIR/.mvn/wrapper/maven-wrapper.properties" | cut -d= -f2-)"
DIST_DIR="$MAVEN_USER_HOME/wrapper/dists/apache-maven-3.9.9"
MVN_BIN="$DIST_DIR/apache-maven-3.9.9/bin/mvn"

if [ ! -x "$MVN_BIN" ]; then
  echo "Downloading Apache Maven 3.9.9..."
  mkdir -p "$DIST_DIR"
  TMP_ZIP="$DIST_DIR/apache-maven-3.9.9-bin.zip"
  curl -fsSL "$DIST_URL" -o "$TMP_ZIP"
  unzip -q -o "$TMP_ZIP" -d "$DIST_DIR"
  rm -f "$TMP_ZIP"
fi

exec "$MVN_BIN" "$@"
