# An external HTTPS load balancer in front of the Cloud Run service, which exists while load_balancer
# is true. The service keeps its own address, so nothing depends on the load balancer.

locals {
  # The load balancer needs the service behind it.
  balancers = var.load_balancer && var.image_tag != "" ? 1 : 0
  # sslip.io answers a name that holds an IP address with that address, so the certificate needs no
  # domain of the project's own.
  balancer_host = one([for a in google_compute_global_address.api : "${replace(a.address, ".", "-")}.sslip.io"])
}

resource "google_project_service" "compute" {
  count              = local.balancers
  service            = "compute.googleapis.com"
  disable_on_destroy = false
}

# The address that the load balancer answers on, which names its certificate.
resource "google_compute_global_address" "api" {
  count      = local.balancers
  name       = "disclab-api"
  depends_on = [google_project_service.compute]
}

# The Cloud Run service as a backend.
resource "google_compute_region_network_endpoint_group" "api" {
  count                 = local.balancers
  name                  = "disclab-api"
  region                = var.region
  network_endpoint_type = "SERVERLESS"
  cloud_run {
    service = google_cloud_run_v2_service.api[0].name
  }
  depends_on = [google_project_service.compute]
}

resource "google_compute_backend_service" "api" {
  count                 = local.balancers
  name                  = "disclab-api"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  protocol              = "HTTPS"
  backend {
    group = google_compute_region_network_endpoint_group.api[0].id
  }
  # Logs every request, which shows that it came through the load balancer.
  log_config {
    enable      = true
    sample_rate = 1.0
  }
}

resource "google_compute_url_map" "api" {
  count           = local.balancers
  name            = "disclab-api"
  default_service = google_compute_backend_service.api[0].id
}

# Google issues and renews the certificate once the name leads to the forwarding rule below.
resource "google_compute_managed_ssl_certificate" "api" {
  count = local.balancers
  name  = "disclab-api"
  managed {
    domains = [local.balancer_host]
  }
}

resource "google_compute_target_https_proxy" "api" {
  count            = local.balancers
  name             = "disclab-api"
  url_map          = google_compute_url_map.api[0].id
  ssl_certificates = [google_compute_managed_ssl_certificate.api[0].id]
}

# HTTPS only: the requests carry sign-in tokens, so port 80 stays closed.
resource "google_compute_global_forwarding_rule" "api" {
  count                 = local.balancers
  name                  = "disclab-api"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  ip_address            = google_compute_global_address.api[0].id
  port_range            = "443"
  target                = google_compute_target_https_proxy.api[0].id
}
