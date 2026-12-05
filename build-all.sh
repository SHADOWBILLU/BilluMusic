#!/usr/bin/env bash
set -uo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
chmod +x "$ROOT_DIR/build-forge.sh" "$ROOT_DIR/build-fabric.sh"

FORGE_STATUS=0
FABRIC_STATUS=0

"$ROOT_DIR/build-forge.sh" || FORGE_STATUS=$?
echo ""
"$ROOT_DIR/build-fabric.sh" || FABRIC_STATUS=$?

echo ""
echo "=========================================="
echo "  BilluMusic Build Summary"
echo "=========================================="
if [ "$FORGE_STATUS" -eq 0 ]; then
    echo "  Forge 1.8.9  : SUCCESS"
else
    echo "  Forge 1.8.9  : FAILED (exit $FORGE_STATUS)"
fi

if [ "$FABRIC_STATUS" -eq 0 ]; then
    echo "  Fabric 26.2  : SUCCESS"
elif [ "$FABRIC_STATUS" -eq 2 ]; then
    echo "  Fabric 26.2  : SKIPPED (awaiting Phase 3 package)"
else
    echo "  Fabric 26.2  : FAILED (exit $FABRIC_STATUS)"
fi
echo "=========================================="

if [ "$FORGE_STATUS" -ne 0 ]; then
    exit 1
fi
if [ "$FABRIC_STATUS" -ne 0 ] && [ "$FABRIC_STATUS" -ne 2 ]; then
    exit 1
fi
