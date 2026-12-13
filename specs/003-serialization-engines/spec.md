# Feature Specification: Intégration des moteurs de sérialisation Gson et Jackson

**Feature Branch**: `docs/specs-roadmap` (spec seule ; l'implémentation aura sa propre branche)

**Created**: 2026-12-01

**Updated**: 2026-12-13 (découpage : les moteurs passent dans night-config `003-serde-engines`)

**Status**: Draft

**Input**: User description: découpage de la feuille de route ([docs/roadmap.md](../../docs/roadmap.md), spec E). NTConfig sert surtout dans l'écosystème Minecraft, où Gson est presque toujours présent : permettre d'utiliser Gson (puis Jackson) comme moteur de conversion entre les classes de configuration et le fichier, avec le vocabulaire que les développeurs connaissent déjà, sans perdre les fonctions de NTConfig. Les moteurs eux-mêmes sont fournis par night-config (spec F) ; cette spec ne couvre que leur intégration dans NTConfig.

## Dépendances

- **night-config `001-serde-seam-upstream-sync`, User Story 1** (spec D, livrée) : point d'extension du moteur de conversion dans le fork.
- **night-config `003-serde-engines`** (spec F) : le module de conversion Gson (User Story 1), la couche de métadonnées et le pont de nommage (User Story 2), l'accès aux clés écrites et lues par un moteur (User Story 3), puis le module Jackson (User Story 4). Cette spec en reprend les garanties sans les redéfinir : annotations et adaptateurs du moteur respectés, commentaires, valeurs par défaut et assertions du fork appliqués à l'identique avec tous les moteurs, aucun objet propre au moteur dans une configuration, nuls, nombres et ordre des clés comme avec le moteur par défaut, énumérations aux noms personnalisés, erreur au chemin du champ pour un type que le moteur ne sait pas construire, isolation des dépendances.
- **NTConfig `001-editor-schema`** et **`002-config-validation`** : le schéma et la validation doivent fonctionner avec tous les moteurs ; si ces specs sont livrées avant, leurs tests servent de non-régression ici.

## Acteurs

- **Développeur de mod/plugin Minecraft** : a Gson à disposition, connaît ses annotations et ses adaptateurs.
- **Développeur utilisant Jackson** : idem avec Jackson.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Utiliser Gson comme moteur (Priority: P1)

Un développeur configure NTConfig pour utiliser Gson. Il charge, migre et sauvegarde ses configurations comme avant, dans tous les formats, avec les mêmes clés qu'avant ; les commentaires, valeurs par défaut, assertions et contraintes NTConfig fonctionnent ; le schéma, le rapport de validation, la détection des clés inconnues et les migrations suivent les clés écrites par Gson. La conversion elle-même (annotations et adaptateurs Gson, métadonnées, accès typé) est celle du module Gson de night-config.

**Why this priority**: Forte valeur d'adoption dans l'écosystème Minecraft : un seul vocabulaire de sérialisation au lieu de deux.

**Independent Test**: Exécuter la même suite de tests de chargement/sauvegarde/migration avec le moteur par défaut puis avec Gson ; comparer les fichiers produits pour les types courants.

**Acceptance Scenarios**:

1. **Given** NTConfig configuré avec Gson, **When** le développeur charge, migre et sauvegarde une configuration, **Then** le résultat est équivalent à celui du moteur par défaut pour les types courants (scalaires, énumérations, sections imbriquées, records, listes, dictionnaires), avec les mêmes appels qu'avant.
2. **Given** un champ portant un renommage Gson, **When** la configuration est sauvegardée et le schéma généré, **Then** le nom défini par Gson est utilisé dans le fichier et dans le schéma.
3. **Given** une configuration chargée par NTConfig avec Gson, **When** le développeur lit ou écrit une valeur de façon typée, **Then** la conversion passe par Gson.
4. **Given** NTConfig configuré avec Gson, **When** le développeur enregistre un adaptateur de type NTConfig, **Then** il reçoit une erreur explicite indiquant l'équivalent Gson ; **When** il change la stratégie de nommage de NTConfig, **Then** elle s'applique à Gson, sans erreur.
5. **Given** un champ portant un commentaire, une valeur par défaut, une assertion ou une contrainte NTConfig, **When** la configuration est chargée et sauvegardée via Gson, **Then** ils sont appliqués comme avec le moteur par défaut.
6. **Given** un fichier dont une valeur ne peut pas être convertie par Gson, **When** il est chargé, **Then** l'anomalie apparaît dans le rapport de validation au chemin du champ, comme une erreur de conversion du moteur par défaut.
7. **Given** un projet qui n'utilise pas Gson, **When** il dépend de NTConfig, **Then** Gson n'apparaît pas dans ses dépendances.
8. **Given** un fichier écrit par NTConfig avec le moteur par défaut (stratégie de nommage par défaut ou choisie), **When** le même modèle est chargé puis sauvegardé avec Gson sans autre changement, **Then** aucune clé n'est signalée comme inconnue et toutes les valeurs sont conservées.
9. **Given** un champ dont le type est pris en charge par un adaptateur enregistré sur l'instance Gson, **When** le fichier est chargé, **Then** ses clés internes ne sont pas signalées comme inconnues.

---

### User Story 2 - Utiliser Jackson comme moteur (Priority: P2)

Même parcours que la User Story 1, avec Jackson et son vocabulaire (annotations, modules).

**Why this priority**: Moins courant dans l'écosystème Minecraft ; vient après Gson et réutilise la même intégration. Dépend du module Jackson de night-config, livré après le module Gson.

**Independent Test**: Même suite de tests que la User Story 1, avec Jackson.

**Acceptance Scenarios**:

1. **Given** NTConfig configuré avec Jackson, **When** le développeur charge, migre et sauvegarde une configuration, **Then** le résultat est équivalent à celui du moteur par défaut pour les types courants.
2. **Given** un champ portant un renommage Jackson, **When** la configuration est sauvegardée et le schéma généré, **Then** le nom Jackson est utilisé dans le fichier et dans le schéma.
3. **Given** un projet qui n'utilise pas Jackson, **When** il dépend de NTConfig, **Then** Jackson n'apparaît pas dans ses dépendances.

---

### Edge Cases

- **Mélange** : un développeur qui enregistre à la fois des éléments propres au moteur par défaut (adaptateur de type NTConfig, annotation qui change une clé ou la présence d'un champ comme `@SerdeKey` ou `@SerdeSkip`) et le moteur Gson obtient une erreur explicite qui nomme l'équivalent Gson, ou indique qu'il n'y en a pas, pas un comportement mixte silencieux. L'erreur survient à l'enregistrement, ou au premier chargement si l'élément a été enregistré avant le choix du moteur. La stratégie de nommage n'est pas concernée : elle s'applique au moteur choisi.
- **Changement de moteur et noms de clés** : NTConfig applique par défaut sa stratégie de nommage (kebab-case) au moteur choisi, par le pont de night-config ; un fichier existant garde donc ses clés, et un renommage explicite du moteur l'emporte. Seul un choix explicite de laisser le moteur nommer les clés lui-même (par exemple avec une politique de nommage intégrée à Gson, qui écrit `max-h-p` là où NTConfig écrit `max-hp`) change les clés : les anciennes clés du fichier deviennent alors inconnues (signalées, backup, retirées) et leurs valeurs reviennent au défaut. La documentation de migration (FR-011) le signale et montre comment écrire une migration de renommage.
- **Politique de nommage déjà réglée sur l'instance Gson du développeur** : la stratégie de NTConfig la remplace, sauf choix explicite de laisser le moteur nommer les clés (FR-012). La documentation (FR-011) le dit.
- **Clé absente** : les valeurs par défaut déclarées (`@SerdeDefault`) sont appliquées par night-config de la même façon avec tous les moteurs ; NTConfig complète les clés absentes comme avec le moteur par défaut.
- **Énumérations avec nom sérialisé personnalisé** : le schéma propose les noms écrits, pas les noms Java (noms fournis par night-config).
- **Versions de Gson** fournies par l'environnement (Minecraft embarque sa propre version) : NTConfig fonctionne avec la version présente dans l'environnement, dans la plage supportée par le module Gson de night-config.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: NTConfig DOIT permettre de choisir le moteur de conversion (défaut, Gson, Jackson) sans changer l'API de chargement, migration et sauvegarde.
- **FR-002**: Le branchement de chaque moteur alternatif DOIT être livré dans un module NTConfig optionnel, qui s'appuie sur le module night-config correspondant. Ni Gson ni Jackson NE DOIT devenir une dépendance transitive du cœur de NTConfig, de ses modules de format, ni des projets qui n'utilisent pas ce module. *(Recentré : l'isolation des modules de conversion eux-mêmes est déplacée vers night-config `003-serde-engines`, FR-002 et FR-003.)*
- **FR-003**: Les configurations chargées par NTConfig DOIVENT porter le contexte de conversion du moteur choisi, de sorte que l'accès typé aux valeurs passe par ce moteur. *(Recentré : la conversion typée elle-même est déplacée vers night-config `003-serde-engines`, FR-005.)*
- **FR-004**: *Déplacé vers night-config `003-serde-engines`* (FR-010 : annotations et adaptateurs du moteur respectés à la lecture et à l'écriture).
- **FR-005**: Les commentaires, valeurs par défaut, assertions et contraintes NTConfig DOIVENT s'appliquer de façon identique avec tous les moteurs. Les commentaires, valeurs par défaut et assertions sont appliqués par night-config (couche de métadonnées de `003-serde-engines`, FR-040 et FR-041), que NTConfig utilise sans les réimplémenter ; les contraintes déclaratives sont celles de `002-config-validation`.
- **FR-006**: La génération de schéma DOIT utiliser les noms de clés effectivement produits par le moteur choisi, pour les champs, les composants de record et les constantes d'énumération, obtenus par l'accès aux clés de night-config (`003-serde-engines`, FR-020 à FR-022) ; voir `001-editor-schema`.
- **FR-007**: Les erreurs de conversion d'un moteur alternatif DOIVENT apparaître dans le rapport de validation au chemin du champ ; voir `002-config-validation`.
- **FR-008**: Une opération propre au moteur par défaut (adaptateur de type NTConfig, ou tout autre enregistrement qui ne vaut que pour lui) appelée alors qu'un moteur alternatif est actif DOIT échouer avec un message explicite indiquant l'équivalent à utiliser dans ce moteur. La stratégie de nommage n'en fait pas partie (FR-012).
- **FR-009**: Les migrations programmées DOIVENT fonctionner de façon identique avec tous les moteurs.
- **FR-010**: Le branchement Gson DOIT être livré avant le branchement Jackson (même ordre que les modules de night-config).
- **FR-011**: La documentation DOIT décrire le passage d'une configuration existante au moteur Gson : choix du moteur, équivalence des annotations et adaptateurs, conservation des noms de clés existants, et effet d'un choix explicite de laisser le moteur nommer les clés, y compris quand l'instance Gson fournie a déjà sa propre politique de nommage.
- **FR-012**: NTConfig DOIT appliquer par défaut sa stratégie de nommage au moteur choisi, par le pont de nommage de night-config (`003-serde-engines`, FR-042), de sorte qu'un fichier écrit avec le moteur par défaut soit relu et réécrit avec Gson ou Jackson sans clé inconnue ni valeur perdue. Laisser le moteur nommer les clés lui-même DOIT être un choix explicite.
- **FR-013**: La détection des clés inconnues, la lecture et l'écriture de la clé de version, et les migrations DOIVENT obtenir les clés écrites, les champs ignorés et la distinction section / valeur opaque par l'accès aux clés de night-config (`003-serde-engines`, FR-020 à FR-022), au lieu de lire elles-mêmes `@SerdeKey`, `@SerdeSkip`, la stratégie de nommage ou les adaptateurs de type NTConfig.

### Key Entities

- **Moteur de conversion** : composant qui convertit entre objets et arbre de configuration (défaut, Gson, Jackson), fourni par night-config et choisi dans NTConfig.
- **Métadonnées NTConfig** : commentaires, valeurs par défaut, assertions (appliqués par la couche de métadonnées de night-config, quel que soit le moteur) et contraintes (appliquées par la validation NTConfig).
- **Description des clés** : clés écrites et lues par le moteur choisi pour chaque champ, champs ignorés, types écrits comme valeur opaque, nom écrit de chaque constante d'énumération ; NTConfig l'obtient de night-config pour le schéma, le rapport, la détection des clés inconnues, la clé de version et les migrations.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: La suite de tests de chargement/sauvegarde/migration de NTConfig passe à 100 % avec chacun des trois moteurs.
- **SC-002**: Pour les types courants, les fichiers produits par NTConfig avec le moteur par défaut et avec Gson sont équivalents (mêmes clés, mêmes valeurs, mêmes commentaires) sur 100 % des cas de test.
- **SC-003**: Un projet n'utilisant ni Gson ni Jackson a exactement les mêmes dépendances qu'avant cette fonctionnalité.
- **SC-004**: Un développeur Minecraft migre une configuration existante vers le moteur Gson en moins de 15 minutes à partir de la documentation.
- **SC-005**: Pour 100 % des champs des modèles de test, la clé proposée par le schéma est celle écrite dans le fichier, avec chacun des trois moteurs.
- **SC-006**: Un fichier écrit avec le moteur par défaut, puis chargé et sauvegardé avec Gson sans autre changement, donne 0 clé inconnue et 100 % des valeurs conservées, sur tous les modèles de test.

## Assumptions

- Les moteurs Gson et Jackson, leurs règles de conversion, la couche de métadonnées, le pont de nommage et l'accès aux clés sont fournis par night-config `003-serde-engines` ; NTConfig ne réimplémente aucune règle de conversion ni aucune annotation de métadonnées.
- Gson est fourni par l'environnement d'exécution (Minecraft, serveur) ; ni night-config ni NTConfig ne l'embarquent. La plage de versions supportée est celle du module Gson de night-config.
- NTConfig ne lit pas lui-même `@SerdeComment`, `@SerdeDefault` ni `@SerdeAssert` : aujourd'hui, le moteur par défaut les applique pendant `serializeFields` / `deserializeFields`. Avec Gson ou Jackson, c'est la couche de métadonnées de night-config qui le fait ; c'est ce qui permet leur comportement identique. NTConfig lit aujourd'hui `@SerdeKey`, `@SerdeSkip` et sa stratégie de nommage directement (détection des clés inconnues, clé de version, migrations) : FR-013 remplace ces lectures par l'accès aux clés.
- Le module JSON actuel reste disponible ; le moteur Gson est un choix de conversion, pas un format.

### Hors périmètre

- Les moteurs eux-mêmes : conversion, annotations et adaptateurs, couche de métadonnées, pont de nommage, accès aux clés, règles sur les nuls, les nombres, l'ordre des clés, les énumérations et les erreurs, isolation des bibliothèques (night-config `003-serde-engines`).
- Utiliser Gson ou Jackson comme analyseur du format JSON (le format reste géré par night-config).
- Kotlinx.serialization, Moshi ou d'autres moteurs.
- Le polymorphisme (types discriminés).
