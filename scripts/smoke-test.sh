#!/usr/bin/env bash
set -euo pipefail

# Smoke test deployed Machu Picchu infrastructure
# Usage: ./scripts/smoke-test.sh [dashboard_ip]

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

DASHBOARD_IP="${1:-$(terraform -chdir="$PROJECT_ROOT/infra" output -raw dashboard_public_ip 2>/dev/null)}"
EXCHANGE_IP="${2:-$(terraform -chdir="$PROJECT_ROOT/infra" output -raw exchange_public_ip 2>/dev/null)}"

PASS=0
FAIL=0

check() {
    local name="$1"
    local url="$2"
    local expected_code="$3"
    local retries="${4:-1}"

    for i in $(seq 1 "$retries"); do
        actual_code=$(curl -s -o /dev/null -w "%{http_code}" --connect-timeout 5 "$url" 2>/dev/null || echo "000")
        if [ "$actual_code" = "$expected_code" ]; then
            echo "  PASS  $name (HTTP $actual_code)"
            PASS=$((PASS + 1))
            return
        fi
        if [ "$i" -lt "$retries" ]; then
            echo "  WAIT  $name (got $actual_code, retrying in 5s...)"
            sleep 5
        fi
    done

    echo "  FAIL  $name (expected $expected_code, got $actual_code)"
    FAIL=$((FAIL + 1))
}

echo "=== Machu Picchu Smoke Test ==="
echo ""
echo "Dashboard: $DASHBOARD_IP"
echo "Exchange:  $EXCHANGE_IP"
echo ""

echo "--- Dashboard ---"
check "Dashboard HTTP" "http://$DASHBOARD_IP/" "200"
check "Dashboard health" "http://$DASHBOARD_IP/health" "200"
# WS bridge returns 400 or 404 for non-upgrade HTTP requests (varies by Jetty version).
# Either means the server is up. 502 means nginx can't reach the upstream.
check_ws() {
    local name="WebSocket bridge reachable"
    local url="http://$DASHBOARD_IP/ws"
    local max_retries=12
    local interval=10
    for i in $(seq 1 "$max_retries"); do
        actual_code=$(curl -s -o /dev/null -w "%{http_code}" --connect-timeout 5 "$url" 2>/dev/null || echo "000")
        if [ "$actual_code" = "400" ] || [ "$actual_code" = "404" ]; then
            echo "  PASS  $name (HTTP $actual_code)"
            PASS=$((PASS + 1))
            return
        fi
        # 502 means nginx is up but ws-bridge is still starting — keep waiting
        # 000 means connection refused or timeout — also worth retrying
        if [ "$i" -lt "$max_retries" ]; then
            echo "  WAIT  $name (got $actual_code, retrying in ${interval}s...)"
            sleep "$interval"
        fi
    done
    echo "  FAIL  $name (expected 400 or 404, got $actual_code)"
    FAIL=$((FAIL + 1))
}
check_ws

echo ""
echo "--- Exchange SSH ---"
check_ssh() {
    if ssh -o StrictHostKeyChecking=no -o ConnectTimeout=5 -o BatchMode=yes "opc@$EXCHANGE_IP" "echo ok" &>/dev/null; then
        echo "  PASS  Exchange SSH reachable"
        PASS=$((PASS + 1))
    else
        echo "  FAIL  Exchange SSH unreachable"
        FAIL=$((FAIL + 1))
    fi
}
check_ssh

echo ""
echo "--- Results ---"
echo "  Passed: $PASS"
echo "  Failed: $FAIL"

if [ "$FAIL" -gt 0 ]; then
    exit 1
fi
