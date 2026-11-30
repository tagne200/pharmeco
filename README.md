# MediFlux Cameroun

Suivi des stocks de produits de santé pour des centres de santé et leurs responsables de district :
quantités, lots, dates d'expiration, alertes de rupture, mouvements traçables et demandes de réapprovisionnement.

> **Prototype de portfolio.** Toutes les données sont **fictives**. Ce n'est pas un système officiel du ministère
> de la Santé ni d'un fournisseur de médicaments. Aucune donnée patient, aucun conseil clinique.

## Aperçu

Captures de l'application (données fictives) :

| Tableau de bord (gestionnaire) | Vue district |
|---|---|
| ![Tableau de bord](docs/images/tableau-de-bord.png) | ![Vue district](docs/images/vue-district.png) |

| Saisie d'une sortie (téléphone) | Détail d'une demande (téléphone, anglais) |
|---|---|
| <img src="docs/images/mobile-mouvement.png" alt="Formulaire de mouvement sur téléphone" width="300"> | <img src="docs/images/mobile-demande-en.png" alt="Détail d'une demande en anglais" width="300"> |

### Maquette de conception

Exploration visuelle réalisée en amont (identité « PharmEco »), qui n'est **pas** l'interface implémentée.
Les noms, centres et chiffres qui y figurent sont fictifs.

![Maquette de conception PharmEco](docs/images/maquette-pharmeco.png)

## Démarrage rapide

```bash
./scripts/init-env.sh              # Windows : powershell -ExecutionPolicy Bypass -File scripts/init-env.ps1
docker compose up -d --build --wait
```

Ouvrez http://127.0.0.1:3000 et connectez-vous avec un compte de démonstration ; le mot de passe commun est
affiché par `init-env` (et stocké dans `.env`, variable `MEDIFLUX_DEMO_PASSWORD`).

| Compte | Rôle | Périmètre |
|---|---|---|
| `stock.alpha`, `stock.beta`, `stock.gamma`, `stock.delta` | Gestionnaire de stock | Son centre |
| `district.a`, `district.b` | Responsable de district | Les centres de son district |
| `admin.demo` | Administrateur | Tout (lecture), administration |

API et Swagger UI : http://127.0.0.1:8095/swagger-ui.html. Test de bout en bout : `node scripts/smoke-test.mjs`.

## Fonctionnalités

- Authentification JWT, rôles et cloisonnement centre/district vérifiés côté serveur.
- Stock **calculé** à partir de mouvements immuables (entrée, sortie, ajustement motivé, correction traçable).
- Refus des sorties au-delà du disponible, même sous concurrence ; sorties interdites sur lot expiré.
- Alertes : rupture, stock faible (seuils par centre et produit), lots expirant ou expirés.
- Estimation indicative du risque de rupture, avec les données utilisées affichées (non clinique).
- Demandes de réapprovisionnement : brouillon → soumise → approuvée/rejetée → reçue, avec historique.
- Saisie hors connexion : file locale, identifiants idempotents, détection des doublons et conflits.
- Anomalies, journal d'audit, administration (comptes, centres, produits, paramètres).
- Interface FR/EN, responsive (téléphone, tablette, ordinateur), statuts toujours en texte + icône + couleur.

## Architecture

Monolithe modulaire ([ADR 0001](docs/adr/0001-monolithe-modulaire.md)).

| Couche | Technologies |
|---|---|
| Backend | Java 21, Spring Boot 4.1 (Web MVC, Security, Validation, JDBC), Flyway, PostgreSQL 17, springdoc-openapi |
| Frontend | React 19, TypeScript 5.9, Vite 7, React Router 7, TanStack Query 5, i18next |
| Tests | JUnit 5, Testcontainers, Vitest, Testing Library, test de fumée Node |
| Livraison | Docker, Docker Compose, GitHub Actions, Terraform (AWS ECS Fargate + RDS, non appliqué) |

```
backend/   API Spring Boot (cm.mediflux.{security, organization, catalog, stock, replenishment, anomaly, admin, audit, demo})
frontend/  Application React
docs/      Cadrage, UX/UI, règles métier, modèle de données, API, OpenAPI, déploiement, ADR
infra/aws/ Terraform de la cible AWS
scripts/   Génération de .env, test de fumée
```

## Documentation

- [Cadrage et hypothèses](docs/00-cadrage.md)
- [UX/UI : parcours et écrans](docs/ux-ui.md)
- [Règles métier](docs/regles-metier.md)
- [Modèle de données](docs/modele-donnees.md)
- [API et erreurs](docs/api.md) · [OpenAPI](docs/openapi.json)
- [Déploiement, secrets, sauvegardes](docs/deploiement.md)

## Tests

```bash
cd backend && ./mvnw verify          # Docker requis (Testcontainers)
cd frontend && npm ci && npm run typecheck && npm run lint && npm test
```
