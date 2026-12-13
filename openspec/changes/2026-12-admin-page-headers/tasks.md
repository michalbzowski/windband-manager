# Tasks — 2026-12-admin-page-headers

Kolejność = kolejność realizacji. Każdy task weryfikowalny; [x] tylko z uruchomionym dowodem.

## Deklinacje od pierwotnego planu (uzasadnienie)
- **Warianty `page-header-v2a`/`v2c` zamiast edycji A/B/C** — parametry `th:fragment` są
  pozycyjne; zmiana sygnatur złamałaby ~36 istniejących wywołań. Warianty stare nietknięte.
- **Wykluczone świadomie**: `consent/form` (przepływ zaproszeń wymaga tokena) i
  `reports/view.html` (martwy szablon). Dokumentowane w komentarzu testu.
- **Akcje (edytuj/usuń) zostają na dole widoków** — zero ryzyka dla istniejących testów UI.

## Wykonanie
- [x] T1. RED — `PageHeaderConsistencyUiTest`: +8 metod `*_pageHeader` (members, groups,
       compositions detail; meetings/new; dashboards view+admin; inventory-attributes;
       reports /reports kanoniczny + /configure) z helperem `assertUnifiedHeader`:
       marker v1, dokładny tytuł PL (bez emoji/CJK), opis 1:1 `p.page-header-desc`,
       brak inline-style'ów, brak emoji w h1/h2 widoku. Dowód RED: 8/8 TimeoutException
       na `nav[data-page-header='v1']` (2026-12-13).
- [x] T2. `fragments/page-header.html`: `page-header-v2a` (8 parametrów: backUrl, title,
       description, editLabel, editUrl, editId, deleteLabel, deleteUrl) i `page-header-v2c`
       (5: backUrl, title, description, cancelLabel, cancelUrl); `<p class="page-header-desc">`.
- [x] T3. `app.css`: `.page-header { flex-wrap }` + `.page-header-desc` full-width
       (tokens Pico, bez inline-style'ów).
- [x] T4. Migracja widoków na v2a/v2c: members/detail, groups/detail, compositions/detail,
       meetings/new, dashboards/admin, dashboards/view (2 bare: success+error),
       band/inventory-attributes, reports/configure, reports/jasper-list, reports/list
       (kanoniczny katalog /reports — trasa /reports/jasper ma ISTNIEJĄCY błąd 500 przy
       serializacji JSON metadanych — zgłosić jako osobny issue).
- [x] T5. Naprawy incydentalne wywołane testami kontraktowymi:
       a) `band/inventory-attributes.html` — rekordowe wezwanie akcesorów `attrDef.name()`/
          `type()`/`required()`/`displayOrder()`/`options()`/`id()` na klasie `ItemAttributeDef`
          (Lombok @Getter) → 500 gdy definicje atrybutów nie-puste; sprowadzone do property.
       b) `dashboards/view.html` — `${dashboard.slug}`/`${embeddedUuid}` w skrypcie inline
          crashowały przy dashboard==null (błąd nieistniejącego sluga); `?.` nawigacja SpEL.
       c) widoczna etykieta linku wstecz: v2a zyskał parametr `backLabel` — usunięcie starego
          przycisku „← Powrót do listy” (members/detail) zepchnęło regresję #160
          (MemberHistoryNavigationUiTest; bar renderował tylko ikona bez widocznego tekstu).
- [x] T6. Zielone suite: PageHeaderConsistencyUiTest 45/45 + dotknięte suity
       (Attribute/DashboardAdmin/Dashboard/Report/SprawozdanieConfigure/Member/
       CompositionPage/MeetingList) — 0 failures (skipy tylko @Disabled istniejące).
- [x] T7. `agent-verify.sh` (pełne clean verify + stamp) — zielone.
- [x] T8. PIT-gate: diff = resources/templates + css + test + openspec;
       brak zmian `{domain,application,util}` → `mutation-check.sh` nieobowiązkowy.
- [ ] T9. commit PL `fix(ui): spójne nagłówki podstron administracyjnych (#369)`;
       rebase origin/main ponowny verify gdy drzewo się zmieniło; pre-push-check; push.
- [ ] T10. PR (gh pr create z opisem PL + issue #369) → merge → close issue;
       archiwizacja `npx -y @fission-ai/openspec archive 2026-12-admin-page-headers`.
