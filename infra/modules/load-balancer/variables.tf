variable "compartment_ocid" {
  description = "OCID of the compartment"
  type        = string
}

variable "subnet_id" {
  description = "OCID of the subnet for the load balancer"
  type        = string
}

variable "backend_ip" {
  description = "Private IP of the MCP server backend"
  type        = string
}

variable "backend_port" {
  description = "Port the MCP server listens on"
  type        = number
  default     = 3000
}

variable "certificate_id" {
  description = "OCID of the OCI certificate for HTTPS. If empty, HTTPS listener is not created."
  type        = string
  default     = ""
}

variable "tags" {
  description = "Freeform tags for all resources"
  type        = map(string)
  default     = {}
}
