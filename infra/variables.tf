variable "tenancy_ocid" {
  description = "OCID of the OCI tenancy"
  type        = string
}

variable "compartment_ocid" {
  description = "OCID of the compartment for all resources"
  type        = string
}

variable "region" {
  description = "OCI region identifier"
  type        = string
  default     = "us-phoenix-1"
}

variable "ssh_public_key" {
  description = "SSH public key for instance access"
  type        = string
  sensitive   = true
}

variable "ssh_private_key_path" {
  description = "Path to SSH private key for Ansible"
  type        = string
  default     = "~/.ssh/id_rsa"
  sensitive   = true
}

variable "environment" {
  description = "Deployment environment name"
  type        = string
  default     = "dev"
}

variable "vcn_cidr" {
  description = "CIDR block for the VCN"
  type        = string
  default     = "10.0.0.0/16"
}

variable "exchange_subnet_cidr" {
  description = "CIDR for exchange subnet (bare metal)"
  type        = string
  default     = "10.0.1.0/24"
}

variable "dashboard_subnet_cidr" {
  description = "CIDR for dashboard subnet (VM)"
  type        = string
  default     = "10.0.2.0/24"
}

variable "image_id" {
  description = "Explicit OCID of the OS image. When set, the data source lookup is skipped. Pin this after first deploy to prevent image drift."
  type        = string
  default     = null
}

variable "exchange_shape" {
  description = "Shape for matching engine"
  type        = string
  default     = "VM.Standard.E5.Flex"
}

variable "exchange_ocpus" {
  description = "OCPUs for exchange (flex shape)"
  type        = number
  default     = 16
}

variable "exchange_memory_gb" {
  description = "Memory in GB for exchange (flex shape)"
  type        = number
  default     = 128
}

variable "loadgen_shape" {
  description = "Shape for load generator"
  type        = string
  default     = "VM.Standard.E5.Flex"
}

variable "loadgen_ocpus" {
  description = "OCPUs for load generator (flex shape)"
  type        = number
  default     = 8
}

variable "loadgen_memory_gb" {
  description = "Memory in GB for load generator (flex shape)"
  type        = number
  default     = 64
}

variable "dashboard_shape" {
  description = "Shape for dashboard VM"
  type        = string
  default     = "VM.Standard.E5.Flex"
}

variable "dashboard_ocpus" {
  description = "OCPUs for dashboard VM (flex shape)"
  type        = number
  default     = 8
}

variable "dashboard_memory_gb" {
  description = "Memory in GB for dashboard VM"
  type        = number
  default     = 64
}

variable "deploy_loadgen" {
  description = "Whether to deploy the load generator instance"
  type        = bool
  default     = true
}

variable "deploy_mcp_lb" {
  description = "Whether to deploy the MCP load balancer for HTTPS agent access"
  type        = bool
  default     = false
}

variable "mcp_certificate_id" {
  description = "OCID of the OCI certificate for MCP HTTPS. Leave empty to use HTTP-only LB."
  type        = string
  default     = ""
}

