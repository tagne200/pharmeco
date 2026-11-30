# Règles métier

Chaque règle porte un identifiant (`RM-xx`) repris dans le code et les tests.

## Rôles et périmètres

| Rôle | Code | Périmètre de lecture | Écritures autorisées |
|---|---|---|---|
| Gestionnaire de stock | `CENTER_MANAGER` | Son centre uniquement | Mouvements, anomalies, demandes de réapprovisionnement (création, soumission, réception) de son centre |
| Responsable de district | `DISTRICT_MANAGER` | Les centres de son district | Approbation / rejet des demandes, seuils, résolution d'anomalies de son district |
| Administrateur | `ADMIN` | Tous les centres (lecture) | Centres, districts, produits, utilisateurs, seuils, paramètres généraux |

- **RM-01** — Les autorisations sont vérifiées côté serveur à chaque requête, indépendamment de l'interface.
- **RM-02** — Un compte désactivé perd immédiatement l'accès (l'utilisateur est relu en base à chaque requête).

## Mouvements de stock

- **RM-10** — Un mouvement précise toujours : centre, produit, lot, type (`IN`, `OUT`, `ADJUSTMENT`),
  quantité, date de l'opération (`occurredAt`), utilisateur ayant enregistré et date d'enregistrement.
- **RM-11** — Le stock courant est **calculé** : somme des quantités signées des mouvements, par centre, produit
  et lot. Il n'existe aucun champ « solde » modifiable.
- **RM-12** — Une sortie (`OUT`) ne peut pas dépasser le stock disponible du lot dans le centre. Le refus renvoie
  `422 INSUFFICIENT_STOCK` avec la quantité disponible.
- **RM-13** — Un ajustement exige un motif (5 caractères minimum) et une quantité signée non nulle ;
  un ajustement négatif ne peut pas rendre le solde du lot négatif.
- **RM-14** — Un mouvement enregistré ne peut être ni modifié ni supprimé (contrainte applicative **et**
  déclencheur PostgreSQL). Une correction est un nouvel ajustement qui référence le mouvement corrigé
  (`correctsMovementId`).
- **RM-15** — Une entrée (`IN`) référence un lot existant ou crée un lot (numéro + date d'expiration).
  Un même numéro de lot pour un même produit doit garder la même date d'expiration.
- **RM-16** — Une sortie depuis un lot expiré est refusée (`422 LOT_EXPIRED`) ; la mise au rebut se fait par
  un ajustement motivé.
- **RM-17** — La date d'opération ne peut pas être dans le futur (tolérance 5 minutes).

## Idempotence et hors connexion

- **RM-20** — Toute création susceptible d'être renvoyée (mouvement, demande) porte un `clientRequestId` (UUID)
  généré par le client. Un renvoi identique renvoie le résultat initial (`200`, en-tête `Idempotent-Replayed: true`) ;
  un renvoi du même identifiant avec un contenu différent est refusé (`409 IDEMPOTENCY_CONFLICT`).
- **RM-21** — Une saisie faite hors connexion est marquée « non synchronisée » dans l'interface jusqu'à son
  acceptation par le serveur, puis enregistrée avec `recordedOffline = true`.
- **RM-22** — À la synchronisation, si un mouvement très proche existe déjà (même centre, produit, lot, type,
  quantité, à ±10 minutes, identifiant client différent), le serveur renvoie `409 POSSIBLE_DUPLICATE`.
  L'utilisateur choisit de confirmer (`confirmDuplicate = true`) ou d'abandonner la saisie. Rien n'est écrasé.
- **RM-23** — Si le stock a changé entre-temps et que la sortie n'est plus possible, la saisie passe en
  « conflit » avec le motif, sans être appliquée.

## Seuils, alertes et estimation

- **RM-30** — Un seuil d'alerte est défini par couple (centre, produit). Sans seuil, seule la rupture est signalée.
- **RM-31** — Statut d'un produit dans un centre : `OUT_OF_STOCK` si quantité ≤ 0 ; `LOW` si quantité ≤ seuil ;
  sinon `OK`. L'interface affiche toujours **texte + icône + couleur**.
- **RM-32** — Un lot avec du stock et une date d'expiration dans les `expiryWarningDays` jours (90 par défaut)
  est signalé `EXPIRING_SOON` ; un lot expiré avec du stock est signalé `EXPIRED`. Les calculs de date se font
  dans le fuseau `Africa/Douala`.
- **RM-33** — L'**estimation** du risque de rupture divise le stock disponible par la consommation journalière
  moyenne (sorties des `riskWindowDays` derniers jours, 30 par défaut). Elle affiche les données utilisées
  (période, nombre de sorties, quantité totale) et la mention « Estimation indicative — ne constitue pas une
  recommandation clinique ». Sans sortie sur la période, aucune estimation n'est produite.
  Niveaux : `HIGH` < 14 jours de couverture, `MEDIUM` < 30 jours, sinon `LOW`.

## Demandes de réapprovisionnement

```
DRAFT ──submit──▶ SUBMITTED ──approve──▶ APPROVED ──receive──▶ RECEIVED
                       └──────reject──▶ REJECTED
```

- **RM-40** — Seul un gestionnaire du centre crée, modifie (en brouillon), soumet et réceptionne une demande.
- **RM-41** — Seul un responsable du district du centre approuve ou rejette une demande soumise.
  Le rejet exige un commentaire. L'approbation peut ajuster les quantités approuvées par ligne.
- **RM-42** — Chaque transition est historisée (statut d'origine, statut cible, acteur, date, commentaire).
  Une transition invalide renvoie `409 INVALID_TRANSITION`. Les transitions concurrentes sont protégées par
  une condition sur le statut courant.
- **RM-43** — La réception peut enregistrer les entrées de stock correspondantes (lot + expiration par ligne),
  dans la même transaction.

## Anomalies

- **RM-50** — Un gestionnaire signale une anomalie (produit endommagé, écart d'inventaire, lot expiré, autre)
  avec une description. Le district la voit et peut la marquer résolue. Une anomalie ne modifie jamais le stock :
  la correction passe par un ajustement.

## Audit et données

- **RM-60** — Le journal d'audit enregistre connexions (réussies et échouées), mouvements, transitions de
  demandes, anomalies et opérations d'administration. Il est en ajout seul (déclencheur PostgreSQL).
- **RM-61** — Aucune donnée patient. Les seules données personnelles sont l'identifiant de connexion et le
  nom affiché des comptes.
- **RM-62** — Toutes les données initiales sont fictives et identifiées comme telles (`DÉMO` dans les libellés).
