# --- Data Sources ---

data "oci_identity_availability_domains" "ads" {
  compartment_id = var.tenancy_ocid
}

data "oci_core_images" "oracle_linux" {
  compartment_id           = var.compartment_ocid
  operating_system         = "Oracle Linux"
  operating_system_version = "9"
  shape                    = var.exchange_shape
  sort_by                  = "TIMECREATED"
  sort_order               = "DESC"
}

locals {
  ad_name  = data.oci_identity_availability_domains.ads.availability_domains[0].name
  image_id = var.image_id != null ? var.image_id : data.oci_core_images.oracle_linux.images[0].id

  tags = {
    Project     = "machu-picchu"
    Environment = var.environment
    ManagedBy   = "terraform"
  }
}

# --- Networking ---

module "networking" {
  source = "./modules/networking"

  compartment_ocid      = var.compartment_ocid
  vcn_cidr              = var.vcn_cidr
  exchange_subnet_cidr  = var.exchange_subnet_cidr
  dashboard_subnet_cidr = var.dashboard_subnet_cidr
  environment           = var.environment
  tags                  = local.tags
}

# --- Matching Engine (Bare Metal) ---

module "exchange" {
  source = "./modules/compute"

  compartment_ocid = var.compartment_ocid
  ad_name          = local.ad_name
  subnet_id        = module.networking.exchange_subnet_id
  shape            = var.exchange_shape
  ocpus            = var.exchange_ocpus
  memory_gb        = var.exchange_memory_gb
  image_id         = local.image_id
  ssh_public_key   = var.ssh_public_key
  instance_name    = "machu-picchu-exchange"
  tags             = local.tags
}

# --- Load Generator (Bare Metal) ---

module "load_generator" {
  source = "./modules/compute"
  count  = var.deploy_loadgen ? 1 : 0

  compartment_ocid = var.compartment_ocid
  ad_name          = local.ad_name
  subnet_id        = module.networking.exchange_subnet_id
  shape            = var.loadgen_shape
  ocpus            = var.loadgen_ocpus
  memory_gb        = var.loadgen_memory_gb
  image_id         = local.image_id
  ssh_public_key   = var.ssh_public_key
  instance_name    = "machu-picchu-loadgen"
  tags             = local.tags
}

# --- Dashboard VM ---

module "dashboard" {
  source = "./modules/compute"

  compartment_ocid = var.compartment_ocid
  ad_name          = local.ad_name
  subnet_id        = module.networking.dashboard_subnet_id
  shape            = var.dashboard_shape
  ocpus            = var.dashboard_ocpus
  memory_gb        = var.dashboard_memory_gb
  image_id         = local.image_id
  ssh_public_key   = var.ssh_public_key
  instance_name    = "machu-picchu-dashboard"
  tags             = local.tags
}

# --- MCP Load Balancer ---

module "mcp_load_balancer" {
  source = "./modules/load-balancer"
  count  = var.deploy_mcp_lb ? 1 : 0

  compartment_ocid = var.compartment_ocid
  subnet_id        = module.networking.exchange_subnet_id
  backend_ip       = module.exchange.private_ip
  backend_port     = 3000
  certificate_id   = var.mcp_certificate_id
  tags             = local.tags
}
