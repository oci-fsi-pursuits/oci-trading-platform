#!/usr/bin/env bash
set -euo pipefail

# Full deployment pipeline: build → infra → app
# Usage: ./scripts/deploy-all.sh <environment>
# Example: ./scripts/deploy-all.sh single-node

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"

ENV="${1:?Usage: $0 <environment> (single-node|cluster-rdma|cluster-cross-region)}"

echo "=========================================="
echo "  Machu Picchu — Full Deployment"
echo "  Environment: $ENV"
echo "=========================================="
echo ""

echo "[1/3] Building..."
"$SCRIPT_DIR/build.sh"

echo ""
echo "[2/3] Deploying infrastructure..."
"$SCRIPT_DIR/deploy-infra.sh" "$ENV"

echo ""
echo "[3/3] Deploying application..."
"$SCRIPT_DIR/deploy-app.sh"

echo ""
echo "=========================================="
echo "  Deployment complete!"
echo "=========================================="
echo ""
echo "  Dashboard: http://\$(terraform -chdir=infra output -raw dashboard_public_ip)"
echo "  Exchange:   \$(terraform -chdir=infra output -raw exchange_public_ip)"
echo ""
