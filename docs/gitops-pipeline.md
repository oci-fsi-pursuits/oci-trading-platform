# GitOps Deployment Pipeline — Design Doc

**Status:** Draft
**Author:** James Calise + Claude
**Date:** 2026-04-09
**Branch:** jimmycal/office-hours

## Problem

Deployment is manual. `deploy-infra.sh` runs locally, state lives on disk, and there's no visibility into what changed or when. For an FSI CTO demo, this is a liability. The pipeline itself needs to demonstrate operational maturity, and it should showcase OCI services (not just run on them).

## Goals

1. **Remote state**: Terraform state in OCI Object Storage with locking
2. **GitOps flow**: PR opens -> `terraform plan` posted as comment -> merge -> auto-deploy -> smoke test -> dashboard URL posted
3. **Multi-env**: One dropdown deploys to `single-node`, `cluster-rdma`, or `cluster-cross-region`
4. **OCI-native**: Pipeline showcases OCI services (Object Storage backend, bare metal compute, cluster networking)
5. **Demoable this week**: Core loop working, polish later

## Non-Goals

- OCI DevOps build pipelines (adds complexity without demo value, FSI CTOs know GitHub)
- Container Registry (exchange runs as Java processes, not containers)
- Blue/green or canary deployment (single instance per env is fine for demo)

---

## Architecture

```
PR opened/updated                      Merge to master
       |                                      |
       v                                      v
  terraform plan                        terraform apply
  post plan as PR comment               ansible-playbook provision
       |                                build.sh (Gradle)
       |                                deploy-app.sh (SCP + restart)
       |                                smoke-test.sh
       |                                post dashboard URL as comment
       |                                      |
       v                                      v
  [Review plan diff]               [Live environment updated]
```

### State Backend

OCI Object Storage with S3-compatible API. Terraform's `backend "s3"` works with OCI
via Customer Secret Keys. Each environment gets its own state key in the same bucket.

```hcl
# provider.tf
backend "s3" {
  skip_region_validation      = true
  skip_credentials_validation = true
  skip_metadata_api_check     = true
  skip_requesting_account_id  = true
  use_path_style              = true
}

# envs/single-node/backend.hcl
bucket    = "machu-picchu-tfstate"
key       = "single-node/terraform.tfstate"
region    = "us-phoenix-1"
endpoints = { s3 = "https://<namespace>.compat.objectstorage.us-phoenix-1.oraclecloud.com" }
```

Auth via `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` mapped to an OCI Customer Secret Key.

**Bootstrap (one-time):** `infra/bootstrap/create-state-bucket.sh` creates the versioned
Object Storage bucket and prints the namespace for backend.hcl files.

### GitHub Actions Workflows

Two workflows:

#### 1. `terraform-plan.yml` — Runs on PR

```yaml
name: Terraform Plan
on:
  pull_request:
    paths: ['infra/**', 'ansible/**', 'scripts/**']

jobs:
  plan:
    runs-on: ubuntu-latest
    strategy:
      matrix:
        env: [single-node]  # Default: plan against single-node
    steps:
      - uses: actions/checkout@v4
      - uses: hashicorp/setup-terraform@v3
        with:
          terraform_version: 1.12.0
      - name: Configure OCI credentials
        env:
          OCI_CLI_USER: ${{ secrets.OCI_USER_OCID }}
          OCI_CLI_TENANCY: ${{ secrets.OCI_TENANCY_OCID }}
          OCI_CLI_FINGERPRINT: ${{ secrets.OCI_FINGERPRINT }}
          OCI_CLI_KEY_CONTENT: ${{ secrets.OCI_PRIVATE_KEY }}
          OCI_CLI_REGION: us-phoenix-1
        run: |
          mkdir -p ~/.oci
          echo "$OCI_CLI_KEY_CONTENT" > ~/.oci/oci_api_key.pem
          chmod 600 ~/.oci/oci_api_key.pem
          cat > ~/.oci/config << EOF
          [DEFAULT]
          user=$OCI_CLI_USER
          tenancy=$OCI_CLI_TENANCY
          fingerprint=$OCI_CLI_FINGERPRINT
          key_file=~/.oci/oci_api_key.pem
          region=$OCI_CLI_REGION
          EOF
      - name: Terraform Init + Plan
        working-directory: infra
        run: |
          terraform init -backend-config="envs/${{ matrix.env }}/backend.hcl"
          terraform plan -var-file="envs/${{ matrix.env }}/terraform.tfvars" -no-color -out=plan.tfplan 2>&1 | tee plan.txt
      - name: Post plan to PR
        uses: actions/github-script@v7
        with:
          script: |
            const fs = require('fs');
            const plan = fs.readFileSync('infra/plan.txt', 'utf8');
            const truncated = plan.length > 60000 ? plan.substring(0, 60000) + '\n...(truncated)' : plan;
            await github.rest.issues.createComment({
              owner: context.repo.owner,
              repo: context.repo.repo,
              issue_number: context.issue.number,
              body: `### Terraform Plan — \`${{ matrix.env }}\`\n\n<details><summary>Show plan</summary>\n\n\`\`\`\n${truncated}\n\`\`\`\n\n</details>`
            });
