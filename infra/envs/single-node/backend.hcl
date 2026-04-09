# S3-compatible backend for OCI Object Storage
# Replace <namespace> with your tenancy's Object Storage namespace
# (run: oci os ns get --query 'data' --raw-output)
bucket    = "machu-picchu-tfstate"
key       = "single-node/terraform.tfstate"
region    = "us-phoenix-1"
endpoints = { s3 = "https://oraclejamescalise.compat.objectstorage.us-phoenix-1.oraclecloud.com" }
