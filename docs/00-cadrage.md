# MediFlux Cameroun — Cadrage (phase A)

> Prototype de portfolio. Toutes les données sont **fictives**. MediFlux n'est pas un système officiel
> du ministère de la Santé ni d'un fournisseur de médicaments, et ne fournit aucun conseil clinique.

## 1. État des lieux (30/11/2026)

| Élément | Constat | Conséquence |
|---|---|---|
| Dossier `pharmeco/` | Vide, sans instructions de projet (`CLAUDE.md`, README…) | Aucun fichier existant à préserver |
| Dépôt git | Le dépôt englobant était le répertoire personnel de l'utilisateur | Un dépôt git dédié a été initialisé dans `pharmeco/` (branche `main`, aucun commit) |
| Java | Seul un JRE 8 est installé, pas de Maven | Compilation et tests via l'image `maven:3.9-eclipse-temurin-21` (Java 21) |
| Node.js | v24 + npm 11 | Le frontend se construit nativement |
| Docker | Docker Desktop 29 + Compose v5 | Lancement local par Docker Compose ; Testcontainers via le socket Docker |

## 2. Versions retenues

| Composant | Version | Raison |
|---|---|---|
| Java | 21 (Temurin) | LTS exigée |
| Spring Boot | 4.1.3 | Ligne stable avec plusieurs correctifs (4.2.0 trop récente, 3.5 en fin de support) |
| springdoc-openapi | 3.2.0 | Compilée contre Spring Boot 4.1.x |
| PostgreSQL | 17 | Version majeure stable |
| Flyway, Testcontainers, JUnit | gérées par le BOM Spring Boot | Cohérence garantie |
| React / TypeScript / Vite | 19.3 / 5.9 / 7.3 | Dernières versions des lignes majeures éprouvées |
| React Router / TanStack Query / i18next | 7.18 / 5.108 / 25.10 | Idem |

Les toutes dernières versions majeures (TypeScript 7, Vite 8, React Router 8) ont été écartées
volontairement : leur écosystème (plugins ESLint, types) est encore en cours d'alignement.

## 3. Hypothèses et options par défaut (signalées)

1. **Persistance** : `JdbcClient` (SQL explicite) plutôt que JPA. Les calculs de stock sont des agrégats SQL :
   un SQL lisible est plus simple à auditer qu'un mapping ORM.
2. **Authentification** : identifiant + mot de passe (BCrypt), jeton JWT HS256 signé côté serveur, durée 2 h.
   La clé est fournie par variable d'environnement ; sans clé, une clé éphémère est générée **uniquement**
   si `MEDIFLUX_ALLOW_EPHEMERAL_SECRET=true` (développement).
3. **Comptes de démonstration** : créés au démarrage si `MEDIFLUX_DEMO_ENABLED=true`. Le mot de passe commun
   vient de `MEDIFLUX_DEMO_PASSWORD` ; s'il est absent, un mot de passe aléatoire est généré et affiché une
   seule fois dans les journaux. Aucun mot de passe n'est écrit dans le dépôt.
4. **Périmètre des rôles** : l'administrateur consulte tout en lecture mais n'enregistre pas de mouvements
   (séparation des responsabilités) ; seuls les gestionnaires de centre saisissent des mouvements.
5. **Refus hors périmètre** : `403 ACCESS_DENIED` (choix de lisibilité pour une démonstration ; un système réel
   pourrait renvoyer `404` pour ne pas révéler l'existence d'une ressource).
6. **Statut « stock faible »** : quantité **≤** seuil configuré ; « rupture » : quantité ≤ 0.
7. **Hors connexion** : file d'attente locale (navigateur) des mouvements, avec identifiant client stable
   (UUID) ; pas de service worker dans le MVP (l'application doit avoir été chargée une fois en ligne).
8. **Kafka et composants distribués** : non retenus (voir [ADR 0001](adr/0001-monolithe-modulaire.md)).
9. **Cloud** : cible AWS documentée et fichiers Terraform préparés, **jamais appliqués** sans confirmation.

## 4. Plan de réalisation

| Phase | Livrables |
|---|---|
| A — Cadrage | ce document |
| B — UX et spécifications | `ux-ui.md`, `regles-metier.md`, `modele-donnees.md`, `api.md`, ADR |
| C — Initialisation | `backend/` (Maven), `frontend/` (Vite), `docker-compose.yml`, migrations Flyway, données de démo |
| D — Backend | auth, rôles, centres, produits, seuils, lots, mouvements, alertes, demandes, anomalies, audit |
| E — Frontend | 11 écrans/états, FR/EN, responsive, accessibilité, file hors connexion |
| F — Vérification | tests JUnit + Testcontainers, tests Vitest, test de fumée sur la pile Docker |
| G — Déploiement | `deploiement.md`, GitHub Actions, Terraform AWS (non appliqué) |
