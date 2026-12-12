# Tasks — 2026-12-zestaw-druku

Kolejność obowiązkowa; T1–T4 kod, T5–T7 testy/bramki. Status: `☐` → `x`.
Konwencje: język PL w domenach/testach, fabryki zamiast rzutujących konstruktorów
(SpotBugs), żaden import Spring Web warstwy application (ArchUnit), `./mvnw`.

- [ ] **T1 — Plan sekcji (`application/query/printset/PrintSetQueryService`)** ☐
  - `sectionsForComposition(bandId, compositionId)` →
    `List<PrintSection>`: każda książeczka zespołu (kolejność: `name`
    alfabetycznie) ma: nazwę, format (mm), listę głosów do druku
    (`role`, `partId`, `pageFrom..pageTo` — kolejność `position` listy
    książeczki) oraz listę pominiętych (`instrumentName`, stan PL).
  - Selekcja komórek: tylko `State.MATCHED` + `State.OVERRIDDEN_ROLE`;
    `MISSING`/`AMBIGUOUS` → lista pominięta; `REST` → sekcja bez tego głosu.
  - Źródło zakresów stron: rozszerz `MatrixCell` o `pageFrom`/`pageTo`
    (dla MATCHED z `Candidate`, dla OVERRIDDEN_ROLE z `decision.getPart()`),
    lub czyste doczytanie po `resolvedPartId` w serwisie — jedno, spójne.
  - **Fail-closed WPRZED złożeniem PDF**: dla każdego głosu zweryfikuj pokrycie
    plikiem nut (logika `PublicPartLinkQueryService`: `part.getScoreFile()`
    albo największy file z `pageCount >= pageTo`); ≥1 brak →
    `PrintSetMissingFilesException` z PL listą "Książeczka A — Trąbki:
    brak pliku nut stron 3–5" (→ 422 w T3).
  - Pusty plan (0 książeczek / 0 pasujących głosu) → własny wyjątek
    `PrintSetEmptyException` ("Żadna z książeczek nie ma pasującego głosu…")
    też 422-owska (osobne kodowanie).
- [ ] **T2 — Złożenie PDF (`application/query/printset/PdfAssembler`)** ☐
  - `assemble(List<SectionInput>) → byte[]`; `SectionInput` = nazwa + format
    mm + `List<VoicePages>` (role, pageFrom..pageTo) + list pominiętych +
    bajt-karty (pre-extracted slices z T1).
  - Geometria: `SheetPacker.fit(w,h)` per sekcja; sloty kart przez
    `BookletPager` (głos = jeden "utwór" w jego oczach → reguła prostych
    stron + białe separatory); placement → pt x/y przez SheetPacker;
    jeden `PDPageContentStream` na stronę A4 (spike: wiele strumieni gubi
    drawe).
  - Strona-nagłówek sekcji: A4 portrait, `PDType1Font.HELVETICA`
    (WinAnsi — polskie znaki OK), tytuł + lista głosów + pominięte;
    przedsekcjami per kolejność A→F.
  - Render karty: `PDFRenderer.renderImageWithDPI(idx,DPI=150,RGB)` →
    PNG → `PDImageXObject.createFromByteArray` (spike `PrintSetPdfSpikeTest`
    = docelowo produkcyjny rdzeń; przeniesź do main jako `CardRasterizer`).
  - try-with-resources na każdym `PDDocument`; DPI jako `static final int`.
- [ ] **T3 — Endpoint + mapping błędów** ☐
  - `CompositionPrintSetRestController`:
    `GET /bands/{bandId}/compositions/{compositionId}/print-set`,
    `requireBandAccess` jak `CompositionPageController`; response
    `application/pdf` + `Content-Disposition: attachment; filename=…-zestaw-druku.pdf`.
  - Handler: `PrintSetMissingFilesException`/`PrintSetEmptyException` →
    **422** + PL treść w body (nowa karta w `GlobalExceptionHandler`).
- [ ] **T4 — Przycisk na widoku utworu (Thymeleaf)** ☐
  - Button "Przygotuj do druku zestaw dla książki" (exact label z grilling
    odpowiedzi) → plain `<a class="button …">` na endpoint T3; Pico.css,
    zero JS/htmx. Wyświetlany tylko gdy zespół ma ≥1 książeczkę (flaga z
    model/serwis w kontrolerze widoku utworu).
- [x] **T5 — Testy unit** ✅
  - `PrintSetQueryServiceTest`: selekcja stanów (MATCHED+OVERRIDDEN tak;
    AMBIGUOUS/BRAK na liście pominiętych), sekcja pusta → `PrintSetEmptyException`,
    brak pliku → `PrintSetMissingFilesException` z nazwą książeczki+rolą w PL.
  - `PdfAssemblerTest` (adaptacja spike'a): reguły użytkownika —
    głos 3-stronicowy: przód 2 karty + tył 1; **p1 po lewej**; sekcje A/B z
    różną liczbą stron NIE dzielą strony (próba B=3, C=2); nagłówek sekcji
    oddzielna strona (zero atramentu w siatce kart nagłówka); ink tylko w
    własnych celach.
- [x] **T6 — Test UI Selenium (`webui`)** ✅
  - Scenariusz: utwor + 2 książeczki + głosy (ZGODNY + BRAK) → widok utworu
    pokazuje button → klik → plik w `download.default_directory`
    (ChromeOptions w shared test config; spójnie z `UiTestBase`/istniejącym
    setupem WebDriver); aserty: nazwa `.pdf`, `magic %PDF`, rozmiar > min.
  - `ReportCompilationTest` dalej wykluczany `-Dtest=!...` jak w CI.
- [x] **T7 — Bramki + PIT** ☐
  - `./mvnw` zielony lokalnie → `bash scripts/agent-quick.sh` w pętli.
  - PIT: `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.query.printset.*'`
    (+ `…query.booklet.*` jeśli dotknięta w T1) — threshold 50,
    przeżyły mutant = test nic nie assertuje → napraw TEST.
  - Przed commit: `bash scripts/agent-verify.sh`; potem commit → rebase →
    green pre-push-check → push → `scripts/ci-status.sh` ciagle (build,
    pipeline-lint, pit).
