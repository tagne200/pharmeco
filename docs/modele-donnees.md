# Modèle de données

Source de vérité : [`backend/src/main/resources/db/migration/V1__schema.sql`](../backend/src/main/resources/db/migration/V1__schema.sql).
Les identifiants techniques sont des UUID stables générés par le serveur ; les opérations rejouables portent
en plus un `client_request_id` (UUID généré par le client, contrainte d'unicité) pour l'idempotence.

```mermaid
erDiagram
    district ||--o{ health_center : regroupe
    district ||--o{ app_user : "responsable de"
    health_center ||--o{ app_user : "gestionnaire de"
    health_center ||--o{ stock_threshold : configure
    product ||--o{ stock_threshold : ""
    product ||--o{ lot : ""
    lot ||--o{ stock_movement : ""
    health_center ||--o{ stock_movement : ""
    app_user ||--o{ stock_movement : enregistre
    stock_movement |o--o{ stock_movement : corrige
    health_center ||--o{ replenishment_request : ""
    replenishment_request ||--|{ replenishment_line : contient
    replenishment_request ||--|{ replenishment_status_history : historise
    replenishment_request |o--o{ stock_movement : "réception"
    health_center ||--o{ anomaly_report : ""
    app_user ||--o{ audit_log : ""
```

| Table | Rôle | Points clés |
|---|---|---|
| `district` | District de santé (fictif) | `code` unique |
| `health_center` | Centre de santé rattaché à un district | `active` pour désactiver sans supprimer |
| `app_user` | Compte | `password_hash` BCrypt ; contrainte `chk_user_scope` : gestionnaire → centre, responsable → district, admin → aucun |
| `product` | Produit de démonstration | `is_demo` toujours vrai dans le prototype |
| `stock_threshold` | Seuil par (centre, produit) | clé primaire composée |
| `lot` | Lot d'un produit | `(product_id, lot_number)` unique, `expiry_date` |
| `stock_movement` | Mouvement signé | **immuable** (déclencheur) ; `quantity_delta` signé selon le type (contrainte `chk_movement_sign`) ; `corrects_movement_id` pour les corrections ; `recorded_offline` |
| `replenishment_request` | Demande | `status`, `version`, `reference` lisible (ex. `RQ-2026-0007`) |
| `replenishment_line` | Ligne de demande | quantité demandée / approuvée |
| `replenishment_status_history` | Historique des transitions | **immuable** |
| `anomaly_report` | Signalement | n'agit jamais sur le stock |
| `app_setting` | Paramètres généraux | `expiryWarningDays`, `riskWindowDays` |
| `audit_log` | Journal d'audit | **ajout seul** (déclencheur) |

## Calcul du stock

```sql
-- Solde par lot dans un centre (RM-11)
SELECT lot_id, SUM(quantity_delta) AS quantity
FROM stock_movement
WHERE center_id = :centerId AND product_id = :productId
GROUP BY lot_id;
```

Les sorties concurrentes sur un même lot sont sérialisées par un verrou consultatif transactionnel
(`pg_advisory_xact_lock`) sur le couple (centre, lot), ce qui garantit RM-12 même sous charge.