```

#### 2. `deploy.yml` — Runs on merge to master OR manual dispatch

```yaml
name: Deploy
on:
  push:
    branches: [master]
    paths: ['infra/**', 'ansible/**', 'exchange/**', 'dashboard/**', 'scripts/**']
  workflow_dispatch:
    inputs:
      environment:
        description: 'Target environment'
        required: true
        default: 'single-node'
        type: choice
        options:
          - single-node
          - cluster-rdma
          - cluster-cross-region

env:
  ENVIRONMENT: ${{ github.event.inputs.environment || 'single-node' }}

jobs:
  deploy:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: hashicorp/setup-terraform@v3
        with:
          terraform_version: 1.12.0
      - uses: actions/setup-java@v4
        with:
          java-version: '21'
          distribution: 'temurin'

      # OCI credentials (same as plan workflow)
      - name: Configure OCI credentials
        env:
          OCI_CLI_USER: ${{ secrets.OCI_USER_OCID }}
          OCI_CLI_TENANCY: ${{ secrets.OCI_TENANCY_OCID }}
          OCI_CLI_FINGERPRINT: ${{ secrets.OCI_FINGERPRINT }}
          OCI_CLI_KEY_CONTENT: ${{ secrets.OCI_PRIVATE_KEY }}
          OCI_CLI_REGION: us-phoenix-1
        run: |
          mkdir -p ~/.oci
          echo "$OCI_CLI_KEY_CONTENT" > ~/.oci/oci_api_key.pem
          chmod 600 ~/.oci/oci_api_key.pem
          cat > ~/.oci/config << EOF
          [DEFAULT]
          user=$OCI_CLI_USER
          tenancy=$OCI_CLI_TENANCY
          fingerprint=$OCI_CLI_FINGERPRINT
          key_file=~/.oci/oci_api_key.pem
          region=$OCI_CLI_REGION
          EOF

      # SSH key for Ansible + deploy
      - name: Configure SSH
        run: |
          mkdir -p ~/.ssh
          echo "${{ secrets.OCI_SSH_PRIVATE_KEY }}" > ~/.ssh/id_rsa
          chmod 600 ~/.ssh/id_rsa
          ssh-keyscan -H $EXCHANGE_IP >> ~/.ssh/known_hosts 2>/dev/null || true

      # Step 1: Infrastructure
      - name: Terraform Apply
        working-directory: infra
        run: |
          terraform init -backend-config="envs/$ENVIRONMENT/backend.hcl"
          terraform apply -var-file="envs/$ENVIRONMENT/terraform.tfvars" -auto-approve
          terraform output -json > /tmp/tf-outputs.json

      # Step 2: Build
      - name: Build exchange
        run: ./scripts/build.sh

      # Step 3: Provision + Deploy
      - name: Ansible provision
        working-directory: ansible
        run: |
          pip install ansible
          EXCHANGE_IP=$(jq -r '.exchange_public_ip.value' /tmp/tf-outputs.json)
          DASHBOARD_IP=$(jq -r '.dashboard_public_ip.value' /tmp/tf-outputs.json)
          LOADGEN_IP=$(jq -r '.loadgen_public_ip.value // empty' /tmp/tf-outputs.json)
          ansible-playbook -i "$EXCHANGE_IP," playbooks/provision.yml --extra-vars "target=exchange"
          ansible-playbook -i "$DASHBOARD_IP," playbooks/provision.yml --extra-vars "target=dashboard"
          if [ -n "$LOADGEN_IP" ]; then
            ansible-playbook -i "$LOADGEN_IP," playbooks/provision.yml --extra-vars "target=loadgen"
          fi

      - name: Deploy application
        run: ./scripts/deploy-app.sh

      # Step 4: Verify
      - name: Smoke test
        run: |
          DASHBOARD_IP=$(jq -r '.dashboard_public_ip.value' /tmp/tf-outputs.json)
          EXCHANGE_IP=$(jq -r '.exchange_public_ip.value' /tmp/tf-outputs.json)
          sleep 30  # wait for services to start
          ./scripts/smoke-test.sh "$DASHBOARD_IP" "$EXCHANGE_IP"

      # Step 5: Post results
      - name: Post deployment summary
        if: always()
        uses: actions/github-script@v7
        with:
          script: |
            const fs = require('fs');
            const outputs = JSON.parse(fs.readFileSync('/tmp/tf-outputs.json', 'utf8'));
            const dashUrl = outputs.dashboard_url?.value || `http://${outputs.dashboard_public_ip?.value}`;
            const exchangeIp = outputs.exchange_public_ip?.value;
            const env = process.env.ENVIRONMENT;
            const status = '${{ job.status }}' === 'success' ? 'deployed' : 'failed';
            const emoji = status === 'deployed' ? 'white_check_mark' : 'x';

            const body = [
              `### :${emoji}: Deployment ${status} — \`${env}\``,
              '',
              `| Resource | Value |`,
              `|----------|-------|`,
              `| Dashboard | ${dashUrl} |`,
              `| Exchange | \`${exchangeIp}\` |`,
              `| MCP Server | \`http://${exchangeIp}:3000/sse\` |`,
              `| Environment | \`${env}\` |`,
              '',
              `Commit: ${context.sha.substring(0, 7)}`
            ].join('\n');

            // Post to the merge commit's associated PR or as a commit comment
            const prs = await github.rest.repos.listPullRequestsAssociatedWithCommit({
              owner: context.repo.owner,
              repo: context.repo.repo,
              commit_sha: context.sha
            });
            if (prs.data.length > 0) {
              await github.rest.issues.createComment({
                owner: context.repo.owner,
                repo: context.repo.repo,
                issue_number: prs.data[0].number,
                body
              });
            }
