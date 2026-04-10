#!/usr/bin/env bash
set -euo pipefail

# Deploy OCI infrastructure with Terraform
# Usage: ./scripts/deploy-infra.sh <environment>
# Example: ./scripts/deploy-infra.sh single-node

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
INFRA_DIR="$PROJECT_ROOT/infra"

ENV="${1:?Usage: $0 <environment> (single-node|cluster-rdma|cluster-cross-region)}"
ENV_DIR="$INFRA_DIR/envs/$ENV"

if [ ! -d "$ENV_DIR" ]; then
    echo "Error: Environment directory not found: $ENV_DIR"
    exit 1
fi

echo "=== Deploying infrastructure: $ENV ==="

cd "$INFRA_DIR"

echo "--- Initializing Terraform ---"
terraform init -backend-config="$ENV_DIR/backend.hcl" -reconfigure

echo ""
echo "--- Planning ---"
terraform plan -var-file="$ENV_DIR/terraform.tfvars" -out="$ENV.tfplan"

echo ""
read -rp "Apply this plan? (yes/no): " CONFIRM
if [ "$CONFIRM" != "yes" ]; then
    echo "Aborted."
    exit 0
fi

echo ""
echo "--- Applying ---"
terraform apply "$ENV.tfplan"

echo ""
echo "--- Outputs ---"
terraform output

echo ""
echo "=== Infrastructure deployed ==="
echo "Run './scripts/deploy-app.sh' to deploy the application"
