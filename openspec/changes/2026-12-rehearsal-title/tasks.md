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
- [ ] 4 suity GREEN lokalnie (RehearsalTest, Rehearsal*RegressionTest×2, MeetingQueryServiceTest)
- [ ] agent-verify.sh (clean verify + stamp)
- [ ] commit PL `fix(rehearsal): #356 title próby w API i widoku /meetings` → rebase origin/main → R2 jeśli drzewo nowe
- [ ] pre-push-check.sh → push → PR → CI zielone → merge → close #356
