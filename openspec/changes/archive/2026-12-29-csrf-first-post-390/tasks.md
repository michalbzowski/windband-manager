# Tasks: CSRF first-POST (#390)

- [x] Diagnoza: Spring Security 6 leniwie materializuje token (DeferredCsrfToken); strony bez th:action nigdy nie dotykają tokena → brak ciasteczka XSRF-TOKEN przed pierwszym POST.
- [x] Test RED: `CsrfFirstPostIssue390Test` (GET /register po form-login → expect Set-Cookie XSRF-TOKEN).
- [x] Fix A: `CsrfTokenMaterializationFilter` + rejestracja `addFilterAfter(CsrfFilter.class)` w SecurityConfig.
- [x] Fix B: retry przy 403 w `fetchWithToast` + usunięcie console.log wyciekającego tokena.
- [x] Test GREEN + cała brama (`scripts/agent-verify.sh`).
- [x] PR #410 + CI (wszystkie joby success) + merge + zamknięcie #390; deploy Railway automatyczny z main (§8 workflow).
