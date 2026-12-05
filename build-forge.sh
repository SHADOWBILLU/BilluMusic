#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FORGE_DIR="$ROOT_DIR/Forge-1.8.9"
OUT_DIR="/storage/emulated/0/BilluMusic-Builds"
if [ ! -d "/storage/emulated/0" ]; then
    OUT_DIR="$ROOT_DIR/BilluMusic-Builds"
fi

echo "=========================================="
echo "  BilluMusic Forge 1.8.9 - Build Script"
echo "=========================================="

# 1. Validate project structure
for req in "build.gradle.kts" "settings.gradle.kts" "gradle.properties" "gradlew" "src/main/resources/mcmod.info"; do
    if [ ! -f "$FORGE_DIR/$req" ]; then
        echo "[ERROR] Missing required Forge file: $FORGE_DIR/$req"
        exit 1
    fi
done

# 2. Detect Java 17 (preferred for Forge 1.8.9 in Termux)
JDK17=""
if [ -n "${PREFIX:-}" ] && [ -x "$PREFIX/lib/jvm/java-17-openjdk/bin/java" ]; then
    JDK17="$PREFIX/lib/jvm/java-17-openjdk"
elif [ -x "/usr/lib/jvm/java-17-openjdk/bin/java" ]; then
    JDK17="/usr/lib/jvm/java-17-openjdk"
elif [ -x "/usr/lib/jvm/java-17-openjdk-amd64/bin/java" ]; then
    JDK17="/usr/lib/jvm/java-17-openjdk-amd64"
elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JDK17="$JAVA_HOME"
fi

if [ -z "$JDK17" ]; then
    echo "[ERROR] OpenJDK 17 was not found."
    echo "        In Termux, run: pkg install openjdk-17 -y"
    exit 1
fi

export JAVA_HOME="$JDK17"
export PATH="$JAVA_HOME/bin:$PATH"
echo "[INFO] Using JAVA_HOME=$JAVA_HOME"
java -version 2>&1 | head -n 2

# 3. Prepare Gradle wrapper & remove stale JARs from previous versions
cd "$FORGE_DIR"
sed -i 's/\r$//' gradlew 2>/dev/null || true
chmod +x gradlew
rm -f build/libs/BilluMusic-Forge-1.8.9-*.jar 2>/dev/null || true

# 4. Run build (no-daemon saves RAM on Android / POCO X6 Pro)
echo "[INFO] Starting Gradle build (Forge 1.8.9)..."
if ! ./gradlew build --no-daemon --stacktrace; then
    echo ""
    echo "[FAILED] BilluMusic Forge 1.8.9 compilation failed. See errors above."
    exit 1
fi

# 5. Locate newest compiled JAR & export cleanly
JAR_FILE="$(ls -1t build/libs/BilluMusic-Forge-1.8.9-*.jar 2>/dev/null | grep -vE '(-thin|-dev|-sources)\.jar$' | head -n 1 || true)"
if [ -z "$JAR_FILE" ] || [ ! -f "$JAR_FILE" ]; then
    echo "[ERROR] Build succeeded but output JAR was not found in build/libs/."
    ls -lh build/libs/ || true
    exit 1
fi

mkdir -p "$OUT_DIR"
rm -f "$OUT_DIR"/BilluMusic-Forge-1.8.9-*.jar 2>/dev/null || true
cp -f "$JAR_FILE" "$OUT_DIR/"
echo ""
echo "[SUCCESS] Built and copied:"
ls -lh "$OUT_DIR/$(basename "$JAR_FILE")"
