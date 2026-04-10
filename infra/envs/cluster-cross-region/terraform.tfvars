# Cross-region cluster — Phase 3 failover demo
# Multi-region Aeron Cluster for HA demonstration

environment           = "cluster-xregion"
region                = "us-ashburn-1"
vcn_cidr              = "10.2.0.0/16"
exchange_subnet_cidr  = "10.2.1.0/24"
dashboard_subnet_cidr = "10.2.2.0/24"

# Shapes
exchange_shape      = "BM.Optimized3.36"
loadgen_shape       = "BM.HPC.E5"
dashboard_shape     = "VM.Standard.E5.Flex"
dashboard_ocpus     = 8
dashboard_memory_gb = 64

deploy_loadgen = true
