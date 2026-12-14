# Tasks — 2026-12-events-api-dto

Kolejność = kolejność realizacji. Każdy task: mały, samodzielny, weryfikowalny.
Nie zaznaczaj [x] bez uruchomionej weryfikacji danego taska.

- [ ] T1. OpenSpec `proposal.md` + `tasks.md` (ten plik) — grilling rozstrzygnięty, kryteria akceptacji, bramy.
  Weryfikacja: pliki pod `openspec/changes/2026-12-events-api-dto/`, C1 w karcie Kanban odnotowane.
- [ ] T2. Test regresji kontraktowy RED: `EventApiReadContractTest` (SpringBootTest + MockMvc + login testowy) —
  scenariusze: lista 200+pełny JSON; detail 200+`allGroups[]`; 404 unknown id; 409 cross-team; 400 no-team.
  Weryfikacja: na obecnym kodzie scenariusze 200 FAIL z `LazyInitializationException` (potwierdza mechanizm),
  404/409 pasują (istniejące zachowanie, teraz asertyczne).
- [ ] T3. `EventQueryService`: + `getApiEvents(Long bandId)` → `List<EventDetailDto>`;
  + `getApiEventDetail(Long id, Long bandId)` → `EventDetailDto` z guardem cross-team (409) i NotFound (404).
  Weryfikacja: testy jednostkowe pod oba; `agent-quick.sh` zielony.
- [ ] T4. `EventController`: `getAllEvents` → `queryService.getApiEvents(teamId)` z wczesnym 400 gdy `teamId==null`;
  `getEvent(id, teamId)` → `queryService.getApiEventDetail(id, teamId)`.
  Weryfikacja: `EventApiReadContractTest` GREEN (5/5), brak regresji UI.
- [ ] T5. Asercje pod PIT: testy jednostkowe mapowania DTO (consent, priority sort instrumentów, puste
  participations) — brak przeżywających mutantów w zmienionej klasie.
  Weryfikacja: `mutation-check.sh 'pl.michalbzowski.windband.application.query.event.*'` bez żywych mutantów.
- [ ] T6. Bramki: `agent-verify.sh` (clean verify + checkstyle + spotbugs) na staged tree, exit 0.
- [ ] T7. Commit + push: `pre-push-check.sh` → `git push -u origin fix/issue-333`; auto-PR nadpisać
  tytułem/ciałem PL (`gh pr edit <n>`). Weryfikacja: `ci-status.sh` zielone (build, pipeline-lint, pit).
- [ ] T8. Merge + Railway prod (C4) + smoke prod (C5): `curl -skI https://app.bandmanager.pl/` = 2xx;
  weryfikacja DOM listy/szczegółów przez przeglądarkę z konta vault.
- [ ] T9. Zamknięcie issue #333 (C6): komentarz z raportem (SHA, PR, runy CI, deployment, dowody C1–C5);
  archiwizacja `openspec/changes/2026-12-events-api-dto` → `openspec/specs`.
