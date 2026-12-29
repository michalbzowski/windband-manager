package pl.michalbzowski.windband.application.command.scoreanalysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.InstrumentRoleMap;
import pl.michalbzowski.windband.domain.composition.InstrumentRoleMapRepository;
import pl.michalbzowski.windband.domain.composition.PartSource;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysis;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysisRepository;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;
import pl.michalbzowski.windband.domain.member.MemberRepository;
import pl.michalbzowski.windband.application.query.scoreanalysis.RoleInstrumentResolver;

/**
 * Faza D / US-4.5 — acceptance of AI proposal rows: verified parts, AI vs HYBRID sourcing,
 * range fidelity, no overwrite of existing roles, band isolation.
 */
class AcceptAiProposalsCommandServiceTest {

    private static final Long BAND_ID = 1L;
    private static final Long COMPOSITION_ID = 5L;
    private static final Long ANALYSIS_ID = 9L;
    private static final Long SCORE_FILE_ID = 77L;
    private static final String VERIFIER = "42";

    @TempDir
    Path workDir;

    private final Band band = mock(Band.class);
    private final Composition composition = mock(Composition.class);
    private final ScoreFile scoreFile = mock(ScoreFile.class);
    private final CompositionRepository compositionRepository = mock(CompositionRepository.class);
    private final ScoreAnalysisRepository analysisRepository = mock(ScoreAnalysisRepository.class);
    private final ScoreFileRepository scoreFileRepository = mock(ScoreFileRepository.class);
    private final InstrumentRepository instrumentRepository = mock(InstrumentRepository.class);
    private final CompositionInstrumentRepository partRepository = mock(CompositionInstrumentRepository.class);
    private final ExcludePagesCommandService exclusionService = mock(ExcludePagesCommandService.class);
    private final InstrumentRepository bandInstruments = mock(InstrumentRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final InstrumentRoleMapRepository roleMapRepository = mock(InstrumentRoleMapRepository.class);

    private AcceptAiProposalsCommandService service;

    private final Instrument flet = mock(Instrument.class);
    private final Instrument trabka = mock(Instrument.class);
    private final Instrument kornet = mock(Instrument.class);

    @BeforeEach
    void setUp() throws Exception {
        when(band.getId()).thenReturn(BAND_ID);
        when(composition.getId()).thenReturn(COMPOSITION_ID);
        when(composition.getBand()).thenReturn(band);
        when(compositionRepository.findByIdAndBandId(COMPOSITION_ID, BAND_ID))
                .thenReturn(Optional.of(composition));

        when(trabka.getId()).thenReturn(13L);
        when(trabka.getName()).thenReturn("Trąbka");
        when(kornet.getId()).thenReturn(14L);
        when(kornet.getName()).thenReturn("Kornet");
        when(kornet.getAliasOf()).thenReturn(trabka);
        when(flet.getId()).thenReturn(12L);
        when(flet.getName()).thenReturn("Flet");
        for (Instrument i : List.of(flet, trabka, kornet)) {
            when(i.getBand()).thenReturn(band);
        }
        when(bandInstruments.findAllOrderBySortPriorityByBandId(BAND_ID))
                .thenReturn(List.of(flet, trabka, kornet));
        InstrumentRoleMap row = mock(InstrumentRoleMap.class);
        when(row.getSourceTag()).thenReturn("Trąbka");
        when(row.getTargetRolePattern()).thenReturn("Trąbka II");
        when(roleMapRepository.findAllByBandId(BAND_ID)).thenReturn(List.of(row));
        when(memberRepository.findAllActiveByBandId(BAND_ID)).thenReturn(List.of());

        RoleInstrumentResolver resolver = new RoleInstrumentResolver(
                bandInstruments, memberRepository, roleMapRepository);

        when(scoreFile.getComposition()).thenReturn(composition);
        when(scoreFile.getPageCount()).thenReturn(10);
        when(scoreFileRepository.findById(SCORE_FILE_ID)).thenReturn(Optional.of(scoreFile));

        Files.writeString(workDir.resolve("arrangement.json"), """
                [
                  {"role":"Flet I","pageFrom":1,"pageTo":1,"confidence":0.8},
                  {"role":"Trąbka II","pageFrom":3,"pageTo":3,"confidence":0.7}
                ]""");
        ScoreAnalysis analysis = ScoreAnalysis.pending(composition, SCORE_FILE_ID)
                .markRunning("job-1")
                .succeed(
                        workDir.resolve("arrangement.json").toString(),
                        "m", "m2", "v");
        when(analysisRepository.findById(ANALYSIS_ID)).thenReturn(Optional.of(analysis));

        when(partRepository.findAllByComposition(composition)).thenReturn(List.of());
        when(partRepository.save(any(CompositionInstrument.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        service = new AcceptAiProposalsCommandService(
                compositionRepository, analysisRepository, scoreFileRepository,
                instrumentRepository, partRepository, resolver, exclusionService);
    }

    private static AcceptAiProposalsCommandService.AcceptedRow row(
            String role, int from, int to, Long instrumentId, Double confidence) {
        return new AcceptAiProposalsCommandService.AcceptedRow(role, from, to, instrumentId, confidence);
    }

    @Test
    @DisplayName("zaakceptowany wiersz → zweryfikowana partia AI powiązana z plikiem analizy")
    void acceptedRowCreatesVerifiedAiPart() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        AcceptAiProposalsCommandService.AcceptResult result = service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, 0.7)), VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.skipped()).isEmpty();

        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        CompositionInstrument part = captor.getValue();
        assertThat(part.getSource()).isEqualTo(PartSource.AI);
        assertThat(part.getInstrumentRole()).isEqualTo("Trąbka II");
        assertThat(part.getInstrument()).isEqualTo(trabka);
        assertThat(part.getScoreFile()).isEqualTo(scoreFile);
        assertThat(part.getConfidenceScore()).isEqualTo(0.7d);
        assertThat(part.getVerifiedBy()).isEqualTo(VERIFIER); // US-4.5: akceptacja = weryfikacja
        assertThat(part.getVerifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("zmiana instrumentu względem propozycji AI → partia HYBRID")
    void changedInstrumentCreatesHybridPart() {
        when(instrumentRepository.findByIdAndBandId(14L, BAND_ID)).thenReturn(Optional.of(kornet));

        service.accept(COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 14L, 0.7)), VERIFIER);

        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        assertThat(captor.getValue().getSource()).isEqualTo(PartSource.HYBRID);
    }

