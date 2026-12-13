# Zmiana: Kontrakt błędów formularza logowania (issue #351)

Identyfikator: `2026-12-login-form-contract` · Branch: `fix/issue-351-login-form` · Data: 2026-12-13

## 1. Problem i cel
Przycisk „Zaloguj (DB)" z historycznym `action=/login` (QA, 2024-09) kończył się błędem
wewnętrznym 500 wraz z surowym JSON-em wyjątku — to zachowanie sygnalizowało wewnętrzną
architekturę zamiast odrzucić żądanie jawnie. Aktualny szablon celuje poprawnie do
`/api/auth/login` (formLogin), ale aplikacja nie miała kontraktu testowego dla endpointu
logowania i `GlobalExceptionHandler` maskował wyjątki frameworkowe HTTP (`MethodNotAllowed`,
brak zasobu) jako 500 + surowy JSON. Po zmianie: kontrakt HTTP ścieżek logowania jest
zamrożony prostymi testami regresji, a błędy metod/ścieżek dostawają poprawne kody 4xx
z czytelną wiadomością PL.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [x] Given formularz na GET /login When render then `th:action` wskazuje `/api/auth/login`
      i pole ukryte `_csrf` jest obecne (test `getLoginPageExposesWorkingContract`).
- [x] Given poprawny token CSRF i błędne poświadczenia When POST /api/auth/login then
      odpowiedź 302/303 z Location `/login?error` — a nie 401/405/500 (test
      `processingUrlAcceptsPostAndRedirectsOnBadCredentials`).
- [x] Given istniejąca ścieżka /login When POST /login then jawny 405 Method Not Allowed
      z czytelnym komunikatem PL — a nie 500 z surowym JSON-em (test
      `postToLoginPathIsRejectedExplicitly`).
- [x] Given użytkownik zalogowany When GET nieistniejącej ścieżki then czytelny 404
      („Nie znaleziono zasobu dla podanego adresu") — a nie 500 + surowy JSON (test
      `unknownPathForAuthenticatedUserReturnsClean404`).

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Które role zespołu widzą tę funkcję? | Brak wpływu: ścieżki publiczne (anonimowe); test 404 wykonuje się jako admin. | Michał (issue #351) |
| Co z danymi historycznymi / migracją Flyway? | Brak zmian danych; brak migracji. | agent |
| Jaki jest zachowanie przy braku uprawnień? | Bez zmian: security-first (anonim na nieznanej ścieżce → redirect do logowania) zachowane; test 404 celowo po zalogowaniu. | agent |
| Czy to zmienia kontrakt API używany przez windband-inventory? | Nie — nowe kody 4xx dotyczą wyjątków frameworkowych (metoda/ścieżka), ścieżki `/api/**` bez zmian semantycznych. | agent |
| Co NIE jest w zakresie? | Zmiana endpointu formLogin, dodanie aliasu POST /login, migracja Boot 3.4/3.5 (P5), wyłączenie linku „⚙️ Admini" (rozbudowanie #350). | Michał (issue + ustalenia sesji) |

## 4. Rozwiązanie (skrót techniczny)
- `GlobalExceptionHandler`: jawne `@ExceptionHandler` dla `HttpRequestMethodNotSupportedException`
  (→ 405, komunikat PL) oraz `NoHandlerFoundException` + `NoResourceFoundException`
  (Boot 3.2+; → 404) — przed catch-all `Exception.class`, który dotąd zwracał 500 + surowy JSON
  dla tych wyjątków frameworkowych.
- Nowa klasa testowa `LoginFormContractTest` (SpringBootTest + RANDOM_PORT + Java HttpClient,
  bez Selenium — deterministyczne kontrakty HTTP): cztery testy z §2; helper ciasteczek
  buduje header `Cookie` jako pary `nazwa=wartość` (przeglądarka) — wczesna wersja pomocnika
  przesyłała tylko wartości i fałszywie sygnalizowała wadę CSRF; kontrakt aplikacji jest sprawny.
- Ryzyko: inne kody 4xx nie istnieją dziś dla tych wyjątków (catch-all zwracał wyłącznie 500);
  testy UI celują na prawidłowe ścieżki — pełna suity `clean verify` jako bramka regresji.

## 5. Weryfikacja
- [x] `scripts/agent-quick.sh` (loop) — po warstwach implementacyjnych
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] mutation-check: N/I — zmiana w pakiecie `adapter.in.web` (poza zakresem PIT: domain/application/util)
- [x] Nowe testy: see §2 (4 asercje kontraktowe, bez asercji „nie null")
- [ ] `scripts/ci-status.sh` zielony po pushu

## 6. Decyzje/odrzucone alternatywy
- Alias `POST /login` → forward na `/api/auth/login`: odrzucono — celowe: ma karać przestarzałe
  formularze, a nie je zamaskowywać; kontrakt wymaga jawnego 405.
- Poprawki w `TestSecurityConfig`/regułach security (denyAll dla POST /login): odrzucono —
  wada nie jest w warstwie bezpieczeństwa, lecz w mapowaniu błędów GlobalExceptionHandler;
  reguła security nie wyłapałaby bliźniaczej kategorii (brak zasobu → 404).
- Zmiana catch-all `Exception.class` na przekierowywanie do error page: odrzucono — aplikacja
  świadomie zwraca JSON z `errorBody` (kontrakt wielu API); dodanie jawnych handlerów 4xx
  jest minimalne i czytelne.
- Selenium dla testu kontraktu: odrzucono — prosty klient HTTP daje deterministyczny, szybki
  kontrakt bez flaków timingowych UI.
