output "instance_id" {
  description = "OCID of the instance"
  value       = oci_core_instance.this.id
}

output "public_ip" {
  description = "Public IP address"
  value       = oci_core_instance.this.public_ip
}

output "private_ip" {
  description = "Private IP address"
  value       = oci_core_instance.this.private_ip
}
