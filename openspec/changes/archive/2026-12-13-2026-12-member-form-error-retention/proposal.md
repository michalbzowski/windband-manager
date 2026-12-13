# Zmiana: formularz członka trzyma wartości po błędzie 4xx/5xx (issue #357)

Identyfikator: `2026-12-member-form-error-retention` · Branch: `fix/member-form-lost-data` · Data: 2026-12-13

## 1. Problem i cel
Po wysłaniu formularza `/members/new` lub `/members/{id}/edit`, gdy serwer zwraca 4xx/5xx
(np. 500 `DataIntegrityViolationException` z kolumny `first_name VARCHAR(100)`, 400 walidacja,
409 konflikt), skrypt `members/form.html` **bezwarunkowo** przechodzi w `.then(resp)` do
nawigacji: `resp.json()` na ciele błędu nie ma `id` → `htmx.ajax('GET','/members/list')`
zamienia `#members-content`, a razem z formularzem znika wszystko, co użytkownik wpisał.
QA prod 11.12.2026 potwierdza utratę danych przy każdym błędzie serwera.

Cel: po 4xx/5xx formularz **pozostać na ekranie z wprowadzonymi wartościami** + czytelny
inline komunikat błędu pod polem/formularzem (zaledwie toast nie wyczerpuje „komunikatu inline
pod polem" z #357). Sukces działa bez zmian (nawigacja do listy / kolejny blank).

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Test RED→GREEN `MemberFormErrorRetentionUiTest` (2 deterministyczne scenariusze):
      a) CREATE + 400 (puste imię, `@NotBlank`): `#member-form` jeszcze w DOM,
         `input[name=lastName]` = wpisywana wartość, blok `.form-server-error` widoczny z tekstem „Imię”,
         brak wiersza w DB (dowód realnego odrzucenia);
      b) EDIT + 4xx spoza zakresu: PUT do nieistniejącego id (wyścig „musował kto inny”):
         formularz edycji trwa z wpisanym nazwiskiem, `.form-server-error` ma niepusty tekst,
         wiersz źródłowy niezmienny;
- [ ] 500 przechodzi tę samą gałę kodu klienta (guard `!resp.ok`) — udowodnione diagnostycznie
      (obsługując też 409); nie opieramy się na overflowie VARCHAR w H2 (niedeterministyczne).
- [ ] W kodzie formularza zero nawigacji na `!resp.ok`; toast błędu (istniejący) zostaje;
      sukces nie zmienia zachowania (regresja: `MemberMenuAfterSaveUiTest`, `PageHeaderConsistencyUiTest`).
- [ ] Inline blok bez inline-style'ów (klasa `.form-server-error` w `app.css`, tokeny Pico).
- [ ] `scripts/agent-verify.sh` zielone; PIT bez zmian (zmiana = template + CSS + test UI, Selenium poza coverage PIT).

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Czy dotykamy `fetchWithToast` (spółdzielony, ~15 miejsc)? | NIE — semantyka bez zmian; fix lokalny w `members/form.html`. Inne formularze z tym samym wzorcem (np. wydarzenia/proby) = osobne issues, nie wchodzą w ten PR | agent |
| Czy per-field inline komunikaty walidacji? | NIE — serwer wysyła jeden tekst (`errorBody(msg)`, błąd pierwszego pola); dodanie listy pól zmieniłoby kontrakt API (scope creep — #352 już dostarczyło 400+jeden tekst). Bloki inline + nazwa pola w tekście wystarcza dla #357 | agent |
| Atrybuty dynamiczne przy EDIT? | Po błędzie głównym PUT: **nie** robimy żadnych POST-ów atrybutów (guard `resp.ok` przed nimi) — wartości w inputach atrybutów i tak trwają, bo nie ma swapa | agent |
| Nowe trasy/Flyway/REST? | NIE — czysty frontend (template + CSS) + test UI | agent |
| Co poza zakresem? | Pozostałe formularze z analogicznym wzorcem „nawigacja mimo błędu" (odkryte przy grepie nie są niniejszym PR; ewentualnie osobne issues po weryfikacji), toast jako jedyny kanał błędu | agent |

## 4. Rozwiązanie (skrót techniczny)
- `templates/members/form.html`:
  - statyczny blok `<section id="member-form-error" class="form-server-error alert alert--error" hidden>` zaraz nad paskiem przycisków;
  - helper JS `showFormServerErrorMessage(msg)` / `clearFormServerError()` (textContent, scrollIntoView);
  - w `.then(resp)`: **najpierw** `if (!resp.ok) { resp.json() → error||message → showFormServerErrorMessage(); return; }` — żadna nawigacja;
  - usunięty `.catch(...)` w gałęzi CREATE, który na nie-JSON ciele fallback'ował do `htmx.ajax('GET','/members/list')` (to była droga utraty danych); przy success `resp.json()` zostaje z bezpiecznym catch bez nawigacji.
- `static/css/app.css`: `.form-server-error { margin-bottom:1rem }` (+ scroll-margin-top) — tokeny Pico od `alert`/`alert--error` już są, dodajemy tylko geometrię.

## 5. Testy i weryfikacja
- RED: `MemberFormErrorRetentionUiTest` (2 scenariusze, patrz §2) — na `origin/main` upadają
  (blok `.form-server-error` nie istnieje / formularz znika po swapie / wartości giną).
- GREEN: po impl. te same 2 + regresja form-sui (`MemberMenuAfterSaveUiTest`,
  `PageHeaderConsistencyUiTest.members_*`) i pełne `scripts/agent-verify.sh`.
- PIT: bez zmian pokrycia (brak klas biznesowych w diffie).

## 6. Rollback
`git revert <commit>` — brak migracji/kontraktów; zero skutków ubocznych dla innych widoków.

## 7. Zakres plików
- `src/main/resources/templates/members/form.html` (fix)
- `src/main/resources/static/css/app.css` (1 klasa geometryczna)
- `src/test/java/pl/michalbzowski/windband/adapter/in/web/MemberFormErrorRetentionUiTest.java` (nowy, 2 deterministyczne scenariusze)

## 8. Po wdrożeniu
- `openspec archive 2026-12-member-form-error-retention`; issue #357 → closed z PR.
