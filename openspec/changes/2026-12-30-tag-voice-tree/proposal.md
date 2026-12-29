# Zmiana: Drzewo Tag → Głosy + udostępnianie na obu poziomach

Identyfikator: `2026-12-30-tag-voice-tree` · Branch: `feat/tag-voice-tree` · Data: 2026-12-29
Baza: `origin/main` = `27cea68f` (z #407: różne role na tym samym instrumencie = osobne partie)

## 1. Problem i cel
Dziś utwór pokazuje płaską listę głosów, a udostępnianie (link PDF / e-mail) istnieje
TYLKO na poziomie pojedynczego głosu. Nie da się jednym działaniem udostępnić całego tagu
(np. „Puzon" = Solo in C + Puzon 1 + Puzon 2 + Puzon 3), nie ma widocznego drzewa
TAG → głosy w zdefiniowanej kolejności tagów, a warianty klucza (np. „Puzon 1 (kl. wiol)"
str. 15 + „Puzon 1" str. 16) AI raportuje jako dwa oddzielne głosy, podczas gdy to jeden
głos o stronach {15, 16}. Cel: drzewo tag→głosy z udostępnianiem na obu poziomach,
kolejność wg sortowalnej listy tagów zespołu, tag = jeden PDF wszystkich stron głosów
w tagu, oraz scalanie wariantów tego samego głosu przy akceptacji raportu AI.

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] **K1.** W widoku utworu głosy są pogrupowane pod nagłówkami tagów; tagi występują po
      stronie w kolejności `sort_priority` tagów zespołu (nie alfabetycznie). Głosy bez tagu
      trafiają do sekcji „Nieprzypisane" na końcu.
- [ ] **K2.** Każdy nagłówek tagu ma akcję „Udostępnij tag": po uruchomieniu powstaje publiczny
      link (token) do JEDNEGO PDF-a zawierającego wszystkie strony wszystkich głosów tego tagu
      — w kolejności stron asekuracyjnie rosnącej; plik łączy np. Puzon = str. {35} ∪ {15–16}
      ∪ {17–18} ∪ {19–20} → jedna pula stron w jednym dokumencie.
- [ ] **K3.** Każdy głos ma akcję „Udostępnij głos" jak dziś (link PDF tylko jego stron, kopie,
      rotacja linku zachowane). Wyjątek: tag zawierający DOKŁADNIE JEDEN głos (np. Perkusja,
      str. 14) — akcja udostępniania widoczna JEST na poziomie tagu, a na poziomie głosu UKRYTA
      (głos widać jako dziecko w drzewie).
- [ ] **K4.** Tokeny tagu: `tokenFor` idempotentny i leniwy jak `PartShareToken`; `rotate`
      unieważnia stary od razu; nie ma publicznego dostępu do cudzego tokenu (brak zgadywania:
      UUIDv4, odpowiednik 404 przy braku).
- [ ] **K5.** W drzewie utworu dwa głosy pod tym samym tagiem o tej samej znormalizowanej nazwie
      (np. „Puzon 1 (kl. wiol)" i „Puzon 1") mają sugestię „Scal w jeden głos" → jedna partia o
      stronach będących sumą ({15} ∪ {16} → zakres 15–16, musi być CIĄGŁY) — kolizja stron lub
      brak ciągłości → czytelny błąd PL, nic się nie zapisuje częściowo. Scalanie jest JAWNĄ
      akcją użytkownika w drzewie (dialog „Scal głosy…"; NIGDY automatyczne przy akceptacji AI):
      semantyka #407 (różne role = osobne partie) zostaje nietknięta.
- [ ] **K6.** Ekran weryfikacji (new-from-pdf + verify-ai): selekty tagów posortowane wg
      `sort_priority` z prefillem wg reguły dopasowania nazwy głosu→tag; semantyka akceptacji
      ról AI NIE zmienia się (AI = prawda, #407). Nadpisywanie nazw i scalanie = nowa akcja
      w drzewie utworu (K5).
- [ ] **K7.** Regresja #407 zachowana: różne role na tym samym instrumencie (Tuba I s. 41,
      Tuba II s. 42) POZOSTAJĄ osobnymi partiami/głosami — scalanie dotyczy tylko jednakowej
      nazwy głosu po normalizacji.
- [ ] **K8.** Udostępnianie pliku tagu: poprawna nazwa pliku z tytułem utworu i nazwą tagu
      (bez znaków niedozwolonych), `Content-Type: application/pdf`, `Content-Disposition`
      inline; link działa bez logowania tak jak linki głosowe.

## 3. Grilling — rozstrzygnięte pytania
Formularze grillujące (10 pytań) wygasły (timeout) 2026-12-29; agent proceduje z rekomendowanych
odpowiedzi — każda może być obalona na reviu PR przez użytkownika.

| Pytanie | Odpowiedź (domyślna, do potwierdzenia) | Kto rozstrzygnął |
|---|---|---|
| Skąd mapowanie głos→tag? | Dwa źródła: (1) korespondencja nazwy głosu z nazwą tagu jako prefill (np. „Klarnet B 2" → tag Klarnet), (2) ręczne nadpisanie przy akceptacji (selekt tagu + edytowalna nazwa głosu na wierszu). Solosy (Solo in Es → Sax Alt, Solo in C → Puzon, Solo in B → Trąbka) ustala użytkownik ręcznie przy akceptacji. | Agent (rekomendacja) — grilling wygasł |
| Róg Es 1–4 (str. 21–24)? | Użytkownik ich NIE umieścił w żadnym tagu w przykładzie → zostają w sekcji „Nieprzypisane" (udostępni je po jednostce głosu). Przeniesienie pod tag Walfornię = działanie w UI, bez kodu. Otwarte na reviu. | Użytkownik (dosłowna lektura przykładu) |
| Warianty klucza? | Tak — ten sam głos niezależnie od klucza: normalizacja usuwa dopisek w nawiasie („(kl. wiol)", „(kl. wiolinowy)") i skaluje wiersze o jednakowej (tag, głós) w jedną partię; kolizja stron = błąd. | Agent (rekomendacja) + przykład użytkownika |
| Zawartość pliku tagu? | Jeden PDF — suma stron wszystkich głosów w tagu (jedyny format v1; osobne pliki per głos = istniejący tryb głosu). | Użytkownik („zestaw głosów w ramach tngu") + Agent |
| Kolejność tagów? | `sort_priority` na poziomie tagów zespołu (istniejące pole), używana wszędzie: drzewo utworu, selekty weryfikacji. UI edycji kolejności = strona tagów zespołu (istniejąca). | Agent (rekomendacja) |
| Widok utworu? | Drzewo TAG → głosy, każdy węzeł z akcją „Udostępnij" (z wyjątkiem K3); sekcja „Nieprzypisane". | Agent (rekomendacja) |
| Unikalność głosu? | Głos (rola) zawsze pod dokładnie jednym tagiem; brak duplikatów tego samego nazwanego głosu w dwóch tagach (unikatowy klucz (utwór, tag, głós)). | Agent (rekomendacja) |
| Tag jednogłosowy? | Głos widoczny jako dziecko; akcja tylko na poziomie tagu (K3). | Użytkownik (Reguła Perkusji) |
| Dokładność AI (windband-ai)? | NIE w tym zadaniu — normalizacja + skalowanie na stronie WM pokrywają zaobserwowany wzorzec; poprawki promptu = propozycja następnego PR do windband-ai. | Agent (rekomendacja, scope) |
| Dane historyczne? | Brak migracji danych: istniejące partie nie zmieniają się; QA artefakty (#407) posprzątane po wdrożeniu; utwór „Lubię wracać…" przejdzie ponownie jako akceptacja live. | Agent (rekomendacja) |
| Uprawnienia? | Tagi i ich tokeny = ta sama granica co głosy (członek/band); publiczne odczyty tylko przez UUIDv4-token. Bez nowych ról. | Agent — konwencja `PartShareToken` |
| API windband-inventory? | Brak zmiany kontraktów używanych przez inventory; nowe endpointy addytywne. | Agent |

## 4. Rozwiązanie (skrót techniczny)
- **PDF**: `PdfPageExtractor.extractPages(bytes, List<int[]>)` — nowa obciążenie pobierająca wiele zakresów w jeden dokument (istniejący iText path), suma rosnąco, overlapping zakresy scalone.
- **Domena** (`domain.composition` / application): nowa encja `TagShareToken` (composition_id + instrument_id(tag) unikatowy; token UUIDv4; ostatni rotujący) — analog 1:1 do `PartShareToken`; repozytorium + Flyway **V57**.
- **Scalanie** (`VoiceMergeCommandService` + `VoiceNameNormalizer.stripKeySuffix`): JAWNA akcja użytkownika w drzewie utworu (dialog „Scal głosy…", endpoint POST /parts/merge) — NIGDY automatyczne przy akceptacji AI (semantyka #407 nietknięta). Normalizacja = usuwanie końcowego dopisku w nawiasie; suma stron musi być CIĄGŁA, kolizja = błąd domenowy PL.
- **Widoki** (`compositions/detail.html` + `CompositionTreeQueryService` read model): drzewo tag→głosy (tagi wg sort_priority, głosy wg strony); nagłówki tagów z akcją token; sekcja nieprzypisanych; badge „warianty klucza" + wiersz akcji scalenia.
- **Udostępnianie**: `TagShareRestController` (POST/GET `/bands/{b}/compositions/{c}/tags/{tagId}/token` + `/token/rotate`) i publiczny `GET /public/tags/{token}` → `PublicTagLinkQueryService` (analog do `PublicPartLinkQueryService`: covering check, 404/409 semantics, nazwa pliku `Tytuł_utworu_TAG_s-…pdf`).
- **Ryzyka**: zbieżność nazw głosu może być intentionalnie inna w różnych tagach (np. „Solo" pod dwoma tagami) — blokujemy tylko ten sam nagłówek (głos,tag), więc przypadek dopuszczony; iText merge = pamięć przy grubych PDF-ach (limit w pliku źródłowym, 10 MB, bez zmian).

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop dev)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [ ] `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.(command|query)\.composition.*'` + `'.*scoreanalysis\.'` (threshold 50; PR #407 nauczył — asercje bez „nie null")
- [ ] Testy nowe: `TagShareTokenIT` (idempotencja, rotacja, cross-band 403), `PublicTagLinkQueryServiceTest` (suma stron, covering 409, 404, nazwa pliku, kolejność stron), `VoiceMergeCommandServiceIT` (normalizacja + suma + kolizja + K7 regresja #407), `CompositionTreeQueryServiceTest` (K1 kolejność, K3 singleVoice, sugestia merge), UI: `CompositionDetailPartsUiTest` (zaadaptowany do drzewa, K3) i `CompositionDetailTreeUiTest` (K1/K3/K6 e2e scalenia)
- [ ] Live-akceptacja po wdrożeniu: „Lubię wracać tam gdzie byłem" przejdzie flow z raportu AI → mapa użytkownika (tagi + głosy + strony), linki tagu Puzon/Tuby otwarte, Perkusja = tylko poziom tagu
- [ ] `scripts/ci-status.sh` zielony po pushu

## 6. Decyzje/odrzucone alternatywy
- **Tag=instrument (pierwiastek)** — tak: model już ma `sort_priority`, `parent_tag`, `alias_of`; nowa encja na „wiele głosów pod tagiem" bez zmiany topologii drzewa = zerowe migracje danych. Odrzucono: nowe relacyjne „VoiceGroup".
- **PDF tagu = jeden merged file** (wybór) — odrzucono ZIP z filem per głos (gorszy workflow na Fichero / e-mail; ZIP nie jest natywnie odczytany przez drukarki/players).
- **Token po każdym wierszu dla „tagu"** — odrzuco: byt zbędny, brak sens rotacji.
- **Migracja danych starych utworów** — odrzucona: zero ryzyka regresji na produkcję; nowa normalizacja działa tylko na nowo akceptowane raporty.
