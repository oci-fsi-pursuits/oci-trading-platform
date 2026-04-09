variable "compartment_ocid" {
  description = "OCID of the compartment"
  type        = string
}

variable "vcn_cidr" {
  description = "CIDR block for the VCN"
  type        = string
}

variable "exchange_subnet_cidr" {
  description = "CIDR for exchange subnet"
  type        = string
}

variable "dashboard_subnet_cidr" {
  description = "CIDR for dashboard subnet"
  type        = string
}

variable "environment" {
  description = "Environment name"
  type        = string
}

variable "tags" {
  description = "Resource tags"
  type        = map(string)
}
