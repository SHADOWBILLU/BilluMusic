#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
FABRIC_DIR="$ROOT_DIR/Fabric-26.2"
OUT_DIR="/storage/emulated/0/BilluMusic-Builds"
if [ ! -d "/storage/emulated/0" ]; then
    OUT_DIR="$ROOT_DIR/BilluMusic-Builds"
fi

echo "=========================================="
echo "  BilluMusic Fabric 26.2 - Build Script"
echo "=========================================="

# 1. Validate project structure
for req in "build.gradle.kts" "settings.gradle.kts" "gradle.properties" "gradlew" "src/main/resources/fabric.mod.json"; do
    if [ ! -f "$FABRIC_DIR/$req" ]; then
        echo "[ERROR] Missing required Fabric file: $FABRIC_DIR/$req"
        exit 1
    fi
done

# 2. Detect Java 25 (required for Minecraft 26.2 + Fabric Loom 1.18.2)
JDK25=""
if [ -n "${PREFIX:-}" ] && [ -x "$PREFIX/lib/jvm/java-25-openjdk/bin/java" ]; then
    JDK25="$PREFIX/lib/jvm/java-25-openjdk"
elif [ -x "/usr/lib/jvm/java-25-openjdk/bin/java" ]; then
    JDK25="/usr/lib/jvm/java-25-openjdk"
elif [ -x "/usr/lib/jvm/java-25-openjdk-amd64/bin/java" ]; then
    JDK25="/usr/lib/jvm/java-25-openjdk-amd64"
elif [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    JDK25="$JAVA_HOME"
fi

if [ -z "$JDK25" ]; then
    echo "[ERROR] OpenJDK 25 was not found (required for Minecraft 26.2)."
    echo "        In Termux, run: pkg update && pkg install openjdk-25 -y"
    exit 1
fi

export JAVA_HOME="$JDK25"
export PATH="$JAVA_HOME/bin:$PATH"
echo "[INFO] Using JAVA_HOME=$JAVA_HOME"
java -version 2>&1 | head -n 2

# 3. Prepare Gradle wrapper & remove stale JARs
cd "$FABRIC_DIR"
sed -i 's/\r$//' gradlew 2>/dev/null || true
chmod +x gradlew
rm -f build/libs/BilluMusic-Fabric-26.2-*.jar 2>/dev/null || true

# 4. Run Gradle build (--no-daemon keeps Android RAM free)
echo "[INFO] Starting Gradle build (Fabric 26.2)..."
if ! ./gradlew build --no-daemon --stacktrace; then
    echo ""
    echo "[FAILED] BilluMusic Fabric 26.2 compilation failed. See errors above."
    exit 1
fi

# 5. Locate & export compiled JAR
JAR_FILE="$(ls -1t build/libs/BilluMusic-Fabric-26.2-*.jar 2>/dev/null | grep -vE '(-sources|-dev)\.jar$' | head -n 1 || true)"
if [ -z "$JAR_FILE" ] || [ ! -f "$JAR_FILE" ]; then
    echo "[ERROR] Build succeeded but output JAR was not found in build/libs/."
    ls -lh build/libs/ || true
    exit 1
fi

mkdir -p "$OUT_DIR"
rm -f "$OUT_DIR"/BilluMusic-Fabric-26.2-*.jar 2>/dev/null || true
cp -f "$JAR_FILE" "$OUT_DIR/"
echo ""
echo "[SUCCESS] Built and copied:"
ls -lh "$OUT_DIR/$(basename "$JAR_FILE")"
