#!/usr/bin/env bash
set -euo pipefail

# Full deployment pipeline: build → infra → app
# Usage: ./scripts/deploy-all.sh <environment>
# Example: ./scripts/deploy-all.sh single-node

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

ENV="${1:?Usage: $0 <environment> (single-node|cluster-rdma|cluster-cross-region|benchmark)}"
TFVARS_FILE="$PROJECT_ROOT/infra/envs/$ENV/terraform.tfvars"

# Extract a value from terraform.tfvars (handles quotes and spaces around =)
extract_tfvar() {
  local key="$1"
  local file="$2"
  grep -E "^${key}\s*=" "$file" 2>/dev/null \
    | head -1 \
    | sed 's/^[^=]*=\s*//' \
    | tr -d '"' \
    | xargs
}

# Pre-flight: verify that every configured shape is available in the target region.
# Exits 1 if a shape is missing. Prints a warning and continues if the OCI CLI
# is unavailable or the API call fails (don't block deploys on tooling issues).
check_shape_availability() {
  if ! command -v oci &>/dev/null; then
    echo "  [WARN] OCI CLI not found — skipping shape availability check"
    return 0
  fi

  if [[ ! -f "$TFVARS_FILE" ]]; then
    echo "  [WARN] tfvars not found at $TFVARS_FILE — skipping shape check"
    return 0
  fi

  # Resolve compartment and region (tfvars → env var → empty)
  local compartment_id="${TF_VAR_compartment_ocid:-$(extract_tfvar compartment_ocid "$TFVARS_FILE")}"
  local region="${TF_VAR_region:-$(extract_tfvar region "$TFVARS_FILE")}"

  if [[ -z "$compartment_id" ]]; then
    echo "  [WARN] compartment_ocid not set — skipping shape check"
    return 0
  fi

  if [[ -z "$region" ]]; then
    echo "  [WARN] region not set — skipping shape check"
    return 0
  fi

  # Fetch the first availability domain (shapes are listed per AD)
  local ad
  ad=$(oci iam availability-domain list \
    --compartment-id "$compartment_id" \
    --region "$region" \
    --query 'data[0].name' \
    --raw-output 2>/dev/null) || true

  if [[ -z "$ad" ]]; then
    echo "  [WARN] Could not list availability domains — skipping shape check"
    return 0
  fi

  # Fetch available shapes once
  local available_shapes
  available_shapes=$(oci compute shape list \
    --compartment-id "$compartment_id" \
    --availability-domain "$ad" \
    --region "$region" \
    --query 'data[].shape' \
    --raw-output 2>/dev/null) || true

  if [[ -z "$available_shapes" ]]; then
    echo "  [WARN] Could not list shapes from OCI — skipping shape check"
    return 0
  fi

  # Collect unique shapes from tfvars
  local shapes=()
  for key in exchange_shape loadgen_shape dashboard_shape; do
    local val
    val=$(extract_tfvar "$key" "$TFVARS_FILE")
    if [[ -n "$val" ]]; then
      shapes+=("$key=$val")
    fi
  done

  local missing=0
  for entry in "${shapes[@]}"; do
    local key="${entry%%=*}"
    local shape="${entry#*=}"
    if ! echo "$available_shapes" | grep -qF "$shape"; then
      echo "  [ERROR] Shape '$shape' ($key) is not available in $region / $ad"
      missing=1
    else
      echo "  [OK] Shape '$shape' ($key) available"
    fi
  done

  if [[ "$missing" -eq 1 ]]; then
    echo ""
    echo "  One or more shapes are unavailable. Check your OCI region, tenancy"
    echo "  limits, or capacity reservations before deploying."
    exit 1
  fi
}

echo "=========================================="
echo "  Machu Picchu — Full Deployment"
echo "  Environment: $ENV"
echo "=========================================="
echo ""

echo "[pre-flight] Checking shape availability..."
check_shape_availability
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
echo "  Dashboard: http://$(terraform -chdir=infra output -raw dashboard_public_ip)"
echo "  Exchange:  $(terraform -chdir=infra output -raw exchange_public_ip)"
echo ""
