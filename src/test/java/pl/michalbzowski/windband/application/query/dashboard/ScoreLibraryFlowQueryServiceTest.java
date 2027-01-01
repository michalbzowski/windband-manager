package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.application.query.team.TeamQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.PartSource;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysis;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysisRepository;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-band (T4) — contract of the "Biblioteka nut — przepływ"
 * dashboard aggregation: pipeline position per composition (parts, latest
 * analysis, booklet), bottleneck counters and analysis age.
 */
class ScoreLibraryFlowQueryServiceTest {

    private static final Long TEAM_ID = 1L;

    private TeamQueryService teamQueryService;
    private CompositionRepository compositionRepository;
    private CompositionInstrumentRepository compositionInstrumentRepository;
    private ScoreAnalysisRepository scoreAnalysisRepository;
    private BookletRepository bookletRepository;
    private ScoreLibraryFlowQueryService service;
    private Band band;
    private long nextId;

    @BeforeEach
    void setUp() {
        teamQueryService = mock(TeamQueryService.class);
        compositionRepository = mock(CompositionRepository.class);
        compositionInstrumentRepository = mock(CompositionInstrumentRepository.class);
        scoreAnalysisRepository = mock(ScoreAnalysisRepository.class);
        bookletRepository = mock(BookletRepository.class);
        service = new ScoreLibraryFlowQueryService(teamQueryService, compositionRepository,
                compositionInstrumentRepository, scoreAnalysisRepository, bookletRepository);
        band = newBand();
        nextId = 1000L;
        when(teamQueryService.getTeamById(TEAM_ID)).thenReturn(band);
    }

    @Test
    void buildNutyReturnsEmptyViewWhenNoTeam() {
        assertThat(service.buildNuty(null).rows()).isEmpty();
        when(teamQueryService.getTeamById(TEAM_ID)).thenReturn(null);
        assertThat(service.buildNuty(TEAM_ID).rows()).isEmpty();
    }

    @Test
    void buildNutyTracksPipelineAndBottlenecks() {
        Composition complete = composition("Ala ma kota");
        Composition withoutParts = composition("Bezczynowy");
        Composition partsNoBooklet = composition("Czas na zmiany");
        when(compositionRepository.findAllByBand(band))
                .thenReturn(List.of(complete, withoutParts, partsNoBooklet));

        // complete: 2 parts, succeeded analysis, in booklet
        CompositionInstrument part1 = part(complete, "Trąbka");
        CompositionInstrument part2 = part(complete, "Flet");
        CompositionInstrument orphanPart = part(partsNoBooklet, "Perełki");
        when(compositionInstrumentRepository.findAllByBand(band))
                .thenReturn(List.of(part1, part2, orphanPart));
        ScoreAnalysis succeeded = ScoreAnalysis.pending(complete, 7L)
                .markRunning("runner-1")
                .succeed(null, null, null, null);
        when(scoreAnalysisRepository.findAllByCompositionIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of(succeeded));
        Booklet booklet = Booklet.create("Booklet A", 210, 297, band);
        booklet.addComposition(complete);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(TEAM_ID))
                .thenReturn(List.of(booklet));

        ScoreLibraryFlowQueryService.NutyView view = service.buildNuty(TEAM_ID);

        assertThat(view.totalCompositions()).isEqualTo(3);
        assertThat(view.withoutParts()).isEqualTo(1);
        assertThat(view.missingBooklet()).isEqualTo(1);
        assertThat(view.failedAnalyses()).isZero();

        // rows sorted by title asc: Ala < Bezczynowy < Czas
        assertThat(view.rows()).extracting(ScoreLibraryFlowQueryService.CompositionFlowRow::title)
                .containsExactly("Ala ma kota", "Bezczynowy", "Czas na zmiany");

        ScoreLibraryFlowQueryService.CompositionFlowRow completeRow = view.rows().get(0);
        assertThat(completeRow.partsCount()).isEqualTo(2);
        assertThat(completeRow.analysisPhase()).isEqualTo("Udana");
        assertThat(completeRow.inBooklet()).isTrue();
        assertThat(completeRow.bottleneck()).isFalse();

        ScoreLibraryFlowQueryService.CompositionFlowRow bezRow = view.rows().get(1);
        assertThat(bezRow.partsCount()).isZero();
        assertThat(bezRow.analysisPhase()).isNull();
        assertThat(bezRow.bottleneck()).isTrue();

