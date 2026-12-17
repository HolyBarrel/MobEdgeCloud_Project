variable "project_id" {
  description = "The Google Cloud project, which is also the Firebase project whose sign-in tokens the service accepts."
  type        = string
}

variable "region" {
  description = "The region of the registry and the service."
  type        = string
  default     = "europe-west8"
}

variable "image_tag" {
  description = "The tag of the server image in the registry; empty creates everything but the service."
  type        = string
  default     = ""
}

variable "load_balancer" {
  description = "Whether an external HTTPS load balancer stands in front of the service. It costs about 0.60 USD a day while it exists."
  type        = bool
  default     = false
}

variable "max_instances" {
  description = "The most instances the service runs at once."
  type        = number
  default     = 2
}
