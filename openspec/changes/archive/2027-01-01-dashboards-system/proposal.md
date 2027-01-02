# Proposal: dashboardy systemowe (PR2 — #8, #9, #10)

## Why

Trzy pulpity administratora systemu, domknięcie=listy dashboardów z zgłoszenia użytkownika:

- **#8 „Użytkownicy i uprawnienia”** — higiena bezpieczeństwa i rewizja dostępu: kto jest aktywny,
  kiedy się logował, jakie role per zespół, kto ma nadmiarowe dostępy.
- **#9 „Zdrowie integracji”** — awarie ciche (klucze LLM, analizy nut, powiadomienia email)
  wychodzą zanim zgłosi je użytkownik.
- **#10 „Porównanie zespołów”** — twarne dane do uzasadniania budżetu i priorytetów między zespołami.

## What changes

### #8 Użytkownicy i uprawnienia (`/admin/insights/uzytkownicy`)
- Widok: per `AppUser` — username, email, aktywność, flaga `systemAdmin`, `emailVerified`,
  `lastLoginAt` (+ wiek w dniach), role per zespół (liczba + lista „Zespół: ROLA”).
- Liczniki: użytkownicy ogółem, nieaktywni, system adminzy, „nigdy nie zalogowany”,
  „nie logował się > 90 dni”.
- **Podpięcie `AppUser.updateLastLogin()`** w `KeycloakOAuth2UserService.findOrCreateAppUser`
  (metoda istniała ale nie była wywoływana nigdzie — `lastLoginAt` zawsze NULL).
  Bez tego dashboard „aktywność logowań” byłby martwy.

### #9 Zdrowie integracji (`/admin/insights/integracje`)
- Klucze LLM: provider, etykieta, keyHint, właściciel, wiek (dni od `createdAt`), `updatedAt`.
- Analizy nut: liczniki faz (`PENDING`/`RUNNING`/`SUCCEEDED`/`FAILED`) — success/failure rate.
- Powiadomienia email: liczniki `NotificationStatus` zaproszeń (`NOT_SENT`/`QUEUED`/`SENT`/`FAILED`).

### #10 Porównanie zespołów (`/admin/insights/zespoly`)
- Per band (z `BandRepository.findAll()`): aktywni członkowie, frekwencja % (obecności
  PRESENT / wszystkie rekordy), finanse: suma OPŁACONYCH i OCZEKUEJĄCYCH udziałów.
- Słupki CSS (wzorzec `puls.html` — `progress-fill`).

### Dostęp
Trzy nowe endpointy w `SystemInsightsController` — `@PreAuthorize("hasRole('SYSTEM_ADMIN')")`
(wzorzec `SystemAdminPageController`). Karty w hubie `/admin/insights` widoczne tylko dla
system admina (`th:if="${isSystemAdmin}"`).

## Decyzje podjęte bez konsultacji (clarify timeout — do weryfikacji użytkownikiem)

1. **#8 aktywność logowań** = `lastLoginAt` per użytkownik (bez migracji; pełny dziennik
   logowań = osobna decyzja/przyszły PR).
2. **#9 klucze LLM**: brak `expires_at` i licznika użycia w encji — dashboard pokazuje wiek
   klucza; migracja na `expires_at` + licznik użycia czeka na decyzję użytkownika.
3. **#9 email**: agregujemy wyłącznie `EventInvitation.status` (/notificationStatus);
   trwały ujednolicony log wysyłek = osobna decyzja.
4. **Dostęp**: `SYSTEM_ADMIN` (spec użytkownika: „wymóg formalny administratora systemu”,
   „tylko multi-tenant/admin”). Jeśli rola jest za ostra — jedna adnotacja do poluzowania.

## Impact

- Nowe: 3 serwisy `application/query/dashboard/*`, 3 testy, 1 kontroler + test,
  3 szablony, karty w `index.html`, metody repozytoriów (`findAll`/`countBy*`).
- Zmiany: `KeycloakOAuth2UserService` (updateLastLogin), `index.html`, ew. `AdminInsightsController`
  (model `isSystemAdmin` dla huba).
- Brak migracji Flyway, brak zmian security config (reguły metod przez `@PreAuthorize`).