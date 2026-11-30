# Contrat d'API REST

- Base : `/api`. Format JSON. Dates/heures en ISO-8601 UTC (`2026-11-30T13:05:00Z`), dates seules en `YYYY-MM-DD`.
- Authentification : `Authorization: Bearer <jwt>` obtenu via `POST /api/auth/login`.
- Spécification OpenAPI : `GET /v3/api-docs` (interface Swagger : `/swagger-ui.html`), exportée dans
  [`openapi.json`](openapi.json).

## Endpoints

Légende des rôles : **C** gestionnaire de centre, **D** responsable de district, **A** administrateur.
« Périmètre » signifie que la ressource doit appartenir au centre ou au district de l'utilisateur.

| Méthode | Chemin | Rôles | Description |
|---|---|---|---|
| POST | `/auth/login` | public | Connexion → `{ token, expiresAt, user }` |
| GET | `/auth/me` | C D A | Profil et périmètre |
| GET | `/districts` | C D A | Districts du périmètre |
| GET | `/centers` | C D A | Centres du périmètre, avec compteurs d'alertes |
| GET | `/centers/{id}` | C D A (périmètre) | Détail d'un centre |
| GET | `/centers/{id}/stock` | C D A (périmètre) | Stock par produit : quantité, seuil, statut, lots expirant, estimation |
| GET | `/centers/{id}/products/{productId}` | C D A (périmètre) | Fiche produit : lots avec soldes, estimation détaillée |
| PUT | `/centers/{id}/thresholds/{productId}` | D (périmètre) A | Définit le seuil `{ minQuantity }` |
| GET | `/products` | C D A | Produits actifs |
| GET | `/movements` | C D A (périmètre) | Historique filtrable : `centerId, productId, lotId, type, from, to, page, size` |
| POST | `/movements` | C (son centre) | Crée un mouvement (idempotent par `clientRequestId`) |
| GET | `/dashboard` | C D A | Indicateurs + alertes du périmètre (`centerId` optionnel) |
| GET | `/alerts` | C D A | Alertes filtrables : `centerId, type` |
| GET | `/replenishments` | C D A (périmètre) | Filtres : `status, centerId, from, to` |
| POST | `/replenishments` | C | Crée un brouillon (idempotent) |
| GET | `/replenishments/{id}` | C D A (périmètre) | Détail + lignes + historique |
| PUT | `/replenishments/{id}` | C | Modifie un brouillon (note, lignes) |
| POST | `/replenishments/{id}/submit` | C | DRAFT → SUBMITTED |
| POST | `/replenishments/{id}/approve` | D | SUBMITTED → APPROVED (`lines[].approvedQuantity` optionnel) |
| POST | `/replenishments/{id}/reject` | D | SUBMITTED → REJECTED (`comment` obligatoire) |
| POST | `/replenishments/{id}/receive` | C | APPROVED → RECEIVED (+ entrées de stock optionnelles) |
| GET | `/anomalies` | C D A (périmètre) | Filtres : `centerId, status` |
| POST | `/anomalies` | C | Signale une anomalie |
| POST | `/anomalies/{id}/resolve` | D A | Marque résolue (`resolution`) |
| GET/POST/PUT | `/admin/users[/{id}]` | A | Gestion des comptes |
| POST | `/admin/users/{id}/password` | A | Réinitialise le mot de passe |
| POST/PUT | `/admin/centers[/{id}]`, `/admin/districts`, `/admin/products[/{id}]` | A | Référentiels |
| GET/PUT | `/admin/settings` | A (PUT), C D A (GET via `/settings`) | Paramètres généraux |
| GET | `/admin/audit` | A | Journal d'audit paginé |

### Exemple — créer une sortie

```http
POST /api/movements
{
  "clientRequestId": "5f0c2a8e-6a4e-4d1e-9f1b-1f0f1f3d7e21",
  "centerId": "…", "productId": "…", "lotId": "…",
  "type": "OUT", "quantity": 30,
  "occurredAt": "2026-11-30T08:15:00Z",
  "recordedOffline": false
}
```

Réponses : `201` (créé), `200` + `Idempotent-Replayed: true` (renvoi identique), `409`, `422`.

## Erreurs

Format [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457) enrichi d'un `code` stable que
l'interface traduit :

```json
{
  "type": "about:blank", "title": "Unprocessable Entity", "status": 422,
  "code": "INSUFFICIENT_STOCK",
  "detail": "Requested 50 but only 20 available in lot DEMO-LOT-0003",
  "available": 20
}
```

| Statut | `code` | Cas |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Champs invalides (`errors: [{ field, message }]`) |
| 400 | `MALFORMED_REQUEST` | JSON illisible ou paramètre mal typé |
| 401 | `UNAUTHENTICATED` | Jeton absent, invalide ou expiré |
| 401 | `BAD_CREDENTIALS` | Identifiants incorrects (message générique) |
| 403 | `ACCESS_DENIED` | Rôle ou périmètre insuffisant |
| 404 | `NOT_FOUND` | Ressource inexistante |
| 409 | `IDEMPOTENCY_CONFLICT` | `clientRequestId` déjà utilisé pour un contenu différent |
| 409 | `POSSIBLE_DUPLICATE` | Mouvement hors connexion très proche d'un existant (`existingMovementId`) |
| 409 | `INVALID_TRANSITION` | Transition de statut non permise ou déjà effectuée |
| 409 | `DUPLICATE_VALUE` | Code ou identifiant déjà utilisé |
| 422 | `INSUFFICIENT_STOCK` | Sortie/ajustement au-delà du disponible (`available`) |
| 422 | `LOT_EXPIRED` | Sortie depuis un lot expiré |
| 422 | `LOT_MISMATCH` | Lot d'un autre produit, ou date d'expiration incohérente |
| 422 | `REASON_REQUIRED` | Ajustement ou rejet sans motif |
| 422 | `FUTURE_DATE` | Date d'opération dans le futur |
| 422 | `BUSINESS_RULE` | Autre règle métier (message explicite) |
| 500 | `INTERNAL_ERROR` | Erreur inattendue (aucun détail technique exposé) |
