# Specification Quality Checklist: Intégration des moteurs de sérialisation Gson et Jackson

**Purpose**: Validate specification completeness and quality before proceeding to planning
**Created**: 2026-12-01
**Feature**: [spec.md](../spec.md)

## Content Quality

- [x] No implementation details (languages, frameworks, APIs)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders
- [x] All mandatory sections completed

## Requirement Completeness

- [x] No [NEEDS CLARIFICATION] markers remain
- [x] Requirements are testable and unambiguous
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [x] All acceptance scenarios are defined
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature Readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [x] Feature meets measurable outcomes defined in Success Criteria
- [x] No implementation details leak into specification

## Notes

- Spec E de `docs/roadmap.md`. Dépend de night-config 001 (User Story 1, livrée) et de night-config `003-serde-engines` (spec F).
- Gson et Jackson sont le sujet même de la fonctionnalité (moteurs demandés), pas des choix d'implémentation.
- La plage de versions Gson supportée est celle du module Gson de night-config, fixée à son plan.
- Itération 1 : tous les items passent.
- Itération 2 (2026-12-13, découpage) : les moteurs eux-mêmes passent dans night-config `003-serde-engines`. FR-004 est déplacée ; FR-002 et FR-003 sont recentrées sur ce que fait NTConfig (modules optionnels, contexte attaché aux configurations) ; FR-006 renvoie à l'accès aux noms de night-config ; FR-008 couvre aussi la stratégie de nommage ; FR-011 (documentation de migration, liée à SC-004) et SC-005 (clés du schéma = clés écrites) sont ajoutés. Les identifiants des exigences restées dans NTConfig sont inchangés. Tous les items passent.
- Itération 3 (2026-12-13, après revue) : NTConfig ne lit pas lui-même `@SerdeComment`, `@SerdeDefault` ni `@SerdeAssert` ; FR-005 et les hypothèses s'appuient désormais sur la couche de métadonnées de night-config. La stratégie de nommage de NTConfig s'applique au moteur choisi par le pont de night-config (FR-012) : FR-008, le scénario 4 de la User Story 1 et le cas « Mélange » ne la traitent plus comme une erreur, et le cas de changement de moteur ne garde le changement de clés que pour un choix explicite. Ajouts : scénarios 8 (fichier du moteur par défaut relu avec Gson sans clé inconnue) et 9 (adaptateur de l'instance Gson) de la User Story 1, FR-013 (clés inconnues, clé de version et migrations par l'accès aux clés), SC-006. Le scénario 2 de la User Story 1 couvre à nouveau le fichier et le schéma. Tous les items passent.
