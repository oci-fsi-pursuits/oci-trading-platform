# --- VCN ---

resource "oci_core_vcn" "main" {
  compartment_id = var.compartment_ocid
  cidr_blocks    = [var.vcn_cidr]
  display_name   = "machu-picchu-vcn"
  dns_label      = "machupicchu"
  freeform_tags  = var.tags
}

# --- Gateways ---

resource "oci_core_internet_gateway" "main" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-igw"
  enabled        = true
  freeform_tags  = var.tags
}

resource "oci_core_nat_gateway" "main" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-natgw"
  freeform_tags  = var.tags
}

data "oci_core_services" "all" {
  filter {
    name   = "name"
    values = ["All .* Services In Oracle Services Network"]
    regex  = true
  }
}

resource "oci_core_service_gateway" "main" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-sgw"
  freeform_tags  = var.tags

  services {
    service_id = data.oci_core_services.all.services[0].id
  }
}

# --- Route Tables ---

resource "oci_core_route_table" "public" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-public-rt"
  freeform_tags  = var.tags

  route_rules {
    network_entity_id = oci_core_internet_gateway.main.id
    destination       = "0.0.0.0/0"
    destination_type  = "CIDR_BLOCK"
  }
}

resource "oci_core_route_table" "private" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-private-rt"
  freeform_tags  = var.tags

  route_rules {
    network_entity_id = oci_core_nat_gateway.main.id
    destination       = "0.0.0.0/0"
    destination_type  = "CIDR_BLOCK"
  }

  route_rules {
    network_entity_id = oci_core_service_gateway.main.id
    destination       = data.oci_core_services.all.services[0].cidr_block
    destination_type  = "SERVICE_CIDR_BLOCK"
  }
}

# --- Security Lists ---

resource "oci_core_security_list" "exchange" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-exchange-sl"
  freeform_tags  = var.tags

  # Egress: allow all outbound
  egress_security_rules {
    destination = "0.0.0.0/0"
    protocol    = "all"
    stateless   = false
  }

  # SSH
  ingress_security_rules {
    source    = "0.0.0.0/0"
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 22
      max = 22
    }
  }

  # Aeron UDP — intra-subnet for media driver transport
  ingress_security_rules {
    source    = var.exchange_subnet_cidr
    protocol  = "17"
    stateless = false
  }

  # Aeron UDP — from dashboard subnet (ws-bridge connecting to exchange)
  ingress_security_rules {
    source    = var.dashboard_subnet_cidr
    protocol  = "17"
    stateless = false
  }

  # WebSocket bridge (8080) — from dashboard subnet
  ingress_security_rules {
    source    = var.dashboard_subnet_cidr
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 8080
      max = 8080
    }
  }

  # MCP server (3000) — from LB subnet for health checks and proxied requests
  ingress_security_rules {
    source    = var.vcn_cidr
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 3000
      max = 3000
    }
  }

  # MCP Load Balancer HTTP (80) — public ingress for LB
  ingress_security_rules {
    source    = "0.0.0.0/0"
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 80
      max = 80
    }
  }

  # MCP Load Balancer HTTPS (443) — public ingress for LB
  ingress_security_rules {
    source    = "0.0.0.0/0"
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 443
      max = 443
    }
  }

  # ICMP from VCN
  ingress_security_rules {
    source    = var.vcn_cidr
    protocol  = "1"
    stateless = false
  }
}

resource "oci_core_security_list" "dashboard" {
  compartment_id = var.compartment_ocid
  vcn_id         = oci_core_vcn.main.id
  display_name   = "machu-picchu-dashboard-sl"
  freeform_tags  = var.tags

  # Egress: HTTPS for package installs
  egress_security_rules {
    destination = "0.0.0.0/0"
    protocol    = "6"
    stateless   = false
    tcp_options {
      min = 443
      max = 443
    }
  }

  # Egress: HTTP for yum mirrors
  egress_security_rules {
    destination = "0.0.0.0/0"
    protocol    = "6"
    stateless   = false
    tcp_options {
      min = 80
      max = 80
    }
  }

  # Egress: WebSocket bridge TCP 8080 to exchange subnet
  egress_security_rules {
    destination = var.exchange_subnet_cidr
    protocol    = "6"
    stateless   = false
    tcp_options {
      min = 8080
      max = 8080
    }
  }

  # Egress: Aeron UDP to exchange subnet
  egress_security_rules {
    destination = var.exchange_subnet_cidr
    protocol    = "17"
    stateless   = false
  }

  # Egress: OCI services via service gateway
  egress_security_rules {
    destination      = data.oci_core_services.all.services[0].cidr_block
    destination_type = "SERVICE_CIDR_BLOCK"
    protocol         = "6"
    stateless        = false
  }

  # SSH
  ingress_security_rules {
    source    = "0.0.0.0/0"
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 22
      max = 22
    }
  }

  # HTTP — dashboard web UI
  ingress_security_rules {
    source    = "0.0.0.0/0"
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 80
      max = 80
    }
  }

  # HTTPS — dashboard web UI
  ingress_security_rules {
    source    = "0.0.0.0/0"
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 443
      max = 443
    }
  }

  # WebSocket bridge (8080) — from VCN only (nginx proxies locally)
  ingress_security_rules {
    source    = var.vcn_cidr
    protocol  = "6"
    stateless = false
    tcp_options {
      min = 8080
      max = 8080
    }
  }

  # ICMP from VCN
  ingress_security_rules {
    source    = var.vcn_cidr
    protocol  = "1"
    stateless = false
  }
}

# --- Subnets ---

resource "oci_core_subnet" "exchange" {
  compartment_id             = var.compartment_ocid
  vcn_id                     = oci_core_vcn.main.id
  cidr_block                 = var.exchange_subnet_cidr
  display_name               = "machu-picchu-exchange-subnet"
  dns_label                  = "exchange"
  route_table_id             = oci_core_route_table.public.id
  security_list_ids          = [oci_core_security_list.exchange.id]
  prohibit_public_ip_on_vnic = false
  freeform_tags              = var.tags
}

resource "oci_core_subnet" "dashboard" {
  compartment_id             = var.compartment_ocid
  vcn_id                     = oci_core_vcn.main.id
  cidr_block                 = var.dashboard_subnet_cidr
  display_name               = "machu-picchu-dashboard-subnet"
  dns_label                  = "dashboard"
  route_table_id             = oci_core_route_table.public.id
  security_list_ids          = [oci_core_security_list.dashboard.id]
  prohibit_public_ip_on_vnic = false
  freeform_tags              = var.tags
}
