# Tasks — 2027-01-01-admin-dashboards

Kolejność = kolejność realizacji. Każdy task: mały, samodzielny, weryfikowalny.
Nie zaznaczaj [x] bez uruchomionej weryfikacji danego taska.

- [x] T1. domain/event/EventParticipationRepository: `findAllByBandId(Long)` +
      SpringData derived query + adapter (child-first nie dotyczy — tylko odczyt).
- [x] T2. application/query/dashboard/AdminInsightsQueryService: widoki
      PulsView (liczniki członków, rozkład instrumentów, trend obecności),
      WplywyView (per wydarzenie: opłacone/oczekujące, sumy), KalendarzView
      (scalona oś czasu prób + wydarzeń). Null-safe, bez logiki w szablonach.
- [x] T3. adapter/in/web/AdminInsightsController: GET /admin/insights (index),
      /puls, /wplywy, /kalendarz; activeTeamId z sesji (wzorzec
      DashboardController.resolveActiveTeamId); 404/empty-state bez zespołu.
- [x] T4. Szablony templates/admin/insights/*.html (wzorzec system-admins.html:
      layout head, dialogs, page-header-b) + linki w menu (layout.html, sekcja
      Wgląd, sec:authorize ADMIN/SYSTEM_ADMIN).
- [x] T5. Testy jednostkowe AdminInsightsQueryServiceTest: agregacje wpłat
      (sumy BigDecimal, liczniki statusów), rozkład instrumentów, trend
      obecności, pusty stan, timing filter (przeszłe/przyszłe).
- [x] T6. Testy kontrolera (standalone MockMvc): 3 strony 200 + model, brak
      zespołu → empty state.
- [x] T7. Bramki: scripts/agent-quick.sh po każdej warstwie;
      scripts/agent-verify.sh przed commitem.
- [x] T8. mutation-check.sh na application.query.dashboard; przeżywa mutant →
      popraw asercje (nie próg).
- [x] T9. pre-push-check.sh → push → ci-status.sh do zieleni.
- [x] T10. openspec archive po wdrożeniu.