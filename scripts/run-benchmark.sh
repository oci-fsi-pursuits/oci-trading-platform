#!/usr/bin/env bash
set -euo pipefail

# Start a latency benchmark on the load generator
# Usage: ./scripts/run-benchmark.sh [--rate 10000] [--duration 60]

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

RATE="${RATE:-10000}"
DURATION="${DURATION:-60}"
WARMUP="${WARMUP:-10}"

# Get load generator IP from Terraform
LOADGEN_IP=$(terraform -chdir="$PROJECT_ROOT/infra" output -raw loadgen_public_ip 2>/dev/null)

if [ -z "$LOADGEN_IP" ] || [ "$LOADGEN_IP" = "null" ]; then
    echo "Error: Load generator not deployed or IP not available"
    exit 1
fi

echo "=== Running benchmark ==="
echo "  Target:   $LOADGEN_IP"
echo "  Rate:     $RATE msg/s"
echo "  Warmup:   ${WARMUP}s"
echo "  Duration: ${DURATION}s"
echo ""

ssh -o StrictHostKeyChecking=no opc@"$LOADGEN_IP" \
    "sudo systemctl start load-generator && sudo journalctl -u load-generator -f"
