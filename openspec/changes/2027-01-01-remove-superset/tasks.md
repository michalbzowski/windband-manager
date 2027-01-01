# Tasks — 2027-01-01-remove-superset

- [x] T1. Usunąć 14 klas main (adapter/in/web ×3, application/{command,query}/dashboard,
      domain/dashboard, infrastructure/superset) + 2 testy UI + templates/dashboards/
      + static/js/superset-embedded-sdk.js.
- [x] T2. Wyciąć bloki `superset:` z application.yml i application-test.yml
      (wraz z `keycloak.superset`).
- [x] T3. Uogólnić RestTemplateConfig (timeouty 10s/30s zostają; interceptor
      Host-a i @Value superseta wycięte).
- [x] T4. Usunąć 3 testy nagłówków ze starego routingu z PageHeaderConsistencyUiTest.
- [x] T5. PROJECT_DOCS.md: wyciąć wzmianki, sekcja Superset → tombstone.
- [ ] T6. Bramki: scripts/agent-verify.sh → commit → pre-push-check.sh → push → CI.
- [ ] T7. Merge + archiwum 2027-01-01-admin-dashboards.
