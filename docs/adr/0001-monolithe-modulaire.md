# ADR 0001 — Monolithe modulaire, sans Kafka

- **Statut** : accepté (30/11/2026)
- **Contexte** : MVP de suivi de stock pour quelques dizaines de centres fictifs, une équipe réduite,
  exigence forte de cohérence (un solde ne doit jamais devenir négatif, chaque mouvement est tracé).

## Décision

Un seul déployable Spring Boot, découpé en modules par domaine (`organization`, `catalog`, `stock`,
`replenishment`, `anomaly`, `admin`, `audit`, `security`) qui ne partagent que des services publics.
Une seule base PostgreSQL ; les invariants critiques sont garantis par des transactions ACID, des contraintes
et des déclencheurs.

## Alternatives écartées

| Option | Pourquoi pas maintenant |
|---|---|
| Microservices | Coût opérationnel (déploiements, observabilité, transactions distribuées) sans bénéfice à cette échelle |
| Kafka (événements de mouvement) | Aucun consommateur asynchrone réel aujourd'hui ; introduirait une cohérence à terme là où le contrôle « sortie ≤ stock » exige une cohérence immédiate |
| Event sourcing complet | Le journal des mouvements joue déjà ce rôle pour le stock ; inutile pour le reste du domaine |

## Quand reconsidérer Kafka

- Intégration avec un système externe (entrepôt régional, ERP) qui doit recevoir les mouvements en flux ;
- tableaux de bord analytiques lourds à alimenter sans charger la base transactionnelle ;
- plusieurs instances régionales à synchroniser.

Dans ce cas, la voie privilégiée est le motif **outbox transactionnel** (table `outbox` écrite dans la même
transaction que le mouvement, relayée vers Kafka), sans changer le modèle de cohérence actuel.
