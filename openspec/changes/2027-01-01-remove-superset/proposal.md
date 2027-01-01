# Proposal: usunięcie martwego backendu Superseta

- **id:** 2027-01-01-remove-superset
- **branch:** chore/remove-superset
- **data:** 2027-01-01

## Problem i cel

Integracja z Apache Superset (czerwiec 2026) została porzucona po czterech dniach
na rzecz natywnych dashboardów (Thymeleaf + Pico.css + JPA). Commit 9a6f6132
ukrył UI, ale scaffolding został w kodzie: 14 klas (kontrolery `/dashboards`,
`/admin/dashboards`, `/api/dashboards/**`, sync, encje, klient HTTP), 4 szablony,
embedded SDK, klucze konfiguracji. Martwy kod ciągnie PIT (pakiet
`application.query.dashboard` ~3% убijalnych mutantów), zniechęca do nowych
dashboardów i zaśmiega dokumentację. Cel: wyciąć scaffolding, zachować historię
migracji Flyway i nie ruszyć natywnych dashboardów członkowskich (`/dashboard`).

## Rozstrzygnięcia

- Migracje V15–V17 zostają nietknięte (historia zastosowanych migracji w prod;
  ich usunięcie złamałoby Flyway validate). Tabele `superset_dashboards` i
  `dashboard_band_assignments` zostają osierocone (null risk).
- `RestTemplateConfig` zostaje jako generyczny bean (timeouty 10s/30s dla
  SendGrid/EventController); wycięty interceptor Host-a i `@Value` Superseta.
- Natywny dashboard członkowskie (`/dashboard`, 7 testów UI) nietknięty.
- Sekrety `superset.*` znikają z `application-test.yml`; zmienne `SUPERSET_*`
  na Railway można usunąć zewnętrznie (aplikacja ich nie czyta).

## Pożądkowane zmiany

- Usunięte: 14 klas main, 2 testy UI, `templates/dashboards/`,
  `static/js/superset-embedded-sdk.js`, klucze yml.
- Zmienione: `RestTemplateConfig`, `PageHeaderConsistencyUiTest` (−3 testy),
  `PROJECT_DOCS.md`, `application.yml`, `application-test.yml`.
- Nowe: ten change + archiwum `2027-01-01-admin-dashboards`.
