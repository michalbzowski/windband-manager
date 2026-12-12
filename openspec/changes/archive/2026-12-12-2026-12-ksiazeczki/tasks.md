# Tasks — 2026-12-ksiazeczki

Kolejność = kolejność realizacji. Każdy task: mały, samodzielny, weryfikowalny.
Nie zaznaczaj [x] bez uruchomionej weryfikacji danego taska.

**Dostawa w dwóch PR-ach (bez stacked):** PR-1 = T0–T7 (dane + sub-tagi + CRUD + macierz);
PR-2 = T8–T13 (stronicowanie + PDF). Każde po agent-verify + zielonym CI.

- [ ] T0. Worktree: `git worktree add ~/.hermes/cache/scratch/wm-ksiazeczki -b feat/ksiazeczki origin/main`
      (współdzielone checkout — patrz skill windband-manager-workflow §2/§3)
- [x] T1. Migracja V53 `instruments.parent_tag_id` (self-FK, nullable, band-scope; ikona) +
      `Instrument.parentTag` z guardem głębokości ≤ 1 i samostopem (analog `setAliasOf`)
- [x] T2. Tagi UI: grupowanie pod-tagów + akcja „zaproponuj grupowanie” (wg wspólnego prefixu,
      tylko propozycje); controller + komenda; testy jednostkowe guardów
- [x] T3. Migracje V54 `booklets` + V55 `booklet_overrides`; encje `Booklet`,
      `BookletPart`(position), `BookletInstrument`(position) z fabrykami (band-scope, wymiary,
      unikalności) + repozytoria hexagonalne
- [x] T4. Cmd/query services CRUD książeczki (dodanie utworu/instrumentu z pozycją, zmiana
      kolejności, usunięcie; band-scope czytany i pisany)
- [x] T5. `BookletMatchingService`: normalizacja nazw ról (trim/casefold/diacritics), macierz
      ZGODNY/BRAK/NADPISANY_ROLA/BRAK_W_UTWORZE/AMBIGUOUS, zapis/czyszczenie nadpisa; testy:
      diakrytyki „Trąbka 1" vs „trabka 1", AMBIGUOS przy dwóch identycznych nazwach, REST
- [x] T6. Widoki `/booklets` (lista) + `/booklets/{id}` (nazwa, rozmiar cm, dwie listy z
      porządkiem; HTMX partial dla list); test UI: utworzenie + zmiana kolejności
- [x] T7. Widok „Weryfikacja": macierz utwór × instrument, stany z T5, select nadpisu
      (głosy utworu + „brak w utworze") z swapem wiersza; test UI: brak → wybór → odświeżenie →
      stan NADPISANY/BRAK_W_UTWORZE utrwalony (PR-1 kończy się tu)
- [ ] T8. `BookletPager` + `SheetPacker` (czyste, bez Spring): puste strony dla startu na
      stronie nieparzystej; siatka slotów/strona (A4 vs format) + mapowanie karta/przód/tył;
      testy: utwory 1p/2p/3p, A4 exakt, 15×10, orientacje
- [ ] T9. `BookletPdfService`: wybór ScoreFile (wykorzystanie `PartLinkQueryService`),
      `PdfPageExtractor`, skalowanie do formatu (form-XObject, fit+centrowanie; raster fallback),
      złożenie A4 dwustronne; fail-closed przy nierozstrzygniętym brakach (422 + lista)
- [ ] T10. Endpoint `GET /booklets/{id}/print?instrumentId=…` + przycisk „Drukuj (PDF)" per
      instrument na widoku książki; test: content-type, magic `%PDF`, liczba stron = suma głosów +
      puste wyrównujące (fixture PDF)
- [ ] T11. Test UI końcowy (Selenium): pełny scenariusz od utworu tagów → książeczki → macierzy →
      pobrania PDF; samokaliibracja DOM, waits po htmx-settle; forkCount=1, bez sztywnych liczników
- [ ] T12. Bramki: `agent-quick.sh` per warstwa po drodze; `mutation-check.sh 'pl.michalbzowski.windband.domain.booklet.*'`
      (+ pakiet services ruszany w matching/pagination); `agent-verify.sh` przed commitem (×2 po rebasie)
- [ ] T13. `pre-push-check.sh` → push → `ci-status.sh feat/ksiazeczki` do zieleni;
      archiwizacja `npx -y @fission-ai/openspec archive 2026-12-ksiazeczki` po merge
