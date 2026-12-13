terraform {
  required_version = ">= 1.6"
  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 8.12"
    }
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
  # Bills the APIs that a user's sign-in calls, such as Firebase Rules, to the project.
  user_project_override = true
  billing_project       = var.project_id
}
