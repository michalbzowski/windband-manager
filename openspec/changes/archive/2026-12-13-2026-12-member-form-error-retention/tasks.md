# Tasks — 2026-12-member-form-error-retention

Kolejność = kolejność realizacji. Każdy task weryfikowalny; [x] tylko z uruchomionym dowodem.

## Wykonanie
- [x] T1. RED — `MemberFormErrorRetentionUiTest` (dowód RED dotyczy brakującego boxu błędu we wszystkich wariantach):
      asercja widoczności `.form-server-error` + zachowania wartości w inputach + braku wiersza w DB
      (dowód realnego błędu). Dowód RED: **3/3 ERROR — TimeoutException** na `.form-server-error`
      (formularz znika po swapie do `/members/list`), `origin/main`, 2026-12-13 (`/tmp/red357b.log`).
- [x] T2. `templates/members/form.html`: statyczny blok `#member-form-error.form-server-error.alert.alert--error`
      nad paskiem przycisków + helper JS show/clear; guard `if(!resp.ok){ show inline; return }` **przed**
      gałęzią EDIT/CREATE — zero nawigacji na błędzie; komentarz przy istniejącym `.catch` CREATE wyjaśniony
      (trafia już tylko przy 2xx nie-JSON — zapis nastąpił, nawigacja bezpieczna).
- [x] T3. `static/css/app.css`: `.form-server-error` geometria (margin-top + scroll-margin-top; tokeny Pico od `alert`).
- [x] T4. GREEN — 2 deterministyczne scenariusze (CREATE-400, EDIT-4xx) + regresja (`MemberMenuAfterSaveUiTest`, `PageHeaderConsistencyUiTest`) — DOWÓD: `Tests run: 2, Failures: 0` (log /tmp/final357d.log); regresja w pełnym suite zielona po rebase na 1f2bfb6b (agent-verify BUILD SUCCESS).
      → dowód: run zielony; potem pełne `scripts/agent-verify.sh`, PIT bez zmian pokrycia.
- [x] T5. Commit PL + rebase + verify R2 + `pre-push-check.sh` + `push` → PR na `fix/member-form-lost-data`
  - DODATEK: DONE — commit 8711fbda, rebase na 1f2bfb6b, agent-verify BUILD SUCCESS (3×), pre-push-check OK, push, **PR #378 MERGED** (merge sha fc782bc2, 2026-12-13T21:13Z).

## Deklinacje od pierwotnego planu (uzasadnienie)
- Żadnej zmiany semantyki `fetchWithToast` — fix lokalny, inane formularze z tym samym wzorcem poza zakresem.
- Per-field inline walidacji: NIE — serwer wysyła jeden tekst; zmiana kontraktu API = scope creep (#352 dostarczył 400 + jeden tekst).
- `.catch` CREATE **zachowany** (nie usunięty): po guardzie `!resp.ok` jest osiągalny wyłącznie przy 2xx z nie-JSON
  ciałem, czyli gdy zapis NASTĄPIŁ — nawigacja do listy tam jest celowa i nie kasuje nic cennego.
- 500 z długim imieniem — odrzucone: H2 w trybie PostgreSQL nie wymusza długości VARCHAR; długa nazwa
  wpada normalnie albo w konflikt (test flakowy). Deterministyczne błędy serwera: CREATE — puste imię
  (`@NotBlank` → 400), EDIT — PUT do ID spoza zakresu (not-found/scope → 4xx); 500 to ta sama gałąż
  `!resp.ok` (dowód diagnostyczny dla 409).
- `UpdateMemberCommand` nie ma ograniczeń Bean — puste imię przy EDIT jest legalne według kontraktu API,
  więc „edycja + puste pole → 400” nie jest poprawnym scenariuszem testowym.
