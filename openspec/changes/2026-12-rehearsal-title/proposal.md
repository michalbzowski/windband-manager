# Zmiana: nazwa próby (title) w modelu i API (#356)

Issue: https://github.com/michalbzowski/windband-manager/issues/356
Ważność: HIGH (dane zgłoszone przez użytkownika są cicho gubione)

## 1. Problem i cel

QA: "POST /api/rehearsals ignoruje pole tytułu — kolumna Nazwa pusta".
`Rehearsal` nie ma pola nazwy; `ScheduleRehearsalCommand` nie przyjmuje `title`;
w `/meetings` wiersz próby ma twardy fallback "Próba" (MeetingQueryService).
Wiele prób tego samego dnia jest niewyróżnialnych.

Cel: opcjonalny `title` end-to-end: API → komenda → domena → DB → widok `/meetings`.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)

- A1: `POST /api/rehearsals` z `"title": "Skladanie"` (intencjonalnie bez polskich
  znaków w przykładzie; testy używają PL) → obiekt zwrócony ma
  `title = "Skladanie"`; SQL: kolumna `rehearsals.title` = ta wartość.
- A2: `POST /api/rehearsals` bez `title` lub z pustym (`""`) → `title = null`;
  wiersz `/meetings` pokazuje fallback "Próba" (zachowany kontrakt —
  MeetingQueryServiceTest pozostaje zielony).
- A3: aktualizacja próby (updateRehearsal) zapisuje nowy title; pusty title
  w komendzie update czyści nazwę (semantyka: brak tytułu = "nie mam").
- A4: istniejące wiersze bez tytułu: `title IS NULL`, zachowanie widoków bez zmian.

## 3. Grilling — rozstrzygnięte pytania

- Q1 Nazwa pola? → **`title`** (takie pole wysyła QA; jedna nazwa przez API/DB/domene).
- Q2 Czy obowiązkowy? → NIE — opcjonalny, NULL dozwolony (kompatybilność z istniejącymi wierszami i starymi klientami).
- Q3 Kolumna Nazwa na liście /rehearsals? → NIE teraz (poza raportem QA; nowa kolumna = kolejny widok do review).
- Q4 Formularz UI (rehearsals/form.html)? → BEZ ZMIAN — raportowany przepływ to REST API; pole w szablonie bez działającego handlera POST nie rozwiązuje #356.
- Q5 Pusty title przy update? → czyści nazwę (A3).

## 4. Rozwiązanie (skrót techniczny)

1. `domain.rehearsal.Rehearsal`: +pole `String title`, getter, `updateTitle(String)`
   (czysty setter; normalizacja w warstwie aplikacji — wzór updateNotes).
2. `application.command.rehearsal.ScheduleRehearsalCommand`: +pole `title`.
3. `RehearsalCommandService.scheduleRehearsal/updateRehearsal`:
   `rehearsal.updateTitle(normalize(title))` — trim; blank → null.
4. Flyway `V10__rehearsals_add_title.sql`:
   `ALTER TABLE rehearsals ADD COLUMN title VARCHAR(255);` (NULLowalna).
5. `application.query.meeting.MeetingQueryService`: tytuł wiersza próby =
   `r.getTitle() == null ? "Próba" : r.getTitle()`; reszta DTO bez zmian.

## 5. Weryfikacja

- Testy (RED→GREEN): RehearsalTest (domena), RehearsalCreationRegressionTest (A1, A2),
  RehearsalEditRegressionTest (A3), MeetingQueryServiceTest (wiersz z tytułem + istniejący fallback).
- PIT (CI): zmienione pakiety `domain.rehearsal`, `application.command.rehearsal` —
  mutanty (updateTitle→null, normalize→skip) zabijane przez A1–A3.
- Bramki: agent-verify.sh → commit PL → rebase origin/main → (verify R2 jeśli drzewo nowe)
  → pre-push-check.sh → push → PR → ci-status.sh zielone → merge → close #356.

## 6. Decyzje / odrzucone alternatywy

- "Usunięcie kolumny Nazwa z widoku" (opcja B z issue) — odrzucona: utrata informacji;
  produkt ma wyróżniać nazwane próby.
- `name` zamiast `title` — odrzucona: kontrakt QA wysyła `title`; spójność terminów.
- Nowa przeciążenie `Rehearsal.schedule(..., title)` — odrzucone: wzorzec "stworzenie +
  update*" (updateTime/updateNotes) minimalizuje dyfuz i nie psuje dziesiątek istniejących wywołań.
