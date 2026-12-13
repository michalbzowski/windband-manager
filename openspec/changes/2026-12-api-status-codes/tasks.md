# Zadania — poprawne kody statusu API (#352)

Identyfikator zmiany: `2026-12-api-status-codes`

## T0. Repro (RED)
- [x] ApiStatusCodesContractTest.crossTeamBandAccessIsForbidden403notConflict409
      — GET /bands/8/compositions zalogowanym członkiem bandu 1 → 403.
      RED potwierdzony: status=409 body="Użytkownik nie ma dostępu do zespołu o ID: 8" (trafne QA).
- [x] ApiStatusCodesContractTest.createMemberWithoutNameIsBadRequest400notServerError500
      — POST /api/members `{}` → 400. RED potwierdzony: status=500 body="firstName required" (trafne QA).

## T1. Odmowa dostępu do obcego zespołu → 403
- [x] requireBandAccess w pięciu kontrolerach stron (AiVerifyReport, Booklet,
      Composition, CompositionPrintSet, InstrumentRoleMap) — ISE → CrossTeamAccessDeniedException
      (istniejący handler 403 PL już działa).
- [x] Test T0.1 przechodzi (GREEN).

## T2. Walidacja komendy członka → 400
- [x] CreateMemberCommand: @NotBlank firstName/lastName (wiadomości PL).
- [x] MemberController.createMember: @Valid.
- [x] GlobalExceptionHandler: MethodArgumentNotValidException → 400 + pierwsza wiadomość
      błędu polowego.
- [x] Test T0.2 przechodzi (GREEN).

## T3. Bramki
- [ ] agent-verify.sh (trwa / do powtórzenia po dołączeniu dokumentacji OpenSpec)
- [ ] Commit PL: `fix(api): #352 …` → rebase origin/main → verify jeśli drzewo nowe
- [ ] pre-push-check.sh → push → PR + ci-status.sh zielone
- [ ] Po zamknięciu #374 (404/405): rebase tej gałęzi, aby punkty 2 i 4 raportu QA
      objęte były jedną linią maina.
