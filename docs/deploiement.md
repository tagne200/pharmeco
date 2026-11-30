# Déploiement et exploitation

> Rien dans ce dépôt ne crée de ressource cloud automatiquement. Le déploiement AWS est **préparé** (Terraform +
> workflow manuel) mais n'a **pas été appliqué**. Il exige une décision explicite, car il est payant.

## 1. Lancement local (Docker Compose)

Prérequis : Docker Desktop (ou Docker Engine + Compose v2).

```bash
./scripts/init-env.sh            # Windows : powershell -ExecutionPolicy Bypass -File scripts/init-env.ps1
docker compose up -d --build --wait
node scripts/smoke-test.mjs      # facultatif : rejoue les critères d'acceptation
```

| Service | URL locale | Rôle |
|---|---|---|
| Application web | http://127.0.0.1:3000 (`MEDIFLUX_WEB_PORT`) | nginx : fichiers statiques + relais `/api` |
| API + Swagger UI | http://127.0.0.1:8095/swagger-ui.html (`MEDIFLUX_API_PORT`) | Spring Boot |
| PostgreSQL | non exposé | volume `db-data` |

Le mot de passe des comptes de démonstration est affiché par `init-env` et stocké dans `.env`
(`MEDIFLUX_DEMO_PASSWORD`). Réinitialiser complètement : `docker compose down -v`.

**Derrière un proxy ou un antivirus qui inspecte le TLS** (ex. analyse HTTPS d'Avast) : déposez le
certificat racine (`.crt`, format PEM) dans `backend/.build-certs/` et `frontend/.build-certs/`. Ces fichiers
sont ignorés par git et ne servent qu'à la construction des images.

### Développement sans Docker pour l'application

```bash
docker compose up -d db                            # base seule (exposez un port si besoin)
cd backend && ./mvnw spring-boot:run               # Java 21 ; variables MEDIFLUX_* dans l'environnement
cd frontend && npm ci && npm run dev               # http://localhost:5173, /api relayé vers :8080
```

## 2. Configuration des environnements

| Variable | Obligatoire | Description |
|---|---|---|
| `MEDIFLUX_DB_URL`, `MEDIFLUX_DB_USER`, `MEDIFLUX_DB_PASSWORD` | oui | Connexion PostgreSQL |
| `MEDIFLUX_JWT_SECRET` | oui | Clé HMAC Base64 ≥ 32 octets. Sa rotation invalide les sessions ouvertes |
| `MEDIFLUX_ALLOW_EPHEMERAL_SECRET` | non (`false`) | Développement uniquement : clé aléatoire si aucune n'est fournie |
| `MEDIFLUX_TOKEN_TTL` | non (`PT2H`) | Durée de session (ISO-8601) |
| `MEDIFLUX_DEMO_ENABLED` | non (`false`) | Charge les données fictives sur une base vide |
| `MEDIFLUX_DEMO_PASSWORD` | non | Mot de passe des comptes de démo ; vide = aléatoire, affiché une fois dans les journaux |
| `PORT` | non (`8080`) | Port HTTP du backend |
| `API_UPSTREAM` (frontend) | non (`backend:8080`) | Adresse du backend pour nginx |

## 3. Gestion des secrets

- Aucun secret n'est versionné : `.env`, `*.tfvars`, certificats et clés sont dans `.gitignore`, et la CI lance
  **gitleaks** sur chaque push.
- En local : `.env` généré aléatoirement par machine.
- Sur AWS : le mot de passe RDS est **géré par RDS** dans Secrets Manager (`manage_master_user_password`),
  la clé JWT est générée par Terraform et stockée dans Secrets Manager ; ECS les injecte au démarrage. L'état
  Terraform contient la clé JWT : il doit être stocké dans un bucket S3 chiffré à accès restreint.
- Le déploiement GitHub → AWS passe par **OIDC** (rôle IAM assumé), sans clé d'accès longue durée.

## 4. Sauvegardes et restauration

| Environnement | Sauvegarde | Restauration |
|---|---|---|
| Local | `docker compose exec db pg_dump -U mediflux -Fc mediflux > mediflux.dump` | `docker compose exec -T db pg_restore -U mediflux -d mediflux --clean < mediflux.dump` |
| AWS | Sauvegardes automatiques RDS, rétention 7 jours, restauration à un instant donné ; instantané final en `prod` | Console ou `aws rds restore-db-instance-to-point-in-time`, puis repointer `MEDIFLUX_DB_URL` |

Le journal des mouvements étant immuable, une restauration ne peut que « revenir en arrière » : vérifier ensuite
les saisies hors connexion en attente, qui seront resynchronisées sans doublon grâce aux `clientRequestId`.

## 5. Cible AWS (préparée, non appliquée)

```
Internet ─▶ ALB (80/443) ─▶ ECS Fargate : tâche [nginx (frontend) ─127.0.0.1─▶ Spring Boot] ─▶ RDS PostgreSQL 17 (privé)
                                    │                                              ▲
                                    └── CloudWatch Logs           Secrets Manager ─┘
```

Fichiers : [`infra/aws/`](../infra/aws) (validé par `terraform validate`), workflow
[`.github/workflows/deploy-aws.yml`](../.github/workflows/deploy-aws.yml) (déclenchement manuel, environnement
GitHub protégé par approbation).

**Ordre de grandeur du coût mensuel (eu-west-3, à vérifier avec AWS Pricing Calculator avant toute décision)** :
ALB ≈ 20 $, Fargate 0,5 vCPU / 1 Go en continu ≈ 18 $, RDS db.t4g.micro + 20 Go ≈ 15 $, adresses IPv4 publiques,
journaux et ECR quelques dollars : **≈ 55–65 $/mois**. Détruire l'environnement après une démonstration :
`terraform destroy`.

### Procédure (uniquement après accord explicite)

1. Configurer un état distant chiffré (bloc `backend "s3"` de `main.tf`).
2. `cp terraform.tfvars.example terraform.tfvars`, choisir la région et l'environnement.
3. Premier passage : `terraform apply -target=aws_ecr_repository.repo` (dépôts d'images seuls).
4. Construire et pousser les images taguées avec le SHA git, puis `terraform plan -var image_tag=<sha>`,
   relire le plan, puis `terraform apply`.
5. Créer un certificat ACM et renseigner `certificate_arn` avant toute exposition prolongée (HTTP seul sinon).
6. Pour les déploiements suivants : configurer le rôle OIDC et les variables GitHub (`AWS_REGION`,
   `AWS_DEPLOY_ROLE_ARN`, `ECS_CLUSTER`, `ECS_SERVICE`), puis lancer le workflow manuel.
7. En dehors d'une démonstration : `demo_enabled = false` et création des comptes par l'administrateur.

## 6. Points d'attention avant un usage réel

Ce prototype n'est pas prévu pour la production. Avant un usage réel il faudrait notamment : limitation du
débit sur `/api/auth/login`, verrouillage de compte, MFA pour l'administration, politique de mots de passe,
service worker pour un vrai fonctionnement hors ligne (l'application doit aujourd'hui avoir été chargée en ligne),
supervision et alertes, haute disponibilité (2 tâches, RDS Multi-AZ), et une revue de conformité sur la
protection des données.
