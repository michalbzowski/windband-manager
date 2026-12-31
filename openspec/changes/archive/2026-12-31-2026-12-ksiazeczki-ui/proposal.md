# Zmiana: Książeczki — ekran zarządzania w menu

Identyfikator: `2026-12-ksiazeczki-ui` · Branch: `feat/ksiazeczki-ui` · Data: 2026-12-12

## 1. Problem i cel
Model książeczek (#370, V53–V55) i zestaw do druku (#371) są w mainie, ale lista
książeczek A–F, ich utwory, role głosów i macierz zgodności nie mają powierzchni w UI —
jedyny punkt styku to przycisk „Przygotuj do druku zestaw dla książki" w widoku utworu.
Sub-tagi („Klarnet 1" → „Klarnet") da się ustawić tylko w kodzie/testach. Cel: nowa pozycja
menu „📖 Książeczki" (admin zespołu) z jednym ekranem, na którym zarządza się książeczkami,
ich treścią i decyzjami zgodności — gotowym do użycia razem z przyciskiem druku.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Given admin zespołu ma X książeczek When otwiera menu „📖 Książeczki" Then widzi sekcje
      per booklet w kolejności nazw (A→…), każda z: nazwą + formatem (mm), listą utworów
      (kolejność = `compositionsInPrintOrder`), listą ról głosów, macierzą zgodności.
- [ ] Given booklet ma utwor Without głosu o danej roli When patrzę na komórkę Then widzę
      status PL z `State.label()` (Zgodny / Brak głosu w utworze / Wiele pasujących głosów /
      Ręcznie wybrany głos / Brak w utworze (odpoczynek)) Without fałszywych danych.
- [ ] Given komórka AMBIGUOUS When wybieram konkretny kandydat (role + strony) i zapisuję Then
      komórka pokazuje „Ręcznie wybrany głos" z rolą; po usunięciu nadpisu wraca poprzedni stan.
- [ ] Given admin When dodaje/usuwa utwór lub rolę głosu w booklecie lub przesunął strzałką ↑/↓
      Then sekcja się odświeża i kolejność / skład jest trwały (ponowne otwarcie strony).
- [ ] Given lista sugestii sub-tagów (`TagSuggestionQueryService.suggestForBand`) When zatwierdzam
      chip „Klarnet 1 → Klarnet" Then `Instrument.parentTag` ustawia się (widoczne w Instrumenty);
      niezatwierdzone pozycje nie zmieniają danych.
- [ ] Given użytkownik Without roli ADMIN/SYSTEM_ADMIN When próbuje otworzyć `/bands/{id}/booklets`
      Then dostaje 403 (lub przekierowanie) — bez wyrenderowania ekranu.
- [ ] Given przycisk druku w widoku utworu When książeczki istnieją Then wciąż działa jak w #371
      (regresja: `CompositionPrintSetUiTest` przechodzi).

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Jaka forma ekranu? | Jedna pozycja menu „📖 Książeczki", jeden ekran, sekcje per booklet (lista → detale nie rozdzielone) | rekomendacja przyjęta (grilling timeout 2026-12-12; potwierdzone „tak" na zaprojektowanie) |
| Kto zarządza? | ADMIN/SYSTEM_ADMIN (jak Tagi/Grupy); przycisk druku pozostaje dla każdego członka | rekomendacja przyjęta |
| Gdzie sub-tagi? | Pole „tag nadrzędny" w formularzu Instrumenty + sekcja sugestii z chipami zatwierdzającymi na ekranie Książeczki | rekomendacja przyjęta |
| Macierz jak? | Per sekcja bookletowa: wiersze = role głosów, kolumny = utwory bookletu; komórka = status + nadpis (dropdown kandydatów lub „pomiń") | rekomendacja przyjęta |
| Kolejność utworów? | Strzałki ↑/↓ per utwór (mapowane na `moveCompositionInBooklet`), odświeżenie całej sekcji | rekomendacja przyjęta |
| Co NIE jest w zakresie? | Własny eksport PDF z tego ekranu (#371 ma przycisk druku), zarządzanie książeczkami windband-inventory, migracje (V53–V55 już w mainie) | rekomendacja przyjęta |

## 4. Rozwiązanie (skrót techniczny)
- **Kontroler** `adapter/in/web/BookletPageController` (`/bands/{bandId}/booklets`): klasa
  `@PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN')")` + `requireBandAccess` (wzór
  `InstrumentRoleMapPageController`). GET = pełna strona; mutacje = zwykłe formularze POST
  (konwencja repo — por. instrument-roles/list.html): utworzenie (nazwa + widthMm × heightMm,
  presety A4=210×297 i 70×100), zmiana nazwy/formatu, usunięcie; utwory: dodaj (select
  `compositionsForSelection` minus obecne), usuń, ↑/↓; role głosów analogicznie
  (`tagsForSelection`); komórka macierzy: POST decyzji (partId z `MatrixCell.candidates` lub
  pusty = usunięcie nadpisu).
- **Model strony** (bez nowych metod serwisów): sekcje sortowane po nazwie A→…
  (`listBooklets` zwraca UpdatedAtDesc — kolumnowanie w kontrolerze), macierz per booklet przez
  `BookletResolutionQueryService.matrix(bookletId, teamId)`, sugestie przez
  `TagSuggestionQueryService.suggestForBand(teamId)`; apply chipu = istniejące
  `InstrumentCommandService.updateParentTag(childId, parentId, teamId)`.
- **Menu** `fragments/layout.html`: pozycja „📖 Książeczki" w hamburgerze obok „Instrument →
  role", widoczna dla ADMIN/SYSTEM_ADMIN (`sec:authorize`), link `@{/bands/{bandId}/booklets}`.
- **Instrumenty** `instruments/form.html` + `InstrumentPageController`: nowe pole „tag
  nadrzędny" (select rootów + opcja „— brak —"), zapis przez `updateParentTag` / `clearParentTag`;
  walidacje domenowe (`SubtagValidationException`) → komunikaty PL w GlobalExceptionHandler.
- **Templaty** `templates/booklets/list.html` (+ cząstki): Pico.css, bez JS framework; tabele
  Pico; strzałki w linkach-z-postami.
- **Bez migracji**, bez zmian kontraktu windband-inventory (wyłącznie adapter/in/web + templates).

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] `scripts/mutation-check.sh` — tylko gdy ruszam pakiety application/domain/util
      (plan: żadnego; jeśli `clearParentTag` wymaga metody serwisowej → bramka na `application.command.member.*`)
