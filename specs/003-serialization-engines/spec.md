# Feature Specification: Moteurs de sérialisation Gson et Jackson

**Feature Branch**: `docs/specs-roadmap` (spec seule ; l'implémentation aura sa propre branche)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: découpage de la feuille de route ([docs/roadmap.md](../../docs/roadmap.md), spec E). NTConfig sert surtout dans l'écosystème Minecraft, où Gson est presque toujours présent : permettre d'utiliser Gson (puis Jackson) comme moteur de conversion entre les classes de configuration et le fichier, avec le vocabulaire que les développeurs connaissent déjà, sans perdre les fonctions de NTConfig.

## Dépendances

- **night-config `001-serde-seam-upstream-sync`, User Story 1** : point d'extension du moteur de conversion dans le fork. Sans lui, l'accès typé aux valeurs resterait lié au moteur de night-config.
- **NTConfig `001-editor-schema`** et **`002-config-validation`** : le schéma et la validation doivent fonctionner avec tous les moteurs ; si ces specs sont livrées avant, leurs tests servent de non-régression ici.

## Acteurs

- **Développeur de mod/plugin Minecraft** : a Gson à disposition, connaît ses annotations et ses adaptateurs.
- **Développeur utilisant Jackson** : idem avec Jackson.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Utiliser Gson comme moteur (Priority: P1)

Un développeur configure NTConfig pour utiliser Gson. Il charge, migre et sauvegarde ses configurations comme avant, dans tous les formats ; ses annotations et adaptateurs Gson sont respectés ; les commentaires, valeurs par défaut, assertions et contraintes NTConfig fonctionnent ; l'accès typé aux valeurs utilise Gson.

**Why this priority**: Forte valeur d'adoption dans l'écosystème Minecraft : un seul vocabulaire de sérialisation au lieu de deux.

**Independent Test**: Exécuter la même suite de tests de chargement/sauvegarde/migration avec le moteur par défaut puis avec Gson ; comparer les fichiers produits pour les types courants.

**Acceptance Scenarios**:

1. **Given** NTConfig configuré avec Gson, **When** le développeur charge, migre et sauvegarde une configuration, **Then** le résultat est équivalent à celui du moteur par défaut pour les types courants (scalaires, énumérations, sections imbriquées, records, listes, dictionnaires).
2. **Given** un champ portant un renommage Gson, **When** la configuration est sauvegardée, **Then** le nom défini par Gson est utilisé dans le fichier, et dans le schéma généré.
3. **Given** un adaptateur de type Gson enregistré, **When** la configuration est chargée et sauvegardée, **Then** l'adaptateur est utilisé dans les deux sens.
4. **Given** NTConfig configuré avec Gson, **When** le développeur enregistre un adaptateur de type propre au moteur par défaut, **Then** il reçoit une erreur explicite indiquant l'équivalent Gson.
5. **Given** un champ portant un commentaire, une valeur par défaut, une assertion ou une contrainte NTConfig, **When** la configuration est chargée et sauvegardée via Gson, **Then** ils sont appliqués comme avec le moteur par défaut.
6. **Given** une configuration chargée via Gson, **When** le développeur lit ou écrit une valeur de façon typée, **Then** la conversion passe par Gson.
7. **Given** un projet qui n'utilise pas Gson, **When** il dépend de NTConfig, **Then** Gson n'apparaît pas dans ses dépendances.

---

### User Story 2 - Utiliser Jackson comme moteur (Priority: P2)

Même parcours que la User Story 1, avec Jackson et son vocabulaire (annotations, modules).

**Why this priority**: Moins courant dans l'écosystème Minecraft ; vient après Gson et réutilise le même point d'extension.

**Independent Test**: Même suite de tests que la User Story 1, avec Jackson.

**Acceptance Scenarios**:

1. **Given** NTConfig configuré avec Jackson, **When** le développeur charge, migre et sauvegarde une configuration, **Then** le résultat est équivalent à celui du moteur par défaut pour les types courants.
2. **Given** un champ portant un renommage Jackson, **When** la configuration est sauvegardée, **Then** le nom Jackson est utilisé dans le fichier et dans le schéma.
3. **Given** un projet qui n'utilise pas Jackson, **When** il dépend de NTConfig, **Then** Jackson n'apparaît pas dans ses dépendances.

---

### Edge Cases

- **Type que Gson ne sait pas reconstruire** (classe sans constructeur utilisable, interface) : erreur explicite au chemin du champ, au format du rapport de validation.
- **Nombres** : Gson lit les nombres sans type précis ; un champ entier lu depuis un fichier doit garder un type entier, sans dériver en décimal à la sauvegarde.
- **Valeurs nulles** : le comportement de Gson (omission des nuls par défaut) ne doit pas faire disparaître de clés que le moteur par défaut écrirait.
- **Énumérations avec nom sérialisé personnalisé** : le schéma propose les noms écrits, pas les noms Java.
- **Mélange** : un développeur qui enregistre à la fois des éléments propres au moteur par défaut et à Gson obtient une erreur explicite, pas un comportement mixte silencieux.
- **Versions de Gson** fournies par l'environnement (Minecraft embarque sa propre version) : NTConfig fonctionne avec la version présente dans l'environnement, dans la plage supportée documentée.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: NTConfig DOIT permettre de choisir le moteur de conversion (défaut, Gson, Jackson) sans changer l'API de chargement, migration et sauvegarde.
- **FR-002**: Chaque moteur alternatif DOIT être livré dans un module séparé ; la bibliothèque correspondante NE DOIT PAS devenir une dépendance transitive des projets qui n'utilisent pas ce module.
- **FR-003**: L'accès typé aux valeurs d'une configuration DOIT utiliser le moteur choisi.
- **FR-004**: Les annotations et adaptateurs du moteur choisi DOIVENT être respectés à la lecture et à l'écriture.
- **FR-005**: Les commentaires, valeurs par défaut, assertions et contraintes NTConfig DOIVENT s'appliquer de façon identique avec tous les moteurs.
- **FR-006**: La génération de schéma DOIT utiliser les noms de clés effectivement produits par le moteur choisi.
- **FR-007**: Les erreurs de conversion d'un moteur alternatif DOIVENT apparaître dans le rapport de validation au chemin du champ.
- **FR-008**: Une opération propre à un moteur appelée alors qu'un autre moteur est actif DOIT échouer avec un message explicite indiquant l'équivalent à utiliser.
- **FR-009**: Les migrations programmées DOIVENT fonctionner de façon identique avec tous les moteurs.
- **FR-010**: Le module Gson DOIT être livré avant le module Jackson.

### Key Entities

- **Moteur de conversion** : composant qui convertit entre objets et arbre de configuration (défaut, Gson, Jackson), branché via le point d'extension du fork.
- **Métadonnées NTConfig** : commentaires, valeurs par défaut, assertions, contraintes ; lues par NTConfig indépendamment du moteur.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: La suite de tests de chargement/sauvegarde/migration passe à 100 % avec chacun des trois moteurs.
- **SC-002**: Pour les types courants, les fichiers produits par le moteur par défaut et par Gson sont équivalents (mêmes clés, mêmes valeurs, mêmes commentaires) sur 100 % des cas de test.
- **SC-003**: Un projet n'utilisant ni Gson ni Jackson a exactement les mêmes dépendances qu'avant cette fonctionnalité.
- **SC-004**: Un développeur Minecraft migre une configuration existante vers le moteur Gson en moins de 15 minutes à partir de la documentation.

## Assumptions

- Gson est fourni par l'environnement d'exécution (Minecraft, serveur) ; le module Gson ne l'embarque pas.
- La plage de versions Gson supportée couvre celles embarquées par les versions de Minecraft ciblées par NeoTamia ; elle sera fixée au plan.
- Les métadonnées NTConfig sont lues par NTConfig lui-même, pas par le moteur ; c'est ce qui permet leur comportement identique.
- Le module JSON actuel reste disponible ; le moteur Gson est un choix de conversion, pas un format.

### Hors périmètre

- Utiliser Gson ou Jackson comme analyseur du format JSON (le format reste géré par night-config).
- Kotlinx.serialization, Moshi ou d'autres moteurs.
- Le polymorphisme (types discriminés).
