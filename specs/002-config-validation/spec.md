# Feature Specification: Validation de configuration avec chemin et raison, contraintes et mode strict

**Feature Branch**: `docs/specs-roadmap` (spec seule ; l'implémentation aura sa propre branche)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: découpage de la feuille de route ([docs/roadmap.md](../../docs/roadmap.md), spec C). Quand une configuration est invalide, dire exactement où et pourquoi ; permettre de déclarer des contraintes (bornes, motif, longueurs) vérifiées au chargement et exportées dans le schéma ; signaler les clés inconnues et les conversions implicites, avec un mode strict qui les refuse.

## Dépendances

- **NTSchema `001-schema-model-validation`** : format du rapport (anomalie, catégories, gravité, chemin) et validateur de données génériques. Cette spec réutilise ce format tel quel : chemins en JSONPath RFC 9535 (`$.servers[2].port`), catégories identifiées par un code texte stable, gravité par défaut alignée sur JSON Schema et remplaçable par catégorie via les options de validation. NTConfig y ajoute ses propres catégories, préfixées `ntconfig:`.
- **NTConfig `001-editor-schema`** : traduction du modèle de configuration en modèle de schéma ; les contraintes déclarées ici y sont exportées.
- **Correctif « clés inconnues signalées, backup, commentaires conservés »** (hors spec-kit, livré par les PR #45 et #48) : cette spec remplace sa détection provisoire des clés inconnues par le rapport de validation. Le correctif fournit déjà le récepteur (`NTConfigWarningHandler`, journal `System.Logger` par défaut, exception du récepteur sans effet sur l'opération), le mode strict (`setStrictMode`, `Strictness` par appel de `save`, `load`, `migrateAndLoad` ou `loadAndUpdate` ; les surcharges à chemin `String` n'en prennent pas, et un chargement strict d'un modèle `Saveable` racine ne vérifie pas les clés inconnues, seul le save suivant les refuse) et le backup avant tout retrait : FR-021, FR-022, FR-040 et FR-042 sont donc déjà satisfaits. Cette spec étend ces API au lieu d'en créer d'autres : le récepteur reçoit le rapport de validation (FR-020) en plus des avertissements actuels (`UNKNOWN_KEYS`, `UNREADABLE_FILE`, `MIGRATION_HOOK_FAILED`), et le mode strict s'applique aussi aux conversions implicites.

## Comportement actuel (référence)

La conversion actuelle est déjà stricte sur les types : mauvais type, dépassement de capacité (`3000000000` dans un entier 32 bits) et valeur d'énumération inconnue (comparaison exacte, sensible à la casse) font échouer le chargement, **à la première erreur, sans chemin**. Elle accepte sans rien signaler trois conversions :

- un décimal à partie fractionnaire nulle vers un entier (`25565.0` → `25565`) ;
- n'importe quel nombre vers un décimal double précision, y compris un entier 64 bits trop grand pour être représenté exactement (perte de précision) ;
- un entier vers un décimal simple précision lorsque la valeur est représentable exactement ;
- vers un nombre de précision arbitraire, toute valeur dont le texte est un nombre, y compris un texte (`"123"`) (branche `dev` du fork).

La branche `dev` du fork lit aussi dates, heures et instants depuis du texte ; un texte mal formé fait échouer le chargement.

Cette spec remplace l'échec à la première erreur par un rapport complet, et rend ces conversions visibles.

## Acteurs

- **Développeur de mod/plugin** : déclare contraintes et mode, reçoit rapports et avertissements.
- **Administrateur de serveur** : lit le rapport dans la console quand sa configuration est refusée ou douteuse. Souvent sans éditeur configuré : le rapport est son seul retour.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Rapport de validation précis (Priority: P1)

Quand le fichier de configuration est invalide, l'administrateur reçoit un rapport qui liste toutes les erreurs, chacune avec son chemin complet (index de liste inclus), ce qui était attendu, ce qui a été trouvé et un message lisible. Le développeur peut aussi valider un fichier sans le charger.

**Why this priority**: Les erreurs actuelles s'arrêtent à la première exception, sans chemin exploitable.

**Independent Test**: Préparer un fichier comportant plusieurs erreurs de natures différentes, valider, vérifier que chaque erreur est rapportée une fois avec le bon chemin et le bon motif.

**Acceptance Scenarios**:

1. **Given** un fichier où `servers[2].port` vaut `"abc"`, **When** la configuration est validée, **Then** le rapport contient une erreur « type incorrect » au chemin `$.servers[2].port`, attendu « entier », trouvé `"abc"`.
2. **Given** un fichier comportant trois erreurs indépendantes, **When** il est validé, **Then** le rapport contient les trois.
3. **Given** un fichier valide, **When** il est validé, **Then** le rapport est vide et indique un succès.
4. **Given** une valeur d'énumération inconnue, **When** le fichier est validé, **Then** le rapport liste les valeurs autorisées.
5. **Given** un fichier invalide, **When** le développeur charge la configuration, **Then** le chargement échoue avec une erreur portant le rapport complet ; le développeur peut aussi obtenir le rapport sans déclencher d'échec.
6. **Given** une assertion déclarée sur un champ qui échoue, **When** le fichier est validé, **Then** l'erreur porte le chemin du champ et le message de l'assertion.
7. **Given** `3000000000` pour un champ entier 32 bits, **When** le fichier est validé, **Then** le rapport contient une erreur « hors bornes » indiquant les bornes du type.
8. **Given** un fichier en ancienne version, **When** il est chargé avec migration, **Then** la validation s'applique au contenu migré, et les chemins rapportés sont ceux de la version courante.

---

### User Story 2 - Avertissements reçus par le développeur (Priority: P1)

Les anomalies qui ne bloquent pas le chargement (conversions implicites, clés inconnues) sont transmises à un récepteur que le développeur enregistre, typiquement pour les écrire dans le journal de son mod. Sans récepteur enregistré, elles sont écrites dans le journal standard de la plateforme.

**Why this priority**: Sans canal pour les avertissements, la validation non stricte serait muette et les fautes de frappe resteraient invisibles.

**Independent Test**: Enregistrer un récepteur, charger un fichier contenant une clé inconnue et `25565.0` pour un entier : le récepteur reçoit un rapport contenant exactement ces deux avertissements, et le chargement réussit.

**Acceptance Scenarios**:

1. **Given** un récepteur enregistré, **When** un chargement réussit avec des avertissements, **Then** le récepteur reçoit une fois le rapport des avertissements de ce chargement, avec le fichier concerné.
2. **Given** un chargement sans avertissement, **When** il réussit, **Then** le récepteur n'est pas appelé.
3. **Given** aucun récepteur enregistré, **When** un chargement produit des avertissements, **Then** ils sont écrits dans le journal standard de la plateforme, une ligne par anomalie, au niveau avertissement.
4. **Given** un récepteur qui lève une erreur, **When** il est appelé, **Then** le chargement n'est pas compromis et l'erreur du récepteur est signalée dans le journal standard.

---

### User Story 3 - Contraintes déclaratives appliquées partout (Priority: P2)

Le développeur déclare sur un champ des bornes numériques, un motif de texte ou des longueurs/tailles minimale et maximale. Ces contraintes sont vérifiées au chargement et apparaissent dans le schéma pour l'éditeur, à partir d'une seule déclaration.

**Why this priority**: Une seule source de vérité évite que le schéma et l'exécution divergent ; c'est ce qui donne sa valeur à la validation.

**Independent Test**: Annoter `port` avec une borne 1–65535 ; vérifier que `70000` est rejeté au chargement avec le motif « hors bornes » et que le schéma généré contient la même borne.

**Acceptance Scenarios**:

1. **Given** un champ borné entre 1 et 65535, **When** le fichier contient `70000`, **Then** la validation rapporte « hors bornes » à ce chemin et le schéma contient la même borne.
2. **Given** un champ texte soumis à un motif, **When** la valeur ne correspond pas, **Then** la validation rapporte « motif non respecté » avec le motif attendu.
3. **Given** une liste de taille maximale 5, **When** le fichier en contient 6, **Then** la validation rapporte une erreur de taille.
4. **Given** une contrainte incohérente (min > max, motif invalide), **When** le modèle est utilisé pour la première fois, **Then** NTConfig échoue immédiatement avec un message désignant le champ, avant toute lecture de fichier.
5. **Given** une valeur par défaut qui viole sa propre contrainte, **When** le modèle est utilisé pour la première fois, **Then** NTConfig échoue avec un message désignant le champ.
6. **Given** une borne déclarée plus large que la capacité du type du champ, **When** le modèle est utilisé, **Then** la borne effective est l'intersection des deux.

---

### User Story 4 - Mode strict (Priority: P2)

Le développeur active un mode strict, globalement ou pour un chargement donné. Les anomalies qui sont des avertissements en mode normal (conversions implicites, clés inconnues) deviennent des erreurs et font échouer le chargement.

**Why this priority**: Permet aux développeurs exigeants (et aux tests) de refuser tout fichier douteux, sans imposer ce comportement par défaut.

**Independent Test**: Charger un fichier contenant `prot: 25565` (faute de frappe pour `port`) et `ratio: 2.0` pour un entier, en mode normal puis en mode strict.

**Acceptance Scenarios**:

1. **Given** le mode normal (défaut), **When** le fichier contient une clé inconnue, **Then** le chargement réussit, un avertissement « clé inconnue » est transmis au récepteur, et la clé est retirée au save après un backup du fichier.
2. **Given** le mode strict, **When** le fichier contient des clés inconnues ou des conversions implicites, **Then** le chargement échoue avec un rapport listant chacune en erreur.
3. **Given** le mode strict activé globalement, **When** un chargement précis demande le mode normal, **Then** ce chargement s'exécute en mode normal (et inversement).
4. **Given** une clé inconnue dans un élément de liste, **When** elle est signalée, **Then** son chemin inclut l'index.
5. **Given** n'importe quel mode, **When** la configuration est sauvegardée, **Then** aucune clé n'est supprimée sans signalement ni backup.
6. **Given** une clé inconnue qui ressemble fortement à une clé connue (`prot` / `port`), **When** elle est signalée, **Then** le message suggère la clé connue.

---

### Edge Cases

- **Clé absente du fichier** : jamais une anomalie (complétée par la valeur par défaut).
- **Valeur nulle explicite** pour un champ qui ne l'accepte pas : anomalie « valeur manquante ».
- **Entier 64 bits trop grand pour un décimal double précision** : anomalie « perte de précision », avertissement en mode normal et erreur en mode strict, comme les autres conversions implicites.
- **Dictionnaires du modèle** (clés libres) : leurs clés ne sont jamais « inconnues ».
- **Clé de référence au schéma en JSON** : jamais signalée comme inconnue.
- **Champs convertis par un adaptateur** : l'erreur de conversion de l'adaptateur est rapportée comme anomalie au chemin du champ, avec le message de l'adaptateur.
- **Assertions et contraintes sur un même champ** : toutes les violations sont rapportées, pas seulement la première.
- **Clés supprimées par une migration** : n'apparaissent pas comme inconnues après migration.
- **Booléens YAML 1.2** (`yes`/`on` sont des chaînes) : rapportés comme « type incorrect », avec une indication dans le message.
- **Énumérations** : la casse compte ; une valeur qui ne diffère que par la casse est rapportée avec une suggestion.

## Requirements *(mandatory)*

### Functional Requirements

**Validation**

- **FR-001**: NTConfig DOIT permettre de valider un fichier contre un modèle de configuration sans charger la configuration, et retourner un rapport au format NTSchema.
- **FR-002**: La validation DOIT être active à chaque chargement ; elle remplace l'échec à la première erreur par un rapport complet.
- **FR-003**: Le rapport DOIT contenir toutes les anomalies détectées (type, valeur manquante, capacité du type, format, énumération, contraintes, assertions, clés inconnues, conversions implicites, erreurs d'adaptateur), chacune avec chemin complet, catégorie, gravité, attendu, trouvé et message.
- **FR-004**: Le chargement d'un fichier dont le rapport contient au moins une erreur DOIT échouer avec une erreur portant le rapport complet.
- **FR-005**: Les assertions déjà déclarables sur les champs DOIVENT apparaître dans le rapport avec le chemin du champ, au lieu d'interrompre le chargement à la première.
- **FR-006**: Lors d'un chargement avec migration, la validation DOIT s'appliquer au contenu migré.
- **FR-007**: Le rapport DOIT avoir une représentation texte lisible, une ligne par anomalie, adaptée à une console de serveur.
- **FR-008**: Une valeur dépassant la capacité du type numérique du champ DOIT être une erreur « hors bornes » indiquant les bornes du type.

**Conversions implicites**

- **FR-010**: Un décimal à partie fractionnaire nulle fourni pour un entier DOIT produire une anomalie « entier attendu, décimal trouvé ».
- **FR-011**: Un entier dont la conversion vers un décimal perd de la précision DOIT produire une anomalie « perte de précision ».
- **FR-013**: Un texte converti en nombre (nombres de précision arbitraire) DOIT produire une anomalie « nombre attendu, texte trouvé ».
- **FR-014**: Un texte mal formé pour une date, une heure, un instant ou un autre type lu depuis du texte DOIT produire une erreur « format invalide » indiquant le format attendu.
- **FR-012**: Ces anomalies DOIVENT être des avertissements en mode normal et des erreurs en mode strict. « Entier attendu, décimal trouvé » est une catégorie NTSchema, avertissement par défaut, que NTConfig passe en erreur en mode strict ; « perte de précision » et « nombre attendu, texte trouvé » sont des catégories NTConfig (`ntconfig:precision-loss`, `ntconfig:text-as-number`).

**Avertissements**

- **FR-020**: Le développeur DOIT pouvoir enregistrer, sur l'instance NTConfig, un récepteur qui reçoit le rapport des avertissements de chaque chargement réussi qui en produit, avec le fichier concerné.
- **FR-021**: Sans récepteur enregistré, les avertissements DOIVENT être écrits dans le journal standard de la plateforme, au niveau avertissement, sans dépendance supplémentaire.
- **FR-022**: Une erreur levée par le récepteur NE DOIT PAS faire échouer le chargement.

**Contraintes**

- **FR-030**: Le développeur DOIT pouvoir déclarer sur un champ : bornes numériques, motif de texte, longueur de texte minimale/maximale, taille de collection minimale/maximale.
- **FR-031**: Chaque contrainte DOIT être vérifiée à la validation et exportée dans le schéma (spec `001-editor-schema`) à partir de la même déclaration.
- **FR-032**: Les contraintes incohérentes et les valeurs par défaut qui violent leurs contraintes DOIVENT être détectées à la première utilisation du modèle, avec le champ en cause.
- **FR-033**: La borne effective d'un champ numérique DOIT être l'intersection de la borne déclarée et de la capacité de son type.

**Mode strict et clés inconnues**

- **FR-040**: Le mode strict DOIT être désactivé par défaut, activable globalement sur l'instance NTConfig et modifiable pour un chargement donné.
- **FR-041**: Les clés inconnues DOIVENT produire l'anomalie « clé inconnue » de NTSchema (erreur par défaut) : en mode normal, NTConfig la passe en avertissement via les options de validation ; en mode strict, elle reste une erreur.
- **FR-044**: Les anomalies propres à NTConfig DOIVENT utiliser des catégories NTSchema préfixées `ntconfig:` (au minimum : perte de précision, nombre attendu/texte trouvé, assertion échouée, erreur d'adaptateur), au code stable et documenté.
- **FR-042**: Aucune clé NE DOIT être retirée sans avoir été signalée et sans backup préalable du fichier ; en mode strict, rien n'est écrit.
- **FR-043**: Le message d'une clé inconnue DOIT suggérer la clé connue la plus proche lorsqu'elle est suffisamment proche.

### Key Entities

- **Rapport de validation** : défini par NTSchema (chemins JSONPath, catégories ouvertes, gravités par défaut remplaçables) ; enrichi ici des catégories `ntconfig:` (assertion, adaptateur, conversions implicites).
- **Contrainte** : règle déclarée sur un champ, vérifiée et exportée.
- **Mode strict** : réglage global, modifiable par chargement, qui transforme les avertissements en erreurs.
- **Récepteur d'avertissements** : enregistré sur l'instance NTConfig ; par défaut, le journal standard de la plateforme.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Pour un fichier comportant N erreurs indépendantes, le rapport en contient exactement N, chacune avec un chemin qui permet de localiser la valeur sans autre information.
- **SC-002**: Les contraintes sont identiques (mêmes bornes, même motif) dans le schéma et dans le comportement de validation pour 100 % des cas de test.
- **SC-003**: Dans un test utilisateur, un administrateur corrige un fichier invalide à partir du seul rapport console, sans ouvrir le code ni la documentation, dans 9 cas sur 10.
- **SC-004**: En mode normal, 100 % des fichiers que la version précédente chargeait avec succès se chargent encore (avec, le cas échéant, des avertissements).
- **SC-005**: La validation d'une configuration de 1 000 clés ajoute moins de 50 ms au chargement.

## Assumptions

- La bibliothèque n'est pas encore utilisée en production : les changements de comportement des erreurs (rapport complet au lieu de la première exception) sont acceptables.
- Les numéros de ligne ne figurent pas dans le rapport : la couche de lecture ne fournit pas de positions. Le chemin complet est l'identifiant de localisation.
- Les messages sont en anglais ; la catégorie et les valeurs permettent à un développeur de les traduire.
- La validation s'appuie sur le modèle de configuration et son schéma généré, pas sur un schéma JSON fourni par un tiers.
- Le journal standard de la plateforme est celui du JDK ; dans un environnement Minecraft, le développeur enregistre un récepteur qui écrit dans le journal de son mod.

### Hors périmètre

- Conservation des clés inconnues dans le fichier (écartée, voir la feuille de route).
- Réglage public de la gravité par catégorie côté NTConfig : NTConfig utilise en interne l'option de NTSchema pour le mode strict ; le récepteur peut filtrer lui-même.
- Contraintes conditionnelles entre champs (« si A alors B ») dans cette version.
- Numéros de ligne.
- Validation via la spécification de configuration (`ConfigSpec`) de night-config.
