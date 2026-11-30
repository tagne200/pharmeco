# UX/UI — MediFlux Cameroun

Ce document décrit les parcours et les maquettes fonctionnelles. Il sert de référence au frontend
(`frontend/src/pages`), qui en est l'implémentation : l'application lancée localement tient lieu de
prototype cliquable.

## 1. Principes

1. **Lisibilité d'abord** : texte ≥ 16 px, contrastes AA (4,5:1), chiffres alignés à droite en police tabulaire.
2. **Jamais la couleur seule** : chaque statut combine **icône + libellé + couleur**.

   | Statut | Icône | Libellé FR / EN | Couleur |
   |---|---|---|---|
   | Normal | cercle coché | « Normal » / « OK » | vert |
   | Stock faible | triangle d'alerte | « Stock faible » / « Low stock » | orange |
   | Rupture | cercle barré | « Rupture » / « Out of stock » | rouge |
   | Expire bientôt | horloge | « Expire dans N j » / « Expires in N d » | orange |
   | Expiré | sablier barré | « Expiré » / « Expired » | rouge |
   | Non synchronisé | nuage barré | « Non synchronisé » / « Not synced » | gris-bleu |

3. **Actions explicites** : boutons libellés par un verbe (« Enregistrer la sortie »), jamais d'icône seule
   sans libellé accessible. Les actions irréversibles demandent une confirmation qui récapitule l'effet.
4. **Navigation simple** : barre latérale sur ordinateur, barre d'onglets en bas sur téléphone (5 entrées max).
5. **Bandeau permanent** « Données fictives — prototype de démonstration, pas un système officiel ».
6. **Dates** affichées dans le fuseau `Africa/Douala`, format `30/11/2026 14:05` (FR) ou `30 Nov 2026, 14:05` (EN).
7. **Accessibilité** : navigation clavier complète, focus visible, lien d'évitement « Aller au contenu »,
   régions ARIA (`role="status"` pour les messages), tableaux avec en-têtes, formulaires avec étiquettes
   et messages d'erreur reliés (`aria-describedby`).

## 2. Système de design

- **Composants** (`frontend/src/components/ui`) : `Button`, `Card`, `Badge`/`StatusBadge`, `Field`
  (Input, Select, Textarea), `Table` responsive (cartes sous 640 px), `Alert`, `EmptyState`, `Spinner`,
  `Skeleton`, `Modal` (élément `<dialog>` natif), `Tabs`, `Pagination`.
- **Jetons** (`styles/tokens.css`) : couleurs sémantiques (`--color-ok`, `--color-warn`, `--color-danger`,
  `--color-info`), espacements sur une grille de 4 px, rayons, ombres ; thème sombre automatique.
- **Points de rupture** : téléphone < 640 px, tablette 640–1023 px, ordinateur ≥ 1024 px.

## 3. Parcours principaux

| # | Parcours | Étapes |
|---|---|---|
| P1 | Gestionnaire enregistre une sortie | Tableau de bord → Mon centre → Produit → « Sortie » → lot + quantité → confirmation → solde mis à jour |
| P2 | Gestionnaire réceptionne une livraison | Produit → « Entrée » → nouveau lot (n°, expiration) ou lot existant → quantité → confirmation |
| P3 | Gestionnaire corrige une erreur | Historique → mouvement → « Corriger » → ajustement pré-rempli (quantité opposée) + motif obligatoire |
| P4 | Gestionnaire demande un réapprovisionnement | Alerte stock faible → « Créer une demande » (lignes pré-remplies) → brouillon → « Soumettre » |
| P5 | Responsable examine une demande | Vue district → Demandes « Soumises » → détail → ajuster quantités → « Approuver » ou « Rejeter » (motif) |
| P6 | Réception d'une demande approuvée | Demande approuvée → « Marquer reçue » → saisie lot/expiration par ligne → entrées créées |
| P7 | Saisie hors connexion | Bandeau « Hors connexion » → saisie → badge « Non synchronisé » → reconnexion → synchronisation → doublon/conflit à arbitrer |
| P8 | Administrateur crée un compte | Utilisateurs → « Nouvel utilisateur » → rôle → rattachement (centre ou district) → mot de passe initial |

## 4. Écrans

