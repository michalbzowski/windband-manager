# Zmiana: spójne nagłówki podstron administracyjnych (issue #369)

Identyfikator: `2026-12-admin-page-headers` · Branch: `fix/admin-page-headers` · Data: 2026-12-13

## 1. Problem i cel
Podstrony drugo- i trzeciorzędne (szczegóły członka/grupy/utworu, dashboard, zarządzanie dashboardami,
nowe spotkanie, atrybuty inwentarza, raporty: konfiguracja/lista Jasper/widok, zgody) mają ad-hoc
nagłówki z emoji (`📊 Dashboard`, `🏷️ Atrybuty`, `➕ Nowe spotkanie`) albo go nie mają w ogóle,
podczas gdy reszta aplikacji (36 stron) używa spójnego fragmentu `fragments/page-header.html`.
QA (#369) oceniła to jako brak spójności: nie widać nazwy modułu + krótkiego opisu jego funkcji.
Cel: WEWSZYSTKIE podstrony administracyjne/renderowane jako pełne strony mają standardowy nagłówek
(ikona/tytuł + 1-liniowy opis + akcje) zgodnie ze skilliem `unified-page-header`.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Każdy celowy widok (z listy w sekcji 4) renderuje `nav[data-page-header='v1']` z poprawnym tytułem PL (bez emoji).
- [ ] Fragment zyskuje opcjonalny parametr `description` (po `title`) we wszystkich trzech wariantach;
      gdy host go poda, widoczne jest `p.page-header-desc` w barze, bez inline-style'ów.
- [ ] Wszystkie 36 istniejących miejscwołań fragmentu zostaje zaktualizowanych do nowych sygnatur
      (parametry pozycyjne Thymeleaf) — zero zmian zachowania przy `null`.
- [ ] `PageHeaderConsistencyUiTest` zyskuje wiersze dla każdej migrowanej podstrony
      (marker v1 + tytuł + opis gdy jest + brak inline-style'ów + bez emoji w nagłówkach widoku).
- [ ] `scripts/agent-verify.sh` zielone; PIT bez zmian pokrycia (zmiany tylko w resourceTemplates/testach UI — Selenium poza coverage PIT).

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Którole widzą te podstrony? | Te same co dziś (członek zespołu/admin/system admin) — zmiana wyłącznie warstwy prezentacji, bez zmian autoryzacji | agent (weryfikacja diffu) |
| Co z migracjami Flyway / danymi? | Brak — czyste resourceTemplates + CSS + test UI | agent |
| Czy to zmienia kontrakt API windband-inventory? | NIE (brak REST) | agent |
| Co NIE jest w zakresie? | login/register (deliberately bez page-header — test PR E to wymusza), fragmenty htmx-owe (tags/form, instruments/form) osadzone w hostach, e-maile | agent |
| Gdzie żyje opis (1 linia)? | W FRAGMENCIE jako parametr `description` (jedno źródło prawdy) — rozstrzygnięte rekomendacją agenta (grilling: timeout wyboru, domyślne = rekomendacja) | user (domyślnie) — 2026-12-13 |
| Czy dodajemy nowe ikony SVG per moduł? | NIE — bar ma już geometrię standardową (back/mode icon + akcje); QA w #369 akceptuje istniejący wzorzec jako cel „tego samego wzorca we wszystkich podstronach"; ikony per-moduł = odrzucone (ryzyko rozjechania CI geometrycznego) | agent |

## 4. Rozwiązanie (skrót techniczny)
- `fragments/page-header.html`: do każdego z trzech fragmentów (`page-header`, `page-header-b`, `page-header-c`)
  dokleja się parametr `description` po `title`; render: `<p class="page-header-desc" th:if="${description != null}" th:text="${description}">`
  jako pełnoszery element wewnątrz `<nav>` (flex-wrap); geometria przez app.css (brak inline-style'ów).
- `app.css`: klasa `.detail-actions-bar .page-header-desc` (font-size ~.9rem, muted color token Pico, margin-top).
- Migrowane podstrony (12): members/detail, groups/detail, compositions/detail, meetings/new,
  dashboards/view, dashboards/admin, band/inventory-attributes, reports/configure,
  reports/jasper-list, reports/view, consent/form (+ consent.html gdy renderowany jako strona) —
  zastępowanie starych `h1/h2 z emoji` + przycisków na `page-header-*` z odpowiednim tytułem,
  opisem 1-liniowym PL i akcjami (edit/delete/cancel) zachowując istniejące ID przycisków
      (testy UI korzystają z #id-ów).
- 36 pozostałych hostów: aktualizacja sygnatury (dodanie `null` po title) — bezbłędna zmiana mechaniczna.
- Testy: `PageHeaderConsistencyUiTest` — nowe metody testowe (pattern istniejących wierszy) + asercja opisu;
  bez nowych serwisów domenowych ⇒ PIT nie rusza (zmiana tylko presentation/test).

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (pętla po każdej warstwie)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem, pełne clean verify + stamp)
- [ ] PIT: brak pakietów domenowych w diff ⇒ `mutation-check.sh` NIE wymagane (potwierdzić listą diffu przed commit)
- [ ] Nowe testy UI: 12 wierszy widoków (marker v1 + tytuł + opis + brak inline/emoji) — nazwy metod `xxx_pageHeader()`
- [ ] `scripts/pre-push-check.sh` zielone → push → `ci-status.sh <branch>` do zieleni

## 6. Decyzje/odrzucone alternatywy
- Opis w FRAGMENCIE (parametr), nie per-stronka `<article>` — jedno źródło prawdy, wymuszane CI; nie: kopia tekstu na każdej stronie (rozjazd).
- Migracja wszystkich 12 podstron naraz — QA wymaga spójności całościowej; nie: połowiczny subset (zostaje niedomknięta luka spójności).
- Bez nowych ikon per-moduł w barze — geometria/CI to wymusza; nie: „ikona + nazwa” ad-hoc na stronie (wraca chaos).
