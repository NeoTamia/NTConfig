# Feuille de route : schémas, validation et moteurs de sérialisation

Index des specs qui découlent de la comparaison NTConfig / BoostedYAML / fork night-config.
Chaque spec vit dans le dépôt dont elle modifie le code. Ce document ne contient aucune exigence :
il relie les specs, fixe l'ordre et le périmètre commun.

## Specs

| Id | Spec | Dépôt | Contenu | Dépend de |
|---|---|---|---|---|
| — | Clés inconnues signalées, backup, commentaires conservés | NTConfig | Correctif, hors spec-kit (voir ci-dessous) ; **livré** (#45, #48) | — |
| A | [`001-schema-model-validation`](../../NTSchema/specs/001-schema-model-validation/spec.md) | NTSchema | Modèle de schéma, écriture draft-07 / 2020-12, validateur générique, **format du rapport**, API Kotlin | — |
| B | [`001-editor-schema`](../specs/001-editor-schema/spec.md) | NTConfig | Schéma pour l'éditeur (YAML d'abord), référence de schéma au save, schémas par version | A, correctif |
| C | [`002-config-validation`](../specs/002-config-validation/spec.md) | NTConfig | Rapport avec chemin et raison, contraintes déclaratives, mode strict, récepteur d'avertissements | A, B, correctif |
| D | [`001-serde-seam-upstream-sync`](../../night-config/specs/001-serde-seam-upstream-sync/spec.md) | night-config | Point d'extension du moteur de conversion, sûreté YAML, reprise records / TOML 1.1, registre de synchro ; **livré** (dans `dev`) | — |
| F | [`003-serde-engines`](../../night-config/specs/003-serde-engines/spec.md) | night-config | Moteurs Gson puis Jackson en modules séparés, couche de métadonnées et pont de nommage communs à tous les moteurs, accès aux clés écrites et lues par un moteur | D (US1) |
| E | [`003-serialization-engines`](../specs/003-serialization-engines/spec.md) | NTConfig | Intégration des moteurs Gson puis Jackson : choix du moteur, stratégie de nommage NTConfig appliquée au moteur, schéma, rapport, clés inconnues et migrations avec les clés du moteur | F (US1 à US3 pour Gson, US4 pour Jackson), idéalement B et C |

Les liens relatifs supposent les trois dépôts côte à côte dans le même dossier parent.

## Branches

- NTConfig : tout part de `dev`. La branche `feature/migration-from-files` est un POC (fichiers de
  migration `ntconfig-migration/v1`), conservé en local comme référence ; aucune spec n'en dépend.
- night-config : tout part de `dev` (10 commits d'avance sur `main`, dont de nouveaux types dans la
  conversion).
- NTSchema : `main` (pas de branche `dev`).

## Ordre

