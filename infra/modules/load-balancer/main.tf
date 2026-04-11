# --- MCP Load Balancer ---
# Terminates TLS and proxies to the MCP server on the exchange instance.

resource "oci_load_balancer_load_balancer" "mcp" {
  compartment_id = var.compartment_ocid
  display_name   = "machu-picchu-mcp-lb"
  shape          = "flexible"
  is_private     = false
  freeform_tags  = var.tags

  subnet_ids = [var.subnet_id]

  shape_details {
    minimum_bandwidth_in_mbps = 10
    maximum_bandwidth_in_mbps = 100
  }
}

# --- Backend Set ---

resource "oci_load_balancer_backend_set" "mcp" {
  load_balancer_id = oci_load_balancer_load_balancer.mcp.id
  name             = "mcp-backend-set"
  policy           = "ROUND_ROBIN"

  health_checker {
    protocol          = "HTTP"
    url_path          = "/health"
    port              = var.backend_port
    interval_ms       = 10000
    timeout_in_millis = 5000
    retries           = 3
  }
}

resource "oci_load_balancer_backend" "mcp" {
  load_balancer_id = oci_load_balancer_load_balancer.mcp.id
  backendset_name  = oci_load_balancer_backend_set.mcp.name
  ip_address       = var.backend_ip
  port             = var.backend_port
}

# --- HTTPS Listener (when certificate is provided) ---

resource "oci_load_balancer_listener" "https" {
  count = var.certificate_id != "" ? 1 : 0

  load_balancer_id         = oci_load_balancer_load_balancer.mcp.id
  name                     = "mcp-https-listener"
  default_backend_set_name = oci_load_balancer_backend_set.mcp.name
  port                     = 443
  protocol                 = "HTTP"

  ssl_configuration {
    certificate_ids                  = [var.certificate_id]
    protocols                        = ["TLSv1.2", "TLSv1.3"]
    server_order_preference          = "ENABLED"
    verify_peer_certificate          = false
  }
}

# --- HTTP Listener (always created, redirects to HTTPS when cert exists) ---

resource "oci_load_balancer_listener" "http" {
  load_balancer_id         = oci_load_balancer_load_balancer.mcp.id
  name                     = "mcp-http-listener"
  default_backend_set_name = oci_load_balancer_backend_set.mcp.name
  port                     = 80
  protocol                 = "HTTP"
  rule_set_names           = var.certificate_id != "" ? [oci_load_balancer_rule_set.redirect_to_https[0].name] : []
}

# When a certificate is provided, redirect HTTP to HTTPS
resource "oci_load_balancer_rule_set" "redirect_to_https" {
  count = var.certificate_id != "" ? 1 : 0

  load_balancer_id = oci_load_balancer_load_balancer.mcp.id
  name             = "redirect-to-https"

  items {
    action      = "REDIRECT"
    description = "Redirect HTTP to HTTPS"

    redirect_uri {
      protocol = "HTTPS"
      port     = 443
    }

    conditions {
      attribute_name  = "PATH"
      attribute_value = "/"
      operator        = "PREFIX_MATCH"
    }
  }
}
