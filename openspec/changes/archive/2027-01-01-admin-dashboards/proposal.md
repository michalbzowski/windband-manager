# Zmiana: Dashboardy administratora — Puls zespołu, Wpływy i rozliczenia, Kalendarz operacyjny

Identyfikator: `2027-01-01-admin-dashboards` · Branch: `feat/admin-dashboards` · Data: 2027-01-01

## 1. Problem i cel
Administrator zespołu nie ma jednego miejsca, gdzie zobaczy zdrowie składu, finanse
(wpływy per wydarzenie) i nadchodzące zobowiązania. Dane istnieją w modułach
(członkowie, uczestnictwa, próby, wydarzenia), ale nie są agregowane na poziomie
admina. Celem są trzy dashboardy pod `/admin/insights`, scope = aktywny zespół.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Given zespół z N aktywnymi członkami, When admin otwiera /admin/insights/puls,
      Then widzi liczniki: aktywni/nieaktywni, mini/seniorzy, rozkład instrumentów
      (top N), trend obecności z ostatnich prób.
- [ ] Given uczestństwa z statusami PENDING/PAID, When admin otwiera
      /admin/insights/wplywy, Then widzi per wydarzenie: liczba opłaconych,
      suma wpłynięta (BigDecimal), liczka oczekujących; sumy globalne u góry.
- [ ] Given nadchodzące próby i wydarzenia, When admin otwiera
      /admin/insights/kalendarz, Then widzi scaloną oś czasu (próby + wydarzenia)
      posortowaną rosnąco, z badge typu i frekwencją prób.
- [ ] Given użytkownik bez roli ADMIN/SYSTEM_ADMIN, When wejzie na /admin/insights/**,
      Then dostaje 403/401 (bramka /admin/** w SecurityConfig — bez zmian w security).
- [ ] Given brak danych (nowy zespół), Then każdy dashboard renderuje pusty stan
      bez wyjątków (null-safe agregacje).

## 3. Grilling — rozstrzygnięte pytania
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Które role zespołu widzą tę funkcję? | ADMIN, SYSTEM_ADMIN ( Bramka /admin/** już istnieje w SecurityConfig) |_decision domyślna ( formularz clarify timeout) |
| Co z danymi historycznymi / migracją Flyway? | Brak migracji — tylko odczyt istniejących tabel | agent |
| Jaki jest zachowanie przy braku uprawnień? | 403/401 z istniejącego łańcucha security | agent |
| Czy to zmienia kontrakt API używany przez windband-inventory? | Nie | agent |
| Co NIE jest w zakresie? | Eksport PDF/Jasper (osobny krok), dashboardy cross-band, dashboardy liderów prób | agent |

## 4. Rozwiązanie (skrót techniczny)
- `application/query/dashboard/AdminInsightsQueryService` — agregacja z
  istniejących query service'ów (MemberQueryService, EventQueryService,
  RehearsalQueryService, MeetingQueryService) + nowe zapytanie repo
  uczestństw po band_id. DTO: nested records (AdminInsightsQueryService.*View).
- `domain/event/EventParticipationRepository` + adapter: nowa metoda
  `findAllByBandId(Long bandId)` (derived query `findByBandEvent_Band_Id`).
- `adapter/in/web/AdminInsightsController` — 3 endpointy GET + index.
- Szablony `templates/admin/insights/{index,puls,wplywy,kalendarz}.html`
  (wzorzec admin/system-admins.html: layout head + page-header-b).
- Menu: link w sekcji „Wgląd" layout.html (sec:authorize ADMIN/SYSTEM_ADMIN).
- Ryzyka: N+1 przy uczestństwach (akceptowalne przy skali_orkiestr; agregacja
  w serwerze, nie w szablonie — szablony tylko renderują DTO).

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.query.dashboard.*'`
- [ ] Nowe testy: AdminInsightsQueryServiceTest (agregacje, pusty stan, null-safe)
- [ ] `scripts/ci-status.sh` zielony po pushu

## 6. Decyzje/odrzucone alternatywy
- Natywny Thymeleaf+HTMX zamiast Superseta — Superset był porzucony 28.07.2026
  (commit 9a6f6132); dodawanie zewnętrznej zależności BI teraz = koszt bez korzyści.
- Zakres team-scoped (aktywny zespół) zamiast cross-band — spójność z resztą
  aplikacji; porównanie między zespołami jako przyszła zmiana.
- Bez migracji Flyway — czysty odczyt istniejących tabel.