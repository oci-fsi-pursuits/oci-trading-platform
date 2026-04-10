# Single-node environment — Phase 1 vertical slice
# Exchange + load generator + dashboard on VM.Standard.E5.Flex

environment           = "single-node"
region                = "us-phoenix-1"
vcn_cidr              = "10.0.0.0/16"
exchange_subnet_cidr  = "10.0.1.0/24"
dashboard_subnet_cidr = "10.0.2.0/24"

# Shapes — using flex VMs (BM shapes require capacity reservations)
exchange_shape     = "VM.Standard.E5.Flex"
exchange_ocpus     = 16
exchange_memory_gb = 128

loadgen_shape     = "VM.Standard.E5.Flex"
loadgen_ocpus     = 8
loadgen_memory_gb = 64

dashboard_shape     = "VM.Standard.E5.Flex"
dashboard_ocpus     = 4
dashboard_memory_gb = 32

deploy_loadgen = true
