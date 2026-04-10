#!/usr/bin/env bash
set -euo pipefail

# Deploy application to OCI instances via Ansible
# Usage: ./scripts/deploy-app.sh [--tags <role>]
# Example: ./scripts/deploy-app.sh
# Example: ./scripts/deploy-app.sh --tags exchange

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
ANSIBLE_DIR="$PROJECT_ROOT/ansible"

echo "=== Deploying application ==="

# Make inventory script executable
chmod +x "$ANSIBLE_DIR/inventory/terraform-inventory.py"

cd "$ANSIBLE_DIR"

echo "--- Running Ansible playbook ---"
ansible-playbook site.yml "$@"

echo ""
echo "=== Application deployed ==="
