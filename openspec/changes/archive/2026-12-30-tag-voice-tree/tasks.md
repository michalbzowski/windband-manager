# Tasks — 2026-12-30-tag-voice-tree

Wzorce do naśladowania: `PartShareToken*` (token+rotacja), `PublicPartLinkQueryService`
(semantyka 404/409, covering check), `PdfPageExtractor.extractPages(bytes, from, to)`
(PODX — dodać wariant multi-zakres), `AcceptAiProposalsCommandService` (#407 — NIE ruszamy).

## Faza 1 — Podłoże PDF + token tagu
- [x] **T1** `PdfPageExtractor.extractManyRanges` — wiele zakresów w jeden dokument (8/8 PASS)
- [x] **T2** Domena `TagShareToken` + repo port + Spring Data + adapter (idempotencja, rotate — 5/5 IT)
- [x] **T3** Flyway `V57__create_tag_share_tokens.sql`

## Faza 2 — Scalanie głosów eksplicyjne (reguła domeny)
- [x] **T4** `VoiceNameNormalizer.stripKeySuffix` + testy PL z akcentami (5/5 PASS)
- [x] **T5** `VoiceMergeCommandService.merge` + `CompositionInstrument.markMerged` (6/6 IT)
- [x] **T6** Regresja #407: scalanie NIE dzieje się same — zielone w `VoiceMergeCommandServiceIT`

## Faza 3 — Udostępnianie tagu (token + publiczny link)
- [x] **T7** `TagShareTokenCommandService` — tokenFor/rotate (bandId w ścieżce)
- [x] **T8** `PublicTagLinkQueryService.openByToken` → merged PDF (4/4 PASS)
- [x] **T9** `TagShareRestController` (auth GET/POST, bandId w ścieżce)
- [x] **T10** Publiczny `GET /public/tags/{token}` + 404/409 (GlobalExceptionHandler patch)

## Faza 4 — UX/UI (drzewo + sugestia scalenia)
- [x] **T11** `detail.html` — drzewo TAG→głosy (`CompositionTreeQueryService` read model + testy); K3; badge + dialog „Scal głosy…"; endpoint POST /parts/merge
- [x] **T12** Selektor weryfikacji już w sort_priority (`findAllOrderBySortPriorityByBandId`) — bez zmian
- [x] **T13** Testy UI Selenium PL: `CompositionDetailPartsUiTest` zaadaptowany (K3); `CompositionDetailTreeUiTest` (K1/K3/K6) — 11/11 PASS

## Faza 5 — Bramki i wdrożenie
- [x] **T14** `scripts/agent-verify.sh` zielony (checkstyle/spotbugs/testy) — BUILD SUCCESS.
- [x] **T15** Mutacje: `scripts/mutation-check.sh 'pl.michalbzowski.windband.application.command.composition.*,...query.composition.*'` — 314/563 killed (56%), strength 84%, threshold OK.
- [x] **T16** `scripts/agent-verify.sh` pełna + stamp; commit PL (`4ce22281`).
- [x] **T17** PR #409 → CI zielone (Build, PIT, zizmor, SAST, Secrets) → merge `ea635bd8` → Railway SUCCESS (`ed6551cf`).
- [x] **T18** Live-akceptacja: drzewo tag→głosy renderuje się w produkcji; link tagu Puzon = 6 stron (unia p15+p16+p17–19+p20 ✓); Tuba = p41+p42; badge merge + dialog obecne; głosy z 📤.
- [~] **T19** `openspec archive` wykonane; QA artefakty (#407 „C5 QA Accept-407") zostawione do decyzji użytkownika (dane produkcyjne).
