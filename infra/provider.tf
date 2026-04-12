terraform {
  required_version = ">= 1.5.0"

  required_providers {
    oci = {
      source  = "oracle/oci"
      version = "~> 6.0"
    }
    tls = {
      source  = "hashicorp/tls"
      version = "~> 4.0"
    }
  }

  # OCI Object Storage via S3-compatible API.
  # Config values come from envs/<env>/backend.hcl
  # Auth via AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY (OCI Customer Secret Key)
  backend "s3" {
    skip_region_validation      = true
    skip_credentials_validation = true
    skip_metadata_api_check     = true
    skip_requesting_account_id  = true
    skip_s3_checksum            = true
    use_path_style              = true
  }
}

provider "oci" {
  tenancy_ocid = var.tenancy_ocid
  region       = var.region
  # Auth via ~/.oci/config or environment variables
}