        ScoreLibraryFlowQueryService.CompositionFlowRow czasRow = view.rows().get(2);
        assertThat(czasRow.partsCount()).isEqualTo(1);
        assertThat(czasRow.inBooklet()).isFalse();
        assertThat(czasRow.bottleneck()).isTrue();
        // composition without any analysis exposes null phase/age, not zeros
        assertThat(czasRow.analysisPhase()).isNull();
        assertThat(czasRow.analysisAgeDays()).isNull();
    }

    @Test
    void buildNutyCountsFailedAnalysesAndAge() {
        Composition composition = composition("Utwór");
        when(compositionRepository.findAllByBand(band)).thenReturn(List.of(composition));
        when(compositionInstrumentRepository.findAllByBand(band)).thenReturn(List.of());
        ScoreAnalysis failed = ScoreAnalysis.pending(composition, 7L)
                .markRunning("runner-1")
                .fail("boom");
        when(scoreAnalysisRepository.findAllByCompositionIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of(failed));
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(TEAM_ID))
                .thenReturn(List.of());

        ScoreLibraryFlowQueryService.NutyView view = service.buildNuty(TEAM_ID);

        assertThat(view.failedAnalyses()).isEqualTo(1);
        assertThat(view.rows()).hasSize(1);
        assertThat(view.rows().get(0).analysisPhase()).isEqualTo("Nieudana");
        // pending analysis carries startedAt=now -> age 0 days, never null
        assertThat(view.rows().get(0).analysisAgeDays()).isNotNull();
        assertThat(view.oldestAnalysisDays()).isZero();
    }

    @Test
    void buildNutyKeepsOnlyLatestAnalysisPerComposition() {
        Composition composition = composition("Utwór");
        when(compositionRepository.findAllByBand(band)).thenReturn(List.of(composition));
        when(compositionInstrumentRepository.findAllByBand(band)).thenReturn(List.of());
        ScoreAnalysis old = ScoreAnalysis.pending(composition, 7L);
        ScoreAnalysis latest = ScoreAnalysis.pending(composition, 8L)
                .markRunning("runner-1")
                .fail("boom");
        // repository orders by id asc — the last write per composition wins
        when(scoreAnalysisRepository.findAllByCompositionIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of(old, latest));
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(TEAM_ID))
                .thenReturn(List.of());

        ScoreLibraryFlowQueryService.NutyView view = service.buildNuty(TEAM_ID);

        assertThat(view.rows().get(0).analysisPhase()).isEqualTo("Nieudana");
        assertThat(view.failedAnalyses()).isEqualTo(1);
    }

    @Test
    void buildNutyIgnoresBookletPartsOfOtherCompositions() {
        Composition tracked = composition("Śledzony");
        Composition other = composition("Inny");
        when(compositionRepository.findAllByBand(band)).thenReturn(List.of(tracked, other));
        when(compositionInstrumentRepository.findAllByBand(band)).thenReturn(List.of());
        when(scoreAnalysisRepository.findAllByCompositionIdInOrderByIdAsc(anyCollection()))
                .thenReturn(List.of());
        Booklet booklet = Booklet.create("Booklet B", 210, 297, band);
        booklet.addComposition(other);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(TEAM_ID))
                .thenReturn(List.of(booklet));

        ScoreLibraryFlowQueryService.NutyView view = service.buildNuty(TEAM_ID);

        // tracked has no parts -> bottleneck regardless of the booklet
        assertThat(view.rows()).extracting(ScoreLibraryFlowQueryService.CompositionFlowRow::title)
                .containsExactly("Inny", "Śledzony");
        assertThat(view.rows().get(0).inBooklet()).isTrue();
        assertThat(view.rows().get(1).inBooklet()).isFalse();
        assertThat(view.withoutParts()).isEqualTo(2);
    }

    // === helpers ===

    private Composition composition(String title) {
        Composition composition = Composition.create(title, null, null, null, band);
        assignId(composition, "id", ++nextId);
        return composition;
    }

    private CompositionInstrument part(Composition composition, String instrumentName) {
        // the domain requires composition and instrument to share a band
        Instrument instrument = Instrument.create(instrumentName, band);
        return CompositionInstrument.forComposition(composition, instrument,
                "Part", 1, 1, null, PartSource.MANUAL, 1.0);
    }

    private Band newBand() {
        Band band = Band.create("Test band", "test-" + (++nextId));
        assignId(band, "id", nextId);
        return band;
    }

    /**
     * Unsaved entities carry id == null; assign deterministic ids the way
     * persistence would (same pattern as AdminInsightsQueryServiceTest).
     */
    private static void assignId(Object entity, String fieldName, Long id) {
        try {
            java.lang.reflect.Field field = entity.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}