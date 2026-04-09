terraform {
  required_version = ">= 1.5.0"

  required_providers {
    oci = {
      source  = "oracle/oci"
      version = "~> 6.0"
    }
  }

  # Local backend for initial deployment. Migrate to S3-compatible
  # OCI Object Storage backend once the bucket is provisioned.
  backend "local" {
    path = "terraform.tfstate"
  }
}

provider "oci" {
  tenancy_ocid = var.tenancy_ocid
  region       = var.region
  # Auth via ~/.oci/config or environment variables
}
