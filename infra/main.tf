# DiscLab's cloud tier: the APIs it needs, the image registry, two service accounts and the Cloud Run service.

locals {
  apis = [
    "artifactregistry.googleapis.com",
    "cloudbuild.googleapis.com",
    "firebaserules.googleapis.com",
    "firestore.googleapis.com",
    "iam.googleapis.com",
    "logging.googleapis.com",
    "run.googleapis.com",
    "storage.googleapis.com",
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

# The identity the service runs as.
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

# Lets the build write its log.
resource "google_project_iam_member" "build" {
  for_each = toset(["roles/logging.logWriter"])
  project  = var.project_id
  role     = each.value
  member   = "serviceAccount:${google_service_account.build.email}"
}

# The bucket of the sources that Cloud Build's uploads stage; it deletes them after a week.
resource "google_storage_bucket" "build_source" {
  name                        = "${var.project_id}-build-source"
  location                    = var.region
  uniform_bucket_level_access = true
  force_destroy               = true

  lifecycle_rule {
    condition {
      age = 7
    }
    action {
      type = "Delete"
    }
  }

  depends_on = [google_project_service.api]
}

# Lets the build read the uploaded sources, and no other bucket.
resource "google_storage_bucket_iam_member" "build_source" {
  bucket = google_storage_bucket.build_source.name
  role   = "roles/storage.objectViewer"
  member = "serviceAccount:${google_service_account.build.email}"
}

# The Firestore database of the saved results, which only the service reaches.
resource "google_firestore_database" "results" {
  name                    = "(default)"
  location_id             = var.region
  type                    = "FIRESTORE_NATIVE"
  delete_protection_state = "DELETE_PROTECTION_DISABLED"
  deletion_policy         = "DELETE"
  depends_on              = [google_project_service.api]
}

# Leaves the saved bodies out of Firestore's single-field indexes.
resource "google_firestore_field" "result_body" {
  database   = google_firestore_database.results.name
  collection = "results"
  field      = "body"

  index_config {}
}

# Refuses every client of the database; the service's own account isn't bound by these rules.
resource "google_firebaserules_ruleset" "firestore" {
  source {
    files {
      name    = "firestore.rules"
      content = <<-EOT
        rules_version = '2';
        service cloud.firestore {
          match /databases/{database}/documents {
            match /{document=**} {
              allow read, write: if false;
            }
          }
        }
      EOT
    }
  }

  depends_on = [google_firestore_database.results]
}

resource "google_firebaserules_release" "firestore" {
  name         = "cloud.firestore"
  ruleset_name = "projects/${var.project_id}/rulesets/${google_firebaserules_ruleset.firestore.name}"
}

# Lets the service read and write the saved results.
resource "google_project_iam_member" "run_datastore" {
  project = var.project_id
  role    = "roles/datastore.user"
  member  = "serviceAccount:${google_service_account.run.email}"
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
