# DiscLab's cloud tier: the APIs it needs, the image registry, two service accounts and the Cloud Run service.

locals {
  apis = [
    "artifactregistry.googleapis.com",
    "cloudbuild.googleapis.com",
    "iam.googleapis.com",
    "logging.googleapis.com",
    "run.googleapis.com",
  ]
  image_base = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.disclab.repository_id}/server"
}

resource "google_project_service" "api" {
  for_each           = toset(local.apis)
  service            = each.value
  disable_on_destroy = false
}

resource "google_artifact_registry_repository" "disclab" {
  repository_id = "disclab"
  location      = var.region
  format        = "DOCKER"
  description   = "The images of DiscLab's throw API."

  # Keeps the three newest images and deletes older ones.
  cleanup_policy_dry_run = false
  cleanup_policies {
    id     = "keep-newest-3"
    action = "KEEP"
    most_recent_versions {
      keep_count = 3
    }
  }
  cleanup_policies {
    id     = "delete-older"
    action = "DELETE"
    condition {
      tag_state = "ANY"
    }
  }

  depends_on = [google_project_service.api]
}

# The identity the service runs as; it holds no roles until the service needs one.
resource "google_service_account" "run" {
  account_id   = "disclab-run"
  display_name = "DiscLab throw API"
  depends_on   = [google_project_service.api]
}

# The identity Cloud Build builds the image as.
resource "google_service_account" "build" {
  account_id   = "disclab-build"
  display_name = "DiscLab image build"
  depends_on   = [google_project_service.api]
}

resource "google_artifact_registry_repository_iam_member" "build_push" {
  repository = google_artifact_registry_repository.disclab.name
  location   = var.region
  role       = "roles/artifactregistry.writer"
  member     = "serviceAccount:${google_service_account.build.email}"
}

# Lets the build write its log and read the uploaded source.
resource "google_project_iam_member" "build" {
  for_each = toset(["roles/logging.logWriter", "roles/storage.objectViewer"])
  project  = var.project_id
  role     = each.value
  member   = "serviceAccount:${google_service_account.build.email}"
}

resource "google_cloud_run_v2_service" "api" {
  count               = var.image_tag == "" ? 0 : 1
  name                = "disclab-api"
  location            = var.region
  ingress             = "INGRESS_TRAFFIC_ALL"
  deletion_protection = false
  # The service checks each request's Firebase token itself, so Cloud Run lets every caller reach it.
  invoker_iam_disabled = true

  template {
    service_account                  = google_service_account.run.email
    max_instance_request_concurrency = 20
    timeout                          = "30s"

    scaling {
      min_instance_count = 0
      max_instance_count = var.max_instances
    }

    containers {
      image = "${local.image_base}:${var.image_tag}"
      ports {
        container_port = 8080
      }
      env {
        name  = "FIREBASE_PROJECT"
        value = var.project_id
      }
      resources {
        limits = {
          cpu    = "1"
          memory = "512Mi"
        }
        cpu_idle          = true
        startup_cpu_boost = true
      }
      # Checks the health route every second, for up to 30 s, before a new instance takes requests.
      startup_probe {
        initial_delay_seconds = 0
        period_seconds        = 1
        timeout_seconds       = 1
        failure_threshold     = 30
        http_get {
          path = "/v1/health"
        }
      }
    }
  }

  depends_on = [google_project_service.api]
}
