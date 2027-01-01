# Zmiana: Dashboardy bandowe — Frekwencja prób, Zgodności i RODO, Biblioteka nut, Ewidencja sprzętu

Identyfikator: `2027-01-01-dashboards-band` · Branch: `feat/dashboards-band` · Data: 2027-01-01

## 1. Problem i cel
Po wdrożeniu pierwszych trzech dashboardów administratora (Puls zespołu, Wpływy,
Kalendarz — PR #414) brakuje czterech dashboardów bandowych, które zamieniają
gromadzone dane w decyzje operacyjne: frekwencja prób (predyktor gotowości
koncertowej), coverage zgód RODO (wymóg prawny), przepływ biblioteki nut
(wąskie gardło przygotowań) i ewidencja sprzętu (proaktywny rejestr serwisów
i potrzeb).

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Given zespół z próbami i frekwencją, When admin wejdzie na `/admin/insights/frekwencja`,
      Then widzi heatmapę per członek × miesiąc (ostatnie 6 miesięcy włącznie z bieżącym),
      listę TOP 5 frekwencji i WORST 5 nieusprawiedliwionych nieobecności oraz liczniki
      prób zaplanowanych vs odbyte ze średnią frekwencją.
- [ ] Given members z consentami i tokenami, When admin wejdzie na `/admin/insights/zgodnosci`,
      Then widzi coverage per typ zgody (EVENTS, MANAGER_MESSAGES, INVENTORY_SUMMARY) w %,
      tabelę członków ze statusami zgód, liczbę członków bez jakiejkolwiek zgody
      i liczbę tokenów bez odpowiedzi.
- [ ] Given utwory z analizami, częściami i bookletami, When admin wejdzie na `/admin/insights/nuty`,
      Then widzi przepływ per utwór (status, liczba części, faza analizy, wiek analizy,
      obecność w bookletcie) oraz liczniki zatorów: utwory bez części, utwory z częściami
      spoza bookletu, analizy FAILED, najstarsza analiza w dniach.
- [ ] Given sprzęt, serwisy i potrzeby, When admin wejdzie na `/admin/insights/sprzet`,
      Then widzi liczniki stanów per kategoria (ItemType), otwarte serwisy z flagą
      overdue (serviceDate < dziś) oraz otwarte potrzeby posortowane priorytetem.
- [ ] Brak zespołu (hasTeam=false) → wszystkie cztery strony renderują alert informacyjny
      bez zapytań do warstwy agregacji (wzorzec `kalendarzWithoutTeamDoesNotQueryMeetings`).
- [ ] Dostęp: istniejąca reguła `/admin/**` (ADMIN, SYSTEM_ADMIN) — bez zmian w SecurityConfig.

## 3. Grilling — rozstrzygnięte pytania
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Podział na PR-y? | PR1 = bandowe (2,4,5,6); PR2 = systemowe (8,9,10) | użytkownik |
| #8 logowania: lastLoginAt czy pełny log? | lastLoginAt (PR2, bez migracji) | użytkownik |
| #9 email: storage statusów? | Ogranicz #9 do kluczy LLM + analiz score; e-maile później (PR2) | użytkownik |
| #9 wygaśnięcia kluczy LLM? | Bez modelowania wygaśnięcia — wiek (createdAt) + liczba analiz na klucz (PR2) | użytkownik |
| #10 dostęp? | Tylko SYSTEM_ADMIN (PR2) | użytkownik |
| Które role zespołu widzą PR1? | ADMIN + SYSTEM_ADMIN przez istniejącą regułę `/admin/**` | istnieający stan SecurityConfig |
| Migracje Flyway? | Brak — wszystkie dashboardy czytają istniejące tabele | stan danych (Consent, ConsentToken, Attendance, ScoreAnalysis, Booklet, InventoryItem, InstrumentServiceRecord, InventoryNeed) |
| Zachowanie przy braku uprawnień? | 403/redirect jak inne `/admin/**` — bez zmian | istniejący stan |
| Kontrakt API windband-inventory? | Bez zmian — tylko nowe endpointy stron Thymeleaf | — |
| Co NIE jest w zakresie PR1? | #8, #9, #10 (PR2); e-maile w #9; logowania w #8; wygaśnięcia kluczy LLM | decyzje użytkownika |

## 4. Rozwiązanie (skrót techniczny)
Cztery nowe serwery zapytań w `application/query/dashboard` (wzorzec
`AdminInsightsQueryService` — agregacja w serwisie, szablony renderują płaskie
recordy, open-in-view=false):
- `AttendanceHeatmapQueryService` — heatmapa członek × miesiąc z okna 6 miesięcy;
  źródło: `RehearsalQueryService.getPastRehearsals/getUpcomingRehearsals`.
- `ConsentCoverageQueryService` — source: nowe zapytania batch
  `ConsentRepository.findAllByMember_Band_Id` / `ConsentTokenRepository.findAllByMember_Band_Id`
  (+ adaptery Spring Data) zamiast N+1 `findByMember` per członek.
- `ScoreLibraryFlowQueryService` — source: `CompositionRepository.findAllByBand`,
  nowe `ScoreAnalysisRepository.findAllByComposition_IdIn`, `CompositionInstrumentRepository.findAllByBand`,
  `BookletRepository.findAllByBandIdOrderByUpdatedAtDesc` (parts EAGER).
- `EquipmentRegistryQueryService` — source: `InventoryItemRepository.findAllByBandId`,
  `InstrumentServiceRecordRepository.findByBandId`, `InventoryNeedRepository.findOpenNeeds`.

Kontroler: 4 nowe GET-y w `AdminInsightsController` (+4 karty w `index.html`,
4 nowe szablony wg wzorca `puls.html`). Nowe testy jednostkowe per serwis
(mockito, wzorzec `AdminInsightsQueryServiceTest`) + rozszerzenie
`AdminInsightsControllerTest`.

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.query.dashboard.*'`
- [ ] Nowe testy: nazwa + co udowadniają (bez asercji „nie null")
- [ ] `scripts/ci-status.sh` zielony po pushu

## 6. Decyzje/odrzucone alternatywy
- Batch queries dla consent zamiast N+1 pętli `findByMember` — wzorzec
  `EventParticipationRepository.findAllByBandId`; N+1 na dashboardie admina
  przy 100 członkach = 200 zapytań na odświeżenie.
- Heatmapa = ostatnie 6 miesięcy kalendarzowych (stała `HEATMAP_MONTHS = 6`) —
  kompromis czytelności tabeli vs zakresu; pełna historia zostałaby nieczytelna.
- Procent frekwencji = PRESENT / wszystkie rekordy (w tym NO_RESPONSE) —
  NO_RESPONSE to brak odpowiedzi, nie „obecność"; oddelegowanie procenta
  tylko na PRESENT+EXCUSED+UNEXCUSED ukryłoby brak odpowiedzi.
- Brak osobnego kontrolera — `AdminInsightsController` już jest domeny
  „dashboardy administratora", trzymanie razem upraszcza reguły security i testy.