    @Test
    @DisplayName("rola spoza propozycji analizy → IAE (400)")
    void unknownRoleRejected() {
        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Klarnet B", 2, 4, 12L, 0.5)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nie występuje");
    }

    @Test
    @DisplayName("złamany zakres stron względem propozycji → IAE (400)")
    void mismatchedRangeRejected() {
        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 1, 1, 13L, 0.7)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stron");
    }

    @Test
    @DisplayName("ta sama rola I ten sam zakres stron już w utworze → pominięcie, NIGDY nadpisanie")
    void existingRoleSkippedNotOverwritten() {
        CompositionInstrument taken = mock(CompositionInstrument.class);
        when(taken.getInstrumentRole()).thenReturn("trąbka ii"); // celowo inny zapis
        when(taken.getPageFrom()).thenReturn(3);
        when(taken.getPageTo()).thenReturn(3);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(taken));

        AcceptAiProposalsCommandService.AcceptResult result = service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, 0.7)), VERIFIER);

        assertThat(result.created()).isZero();
        assertThat(result.skipped()).hasSize(1);
        assertThat(result.skipped().get(0).role()).isEqualTo("Trąbka II");
        verify(partRepository, never()).save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("instrument spoza zespołu → IAE (400)")
    void foreignInstrumentRejected() {
        when(instrumentRepository.findByIdAndBandId(99L, BAND_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 99L, 0.7)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nie należy do zespołu");
    }

    @Test
    @DisplayName("analiza nieukończona → ISE (409)")
    void unfinishedAnalysisRejected() {
        when(analysisRepository.findById(ANALYSIS_ID)).thenReturn(
                Optional.of(ScoreAnalysis.pending(composition, SCORE_FILE_ID)));

        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, 0.7)), VERIFIER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ukończona");
    }

    @Test
    @DisplayName("braki: puste wiersze / bezweryfikatora / null id → IAE")
    void guards() {
        assertThatThrownBy(() -> service.accept(COMPOSITION_ID, BAND_ID, ANALYSIS_ID, List.of(), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pusta");
        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, null)), "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tożsamości");
        assertThatThrownBy(() -> service.accept(null, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, null)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Rola powtórzona z różnymi zakresami stron (przypadek prod „Amerland”) → oba bloki akceptowane, zero 400")
    void repeatedRoleDifferentPageRangesBothAccepted() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"), """
                [
                  {"role":"Puzon I B♭","pageFrom":3,"pageTo":3,"confidence":0.8},
                  {"role":"Puzon I B♭","pageFrom":7,"pageTo":7,"confidence":0.7}
                ]""");
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        AcceptAiProposalsCommandService.AcceptResult result = service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Puzon I B♭", 3, 3, 13L, 0.8), row("Puzon I B♭", 7, 7, 13L, 0.7)),
                VERIFIER);

        assertThat(result.created()).isEqualTo(2); // przed naprawą: 400 „Zakres stron ... nie zgadza się"
        assertThat(result.skipped()).isEmpty();
    }

    @Test
    @DisplayName("rola z innego zakresu niż w utworze ale w propozycjach → IAE (400) ze wskazówką")
    void repeatedRoleWrongRangeRejectedWithHint() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"), """
                [
                  {"role":"Puzon I B♭","pageFrom":3,"pageTo":3,"confidence":0.8},
                  {"role":"Puzon I B♭","pageFrom":7,"pageTo":7,"confidence":0.7}
                ]""");

        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Puzon I B♭", 46, 46, 13L, 0.8)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nie dla stron");
    }

    @Test
    @DisplayName("propozycja z teamTagiem: wybór zgodny z tagiem → partia AI, nazwa głosu zachowana")
    void teamTagMapsAiSource() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"),
                "[{\"role\":\"Klarnet Basowy\",\"pageFrom\":6,\"pageTo\":6,"
                        + "\"confidence\":0.85,\"teamTag\":\"Trąbka\"}]");
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        service.accept(COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Klarnet Basowy", 6, 6, 13L, 0.85)), VERIFIER);

        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        // głos "Klarnet Basowy" sam w sobie nie jest instrumentem zespołu — AI przyznaje tag
        assertThat(captor.getValue().getSource()).isEqualTo(PartSource.AI);
        assertThat(captor.getValue().getInstrumentRole()).isEqualTo("Klarnet Basowy");
    }

    // ─────────────────────────── acceptCorrected (flaga M1) ───────────────────────────

    private static AcceptAiProposalsCommandService.AcceptedRowCorrected cRow(String role,
            int aiFrom, int aiTo, int from, int to, Long instrumentId) {
        return new AcceptAiProposalsCommandService.AcceptedRowCorrected(role, aiFrom, aiTo, from, to, instrumentId);
    }

    @Test
    @DisplayName("korekta zakresu → partia HYBRID z ostatecznymi stronami; pewność z artefaktu")
    void correctedRangeCreatesHybridPartWithArtifactConfidence() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 4, 6, 13L)), VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.correctedRows()).isEqualTo(1);
        assertThat(result.verbatimRows()).isZero();

        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        CompositionInstrument part = captor.getValue();
        assertThat(part.getSource()).isEqualTo(PartSource.HYBRID);
        assertThat(part.getPageFrom()).isEqualTo(4);
        assertThat(part.getPageTo()).isEqualTo(6);
        assertThat(part.getConfidenceScore()).isEqualTo(0.7d); // z arrangement.json, nie z payloadu
        assertThat(part.getVerifiedBy()).isEqualTo(VERIFIER);
    }

    @Test
    @DisplayName("zakres bez zmian + instrument zgodny z mapowaniem → partia AI")
    void unchangedRangeWithResolverInstrumentStaysAi() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 3, 3, 13L)), VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.verbatimRows()).isEqualTo(1);
        assertThat(result.allVerbatim()).isTrue();

        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        assertThat(captor.getValue().getSource()).isEqualTo(PartSource.AI);
    }

    @Test
    @DisplayName("zakres bez zmian, ale inny instrument niż kandydat rozstrzygacza → HYBRID")
    void unchangedRangeWithForeignChoiceIsHybrid() {
        when(instrumentRepository.findByIdAndBandId(14L, BAND_ID)).thenReturn(Optional.of(kornet));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 3, 3, 14L)), VERIFIER);

        assertThat(result.correctedRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("po poprawce zakres wykracza poza plik (pageCount znana) → IAE (400)")
    void correctedRangeBeyondFileRejected() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 5, 12, 13L)), // plik ma 10 stron
                VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wykracza poza plik");
    }

    @Test
    @DisplayName("odwrócony zakres (od > do) → IAE (400)")
    void invertedCorrectedRangeRejected() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 6, 4, 13L)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("niedopuszczalny");
    }

    @Test
    @DisplayName("partia już istnieje na ostatecznym zakresie → pominięcie, NIGDY nadpisanie")
    void existingPartAtFinalRangeSkipped() {
        CompositionInstrument taken = mock(CompositionInstrument.class);
        when(taken.getInstrumentRole()).thenReturn("trąbka ii");
        when(taken.getPageFrom()).thenReturn(4);
        when(taken.getPageTo()).thenReturn(6);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(taken));
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 4, 6, 13L)), VERIFIER);

        assertThat(result.created()).isZero();
        assertThat(result.skipped()).hasSize(1);
        verify(partRepository, never()).save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("rola spoza propozycji analizy → IAE (400), jak w starym accept")
    void correctedUnknownRoleRejected() {
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Klarnet B", 2, 4, 2, 4, 12L)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nie występuje");
    }

    @Test
    @DisplayName("bez wyboru instrumentu kandydat z mapowania: zakres bez zmian → partia AI na jego instrument")
    void nullInstrumentFallsBackToResolverCandidate() {
        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 3, 3, null)), VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.verbatimRows()).isEqualTo(1);
        assertThat(result.allVerbatim()).isTrue();

        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        assertThat(captor.getValue().getInstrumentRole()).isEqualTo("Trąbka II");
        assertThat(captor.getValue().getInstrument()).isInstanceOf(Instrument.class); // kandydat z mapowania
        assertThat(captor.getValue().getSource()).isEqualTo(PartSource.AI);
    }

    @Test
    @DisplayName("bez wyboru instrumentu i bez kandydata w mapowaniu → IAE (400) z czytelnym komunikatem")
    void nullInstrumentWithoutCandidateRejected() {
        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Flet I", 1, 1, 1, 1, null)), VERIFIER)) // „Flet” nie ma mapowania
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wybierz instrument");
    }

    @Test
    @DisplayName("kolejność wierszy bez zmian a ostateczny zakres w kolizji z drugim głosem → i tak akceptacja decyduje użytkownik")
    void correctedRangeMayOverlapOtherParts() {
        // Scenariusz UX z makiet: user świadomie rozszerza „Trąbka II” 3→5, choć Tuba zaczyna od 5.
        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 3, 5, null)), VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.correctedRows()).isEqualTo(1);
    }

    @Test
    @DisplayName("stary accept nadal odrzuca zakres inny niż propozycja AI (umowa bez zmian)")
    void legacyAcceptStillRejectsAnyRangeChange() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        assertThatThrownBy(() -> service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 4, 6, 13L, 0.7)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stron");
    }

    // ─────────────── walidacja overlapu + karty luk (2026-11-verify-ai-cardflow) ───────────────

    private static CompositionInstrument stored(int from, int to, String role) {
        CompositionInstrument p = mock(CompositionInstrument.class);
        when(p.getPageFrom()).thenReturn(from);
        when(p.getPageTo()).thenReturn(to);
        when(p.getInstrumentRole()).thenReturn(role);
        return p;
    }

    @Test
    @DisplayName("korekta zakresu nachodząca na istniejącą partię → IAE, partia nie powstaje")
    void correctedRangeOverlappingStoredPartIsRejected() {
        CompositionInstrument st = stored(8, 9, "Flet");
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(st));
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Trąbka II", 3, 3, 8, 9, 13L)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nachodzi na")
                .hasMessageContaining("strona może należeć do jednego głosu");
        verify(partRepository, never()).save(any(CompositionInstrument.class));
    }

    // ── korekta WŁASNEJ partii (regresja prod 2026-11-21, „Amerland” 1–14 → 1–13) ──

    private static CompositionInstrument stored(int from, int to, String role, long id) {
        CompositionInstrument p = stored(from, to, role);
        when(p.getId()).thenReturn(id);
        return p;
    }

    @Test
    @DisplayName("korekta zakresu WŁASNEJ partii (prod „Amerland”) → aktualizacja zakresu, NIE 400")
    void correctedRangeOverlappingOwnPartUpdatesIt() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"), """
                [{"role":"Partytura","pageFrom":1,"pageTo":14,"confidence":0.9}]
                """);
        when(scoreFile.getPageCount()).thenReturn(20);
        when(scoreFile.getId()).thenReturn(SCORE_FILE_ID);
        CompositionInstrument st = stored(1, 14, "Partytura", 701L);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(st));
        when(partRepository.findById(701L)).thenReturn(Optional.of(st));
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Partytura", 1, 14, 1, 13, 12L)), VERIFIER);

        // przyjęte (aktualizowane), sklasyfikowane jako korekta; audyt zamrożony na nowo
        assertThat(result.created()).isEqualTo(1);
        assertThat(result.correctedRows()).isEqualTo(1);
        // kontrakt JSON (verify-ai.html): stary zakres nadpisanej partii, aby klient odsłonił lukę
        assertThat(result.superseded())
                .containsExactly(new AcceptAiProposalsCommandService.SupersededPart(1, 14));
        // US-6.5: updateMapping rozwalnia parę audytu → świeży verify użytkownika ją zamarza
        verify(st).updateMapping(eq(flet), eq("Partytura"), eq(1), eq(13), eq(scoreFile));
        verify(st).verify(eq(VERIFIER), any(Instant.class));
        verify(partRepository).save(st); // ta sama partia (id 701) — zero nowych wierszy
        org.mockito.Mockito.verify(partRepository, org.mockito.Mockito.times(1))
                .save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("korekta własnej partii: DWA zakresy tej roli nachodzą na nowy → IAE (jednoznaczność)")
    void correctedRangeWithTwoOwnPartsIsAmbiguous() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"), """
                [{"role":"Partytura","pageFrom":1,"pageTo":14,"confidence":0.9}]
                """);
        when(scoreFile.getPageCount()).thenReturn(20);
        CompositionInstrument a = stored(1, 10, "partytura", 711L);
        CompositionInstrument b = stored(8, 16, "partytura", 712L);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(a, b));
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Partytura", 1, 14, 5, 9, 12L)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("którą chcesz poprawić");
        verify(partRepository, never()).save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("legacy accept: re-akceptacja zakresu AI na własnej partii → aktualizacja, nie 400")
    void legacyAcceptUpdatesOwnPartInsteadOfClashing() {
        CompositionInstrument st = stored(1, 4, "trąbka ii", 731L);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(st));
        when(partRepository.findById(731L)).thenReturn(Optional.of(st));
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        AcceptAiProposalsCommandService.AcceptResult result = service.accept(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, 0.7)), VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.skipped()).isEmpty();
        verify(st).updateMapping(eq(trabka), eq("Trąbka II"), eq(3), eq(3), eq(scoreFile));
        verify(partRepository).save(st);
    }

    @Test
    @DisplayName("partia tej samej roli w INNYM pliku nut nie blokuje akceptacji (własna przestrzeń stron)")
    void storedPartInOtherScoreFileDoesNotBlockCreation() {
        ScoreFile otherFile = mock(ScoreFile.class);
        when(otherFile.getId()).thenReturn(78L);
        CompositionInstrument foreign = stored(1, 4, "flet i", 721L);
        when(foreign.getScoreFile()).thenReturn(otherFile);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(foreign));
        when(scoreFile.getId()).thenReturn(SCORE_FILE_ID);
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Flet I", 1, 1, 1, 4, 12L)), VERIFIER);

        // przed naprawą: pominięcie „partia ... już istnieje” / konflikt 400 z partią innego pliku
        assertThat(result.created()).isEqualTo(1);
        assertThat(result.skipped()).isEmpty();
    }

    @Test
    @DisplayName("dwa zakresy w tej samej kolejce nachodzące na siebie → drugi jest odrzucony")
    void overlapWithinSameBatchIsRejected() {
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));

        assertThatThrownBy(() -> service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(cRow("Flet I", 1, 1, 5, 6, 12L), cRow("Trąbka II", 3, 3, 6, 7, 13L)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nachodzi na");
        verify(partRepository, org.mockito.Mockito.times(1)).save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("legacy accept: zakres nachodzący na istniejącą partię → IAE")
    void legacyAcceptOverlappingStoredPartIsRejected() {
        CompositionInstrument st = stored(1, 3, "Flet II");
        when(partRepository.findAllByComposition(composition))
                .thenReturn(List.of(st));
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        assertThatThrownBy(() -> service.accept(COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Flet I", 1, 1, 12L, 0.8)), VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nachodzi na");
        verify(partRepository, never()).save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("karta luki: oznaczenie tworzy partię HYBRID, rola = nazwa instrumentu, z audytem")
    void gapAssignCreatesHybridPartWithInstrumentNameAsRole() {
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.assignGapPages(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID, 8, 9, 12L, VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.skipped()).isEmpty();
        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        CompositionInstrument part = captor.getValue();
        assertThat(part.getInstrumentRole()).isEqualTo("Flet");
        assertThat(part.getInstrument()).isSameAs(flet);
        assertThat(part.getPageFrom()).isEqualTo(8);
        assertThat(part.getPageTo()).isEqualTo(9);
        assertThat(part.getSource()).isEqualTo(PartSource.HYBRID);
        assertThat(part.getConfidenceScore()).isEqualTo(1.0d);
        assertThat(part.getVerifiedBy()).isEqualTo(VERIFIER);
        assertThat(part.getVerifiedAt()).isNotNull();
    }

    @Test
    @DisplayName("karta luki: dokładny duplikat zakresu → skip bez zapisu")
    void gapAssignDuplicateRangeIsSkipped() {
        CompositionInstrument st = stored(8, 9, "Flet");
        when(partRepository.findAllByComposition(composition))
                .thenReturn(List.of(st));
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.assignGapPages(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID, 8, 9, 12L, VERIFIER);

        assertThat(result.created()).isZero();
        assertThat(result.skipped()).hasSize(1);
        verify(partRepository, never()).save(any(CompositionInstrument.class));
    }

    @Test
    @DisplayName("karta luki: częściowe nachodzenie na istniejącą partię → IAE")
    void gapAssignPartialOverlapIsRejected() {
        CompositionInstrument st = stored(7, 8, "Flet");
        when(partRepository.findAllByComposition(composition))
                .thenReturn(List.of(st));
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        assertThatThrownBy(() -> service.assignGapPages(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID, 8, 9, 12L, VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nachodzi na");
    }

    @Test
    @DisplayName("karta luki: zakres poza plikiem nut → IAE (pageCount = 10)")
    void gapAssignBeyondPageCountIsRejected() {
        assertThatThrownBy(() -> service.assignGapPages(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID, 11, 12, 12L, VERIFIER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("wykracza poza plik");
    }

    @Test
    @DisplayName("karta luki: brak tożsamości weryfikatora → IAE (US-4.5)")
    void gapAssignRequiresVerifier() {
        assertThatThrownBy(() -> service.assignGapPages(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID, 8, 9, 12L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tożsamości użytkownika");
    }

    @Test
    @DisplayName("przyjęcie wiersza unieważnia znaczenie „nie wykorzystam” na zajętych stronach")
    void acceptanceClearsOverlappingExclusionMarks() {
        when(instrumentRepository.findByIdAndBandId(13L, BAND_ID)).thenReturn(Optional.of(trabka));
        when(exclusionService.removeOverlap(composition, scoreFile, 3, 3))
                .thenReturn(List.of(new ExcludedScope(3, 4)));

        service.accept(COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(row("Trąbka II", 3, 3, 13L, 0.7)), VERIFIER);

        verify(exclusionService).removeOverlap(composition, scoreFile, 3, 3);
    }

    @Test
    @DisplayName("karta luki: przyjęcie zakresu czyści nachodzące znaczenia przez ten sam mechanizm")
    void gapAssignmentClearsExclusionMarks() {
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));
        when(exclusionService.removeOverlap(composition, scoreFile, 8, 9))
                .thenReturn(List.of(new ExcludedScope(7, 10)));

        service.assignGapPages(COMPOSITION_ID, BAND_ID, ANALYSIS_ID, 8, 9, 12L, VERIFIER);

        verify(exclusionService).removeOverlap(composition, scoreFile, 8, 9);
    }

    // ───────────── TAG = ZBIÓR GŁOSÓW (różne role na jednym instrumencie to osobne głosy) ─────────────

    @Test
    @DisplayName("druga rola na tym samym instrumencie, nawet ze sąsiednim zakresem (Puzon I + Puzon II) → osobne partie, TAG je tylko grupuje")
    void secondRoleOfSameInstrumentAdjacentRangeStaysSeparateVoices() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"), """
                [
                  {"role":"Puzon I","pageFrom":3,"pageTo":4,"confidence":0.8},
                  {"role":"Puzon II","pageFrom":5,"pageTo":6,"confidence":0.75}
                ]""");
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        CompositionInstrument puzonI = mock(CompositionInstrument.class);
        when(puzonI.getId()).thenReturn(50L);
        when(puzonI.getInstrument()).thenReturn(flet);
        when(puzonI.getInstrumentRole()).thenReturn("Puzon I");
        when(puzonI.getPageFrom()).thenReturn(3);
        when(puzonI.getPageTo()).thenReturn(4);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(puzonI));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(new AcceptAiProposalsCommandService.AcceptedRowCorrected(
                        "Puzon II", 5, 6, 5, 6, 12L)),
                VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        // istniejąca partia „Puzon I” NIE zostaje rozszerzona — unia sąsiadów nie wchodzi w grę
        verify(puzonI, never()).updateMapping(any(Instrument.class), any(), anyInt(), anyInt(), any(ScoreFile.class));
        Mockito.verify(puzonI, never()).verify(eq(VERIFIER), any());
        // nowa partia „Puzon II” powstaje osobno z własnym zakresem — jeden TAG (instrument) = wiele głosów
        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        assertThat(captor.getValue().getInstrumentRole()).isEqualTo("Puzon II");
        assertThat(captor.getValue().getPageFrom()).isEqualTo(5);
        assertThat(captor.getValue().getPageTo()).isEqualTo(6);
    }

    @Test
    @DisplayName("druga rola na tym samym instrumencie daleko od istniejącej partii → partia osobna (bez merge)")
    void secondRoleOfSameInstrumentFarRangeStaysSeparatePart() throws Exception {
        Files.writeString(workDir.resolve("arrangement.json"), """
                [
                  {"role":"Flet I","pageFrom":2,"pageTo":2,"confidence":0.8},
                  {"role":"Flet II","pageFrom":8,"pageTo":8,"confidence":0.75}
                ]""");
        when(instrumentRepository.findByIdAndBandId(12L, BAND_ID)).thenReturn(Optional.of(flet));

        CompositionInstrument fletI = mock(CompositionInstrument.class);
        when(fletI.getId()).thenReturn(51L);
        when(fletI.getInstrument()).thenReturn(flet);
        when(fletI.getInstrumentRole()).thenReturn("Flet I");
        when(fletI.getPageFrom()).thenReturn(2);
        when(fletI.getPageTo()).thenReturn(2);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(fletI));

        AcceptAiProposalsCommandService.AcceptCorrectedResult result = service.acceptCorrected(
                COMPOSITION_ID, BAND_ID, ANALYSIS_ID,
                List.of(new AcceptAiProposalsCommandService.AcceptedRowCorrected(
                        "Flet II", 8, 8, 8, 8, 12L)),
                VERIFIER);

        assertThat(result.created()).isEqualTo(1);
        verify(fletI, never()).updateMapping(any(Instrument.class), any(), anyInt(), anyInt(), any(ScoreFile.class));
        // nowa partia „Flet II” powstaje osobno, bo zakresy nie są sąsiednie
        ArgumentCaptor<CompositionInstrument> captor = ArgumentCaptor.forClass(CompositionInstrument.class);
        verify(partRepository).save(captor.capture());
        assertThat(captor.getValue().getInstrumentRole()).isEqualTo("Flet II");
        assertThat(captor.getValue().getPageFrom()).isEqualTo(8);
    }

}
