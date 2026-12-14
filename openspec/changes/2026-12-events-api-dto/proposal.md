# Zmiana: GET /api/events i /api/events/{id} — DTO-projekcja, koniec 500 (LazyInitializationException)

Identyfikator: `2026-12-events-api-dto` · Branch: `fix/issue-333` · Data: 2026-12-14

## 1. Problem i cel

`GET /api/events` oraz `GET /api/events/{id}` zwracają surowe encje JPA (`BandEvent`); kontroler
nie ma własnej transakcji, więc Jackson serializuje je po zamknięciu sesji — dotknięcie leniwej
kolekcji `participations` i odłączonego odwołania `band` rzuca `LazyInitializationException`, a
każdy klient API dostaje 500 (reprodukcja stała, MockMvc z diagnostyki PR #332; `open-in-view: false`).
Widoki Thymeleaf nie wywołują tych endpointów (strony korzystają już z `EventDetailDto`), więc brak
wpływu na UI — ale `/api/**` to publiczny kontrakt bandmanager.pl. Druga luka tego samego miejsca:
`GET /api/events/{id}` nie sprawdza przynależności do aktywnego zespołu, więc dowolny zalogowany
użytkownik odczytuje szczegóły wydarzenia obcego zespołu (cross-band leak). Cel: obie ścieżki odczytu
zwracają 200 + pełny JSON na stabilnym read-modelu (`EventDetailDto` — ten sam, co strona szczegółów),
nieznany id → 404, obcy zespół → 409, brak aktywnego zespołu → 400.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Given zalogowany członek bandu i seedowane wydarzenia / When `GET /api/events` / Then odpowiedź 200
  z tablicą JSON, gdzie każde wydarzenie niesie pola `id,name,date,startTime,location,eventType,
  paymentType,notes,participations` — NIE 500 (kryterium sprawdza
  `EventApiReadContractTest.listReturnsHttp200WithFullJsonPerEvent`).
- [ ] Given to samo wydarzenie / When `GET /api/events/{id}` / Then 200 z pełnym JSON `EventDetailDto`
  (`participations[]`, `allGroups[]`, `instrumentSummary[]`) — identyczny read-model co strona
  szczegółów (kryterium sprawdza `EventApiReadContractTest.detailReturnsHttp200WithFullReadModel`).
- [ ] Given id nie istnieje / When `GET /api/events/999999999` / Then 404 z ciałem JSON (globalny handler),
  NIE 500 (kryterium sprawdza `EventApiReadContractTest.unknownIdReturnsHttp404Json`).
- [ ] Given wydarzenie należy do innego zespołu niż aktywny / When `GET /api/events/{id}` / Then
  409 Conflict — NIE 200 z cudzymi danymi; `GET /api/events` zwraca wyłącznie wydarzenia aktywnego
  zespołu (kryteria sprawdzają `EventApiReadContractTest.crossBandDetailReturnsHttp409` oraz asercja
  zakresu listy).
- [ ] Given brak aktywnego zespołu / When `GET /api/events` / Then 400 — NIE cross-band listing, NIE 500
  (kryterium sprawdza `EventApiReadContractTest.noActiveTeamReturnsHttp400`).
- [ ] Istniejące strony Thymeleaf (`/events`, `/events/{id}`), `POST /api/events` i sub-endpointy
  zachowują swoje kontrakty; suity Spring/Selenium przechodzą bez zmian (pełne `agent-verify.sh`).

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Czy lista zwraca skróty, czy pełny read-model per event? | Pełny `EventDetailDto` per wydarzenie — jeden kształt kontraktu API; klient nie zgaduje, co istnieje. | rekomendacja agenta (bez odpowiedzi uż.) — do weryfikacji |
| Jaki kod przy `GET /{id}` zdarzenia obcego zespołu? | 409 Conflict — spójne z istniejącym zapisem cross-band w tym kontrolerze (wzorzec US-6.x). | rekomendacja agenta (bez odpowiedzi uż.) — do weryfikacji |
| Co przy braku aktywnego zespołu na obu ścieżkach odczytu? | 400 Bad Request — bez zespołu nie istnieje sensowny zakres listingu. | rekomendacja agenta (bez odpowiedzi uż.) — do weryfikacji |
| Czy windband-inventory konsumuje te endpointy? | NIE — grep `api/events` w `~/windband-inventory/src/main/java` = zero hitów; brak lokalnych konsumentów GET. | zweryfikowane (grep) |
| Czy dotykamy stron Thymeleaf / UI? | NIE — strony już korzystają z `EventDetailDto`; dotknięty jest tylko kontroler API + dwie nowe metody query + testy. | rekomendacja agenta (bez odpowiedzi uż.) — do weryfikacji |
| Jaka technika: `@EntityGraph`/JOIN FETCH, globalne lazy no-op, DTO? | DTO-projekcja — preferowana jawnie w issue; JOIN FETCH łata tylko ten jeden odczyt i nadal odsłania encję przed Jacksoniem, a globalny no-op maskuje inne leniwe odczyty. | rekomendacja agenta (bez odpowiedzi uż.) — do weryfikacji |
| Co NIE jest w zakresie? | `POST /api/events` i sub-endpointy (`invite`, `response`, `send*`) — ich 201/200-bez-body kontrakty nie zmieniają się; brak migracji Flyway (zero zmian schematu); brak globalnego wyłączania lazy. | rekomendacja agenta (bez odpowiedzi uż.) — do weryfikacji |

## 4. Rozwiązanie (skrót techniczny)

`EventQueryService` (warstwa application, bez zmian domenowych):
- `getApiEvents(Long bandId)` → `List<EventDetailDto>`: mapowanie istniejącej `getAllEvents(bandId)`
  przez tę samą logikę budowania detail-DTO co strona szczegółów (consent per uczestnik, sorting
  instrumentów wg priority, `allGroups`, `instrumentSummary`).
- `getApiEventDetail(Long id, Long bandId)` → `EventDetailDto` z guardem cross-team: id resolve jak dziś
  (`EventNotFoundException` → 404), potem odrzucenie gdy `event.band.id != bandId` (409 przez istniejący
  handler `IllegalStateException`).

Kontroler `EventController`: `getAllEvents` i `getEvent` zwracają DTO przez nowe metody query;
`bandId == null` → wczesny 400. Bez zmian: `POST`, `DELETE`, sub-endpointy, `resolveActiveTeamId`.

Ryzyko: `getEventById(id)` (bez bandu) używane w innych ścieżkach pozostaje bez zmian — nowe metody są
dodane, nie podmienione. ArchUnit (hexagonal) czuwa na warstwy: DTOs w application, controller w
adapter.in.web — zgodne z konwencją repo.

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.query.event.*'` (zmieniona warstwa application)
- [ ] Nowe testy: `EventApiReadContractTest` (5 scenariuszy w tym 409 cross-team i 400 no-team — asercje treści/JSON, nie „nie null”) + test jednostkowy pod nowe metody query.
- [ ] `scripts/ci-status.sh` zielony po pushu (joby: build, pipeline-lint, pit)

## 6. Decyzje/odrzucone alternatywy
- `@EntityGraph`/JOIN FETCH — odrzucone: łata tylko ten jeden odczyt; Jackson nadal trzyma encję, a kontrakt odpowiedzi (pola encji vs pola DTO) jest niestabilny przy każdej nowej kolumnie encji.
- Globalne lazy no-op / `open-in-view=true` — odrzucone: maskuje prawdziwe odczyty leniwe i powiększa powierzchnię błędów; issue wskazuje je jawnie jako antywzorzec.
- Zostawienie surowej encji + `@JsonIgnoreProperties` — odrzucone: ukrywa istniejący cross-team leak (band/participations nadal w odpowiedzi) i utrzymuje „encja = API" jako permanentny, niewersjonowalny kontrakt.
