output "vcn_id" {
  description = "OCID of the VCN"
  value       = oci_core_vcn.main.id
}

output "exchange_subnet_id" {
  description = "OCID of the exchange subnet"
  value       = oci_core_subnet.exchange.id
}

output "dashboard_subnet_id" {
  description = "OCID of the dashboard subnet"
  value       = oci_core_subnet.dashboard.id
}