### 4.1 Connexion — `/login`
- **Objectif** : s'authentifier.
- **Affiché** : nom du produit, mention « prototype fictif », champs identifiant / mot de passe, sélecteur FR/EN,
  liste des comptes de démonstration (identifiants seulement, jamais de mot de passe).
- **Actions** : se connecter ; changer de langue.
- **Accès** : public.
- **États** : erreur d'identifiants (message générique, sans indiquer quel champ est faux) ; session expirée
  (`?expired=1` → bannière « Votre session a expiré, reconnectez-vous ») ; serveur injoignable.

### 4.2 Tableau de bord — `/`
- **Objectif** : voir en 10 secondes ce qui demande une action.
- **Affiché** : indicateurs (ruptures, stocks faibles, lots expirant, lots expirés, demandes en attente),
  liste d'alertes triée par gravité (rupture > expiré > faible > expiration proche) avec centre, produit,
  quantité, seuil ; estimations de risque élevées avec mention « estimation indicative ».
- **Actions** : ouvrir le produit concerné ; créer une demande depuis une alerte (gestionnaire).
- **Accès** : tous, données filtrées par périmètre.
- **États** : chargement (squelettes) ; aucune alerte (« Aucune alerte : tous les stocks sont au-dessus des seuils ») ; erreur avec « Réessayer ».

### 4.3 Centres — `/centers`
- **Objectif** : choisir un centre accessible.
- **Affiché** : cartes (nom, code, district, localité, nombre de ruptures / stocks faibles / lots expirant).
- **Actions** : recherche par nom ; filtre district (admin) ; ouvrir.
- **Accès** : gestionnaire → 1 centre (redirection directe possible) ; responsable → centres du district ; admin → tous.
- **États** : aucun résultat pour la recherche.

### 4.4 Stock d'un centre — `/centers/:id`
- **Objectif** : vue complète du stock du centre.
- **Affiché** : tableau produits (code, nom, catégorie, quantité, unité, seuil, statut, lots expirant,
  couverture estimée en jours). Sur téléphone, chaque ligne devient une carte.
- **Actions** : rechercher ; filtrer par statut (tous / rupture / faible / normal) ; ouvrir un produit ;
  « Nouveau mouvement » (gestionnaire) ; « Signaler une anomalie » (gestionnaire) ; modifier un seuil (responsable, admin).
- **Accès** : selon périmètre ; sinon écran « Accès refusé ».

### 4.5 Fiche produit — `/centers/:id/products/:productId`
- **Objectif** : comprendre le solde d'un produit.
- **Affiché** : en-tête (quantité, statut, seuil) ; bloc **Estimation** (couverture en jours, consommation
  moyenne, période, nombre de sorties, mention non clinique) ; tableau des lots (n°, expiration, quantité,
  badge expiration) ; historique des mouvements du produit (dernier en premier) avec type, quantité signée,
  lot, auteur, date, motif, lien vers le mouvement corrigé.
- **Actions** : Entrée / Sortie / Ajustement (gestionnaire) ; « Corriger » sur un mouvement ; modifier le seuil.

