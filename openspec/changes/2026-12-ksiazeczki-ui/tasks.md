# Tasks — 2026-12-ksiazeczki-ui

Kolejność obowiązkowa; każdy task: mały, samodzielny, weryfikowalny. Status: `☐` → `x`.
Konwencje: język PL w komunikatach domenowych, `./mvnw`, ArchUnit (nie dotykamy pakietów
domain/application niepotrzebnie), SpotBugs czysty, Pico.css bez JS framework.

- [x] **T1 — Kontroler GET + model strony (`BookletPageController`)** x
  - `GET /bands/{bandId}/booklets`: klasa `@PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN')")`,
    `requireBandAccess` (wzór InstrumentRoleMapPageController/AiVerifyReportPageController).
  - Model: `sections` = `listBooklets(teamId)` posortowane po nazwie (CASE_INSENSITIVE) z:
    `parts` (utwory w print-order + tytuły), `roles` (role głosów w list-order),
    `matrix` = `BookletResolutionQueryService.matrix(bookletId, teamId)` pogrupowana w
    `Map<instrumentIndex, Map<compositionIndex, MatrixCell>>`; `suggestions` =
    `suggestForBand(teamId)`; `availableCompositions` / `availableTags` do selectów.
  - Pusty zespół (0 książeczek) → sekcja pusta + formularz utworzenia widoczny.
- [x] **T2 — Mutacje (formularze POST)** x
  - utwory bookletu: `POST .../booklets/{id}/compositions` (compositionId),
    `.../compositions/{cid}/remove`, `.../compositions/{cid}/move?dir=up|down`
    (`moveCompositionInBooklet`, targetIndex = obecny±1 w print-order, edge: pierwsze/ostatnie —
    przycisk nieaktywny na template);
  - role głosów: `POST .../booklets/{id}/instruments`, `.../instruments/{iid}/remove`,
    `.../instruments/{iid}/move?dir=`;
  - nadpis komórkowy: `POST .../booklets/{id}/decisions` (compositionId, instrumentId,
    partId lub pusty) → `setOverride` / `clearOverride`; kandydaci do dropdownu = z `MatrixCell`;
  - CRUD bookletu: `POST .../booklets` (nazwa + widthMm + heightMm; presety A4=210×297,
    70×100 w selectach), `.../{id}/edit` (updatePresentation), `.../{id}/delete`;
  - sugestie: `POST .../booklets/suggestions/apply` (childId, parentId) →
    `InstrumentCommandService.updateParentTag`; po apply chip znika z listy.
- [x] **T3 — Ekrany i komunikaty** x
  - `templates/booklets/list.html`: sekcje per booklet (header sekcji = nazwa + format + formularz
    edit w <details>, tabela utworów z ↑↓/usuń, dodanie utworem selectem, tabela ról głosów,
    macierz statusów: kolor PL-etykiet (Zgodny ✓ / Brak / Wiele pasujących — dropdown kandydatów /
    Ręcznie wybrany + rolą / Odpoczynek)); formularz utworzenia bookletu; lista sugestii z chipami.
  - Menu `fragments/layout.html`: „📖 Książeczki" w hamburgerze (ADMIN/SYSTEM_ADMIN, obok
    „Instrument → role"), link `@{/bands/{bandId}/booklets(bandId=${activeTeamId})}`.
  - `instrument-roles`/`instruments`: formularz `instruments/form.html` + kontroler — pole
    „tag nadrzędny" (select: — brak — + rooty zespołu, sub-tagi ukryte), zapis przez
    `updateParentTag(childId, parentId)`; `clearParentTag` gdy pusty (jeśli serwis nie akceptuje
    null — dodać `clearParentTag(id, teamId)` w `InstrumentCommandService` z band scopingiem);
    `SubtagValidationException`, `DuplicateBookletNameException` → PL komunikaty w
    GlobalExceptionHandler (sprawdzić istniejące mapowania, brak duplikacji).
- [x] **T4 — Testy IT/akcesu** ✓ `BookletPageControllerTest` (4/4): admin → lista + re-render po
    błędach formularza; non-admin / obcy zespół → odmowa `requireBandAccess` na mutacjach (POST).
- [x] **T5 — Test UI (Selenium, `BookletManagementUiTest` — 5/5)** ✓
  - samokalibracja DOM (locatory po tekście PL + stable id), bez sztywnych liczników fixture:
    admin tworzy booklet „A" (70×100) → widoczny; dodaje utwór + rolę głosu → wiersz/kolumna macierzy;
    statusy renderowane (np. „Brak głosu w utworze"); AMBIGUOUS → dropdown → wybór kandydata →
    „Ręcznie wybrany głos"; usunięcie nadpisu wraca do AMBIGUOUS; ↑/↓ zmienia kolejność po reloadzie;
    sugestie: chip „X → Y" + apply → pole w Instrumenty pokazuje nadrzędnego; przycisk druku w
    widoku utworu nadal działa (regresja #371 na tym samym fixturze, jeśli tani).
- [ ] **T6 — Bramki** ☐ `agent-quick.sh` po każdej warstwie; `agent-verify.sh` przed commitem
      (stamp musi pokryć FINALNE drzewo, z odhaczonymi taskami).
- [x] **T7 — mutation-check** ✓ pakiet `application.command.member`: 106/186 killed (57% ≥ próg 50),
  `InstrumentCommandService` 90% strength (54/60); słabsze klasy (DynamicGroupService,
  MemberCommandService) to istniejący dług poza zakresem tej zmiany. Testy nie osłabiane.
- [ ] **T8 — push + CI** ☐ commit (PL, style history) → rebase origin/main (przy zmianach drzewa
      powtórz verify) → `pre-push-check.sh` → push → `ci-status.sh` do zieleni (build/pit/zizmor).
- [ ] **T9 — archiwizacja OpenSpec** ☐ po merge: `npx -y @fission-ai/openspec archive 2026-12-ksiazeczki-ui`.
