# Tasks — 2027-01-01-dashboards-system (PR2)

Kolejność = kolejność realizacji. Każdy task: mały, samodzielny, weryfikowalny.
Nie zaznaczaj [x] bez uruchomionej weryfikacji danego taska.

Założenia bez odpowiedzi użytkownika (clarify timeout) — oznaczone „rekomendacja agenta — do weryfikacji” w proposal.md §Decyzje.

- [x] T1. Porty repo: `UserTeamRoleRepository.findAll`, `LlmApiKeyRepository.findAll`, `EventInvitationRepository.countByStatus` (+adapter), `ScoreAnalysisRepository.countByPhase` — wzorzec T1 z PR1 (port domenowy → SpringData → adapter)
- [x] T2. Podpięcie `AppUser.updateLastLogin()` w `KeycloakOAuth2UserService.findOrCreateAppUser` (ścieżki istniejącego użytkownika) + test
- [x] T3. #8 `UserAccessQueryService` + test (liczniki: aktywni/nieaktywni/system adminzy/brak logowania/>90 dni; role per zespół)
- [x] T4. #9 `IntegrationHealthQueryService` + test (klucze LLM + wiek; fazy analiz; statusy email)
- [x] T5. #10 `BandComparisonQueryService` + test (członkowie, frekwencja %, finanse OPŁACONY/OCZEKUJĄCE per band)
- [x] T6. `SystemInsightsController` (@PreAuthorize SYSTEM_ADMIN) + 3 szablony + karty w hubie `index.html` (th:if isSystemAdmin)
- [x] T7. Bramki: agent-verify.sh przed commitem; mutation-check.sh na `application.query.dashboard.*`
- [x] T8. pre-push-check.sh → push → ci-status.sh do zieleni
- [x] T9. Archiwizacja openspec/changes/2027-01-01-dashboards-system → openspec/specs/