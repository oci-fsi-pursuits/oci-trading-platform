# RDMA cluster — Phase 2 latency benchmark
# Same-AD cluster network with RoCE v2 for sub-microsecond Aeron transport

environment           = "cluster-rdma"
region                = "us-ashburn-1"
vcn_cidr              = "10.1.0.0/16"
exchange_subnet_cidr  = "10.1.1.0/24"
dashboard_subnet_cidr = "10.1.2.0/24"

# Shapes
exchange_shape      = "BM.Optimized3.36"
loadgen_shape       = "BM.HPC.E5"
dashboard_shape     = "VM.Standard.E5.Flex"
dashboard_ocpus     = 8
dashboard_memory_gb = 64

deploy_loadgen = true