### 4.6 Formulaire de mouvement — modal ou `/centers/:id/movements/new`
- **Objectif** : enregistrer une entrée, une sortie ou un ajustement sans erreur.
- **Champs** : type (segmenté : Entrée / Sortie / Ajustement) ; produit ; lot (liste avec quantités disponibles
  et expiration ; « Nouveau lot » pour une entrée → n° + date d'expiration) ; quantité (ajustement : signe +/−) ;
  date de l'opération (défaut : maintenant) ; motif (obligatoire pour un ajustement).
- **Validation en direct** : « Disponible dans ce lot : 120 » ; erreur si la sortie dépasse (« Quantité
  supérieure au stock disponible (120) ») ; lot expiré désactivé pour une sortie.
- **Confirmation** : récapitulatif « Sortie de 30 boîtes du lot DEMO-LOT-0012. Solde après : 90 ».
- **Hors connexion** : la saisie est acceptée localement avec le badge « Non synchronisé ».

### 4.7 Demandes de réapprovisionnement — `/requests`
- **Affiché** : référence, centre, statut (badge icône + texte), nombre de lignes, créée par, date de mise à jour.
- **Filtres** : statut, centre, période (du / au).
- **Actions** : « Nouvelle demande » (gestionnaire) ; ouvrir.

### 4.8 Détail d'une demande — `/requests/:id`
- **Affiché** : en-tête (référence, centre, statut) ; lignes (produit, stock actuel, seuil, quantité demandée,
  quantité approuvée) ; frise de l'historique (statut, acteur, date, commentaire).
- **Actions selon statut et rôle** :
  - brouillon + gestionnaire : modifier les lignes, « Soumettre » ;
  - soumise + responsable du district : ajuster les quantités, « Approuver », « Rejeter » (motif obligatoire) ;
  - approuvée + gestionnaire : « Marquer reçue » (avec saisie des lots).
- **États** : transition refusée car déjà traitée par quelqu'un d'autre → message et rechargement.

### 4.9 Vue district — `/district`
- **Objectif** : comparer les centres du district.
- **Affiché** : tableau centres × (ruptures, stocks faibles, lots expirant, demandes soumises, anomalies ouvertes),
  puis liste consolidée des alertes filtrable par centre et par type ; anomalies ouvertes.
- **Actions** : ouvrir un centre ; examiner les demandes soumises ; résoudre une anomalie.
- **Accès** : responsable de district (son district), administrateur (tous).

### 4.10 Administration — `/admin`
- **Onglets** : Utilisateurs, Centres, Produits, Paramètres, Journal d'audit.
- **Utilisateurs** : liste (identifiant, nom, rôle, rattachement, actif) ; créer ; modifier rôle/rattachement ;
  activer/désactiver ; réinitialiser le mot de passe. Le formulaire n'affiche que le champ de rattachement
  pertinent pour le rôle choisi.
- **Paramètres** : jours d'alerte d'expiration, fenêtre de consommation pour l'estimation.
- **Accès** : administrateur uniquement (le menu est masqué aux autres rôles **et** l'API renvoie 403).

### 4.11 États transverses
| État | Présentation |
|---|---|
| Hors connexion | Bandeau persistant en haut : nuage barré + « Hors connexion — vos saisies seront synchronisées au retour du réseau (N en attente) » |
| Synchronisation | « Synchronisation de N saisies… » puis résumé (envoyées / doublons / conflits) avec lien vers « Saisies en attente » |
| Doublon / conflit | Carte par saisie : détail, motif, actions « Confirmer quand même » (doublon) ou « Abandonner » |
| Erreur | Encadré rouge avec icône, message compréhensible traduit depuis le code d'erreur API, bouton « Réessayer » |
| Chargement | Squelettes pour tableaux et cartes, `aria-busy` |
| Aucun résultat | Illustration légère + phrase + action pour réinitialiser les filtres |
| Session expirée | Redirection vers la connexion avec bannière explicative ; la file hors connexion est conservée |
| Accès refusé | « Vous n'avez pas accès à cette ressource » + retour au tableau de bord |

## 5. Maquettes filaires (téléphone et ordinateur)

```
Ordinateur                                     Téléphone
┌──────────┬───────────────────────────────┐   ┌───────────────────────┐
│ MediFlux │ ⚠ Données fictives — prototype │   │ ⚠ Données fictives     │
│          ├───────────────────────────────┤   ├───────────────────────┤
│ Accueil  │ Tableau de bord   [FR|EN] [👤]│   │ Tableau de bord   ☰   │
│ Centres  │ ┌────┐┌────┐┌────┐┌────┐┌───┐ │   │ ┌─────────┐┌────────┐ │
│ Demandes │ │⊘ 3 ││⚠ 5 ││◷ 4 ││⌛1 ││✉2│ │   │ │⊘ 3 rupt.││⚠ 5 fai.│ │
│ District │ └────┘└────┘└────┘└────┘└───┘ │   │ └─────────┘└────────┘ │
│ Admin    │ Alertes                        │   │ Alertes               │
│          │ ⊘ Rupture  Antalgique DÉMO-A   │   │ ┌───────────────────┐ │
│          │   CS Démo Alpha · 0 / seuil 50 │   │ │⊘ Rupture          │ │
│          │ ⚠ Faible   TDR DÉMO · 12 / 40  │   │ │Antalgique DÉMO-A  │ │
│          │ ◷ Expire dans 21 j  Lot DEMO-… │   │ │CS Démo Alpha  0/50│ │
└──────────┴───────────────────────────────┘   │ └───────────────────┘ │
                                               ├───────────────────────┤
                                               │ ⌂   ▦   ✉   ⚑   ⚙     │
                                               └───────────────────────┘
```
