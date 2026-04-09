# S3-compatible backend for OCI Object Storage
bucket    = "machu-picchu-tfstate"
key       = "cluster-cross-region/terraform.tfstate"
region    = "us-phoenix-1"
endpoints = { s3 = "https://oraclejamescalise.compat.objectstorage.us-phoenix-1.oraclecloud.com" }