```

### Per-Environment Backend Config

Each env needs a `backend.hcl` file:

```hcl
# infra/envs/single-node/backend.hcl
bucket    = "machu-picchu-tfstate"
key       = "single-node/terraform.tfstate"
region    = "us-phoenix-1"
namespace = "<tenancy-namespace>"
```

Same pattern for `cluster-rdma/backend.hcl` and `cluster-cross-region/backend.hcl`, just changing the key prefix.

### GitHub Secrets Required

| Secret | Description |
|--------|-------------|
| `OCI_USER_OCID` | OCI user OCID for API key auth |
| `OCI_TENANCY_OCID` | OCI tenancy OCID |
| `OCI_COMPARTMENT_OCID` | Compartment for all resources |
| `OCI_FINGERPRINT` | API key fingerprint |
| `OCI_PRIVATE_KEY` | PEM-encoded API signing key |
| `OCI_SSH_PUBLIC_KEY` | SSH public key (authorized_keys on instances) |
| `OCI_SSH_PRIVATE_KEY` | SSH private key for Ansible/deploy |
| `OCI_S3_ACCESS_KEY` | Customer Secret Key access key (for state backend) |
| `OCI_S3_SECRET_KEY` | Customer Secret Key secret (for state backend) |

---

## Migration Plan

### Step 1: Bootstrap state bucket (15 min)

Create the Object Storage bucket and enable versioning. One-time script.

### Step 2: Migrate provider.tf (15 min)

Switch `backend "local"` to `backend "oci"`. Run `terraform init -migrate-state` to push existing state to the bucket.

### Step 3: Create backend.hcl per env (10 min)

Three files, one per environment, pointing to different state keys in the same bucket.

### Step 4: Add GitHub Actions workflows (20 min)

Two YAML files: `terraform-plan.yml` and `deploy.yml`.

### Step 5: Configure GitHub secrets (10 min)

Add OCI API key and SSH key as repository secrets.

### Step 6: Test the loop (15 min)

Open a PR with a small infra change, verify plan posts as comment. Merge, verify deploy runs, smoke test passes, dashboard URL appears.

**Total: ~90 minutes with CC.**

---

## Demo Script

For FSI CTO audience:

1. "Here's our exchange running live on OCI bare metal." (show dashboard with live order flow)
2. "Watch what happens when I open a PR to change the topology." (open PR switching from single-node to cluster-rdma)
3. "Terraform plan runs automatically and posts the diff." (show PR comment with plan)
4. "I merge. Zero manual steps from here." (merge the PR)
5. "GitHub Actions deploys to OCI... builds, provisions, deploys, smoke tests." (show Actions run)
6. "Done. Dashboard URL posted. Same exchange, now on bare metal with RDMA cluster networking." (click the URL)
7. "One config change. One merge. Production topology change in under 10 minutes."

---

## Open Questions

1. **State bucket compartment**: Use the same compartment as compute, or a dedicated `infrastructure` compartment?
2. **Terraform v1.12 availability**: Need to verify the `backend "oci"` is GA and not just preview. Fallback: S3-compatible backend with pre-authenticated requests.
3. **Ansible inventory generation**: Currently manual. Should Terraform output a dynamic inventory file, or should Ansible use the OCI dynamic inventory plugin?
4. **CDP key deployment**: Currently file-based. OCI Vault integration should be part of the Ansible provisioning role (not this pipeline doc, but related).
