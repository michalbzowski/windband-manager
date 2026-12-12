# Zestaw do druku dla utworu — jeden PDF dla wszystkich książeczek

## Problem

Bateria ma zdefiniowane książeczki (np. A–F w formatach kart). Gdy do biblioteki trafia
nowy utwór z przypisanymi głosami, dyrygent musi ręcznie: znaleźć właściwe strony
głosów w plikach nut dla każdej książki, wydzielić je i ułożyć na kartki A4 —
dwustronnie, w poprawnej kolejności stron pierwszej na lewo, bez mieszania kart
przypisanych do różnych książeczek (trafiają do innych fizycznych książek).

PR-1 (2026-12-ksiazeczki) dał macierz zgodności utwor × głosy na książeczkę
(stany: Zgodny / Ręcznie wybrany / Wiele pasujących / Brak), ale nie da pliku
do druku. T8–T9 z.tasks PR-1 zostawiły generator jako następny krok
(fail-closed, 422) — to te zadania domykamy tu w wariancie żądanym przez
użytkownika: **z widoku utworu jeden przycisk → jeden PDF zawierający sekcje
wszystkich pasujących książeczek**.

## Solution

`GET /compositions/{id}/print-set` (autoryzacja jak reszta ekranów zespołu)
zwraca plik `…-zestaw-druku.pdf` (A4, jeden dokument: sekcje książeczek A–F).

### Zasady układania strony (wyznaczone przez użytkownika — warte testów)

1. **Izolacja kart per książeczka.** Sekcja każdej książeczki używa WŁASNEGO
   formatu karty (jej `widthMm × heightMm`) i WŁASNEJ siatki `SheetPacker`;
   karta głosu z książeczki B NIGDY nie współdzieli fizycznej strony A4 z kartą
   z C — bo wędrują do różnych fizycznych książeczek.
2. **Strona pierwsza po lewej.** Karty w stronie liczone od kol 0 (lewa),
   rząd major; głos N-stronicowy: karty 1..⌈N·2/ cellsPerSide⌉ po kolei,
   p1 zawsze w pozycji (strona 1 przód, col 0, row 0) = lewo. 3 strony
   jednego głosu: przód 2 karty + tył 1 karta — jedną kartkę drukuje się
   dwustronnie tak, jak użytkownik sformułował regułę.
3. **Kolejność utworzy w sekcji** (jeśli sekcja ma >1 głos):
   `BookletPager` (istniejący z PR-1, T8) daje sloty kart z białymi
   separatorami, tak że każdy głos zaczyna od nowa. To samo komponent
   powłoczowy zostaje użyty tu dla sekcji jednego utworu (per-głos = "utwór"
   w jego oczach), więc reguła "utwór zaczyna na stronie prostej" działa
   identycznie — bez nowego kodu domenowego.

### Które głosy trafiają do druku (decyzja zgrillowana)

- **Wchodzą**: komórki `ZGODNY` + `RĘCZNIE_WYBRANY` (nadanie roli ręcznie =
  świadoma decyzja dyrygenta). Każda taka komórka = głos z `pageFrom..pageTo`
  i `resolvedPartId`.
- **Pominąć**: `BRAK`, `NIEJEDNOZNAWNYY` → widoczne na stronie-nagłówku
  sekcji ("pominięte: Brak głosu — Trąbki; Wiele pasujących — …").
- Kalectwa sekcji (0 głosów): pominąć w całości — nie spala stron.

### Fail-closed (422)

Jeżeli którykolwiek głos, który MIAŁ wejść do druku, nie ma pliku nut w bazie
(brak `ScoreFile` pokrywający `pageFrom..pageTo`, błąd `NoCoveringFileException`
jak z US-7.10/7.14) → 422 z PL listą braków: "Książeczka A — Trąbki: brak pliku
nut stron 3–5". Żadnego pliku częściowego. Spójne z PR-1 (doc-comment w
`BookletResolutionQueryService`) i stylem `PartLink`.

### Raster 150 DPI (spike potwierdza)

PDFBox 3.0.7 nie daje wektorowego N-up (brak `drawImage(form-xobject…)`).
Spike (`PrintSetPdfSpikeTest`, 26 kB dla 3 kart @150dpi) potwierdził raster:
każda strona źródłosółowa → PNG @150dpi → `PDImageXObject` → `drawImage(...)`
na siatkę A4. Jeden `PDPageContentStream` na stronę A4 (spike dowodzi, że
kilka strumieni na jedną kartę cisza-ciszą gubi wcześniejszy draw).

### Strona-nagłówek sekcji (decyzja zgrillowana)

Przed kartami każdej nie-pustej sekcji: A4 portrait, tytuł "Książeczka A
(format W×H mm)" + lista głosów (rola, strony X–Y) + lista pominiętych.
Dyrygent widzi, co wchodzi do której fizycznej książki — łatwiej wkładać.

### Architektura

- `application/query/printset/`: nowy pakiet.
  - `PrintSetQueryService` — orkiestracja: macierz → plan sekcji → pule pliki
    → PDF bytes. `REQUIRES_NEW readOnly` (tak jak `PartLinkQueryService`).
  - `PdfAssembler` — czysty PDFBox+domain: bierze `Booklet` (size), listę
    `VoicePart` (partId, role, from..to) oraz `Map<(bookletId, partId)>→slice`,
    zwraca bytes. Unit-testowalny bez Spring i bez plików z dysku.
  - `PdfAssemblyException` (422 mapping w handlerze).
- `domain/booklet/BookletPager` + `SheetPacker` — REUSE, zero zmian (test
  istniejący PR-1 pokrywa; PIT na tym pakiecie nie rusza progu).
- `adapter/in/web/composition/CompositionPrintSetRestController` — jeden GET,
  response `application/pdf` + `Content-Disposition attachment`.
- **Bez migracji** — zero nowych kolumn (wszelkie stany pochodzą z PR-1).
- UI: Thymeleaf button "Przygotuj do druku zestaw dla książki" na widoku
  utworu (plain `<a>` GET, bez htmx i JS).

## Impact / Ryzyko

| Obszar | Wpływ |
|---|---|
| `domain/booklet/*` | ZERO zmian — reuse `BookletPager`, `SheetPacker`. |
| `application/query/composition/PublicPartLinkQueryService` | ZERO zmian — reuse `PdfPageExtractor`. |
| `application/query/printset/` (nowy) | `PrintSetQueryService`, `PdfAssembler`, `PdfAssemblyException`. PIT threshold 50 na tym pakiecie obowiązuje. |
| `adapter/in/web/composition/` | nowy controller (1 methoda); `GlobalExceptionHandler` + mapping 422. |
| Memory/CPU | render A4-sekcji raster 150dpi = kilka MB na stronę źródłosółową;
  `PdfAssembler` zamyka `PDDocument` per sekcja try-with-resources aby uniknąć
  OOM przy długich zestawach. Spike 26 kB → bezpieczny dla Railway. |
| Selenium | +1 test UI (kliknięcie przycisku + pobranie pliku).
  `ReportCompilationTest` nadal wyłączany `-Dtest=!...` jak w CI. |
| PIT / mutation-check | obowiązkowy po zmianach na `application.query.printset.*`. |
