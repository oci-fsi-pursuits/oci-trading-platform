# Benchmark spike — Phase 0.5
# Minimal deployment: BM.Optimized3.36 + load gen, no dashboard
# Goal: prove sub-100µs P99 matching latency on OCI bare metal

environment           = "benchmark"
region                = "us-ashburn-1"
vcn_cidr              = "10.3.0.0/16"
exchange_subnet_cidr  = "10.3.1.0/24"
dashboard_subnet_cidr = "10.3.2.0/24"

# Bare metal shapes — fixed config, no ocpus/memory needed
exchange_shape      = "BM.Optimized3.36"
loadgen_shape       = "BM.HPC.E5"
dashboard_shape     = "VM.Standard.E5.Flex"
dashboard_ocpus     = 4
dashboard_memory_gb = 32

deploy_loadgen = true
