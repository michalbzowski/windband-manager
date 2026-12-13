# Zadania — nazwa próby / title (#356)

## T0. Repro (RED)
- [ ] RehearsalCreationRegressionTest.createdRehearsalPersistsTitleFromCommand (A1, SQL title=value)
- [ ] RehearsalCreationRegressionTest.blankTitleIsStoredAsNull (A2)
- [ ] RehearsalEditRegressionTest.updateRehearsalReplacesTitleAndEmptyClearsIt (A3)
- [ ] MeetingQueryServiceTest.rehearsalWithTitleShowsItsNameInMeetingRow (nowy; istniejący "Próba" zielony)

## T1. Domena + komenda
- [ ] Rehearsal: pole `title`, getter, updateTitle(String)
- [ ] ScheduleRehearsalCommand: +pole `title`
- [ ] RehearsalCommandService: schedule/update → updateTitle(normalize); empty → null

## T2. Trwałość + widok
- [ ] V10__rehearsals_add_title.sql (kolumna NULLowalna)
- [ ] MeetingQueryService: fallback "Próba" tylko gdy title NULL

## T3. Bramki
- [x] 4 suity GREEN lokalnie (RehearsalTest, Rehearsal*RegressionTest×2, MeetingQueryServiceTest)
- [ ] agent-verify.sh (clean verify + stamp)
- [ ] commit PL `fix(rehearsal): #356 title próby w API i widoku /meetings` → rebase origin/main → R2 jeśli drzewo nowe
- [ ] pre-push-check.sh → push → PR → CI zielone → merge → close #356

## T4. Pokrycie PIT (gate CI: threshold 50, scope = zmienione pakiety)
- [x] RehearsalTest: double-record / double-invite guardy + updateAttendance tylko wskazany wiersz
- [x] RehearsalCommandServiceEdgeCasesTest (nowy): brak bandu/próby/członka/grupy, dynamiczna grupa (tylko pasujący), statyczna (pomijanie już zaproszonych), ad-hoc
- [x] MeetingQueryServiceTest: % frekwencji (2/4=50%, 0%), fallback subtitle + badge FREE/PAID_SPLIT, etykiety dziś/jutro/granica 7dni/ISO, past-events
- [ ] PIT 3 pakiety lok. = score ≥ 50% (faktycznie: 96%)
