# Zmiana: Książeczki — per-orkestrowe listy part + inteligentny PDF do wydruku

Identyfikator: `2026-12-ksiazeczki` · Branch: `feat/ksiazeczki` · Data: 2026-12-11

## 1. Problem i cel
Zespół na próbach musi ręcznie zbierać głosy z rozproszonej biblioteki partii (PDF-y w
`compositions`, głosy w `composition_instruments`), pilnować, czy dany utwór ma w ogóle głos
danego instrumentu, i przygotowywać papier do wkładania do koszulek. Po zmianie: użytkownik
definiuje „książeczkę” (format kartki + kolejność utworów + lista instrumentów z sub-tagami),
widzi w tabelce braki głosów per utwór × instrument, ręcznie je rozstrzyga i jednym kliknięciem
pobiera PDF gotowy do wydruku dwustronnego — oszczędny (kilka stron książeczki na jednej karcie
A4) i inteligentny (każdy utwór zaczyna na stronie nowej, parzystej otwartości).

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Utworzę książeczkę: nazwa + szerokość + wysokość (cm) + lista utworów z modułu Utwory
      (z zachowaną kolejnością) + lista instrumentów z modułu Tagi (z zachowaną kolejnością).
      Wszystko per orkiestra; inna orkiestra nie widzi tej książki.
- [ ] W liście tagów zdefiniuję sub-tagi: np. sub-tagi „Klarnet 1/2/3/Basowy” pod tagiem
      „Klarnet”. UI grupuje je wizualnie; głębokość ≤ 1 (sub-tag nie może mieć pod-tagników).
- [ ] Dla książeczki z utworami A,B,C i instrumentami X1,X2,X3,Y1,Y2,Z widzę macierz:
      utwory A,B mają głosy zgodne nazwą → komórki „zgodny” (bez żadnej akcji).
- [ ] Utwór C bez głosu dla Z → komórka „brak”: wybieram z listy istniejących głosów C
      zamiennik LUB „brak w utworze”. Wybor zapamiętany po odświeżeniu i widoczny po powrocie.
- [ ] Kliknięcie „Drukuj (PDF)” dla instrumentu Z daje walidowany PDF: tylko strony partii Z
      wszystkich utworów w zdefiniowanej kolejności, przeskalowane do formatu książeczki,
      zapakowane na karcie A4 dwustronnie; utwór 2-stronicowy otwiera się na dwóch stronach.
- [ ] Jeśli któryś utwór nie ma rozstrzygniętego głosu (brak bez nadpisania) → generator
      odmawia i podaje listę braków (fail-closed, 422), nie wysyła częściowego PDF-a.

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Model sub-tagów? | Nowe pole `parent_tag_id` na encji `Instrument` (sub-tag = tag z rodzicem), migracja V53; UI: grupowanie + jednoklikowe „zaproponuj grupowanie” wg wspólnego prefixu nazw. Głębokość ≤ 1. | uż. (timeout pytań → rekomendacja agenta, do weryfikacji) |
| Reguła dopasowania głosu do instrumentu? | Auto: pełna równość znormalizowanej nazwy roli (trim, casefold, bez znaków polskich). Brak = ręcznie: inny głos z tego utworu LUB „brak w utworze”. Nadpisanie trwałe per (książeczka, utwór, instrument). InstrumentRoleMap użyty jako fallback — NIE (odrzucone, §6). | uż. (timeout → rekomendacja agenta) |
| Stronicowanie PDF? | Każdy utwór zaczyna na stronie NUMER NIEPARZYSTY (recto = otwarcie na dwóch stronach); system dokłada puste strony wyrównujące; dotyczy utworów każdej długości. Układ na karcie: greedy, bez „przepływu” stron przez miejsca pustych — determinizm. | uż. (timeout → rekomendacja agenta) |
| Karta bazowa przy druku? | Zawsze A4 (21×29,7 cm), dwustronnie; liczba slotów/strona z siatki po wymiarach książeczki (np. ~2–4 przy 15×10). Karta bazowa konfigurowalna — NIE w v1. | uż. (timeout → rekomendacja agenta) |
| Nagłówek (tytuł utworu) na stronach partii? | BRAK — czyste strony, najprobciej docinać, zero marnowania miejsca. | uż. (timeout → rekomendacja agenta) |
| Które role zespołu mają tą funkcję? | Te same reguły co moduł Utwory (compositions); brak nowych granic uprawnień. | agent (konwenencja projektu) |
| Historia / migracja Flyway? | V53 `parent_tag` (nullable — istniejące tagi pozostają korzeniami, bez wymuszonego backfillu); V54 encje książeczki; V55 nadpisy głosu. | agent |
| Zmiana kontraktu API windband-inventory? | Nie. | agent |
| Co NIE w zakresie? | AI/ML dopasowywanie głosów, książeczki wieloozkrestrowe, podgląd druku w przeglądarce, auto-książeczka per członek, karty bazowe ≠ A4, rotacja stron na karcie, merge wielu książeczek. | agent |

## 4. Rozwiązanie (skrót techniczny)
**Domena (nowy pakiet `domain.booklet`)**
- `Booklet` (nazwa uq per orkiestra, widthCm/heightCm ∈ [10 mm…420 mm], band) +
  `BookletPart` (booklet → composition, jawnie numerowane `position`) +
  `BookletInstrument` (booklet → instrument, `position`). Fabryki walidują band-scope i zakres.
