# Zmiana: CSRF first-POST na stronach fetch-based (#390)

Identyfikator: `2026-12-29-csrf-first-post-390` · Branch: `fix/390-csrf-first-post` · Data: 2026-12-29

## 1. Problem i cel
Pierwsze żądanie zmieniające stan po zalogowaniu (fetch-based POST, np. utworzenie zespołu
na `/register`) zwraca 403, bo Spring Security 6 leniwie materializuje token CSRF:
ciasteczko `XSRF-TOKEN` powstaje dopiero przy pierwszym dostępie do tokena. Strony bez
formularza `th:action` (np. `/register`) nigdy nie dotykają tokena, więc pierwszy POST
nie ma nagłówka. Cel: token materializowany przy każdym renderze strony + clientowy retry
obrony w głąb.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Given zalogowany użytkownik, When otworzy stronę bez formularza `th:action` (np. `/register`), Then odpowiedź ustawia `Set-Cookie: XSRF-TOKEN`.
- [ ] Given ciasteczko `XSRF-TOKEN`, When pierwszy fetch-based POST, Then przechodzi (nie 403).
- [ ] `fetchWithToast` ponawia raz żądanie przy 403 dla metod zmieniających stan (defense-in-depth).
- [ ] Test `CsrfFirstPostIssue390Test` pinuje kontrakt (MockMvc).

## 3. Grilling — rozstrzygnięte pytania
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Kierunek naprawy | A (server: materializacja tokena na każdej stronie) + B (client: retry przy 403) | użytkownik (2026-12-29) |
| Zakres testu | MockMvc integration only (GET strony → Set-Cookie) | użytkownik |
| Domknięcie issue | 1 issue = 1 PR = 1 fix; zamknąć #390 przy merge | użytkownik |
| Co NIE jest w zakresie? | semantyka CSRF (CookieCsrfTokenRepository), inne fetch-based strony poza retry | — |

## 4. Rozwiązanie (skrót techniczny)
- **Fix A (server):** `CsrfTokenMaterializationFilter` (OncePerRequestFilter) czytający
  atrybut `CsrfToken.class.getName()` ustawiany przez `CsrfFilter`/`CsrfTokenRequestAttributeHandler`
  i wywołujący `getToken()` → wymusza generateToken+saveToken → `Set-Cookie: XSRF-TOKEN`
  na każdej odpowiedzi. Rejestracja: `http.addFilterAfter(filter, CsrfFilter.class)` w `SecurityConfig`.
- **Fix B (client):** `fetchWithToast` (windband-utils.js) — przy 403 dla metod
  zmieniających stan odczytuje odświeżone ciasteczko i ponawia raz. Usunięte `console.log`
  wyciekające token do konsoli.
- Brak migracji Flyway; brak zmiany kontraktu API z windband-inventory.

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] Nowe testy: `CsrfFirstPostIssue390Test.stronaBezFormularzaThymeleafMaterializujeCiasteczkoCsrf`
- [ ] `scripts/ci-status.sh` zielony po pushu
- [ ] Live: /register + pierwszy fetch-based POST po keycloak-login na prod
