variable "compartment_ocid" {
  description = "OCID of the compartment"
  type        = string
}

variable "ad_name" {
  description = "Availability domain name"
  type        = string
}

variable "subnet_id" {
  description = "OCID of the subnet"
  type        = string
}

variable "shape" {
  description = "Compute shape"
  type        = string
}

variable "ocpus" {
  description = "OCPUs for flex shape"
  type        = number
  default     = null
}

variable "memory_gb" {
  description = "Memory in GB for flex shape"
  type        = number
  default     = null
}

variable "image_id" {
  description = "OCID of the OS image"
  type        = string
}

variable "ssh_public_key" {
  description = "SSH public key for instance access"
  type        = string
}

variable "instance_name" {
  description = "Display name for the instance"
  type        = string
}

variable "tags" {
  description = "Resource tags"
  type        = map(string)
}
