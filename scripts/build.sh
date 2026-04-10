#!/usr/bin/env bash
set -euo pipefail

# Build all exchange components and dashboard
# Usage: ./scripts/build.sh

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

echo "=== Building exchange components ==="
cd "$PROJECT_ROOT"
./gradlew clean build -x test

echo ""
echo "=== Building shadow JARs ==="
./gradlew shadowJar 2>/dev/null || echo "(shadowJar not configured yet — using standard JARs)"

echo ""
echo "=== Building dashboard ==="
cd "$PROJECT_ROOT/dashboard"
npm ci
npm run build

echo ""
echo "=== Build complete ==="
echo "Exchange JARs: exchange/*/build/libs/"
echo "Dashboard:     dashboard/dist/"
