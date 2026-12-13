# Zmiana: poprawne kody statusu API — odmowa dostępu 403 i walidacja 400

Identyfikator: `2026-12-api-status-codes` · Branch: `fix/api-status-codes` · Data: 2026-12-13

## 1. Problem i cel

QA produkcyjna (11.12.2026) udokumentowała, że aplikacja zwraca mylące kody HTTP w
trzech rodzinach błędów: odmowa dostępu do obcego zespołu kończy się 409 Conflict
(podpowiada "konflikt stanu", podczas gdy to brak uprawnień), a walidacja danych
wejściowych (np. brak imienia przy tworzeniu członka) wylatuje jako 500 Internal Server
Error z surowym ciałem wyjątku domenowego ("firstName required"). Oczekiwany stan:
odmowa dostępu → 403, błąd walidacji komendy → 400 z czytelną wiadomością PL. Punkty
"nieznana ścieżka → 404" i "metoda nieobsługiwana → 405" z tego samego raportu QA są
zamknięte zmianą #351 (GlobalExceptionHandler + LoginFormContractTest).

## 2. Kryteria akceptacji (obowiązkowe, mierzalne)
- [ ] Given zalogowany członek zespołu A / When otworzy dowolny zasób strony
  zespołu B (np. `/bands/{id_obcego}/compositions`) / Then odpowiedź to 403 Forbidden
  z czytelną wiadomością PL, NIE 409 Conflict (kryterium sprawdza
  ApiStatusCodesContractTest.crossTeamBandAccessIsForbidden403notConflict409).
- [ ] Given zalogowany członek zespołu / When wyśle `POST /api/members` pustym ciałem
  JSON `{}` / Then odpowiedź to 400 Bad Request z wiadomością "Imię jest wymagane",
  NIE 500 i NIE surowe "firstName required" (kryterium sprawdza
  ApiStatusCodesContractTest.createMemberWithoutNameIsBadRequest400notServerError500).
- [ ] Ścieżki `GET /bands/{obcy}/ai-verify/...`, podgląd bookletu, mapy ról
  instrumentalnych i zestawów druku zamykają się z tym samym 403 (ten sam helper
  requireBandAccess w pięciu kontrolerach stron).
- [ ] Istniejące testy kontraktowe (m.in. MemberControllerTest, GlobalExceptionHandlerTest,
  suity UI) przechodzą bez zmian — zmiana nie łamie istniejących asercji statusów.

## 3. Grilling — rozstrzygnięte pytania (brak = zatrzymaj implementację)
| Pytanie | Odpowiedź | Kto rozstrzygnął |
|---|---|---|
| Które role zespołu widzą tę funkcję? | Nie dotyczy — zmiana semantyki kodów błędów, nie uprawnień; uprawnienia pozostają bez zmian (członek aktywnego zespołu jak wcześniej). | Michał (właściciel issue #352) |
| Co z danymi historycznymi / migracją Flyway? | Brak zmiany składu danych — zero migracji. | Michał |
| Jaki jest zachowanie przy braku uprawnień? | 403 Forbidden, wiadomość PL "Brak dostępu do zasobów tego zespołu" (istniejący handler CrossTeamAccessDeniedException). | Michał |
| Czy to zmienia kontrakt API używany przez windband-inventory? | windband-inventory nie konsumuje tych pięciu stron bandowych ani `POST /api/members` — brak wpływu. | Michał |
| Co NIE jest w zakresie? | Globalne mapowanie pozostałych IllegalStateException na 409 (uzasadnione kolizje stanu), zmiana CSRF/config security, punkt 2 i 4 raportu QA (404/405 — pokryte przez #351). | Michał |

## 4. Rozwiązanie (skrót techniczny)

Pięć kontrolerów stron (AiVerifyReportPageController, BookletPageController,
CompositionPageController, CompositionPrintSetController, InstrumentRoleMapPageController)
ma identyczny prywatny helper `requireBandAccess`, który rzuca
`IllegalStateException("Użytkownik nie ma dostępu do zespołu o ID: …")`. Helper zostaje
przełączony na istniejący `CrossTeamAccessDeniedException` (pakiet
application.common), co GlobalExceptionHandler już mapuje na 403 PL — żadna nowa
reguła handlera nie jest potrzebna dla tej ścieżki.

Walidacja: `CreateMemberCommand` dostaje `@NotBlank` na `firstName`/`lastName`
(message PL zgodne z konwencją komend, np. "Tytuł jest wymagany"), kontroler
`MemberController.createMember` dodaje `@Valid`, a GlobalExceptionHandler zyskuje
handler `MethodArgumentNotValidException → 400`, który wyciąga pierwszą wiadomość
błędu polowego (PL z komendy) do ciała odpowiedzi. Konstruktory domeny `Member`
pozostają z `Objects.requireNonNull` jako ostatnia linia obrony — nie są już
osiągalni przez nieprawidłowe zgłoszenia web.

Ryzyko: niskie; wszystkie dotknięte ścieżki mają istniejące testy, a nowe kontrakty
zamykają zachowanie przed i po. Brak zmiany bazy danych, brak zmiany autoryzacji.

## 5. Weryfikacja
- [ ] `scripts/agent-quick.sh` (loop)
- [ ] `scripts/agent-verify.sh` (bramka przed commitem)
- [x] Nowe testy: ApiStatusCodesContractTest — dwa kryteria z sekcji 2 (RED → GREEN
  zweryfikowane lokalnie; RED replikowal dokładnie QA: 409 "…dostępu do zespołu o ID: 8"
  i 500 {"error":"firstName required"})
- [ ] `scripts/ci-status.sh` zielony po pushu

## 6. Decyzje/odrzucone alternatywy
- CrossTeamAccessDeniedException zamiast nowego typu: klasa już istnieje, jest
  semantycznie trafna (BOLA z pentestu) i już zamapowana na 403 — nowy typ to duplikat.
- Wymiana ISE→Exception w całej aplikacji odrzucona: ISE ma też uzasadnione użycia
  kolizji; zmieniamy tylko pięć miejsc o znaczeniu "access denied" (skan "Użytkownik
  nie ma dostępu" zwraca dokładne tę piątkę).
- @Valid w warstwie application (usługa) odrzucony: komendy walidujemy przy wejściu
  HTTP, co odpowiada istniejącemu wzorcowi komend kompozycji/utworów.
