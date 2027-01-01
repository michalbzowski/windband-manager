# Tasks — 2027-01-01-dashboards-band

Kolejność = kolejność realizacji. Każdy task: mały, samodzielny, weryfikowalny.
Nie zaznaczaj [x] bez uruchomionej weryfikacji danego taska.

- [x] T1. Repozytoria: `ConsentRepository.findAllByBandId` + `ConsentTokenRepository.findAllByBandId` (domain interfaces + SpringData adapters + JpaRepositories; nazwa zsyndefronizowana z `findAllByMember_Band_Id` — Spring Data i tak generuje to samo zapytanie). Brak migracji — tylko zapytania derived na istniejących tabelach.
- [x] T2. `AttendanceHeatmapQueryService` (application/query/dashboard): heatmapa członek × miesiąc (okno 6 miesięcy), TOP/WORST absencji, liczniki prób zaplanowanych vs odbyte + średnia frekwencja.
- [x] T3. `ConsentCoverageQueryService`: coverage per ConsentType (%), tabela członków, liczniki „bez jakiejkolwiek zgody" i „tokeny bez odpowiedzi". Etykiety PL przeniesione do `ConsentType.getDisplayName()` (single source of truth; `ConsentController` stracił mapę `displayNames`).
- [x] T4. `ScoreLibraryFlowQueryService`: przepływ per utwór (status, części, faza/wiek analizy, booklet) + liczniki zatorów. Metoda repo: `ScoreAnalysisRepository.findAllByCompositionIdInOrderByIdAsc` (batch read, zamiast `findAllByComposition_IdIn` z pierwotnego szkicu).
- [x] T5. `EquipmentRegistryQueryService`: liczniki per kategoria × stan lifecycle (`ItemLifecycleStatus.getDisplayName()` — etykiety dodane do enuma), otwarte serwisy z flagą overdue (domena: `isOpen()`/`isOverdue()`), otwarte potrzeby sortowane priorytetem.
- [x] T6. `AdminInsightsController`: 4 nowe GET-y (`/frekwencja`, `/zgodnosci`, `/nuty`, `/sprzet`) + karty w `admin/insights/index.html`; 4 nowe szablony wg wzorca `puls.html`.
- [x] T7. Testy jednostkowe: `AttendanceHeatmapQueryServiceTest`, `ConsentCoverageQueryServiceTest`, `ScoreLibraryFlowQueryServiceTest`, `EquipmentRegistryQueryServiceTest` (mockito, wzorzec `AdminInsightsQueryServiceTest`; encje przez publiczne fabryki + assignId refleksją tam, gdzie potrzebne id).
- [x] T8. Rozszerzenie `AdminInsightsControllerTest` o 4 endpointy (brak zespołu → pusty widok; `frekwencjaWithoutTeamPassesEmptyView`).
- [ ] T9. Bramki: `scripts/agent-quick.sh` po każdej warstwie; `scripts/agent-verify.sh` przed commitem.
- [x] T10. `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.query.dashboard.*'` — 90% killed (próg 50). Przeżyłe 15: mutate rownoważne (boundary 0/0, `EnumMap` ordinal vs sort), gałęzie defensywne bez dostępu przez publiczne fabryki (null status/data/timestamps) + 1 dziedziczy z `AdminInsightsQueryService` (dług istniejący na main). Fixtures wzmocnione: komórki multilineowe (wszystkie 4 liczniki), odwrócone fixture sortowania, asercje ścieżek null.
- [ ] T11. `scripts/pre-push-check.sh` → push → `scripts/ci-status.sh` do zieleni; PR z polskim body.
- [ ] T12. Archiwizacja `openspec/changes/2027-01-01-dashboards-band` po merge.