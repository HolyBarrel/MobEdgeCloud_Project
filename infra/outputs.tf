output "image_base" {
  description = "The image's name in the registry, without its tag."
  value       = local.image_base
}

output "build_source_bucket" {
  description = "The bucket that Cloud Build's uploads stage their sources in."
  value       = google_storage_bucket.build_source.name
}

output "build_service_account" {
  description = "The service account that Cloud Build builds the image as."
  value       = google_service_account.build.id
}

output "service_url" {
  description = "The service's address, once it exists."
  value       = one(google_cloud_run_v2_service.api[*].uri)
}

output "load_balancer_url" {
  description = "The load balancer's address, while it exists; it answers once its certificate is active."
  value       = local.balancers == 1 ? "https://${local.balancer_host}" : null
}
