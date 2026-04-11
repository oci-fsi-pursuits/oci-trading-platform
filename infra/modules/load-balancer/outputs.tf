output "public_ip" {
  description = "Public IP addresses of the MCP load balancer"
  value       = oci_load_balancer_load_balancer.mcp.ip_address_details
}

output "lb_id" {
  description = "OCID of the MCP load balancer"
  value       = oci_load_balancer_load_balancer.mcp.id
}