- [ ] Nowe testy: `BookletUiTest` (Selenium webui): ekran admina, CRUD bookletu, dodanie utworu +
      roli, statusy w macierzy, nadpis AMBIGUOUS→wybrany→usunięcie, sort ↑/↓, sugestie sub-tagów;
      `BookletPageAccessTest`: 403 dla non-admin. Bez asercji „nie null".
- [ ] `scripts/ci-status.sh` zielony po pushu

## 6. Decyzje/odrzucone alternatywy
- **Jeden ekran vs lista+detale** — jeden: mniej nawigacji, makro-zmiany widoczne naraz; detale na osobnej stronie odrzucone (więcej pętli nawigacyjnych przy 5–6 bookletach).
- **Macierz w widoku utworu odrzucona**: szeroka siatka per utwór (kolumny = głosy wszystkich bookletów) byłaby gęstsza niż potrzebna i rozmywałaby odpowiedzialność — ekran Książeczek trzyma treść bookletów, utwór pozyskuje wiersz w macierzy bookletu.
- **HTMX partials odrzucone na starcie**: repo działa na zwykłych formularzach (instrument-roles) — spójnie i testowalnie; można dołożyć lokalne odświeżenie w v2, gdy UX tego wymaga.
- **Nowe role / uprawnienia odrzucone**: ADMIN/SYSTEM_ADMIN już pokrywają „zarządzanie zespołem".
