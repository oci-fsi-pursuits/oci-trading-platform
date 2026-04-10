#!/usr/bin/env bash
set -euo pipefail

# One-time bootstrap: create OCI Object Storage bucket for Terraform state.
# Requires: OCI CLI configured (~/.oci/config)
#
# Usage: ./infra/bootstrap/create-state-bucket.sh

BUCKET_NAME="machu-picchu-tfstate"

# Get compartment from OCI CLI config or environment
COMPARTMENT_OCID="${OCI_COMPARTMENT_OCID:-${TF_VAR_compartment_ocid:-}}"
if [ -z "$COMPARTMENT_OCID" ]; then
    echo "Error: Set OCI_COMPARTMENT_OCID or TF_VAR_compartment_ocid"
    exit 1
fi

NAMESPACE=$(oci os ns get --query 'data' --raw-output)

echo "Creating state bucket..."
echo "  Namespace:   $NAMESPACE"
echo "  Bucket:      $BUCKET_NAME"
echo "  Compartment: $COMPARTMENT_OCID"

oci os bucket create \
    --compartment-id "$COMPARTMENT_OCID" \
    --name "$BUCKET_NAME" \
    --versioning Enabled \
    --storage-tier Standard \
    --query 'data.name' \
    --raw-output 2>/dev/null \
    && echo "Bucket created: $BUCKET_NAME" \
    || echo "Bucket already exists or creation failed (check OCI console)"

echo ""
echo "Namespace for backend.hcl files: $NAMESPACE"
echo ""
echo "Next steps:"
echo "  1. Replace <namespace> in infra/envs/*/backend.hcl with: $NAMESPACE"
echo "  2. Create a Customer Secret Key for S3-compatible access:"
echo "     oci iam customer-secret-key create --user-id <your-user-ocid> --display-name terraform-state"
echo "  3. Set these environment variables (or add to ~/.aws/credentials):"
echo "     export AWS_ACCESS_KEY_ID=<access-key>"
echo "     export AWS_SECRET_ACCESS_KEY=<secret-key>"
echo "  4. Run: cd infra && terraform init -backend-config=envs/single-node/backend.hcl -migrate-state"
