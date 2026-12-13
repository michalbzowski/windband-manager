# Tasks — 2026-12-login-form-contract (issue #351)

Kolejność = kolejność realizacji. Każdy task: mały, samodzielny, weryfikowalny.
Nie zaznaczaj [x] bez uruchomionej weryfikacji danego taska.

- [x] T1. Testy RED: `LoginFormContractTest` — 4 kontrakty (action+token / POST /api/auth/login
      bad-creds → 302 error / POST /login → 405 PL / zalogowany+nieznana ścieżka → 404 PL).
      Uruchomione: 2/4 czerwone świadomie (405+404), 2/4 zielone (kontrakt istniejący).
- [x] T2. `GlobalExceptionHandler`: jawne `@ExceptionHandler` dla
      `HttpRequestMethodNotSupportedException` (405, PL), `NoHandlerFoundException` +
      `NoResourceFoundException` (404, PL) przed catch-all `Exception.class`.
      Uruchomione: klasa 4/4 zielone (`mvnw test -Dtest=LoginFormContractTest`).
- [ ] T3. Bramki: `scripts/agent-verify.sh` (pełne clean verify + stamp drzewa) — po commit-ready.
- [ ] T4. mutation-check: N/I — zmiana w `adapter.in.web`, poza zakresem PIT
      ({domain,application,util}); zutwierdzić na bramce agent-verify.
- [ ] T5. Commit PL w stylu history + `git rebase origin/main` (jeśli drzewo się zmieniło → powtórzyć T3).
- [ ] T6. `scripts/pre-push-check.sh` → `git push` → `scripts/ci-status.sh fix/issue-351-login-form` do zieleni
      (joby: `build`, `pipeline-lint`, `pit`).
- [ ] T7. PR na `origin/main`, opis z cytatem issues; naprawy review — ten sam branch.
- [ ] T8. Archiwizacja OpenSpec: `npx -y @fission-ai/openspec archive 2026-12-login-form-contract`
      po wdrożeniu na main.

## Diagnoza (log z sesji)
Wstępna wersja testu POST /api/auth/login fałszywie sygnalizowała „Invalid CSRF token"
(403). Instrumentacja serwera (dump header/param/cookie przed CsrfFilter + atrybutów po
łańcuchu) wykazała pełną zgodność wartości, a klasy-testowej replika z poprawnym helperem
Ciasteczek przechodziła — źródło: pomocnik `exchange()` budował header `Cookie` z samych
wartości (`String.join("; ", latest.values())`), bez nazw; CsrfFilter nie widział wtedy
ciasteczka `XSRF-TOKEN`, generował nowe i odrzucał. Naprawa helpera (pary `nazwa=wartość`)
dała 3/3; pozostałe faktyczne wady #351 (405/404 → 500 + surowy JSON) zamknięte w T2.
Artefakty diagnostyczne (`CsrfProbeTest`, filtry debug) usunięte przed commitem.