- `Instrument.parentTag` (V53): self-FK tego samego bandu, głębia ≤ 1 sprawdzana w warstwie
  komend (analog do dyscypliny aliasów z US-1.2), indeks `lower(parent_tag_id)`.

**Dopasowanie (application/query)**
- `BookletMatchingService`: macierz (utwór × instrument) = {ZGODNY, BRAK, NADPISANY_ROLA,
  BRAK_W_UTWORZE, AMBIGUOUS}. Znormalizowane nazwy ról z `composition_instruments`;
  AMBIGUOUS tylko gdy dwa instrumenty normalizują się do tej samej nazwy — w UI oznacza ostrzeżenie,
  rozstrzyga użytkownik.
- Nadpisy: `BookletOverride` (V55): `(booklet_id, composition_id, instrument_id,
  composition_instrument_id NULL)` — NULL = „brak w utworze”.

**Generacja PDF (application/service)**
- `BookletPager` (czysta funkcja): sekwencja stron logicznych + wstawianie pustych, by każdy
  utwór startował na stronie nieparzystej.
- `SheetPacker` (czysta funkcja): siatka slotów/stronę dla danego formatu na A4, mapowanie
  slot→(karta, strona przód/tył), kolejność chronologiczna.
- `BookletPdfService`: per utwór — rozstrzygnięty głos → strony `[pageFrom..pageTo]` jego
  `ScoreFile` (wykorzystuje istniejącą logikę `PartLinkQueryService`) → `PdfPageExtractor` → skalowanie do
  formatu (form-XObject, fit + centrowanie; raster tylko fallback) → złożenie w kolejności
  logicznej na kartach A4. Fail-closed gdy brak rozstrzygniętych głosów.
- Endpoine: `GET /booklets/{id}/print?instrumentId=…` → `application/pdf`;
  nazwa pliku `ksiazeczka-{nazwa}-{instrument}.pdf`.

**UI (Thymeleaf + HTMX + Pico, ikony stroke z `fragments/icons.html`, etykiety PL)**
- `/booklets` (lista) i `/booklets/{id}` (edycja nazwy/rozmiaru + dwie listy z porządkiem),
  sekcja „Weryfikacja” = macierz; select nadpisów swapuje wiersz HTMX-em.
- Tagi (`/tags`): grupowanie pod tagami + akcja „zaproponuj grupowanie” (propozycje, nie auto).
- Przycisk „Drukuj (PDF)” per instrument na widoku szczegółów książki.

**Ryzyka**
1. Skalowanie czegokolwiek-w-contentstream-u do dowolnego formatu — mitigation: form-XObject z
   transformacją; fallback raster. Testy na fixture PDF (liczba stron, MediaBox).
2. Zgodność parzystości przy N-up (puste miejsca na karcie) — mitigation: deterministyczny greedy,
   czyste testy `BookletPager`/`SheetPacker`.
3. Wsparcie Selenium po wdrożeniu macierzy (HTMX swap) — istniejące `UiTestBase`, waits po htmx settle.

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (pętla dev per warstwa)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem — dwa razy po rebasie)
- [ ] `mutation-check.sh 'pl.michalbzowski.windband.domain.booklet.*'` oraz pakiet services ruszany w matching/pagination (próg 50; przeżyła mutant → naprować test)
- [ ] Testy jednotkowe: normalizacja ról (diakrytyki/wielkość), pager (utwory 1/2/3-str.), packer
      (A4 exakt, 15×10 × 2-kierunki), matching (AMBIGUOUS, REST, nadpisanie), pdf-assertion na
      fixture PDF (liczba stron, rozmiary, obecność pustych)
- [ ] Test UI (`*UiTest`): CRUD książki, sub-tagi + grupowanie, macierz auto/brak/nadpisanie po
      odświeżeniu, przycisk PDF → status 200 + content-type + magic `%PDF` (samokaliibracja DOM)
- [ ] `scripts/pre-push-check.sh` → push → `scripts/ci-status.sh feat/ksiazeczki` do zieleni

## 6. Decyzje / odrzucone alternatywy
- Hierachia aliasów (`aliasOf`) na sub-tagi — odrzucone: alias = „inny mianek tego samego”,
  sub-tag = relacja nadrzędnictwa; przeładowanie łamie logikę dystrybucji US-1.2/US-5.x.
- Osobna encja `SubTag` — odrzucone: duplikuje listę tagów (UI, API, uprawienia) bez nowej semantyki.
- Auto-fallback przez `InstrumentRoleMap` przy dopasowaniu — odrzucone w v1: pełna równość +
  jawne nadpisanie jest przewidywalne i audytowalne; fallback wzorcami stworzyłby ukryty coupling z dystrybucją. (Rozważyć w v2.)
- „Inteligentny przepływ” — wypełnianie pustych slotów kartki następnymi stronami — odrzucone:
  niszczy gwarancję „utwór otwarty na dwóch stronach” i determinizm; utrata ≤ 1/K slotu per
  wyrównanie jest akceptowalna (użytkownik jawnie toleruje puste karty).
- Raster-first (obrazy stron) jako główna metoda PDF — odrzucone: straty jakości/rozmiauru;
  form-XObject jest bezstratne; raster tylko awaryjnie.
- Route URL `/ksiazeczki` — odrzucone: konwenencja projektu to route'y EN (`/compositions`,
  `/rehearsals`) przy PL labelach; więc `/booklets`.