1. **Correctif clés inconnues** : livré (#45, puis #48 pour les écarts avec cette feuille de route).
2. **D** : livré (dans `dev` de night-config).
3. **A** et **F** en parallèle, dès maintenant : A ne dépend de rien, F ne dépend que de D, et ils ne se croisent pas.
4. **B**, puis **C** (C exporte ses contraintes dans le schéma de B).
5. **E**, après F, et idéalement après B et C.

## Contrat partagé

Le modèle de schéma et le format du rapport de validation (anomalie : chemin, catégorie, gravité,
attendu, trouvé, message) sont définis **uniquement** dans la spec A. B et C y renvoient. Toute
évolution du contrat passe par une modification de la spec A.

## Correctif hors spec-kit : clés inconnues et commentaires perdus au save

Avant le correctif, `save(Path, T)` construisait une configuration vide puis y sérialisait le POJO : toute clé du
fichier absente du modèle disparaît sans un mot, et tous les commentaires écrits par l'utilisateur
aussi. C'est un bug avec un critère de test clair, il ne justifie pas une spec.

- Branches `fix/unknown-keys-warn-backup` (#45) puis `fix/spec-gaps` (#48), depuis `dev`. La première approche, qui conservait les clés
  inconnues dans le fichier (`fix/preserve-unknown-keys`), est abandonnée : trop de code fragile, et
  les clés dans les listes restaient perdues.
- Clés inconnues : détectées après toute la chaîne de migrations (chemin JSONPath, index de liste
  inclus), signalées, puis retirées après un backup du fichier. En mode strict : erreur, rien n'est
  écrit.
- Backups : noms avec date et hash du contenu, plus aucun écrasement.
- Commentaires : ceux du fichier sont repris au save et à la migration, y compris les commentaires de
  fin de ligne, de pied de fichier et d'élément de liste, et les lignes vides (night-config 3.11.0
  les lit en YAML comme en TOML) ; le commentaire du fichier l'emporte sur `@SerdeComment`, une
  migration peut le réinitialiser (`resetComment`).
- Sans fichier existant, le comportement est inchangé.
- Livré par #45 et #48. #45 apporte le signalement, le mode strict global, le backup avant le
  retrait des clés inconnues ou l'écrasement d'un fichier illisible, et la reprise des commentaires.
  #48 remplace `UnknownKeyHandler` par le récepteur `NTConfigWarningHandler` (clés inconnues,
  fichier illisible, hook de migration en échec ; une exception du récepteur ne fait plus échouer
  l'opération), renomme le mode strict en `setStrictMode` et ajoute `Strictness` par appel, signale
  aussi les clés inconnues au chargement, prend le backup même quand `BackupManager` est désactivé,
  et fait refuser par `migrateAndLoad` et `loadAndUpdate` un fichier qui ne se parse pas (exception,
  rien n'est écrit) au lieu de l'écraser.

## Choix techniques déjà tranchés

- **NTSchema : cœur en Java, API Kotlin dans un module séparé.** Un cœur Kotlin imposerait
  `kotlin-stdlib` à l'exécution (le build déclare la stdlib en `compileOnly`, donc la dépendance serait
  cachée chez le consommateur), ce qui contredit l'exigence « zéro dépendance ». Dans l'écosystème
  Minecraft, la stdlib Kotlin n'est pas garantie (Fabric passe par `fabric-language-kotlin`). Le cœur
  de NTConfig est aussi en Java.
- **Dialecte par défaut draft-07**, 2020-12 en option : le service JSON intégré à VS Code ne gère pas
  correctement 2020-12, yaml-language-server gère les deux.
- **Pas de `required`, pas de `const` sur la version** dans les schémas : une clé absente est complétée
  par défaut, un fichier en ancienne version est valide.
- **Clés inconnues : signalées puis retirées après backup**, jamais en silence. Avertissement en mode
  normal, erreur sans écriture en mode strict. Les conserver dans le fichier a été écarté (code
  fragile, listes non couvertes).
- **Validation toujours active, mode strict désactivé par défaut** (global, modifiable par chargement).
  Les conversions implicites (décimal entier → entier, perte de précision vers double) sont des
  avertissements, des erreurs en mode strict.
- **Avertissements via un récepteur** enregistré sur l'instance NTConfig ; par défaut le journal du JDK.
- **Bornes de type** : chaque champ numérique est borné par la capacité de son type Java, dans le schéma
  comme à la validation.
- **`deprecated`** : `deprecationMessage` (extension VS Code) en draft-07.
- **NTConfig : Java d'abord, Kotlin facultatif.** Les extensions `registerJson()`/`registerToml()`/
  `registerYaml()` restent dans le `src/main/kotlin` de leur module de format, stdlib en `compileOnly`
  (aucun package partagé entre JAR, pas de changement cassant). Plugins de convention explicites :
  `ntconfig-build` (Java), `ntconfig-kotlin` (extensions facultatives), `ntconfig-kotlin-tests`
  (Kotlin en test seulement, contrôle sur `check`), `ntconfig-publish` (publication opt-in).
- **Pas de fat JAR pour les bibliothèques** (Shadow retiré). Publication opt-in par plugin ; une tâche
  `publish` sans module publiable échoue au lieu de réussir à vide. Même règle dans java-template,
  kotlin-template et plugin-template (où seul le JAR du plugin, relocalisé, est shadé).

## Hors périmètre commun

- Améliorer ou exposer `ConfigSpec` de night-config (modèle en double, code d'origine).
- Lire ou interpréter un JSON Schema tiers ; langage dédié de description de schéma.
- Reconstruire les schémas historiques à partir des migrations.
- Polymorphisme (types discriminés).
- Plugin Gradle ou processeur d'annotations pour générer les schémas.
- Numéros de ligne dans les rapports (night-config n'expose pas de positions).
- HOCON.
- Revenir aux noms de paquets d'origine du fork, ou changer sa numérotation de version (décisions séparées).
