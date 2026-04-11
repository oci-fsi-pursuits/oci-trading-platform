output "exchange_public_ip" {
  description = "Public IP of the matching engine instance"
  value       = module.exchange.public_ip
}

output "exchange_private_ip" {
  description = "Private IP of the matching engine instance"
  value       = module.exchange.private_ip
}

output "loadgen_public_ip" {
  description = "Public IP of the load generator instance"
  value       = var.deploy_loadgen ? module.load_generator[0].public_ip : null
}

output "loadgen_private_ip" {
  description = "Private IP of the load generator instance"
  value       = var.deploy_loadgen ? module.load_generator[0].private_ip : null
}

output "dashboard_public_ip" {
  description = "Public IP of the dashboard VM"
  value       = module.dashboard.public_ip
}

output "dashboard_private_ip" {
  description = "Private IP of the dashboard VM"
  value       = module.dashboard.private_ip
}

output "vcn_id" {
  description = "OCID of the VCN"
  value       = module.networking.vcn_id
}

output "dashboard_url" {
  description = "URL for the dashboard web UI"
  value       = "http://${module.dashboard.public_ip}"
}

output "image_id" {
  description = "Resolved OS image OCID — pin this in terraform.tfvars to prevent drift"
  value       = local.image_id
}

# Ansible inventory helper
output "ansible_inventory" {
  description = "JSON inventory for Ansible dynamic inventory"
  value = jsonencode({
    exchange = {
      hosts = [module.exchange.public_ip]
      vars = {
        private_ip   = module.exchange.private_ip
        ansible_user = "opc"
      }
    }
    loadgen = {
      hosts = var.deploy_loadgen ? [module.load_generator[0].public_ip] : []
      vars = {
        private_ip   = var.deploy_loadgen ? module.load_generator[0].private_ip : null
        ansible_user = "opc"
      }
    }
    dashboard = {
      hosts = [module.dashboard.public_ip]
      vars = {
        private_ip   = module.dashboard.private_ip
        ansible_user = "opc"
        exchange_ip  = module.exchange.private_ip
      }
    }
  })
  sensitive = false
}

output "mcp_lb_public_ip" {
  description = "Public IP of the MCP load balancer"
  value       = var.deploy_mcp_lb ? module.mcp_load_balancer[0].public_ip : null
}

output "mcp_server_url" {
  description = "Public URL for the MCP server (Streamable HTTP)"
  value       = var.deploy_mcp_lb ? "${var.mcp_certificate_id != "" ? "https" : "http"}://${module.mcp_load_balancer[0].public_ip[0].ip_address}/mcp" : "http://${module.exchange.public_ip}:3000/mcp"
}
