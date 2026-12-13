# Feature Specification: Schéma de configuration pour l'éditeur, par version

**Feature Branch**: `docs/specs-roadmap` (spec seule ; l'implémentation aura sa propre branche)

**Created**: 2026-12-01

**Status**: Draft

**Input**: User description: découpage de la feuille de route ([docs/roadmap.md](../../docs/roadmap.md), spec B). Produire, à partir du modèle de configuration NTConfig, un schéma qui donne à l'administrateur l'autocomplétion, la documentation au survol et les diagnostics dans VS Code (YAML en priorité), et faire pointer chaque fichier vers le schéma de la version de son contenu.

## Dépendances

- **NTSchema `001-schema-model-validation`** : modèle de schéma, dialectes et écriture. Cette spec traduit le modèle de configuration NTConfig vers ce modèle ; elle ne redéfinit ni les types de formes ni les dialectes.
- **Correctif « clés inconnues signalées, backup, commentaires conservés »** (hors spec-kit, voir la feuille de route) : à livrer avant, pour que la référence de schéma réécrite au save ne fasse perdre ni clé sans avertissement ni commentaire de l'utilisateur.

## Acteurs

- **Développeur de mod/plugin** : déclare sa configuration en classes ou records annotés et utilise NTConfig.
- **Administrateur de serveur** : édite les fichiers produits, typiquement dans VS Code.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Autocomplétion et diagnostics pour les fichiers YAML (Priority: P1)

Un développeur obtient, à partir de son modèle de configuration, un schéma décrivant toutes les clés, leurs types, valeurs par défaut, commentaires et valeurs autorisées. Le fichier YAML sauvegardé pointe vers ce schéma : l'administrateur qui l'ouvre dans VS Code (extension YAML) a l'autocomplétion, la documentation au survol et le soulignement des clés mal orthographiées et des valeurs du mauvais type.

**Why this priority**: C'est le gain le plus visible pour l'utilisateur final, et la demande à l'origine du travail. La cible principale est le YAML.

**Independent Test**: Générer le schéma du modèle d'exemple du projet (types simples, énumération, sections imbriquées, listes, dictionnaires, commentaires multilignes, champ converti par un adaptateur), sauvegarder la configuration en YAML, ouvrir le fichier dans VS Code : l'autocomplétion propose les clés, le survol affiche les commentaires, une faute de frappe dans un nom de clé est soulignée.

**Acceptance Scenarios**:

1. **Given** un modèle annoté avec des commentaires, **When** le développeur demande le schéma, **Then** chaque clé porte le nom réellement écrit dans le fichier (stratégie de nommage et renommages appliqués), sa description et sa valeur par défaut.
2. **Given** un champ énuméré, **When** le schéma est généré, **Then** seules les valeurs de l'énumération sont proposées et acceptées par l'éditeur.
9. **Given** un champ entier 32 bits, **When** l'administrateur saisit `3000000000`, **Then** l'éditeur souligne la valeur comme hors bornes.
3. **Given** la référence de schéma activée, **When** la configuration est sauvegardée en YAML, **Then** la première ligne du fichier indique à l'éditeur où trouver le schéma, et l'en-tête de configuration déclaré est conservé en dessous.
4. **Given** une section correspondant à un objet du modèle, **When** l'administrateur y tape une clé inexistante, **Then** l'éditeur la signale.
5. **Given** un champ numérique primitif, **When** l'administrateur laisse la valeur vide, **Then** l'éditeur signale l'erreur ; **Given** un champ qui accepte l'absence de valeur, **Then** une valeur vide n'est pas signalée.
6. **Given** un commentaire multiligne, **When** l'administrateur survole la clé, **Then** le texte est affiché avec ses retours à la ligne.
7. **Given** une clé absente du fichier, **When** l'administrateur ouvre le fichier, **Then** l'éditeur ne la signale pas comme manquante (elle sera complétée par la valeur par défaut au chargement).
8. **Given** un champ converti par un adaptateur de type (ex. un identifiant écrit sous forme de texte), **When** le schéma est généré, **Then** le champ est décrit sous la forme écrite dans le fichier, ou de façon permissive si cette forme est indéterminable, jamais sous sa forme Java.

---

### User Story 2 - Un schéma par version de configuration (Priority: P2)

Chaque version du modèle de configuration a son propre schéma. Un fichier pointe vers le schéma de la version de son contenu : un fichier resté en ancienne version n'est pas signalé à tort par l'éditeur, et après migration puis sauvegarde il pointe vers le schéma de la nouvelle version. Le développeur peut produire le fichier de schéma de la version courante à chaque release pour le publier.

**Why this priority**: Sans cela, la référence de schéma rendrait rouges tous les fichiers légitimes antérieurs à une migration. Utile dès que les migrations (déjà livrées) sont utilisées.

**Independent Test**: Avec un modèle en version 3 et un fichier en version 2 : vérifier que le fichier sauvegardé sans migration référence le schéma v2, puis qu'après migration et sauvegarde il référence le schéma v3.

**Acceptance Scenarios**:

1. **Given** une configuration en version 3, **When** elle est sauvegardée, **Then** sa référence de schéma désigne le schéma de la version 3.
2. **Given** un fichier en version 2 migré vers la version 3, **When** il est sauvegardé, **Then** sa référence est mise à jour vers la version 3, sans doublon de la ligne de référence.
3. **Given** un développeur qui prépare une release, **When** il demande l'écriture du schéma, **Then** il obtient un fichier dont le nom inclut la version, prêt à être publié.
4. **Given** un modèle sans notion de version, **When** il est sauvegardé, **Then** la référence désigne un schéma sans numéro de version.
5. **Given** un emplacement de publication configuré (chemin relatif ou adresse web), **When** la configuration est sauvegardée, **Then** la référence pointe vers cet emplacement avec le nom versionné.

---

### User Story 3 - Fichiers JSON et TOML (Priority: P3)

Les mêmes bénéfices sont disponibles, au mieux, pour les configurations JSON et TOML.

**Why this priority**: Les configurations NTConfig sont surtout en YAML ; JSON et TOML sont un bonus.

**Independent Test**: Sauvegarder le modèle d'exemple en JSON avec référence activée, l'ouvrir dans VS Code : autocomplétion et diagnostics fonctionnent, la clé de référence n'est pas signalée comme inconnue.

**Acceptance Scenarios**:

1. **Given** une configuration JSON avec référence activée, **When** elle est sauvegardée, **Then** le fichier contient la clé de référence au schéma, et cette clé n'est pas signalée comme inconnue par le schéma.
2. **Given** une configuration JSON relue par NTConfig, **When** elle est chargée, **Then** la clé de référence n'est ni passée au modèle ni signalée comme clé inconnue.
3. **Given** une configuration TOML, **When** elle est sauvegardée avec la référence activée, **Then** la directive de l'outil éditeur TOML courant est écrite si elle existe de façon fiable ; sinon rien n'est écrit et la documentation explique l'association manuelle dans les réglages de l'éditeur.

---

### Edge Cases

- **Types récursifs** : la génération se termine et produit une référence.
- **Génériques non résolus, dictionnaires à clés non textuelles, polymorphisme** : décrits de façon permissive ; le développeur est averti au moment de la génération, avec le chemin du champ.
- **Booléens YAML 1.2** : `yes`/`on` sont des chaînes ; l'éditeur et l'exécution sont d'accord ; le piège est documenté pour les utilisateurs venant de Bukkit.
- **Valeur décimale pour un entier** (`25565.0`) : l'éditeur la souligne alors que l'exécution l'accepte ; documenté, et signalé à l'exécution par la spec `002-config-validation`.
- **Référence de schéma déjà présente** (ancienne version, modifiée à la main) : remplacée, jamais dupliquée ; l'en-tête déclaré n'est pas altéré.
- **Champ de version absent du fichier** alors que le modèle en déclare un : traité comme la version par défaut, comme aujourd'hui ; la référence suit.
- **Champs ignorés à la sérialisation** : absents du schéma.
- **Le schéma d'une version antérieure n'a pas été publié** : la référence est écrite quand même ; l'éditeur signale un schéma introuvable, sans impact sur l'exécution.

## Requirements *(mandatory)*

### Functional Requirements

**Génération**

- **FR-001**: NTConfig DOIT produire, à partir d'un modèle de configuration et de son instance par défaut, un modèle de schéma NTSchema décrivant chaque clé avec son nom tel qu'écrit dans le fichier, son type, sa valeur par défaut et sa description issue des commentaires.
- **FR-002**: La génération DOIT couvrir : textes, entiers, décimaux, nombres de précision arbitraire, booléens, énumérations, dates et instants (formats standard de NTSchema), dates-heures et heures sans décalage horaire (formats « date-heure locale » et « heure locale » de NTSchema), chemins et adresses (décrits comme textes avec leur format), sections imbriquées (classes et records), listes, ensembles, tableaux, dictionnaires à clés textuelles, et types convertis par un adaptateur.
- **FR-003**: Les sections correspondant à des objets du modèle DOIVENT être fermées (clés inconnues signalées par l'éditeur).
- **FR-004**: L'absence de valeur DOIT être acceptée uniquement pour les champs qui l'acceptent ; aucun champ NE DOIT être marqué obligatoire.
- **FR-005**: Le champ de version NE DOIT PAS être contraint à une valeur fixe.
- **FR-006**: Les commentaires DOIVENT être exportés en description texte et en description formatée, retours à la ligne conservés.
- **FR-007**: Les valeurs par défaut DOIVENT être celles réellement écrites pour l'instance par défaut, après application des adaptateurs et fournisseurs de valeurs par défaut.
- **FR-008**: Les noms de clés du schéma DOIVENT être identiques à ceux écrits lors de la sauvegarde ; un test automatique DOIT vérifier que les clés du schéma englobent toutes les clés de l'instance par défaut sauvegardée.
- **FR-009**: La génération DOIT se terminer sur les types récursifs et avertir le développeur, chemin à l'appui, de chaque champ décrit de façon permissive.
- **FR-010**: Le développeur DOIT pouvoir choisir le dialecte (draft-07 par défaut, 2020-12) parmi ceux de NTSchema.
- **FR-011**: Chaque champ numérique DOIT être borné par la capacité de son type Java (entier 8, 16, 32 ou 64 bits ; décimal simple précision), intersectée avec les bornes déclarées (spec `002-config-validation`).

**Référence de schéma et versions**

- **FR-020**: Le développeur DOIT pouvoir écrire le schéma dans un fichier sur demande.
- **FR-021**: Le développeur DOIT pouvoir activer, par modèle de configuration, l'écriture d'une référence de schéma au save, en précisant l'emplacement de publication (chemin relatif au fichier ou adresse web).
- **FR-022**: En YAML, la référence DOIT être la première ligne de commentaire du fichier, au format reconnu par yaml-language-server, et l'en-tête déclaré DOIT être conservé.
- **FR-023**: La référence DOIT désigner le schéma de la version du contenu sauvegardé et DOIT être mise à jour après migration.
- **FR-024**: Le nom du fichier de schéma DOIT inclure la version lorsque le modèle en déclare une.
- **FR-025**: Les schémas des versions antérieures DOIVENT être produits depuis le modèle tel qu'il était à cette version (au moment de la release), jamais reconstruits à partir des migrations.
- **FR-026**: En JSON, la clé de référence DOIT être autorisée par le schéma, ignorée au chargement par le modèle et jamais signalée comme clé inconnue.
- **FR-027**: Une référence existante DOIT être remplacée, jamais dupliquée.

### Key Entities

- **Modèle de configuration** : classes ou records annotés ; source de vérité unique.
- **Modèle de schéma** : défini par NTSchema ; produit ici à partir du modèle de configuration.
- **Référence de schéma** : ligne d'en-tête (YAML), clé (JSON) ou directive (TOML) indiquant à l'éditeur le schéma à appliquer ; dépend de la version du contenu.
- **Emplacement de publication** : chemin ou adresse où les schémas versionnés sont publiés.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Pour le modèle d'exemple du projet ouvert dans VS Code avec l'extension YAML, 100 % des clés sont proposées en autocomplétion, 100 % des commentaires s'affichent au survol, et une faute de frappe dans un nom de clé est soulignée.
- **SC-002**: Le test d'englobement des clés passe pour 100 % des modèles de test.
- **SC-003**: Un fichier en version antérieure non migré n'affiche aucun diagnostic de l'éditeur dû au changement de version.
- **SC-004**: Après 10 cycles chargement → migration → sauvegarde, le fichier contient exactement une ligne de référence de schéma.
- **SC-005**: Un développeur active le schéma pour un modèle existant en moins de 10 minutes à partir de la documentation.

## Assumptions

- La cible prioritaire est VS Code avec l'extension YAML (yaml-language-server). JSON est supporté via la clé de référence ; TOML seulement si une directive fiable existe dans l'outil éditeur courant.
- draft-07 est le dialecte par défaut parce que le service JSON intégré à VS Code ne gère pas correctement 2020-12.
- La stratégie de fusion par défaut (compléter les clés manquantes avec les valeurs par défaut) est conservée ; c'est pourquoi aucun champ n'est obligatoire.
- NTConfig ne relit pas la référence de schéma : la version fait foi d'après le contenu, pas d'après l'en-tête.
- La publication des schémas (hébergement, CI) est à la charge du développeur ; NTConfig produit les fichiers.

### Hors périmètre

- Validation à l'exécution, contraintes déclaratives, politique des clés inconnues (spec `002-config-validation`).
- Moteurs Gson/Jackson (night-config `003-serde-engines`, intégrés par la spec `003-serialization-engines`).
- Plugin de build ou processeur d'annotations générant les schémas à la compilation.
- Polymorphisme dans le schéma.
- HOCON.
