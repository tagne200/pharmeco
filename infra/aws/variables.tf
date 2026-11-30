variable "region" {
  description = "Région AWS (eu-west-3 Paris : latence raisonnable depuis l'Afrique centrale)."
  type        = string
  default     = "eu-west-3"
}

variable "environment" {
  description = "Nom de l'environnement (demo, staging, prod)."
  type        = string
  default     = "demo"
}

variable "image_tag" {
  description = "Tag des images à déployer (SHA git poussé par le workflow de déploiement)."
  type        = string
}

variable "db_instance_class" {
  type    = string
  default = "db.t4g.micro"
}

variable "demo_enabled" {
  description = "Charge les données fictives au premier démarrage. Toujours false hors démonstration."
  type        = bool
  default     = true
}

variable "certificate_arn" {
  description = "Certificat ACM pour HTTPS. Vide : HTTP seul (démonstration courte uniquement)."
  type        = string
  default     = ""
}
