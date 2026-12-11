package pl.michalbzowski.windband.application.command.booklet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.BaseIntegrationTest;
import pl.michalbzowski.windband.application.command.composition.CompositionCommandService;
import pl.michalbzowski.windband.application.command.composition.CreateCompositionCommand;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService.MatrixCell;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService.State;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.PartSource;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2026-12-ksiazeczki (T4–T7) — the booklet write path end-to-end on PostgreSQL: CRUD with band
 * isolation and the Issue #269 duplicate-name discipline, ordered utwór/tag lists, and the manual
 * voice decisions (V55) surfacing through the verification matrix in all five states.
 *
 * <p>Names carry a run-unique suffix so parallel CI executions never collide; the matcher is
 * verified by writing the PART role with different case / double spaces than the canonical tag
 * name — normalization must still bind them.
 */
@Transactional
class BookletCommandServiceTest extends BaseIntegrationTest {

    @Autowired
    private BookletCommandService booklets;

    @Autowired
    private CompositionCommandService compositions;

    @Autowired
    private InstrumentCommandService tags;

    @Autowired
    private BookletResolutionQueryService matrixService;

    @Autowired
    private BookletRepository bookletsRepo;

    @Autowired
    private CompositionInstrumentRepository partsRepo;

    @Autowired
    private BandRepository bands;

    private Long bandAId;
    private Long bandBId;
    private long run;

    @BeforeEach
    void setUp() {
        bandAId = 1L;    // V0 seed band
        bandBId = bands.save(Band.create("Zespół B " + System.nanoTime(), "zespob-" + System.nanoTime())).getId();
        run = System.nanoTime();
    }

    // ── creation + naming guard (Issue #269 discipline) ──────────────────────────────────

    @Test
    void createThenFetchRoundtripsNameAndFormat() {
        Booklet created = booklets.createBooklet("Koncert zimowy " + run, 210, 297, bandAId);

        Booklet fetched = bookletsRepo.findByIdAndBandId(created.getId(), bandAId).orElseThrow();
        assertThat(fetched.getName()).isEqualTo("Koncert zimowy " + run);
        assertThat(fetched.getWidthMm()).isEqualTo(210);
        assertThat(fetched.getHeightMm()).isEqualTo(297);
    }

    @Test
    void renameIntoAnotherBookletsNameIsAReadableConflict() {
        Booklet first = booklets.createBooklet("Pierwsza " + run, 210, 297, bandAId);
        String nameB = "Druga " + run;
        booklets.createBooklet(nameB, 210, 297, bandAId);

        assertThatThrownBy(() -> booklets.updateBooklet(first.getId(), nameB, null, null, bandAId))
                .isInstanceOf(BookletCommandService.DuplicateBookletNameException.class)
                .hasMessageContaining("Książeczka o nazwie")
                .hasMessageContaining(nameB);

        // case/diacritic-insensitive: uppercase variant of the same name collides too
        assertThatThrownBy(() -> booklets.updateBooklet(first.getId(), nameB.toUpperCase(), null, null, bandAId))
                .isInstanceOf(BookletCommandService.DuplicateBookletNameException.class)
                .hasMessageContaining("Książeczka o nazwie");
    }

    @Test
    void sameNameInAnotherBandStaysAllowed() {
        String name = "Wspólna " + run;
        booklets.createBooklet(name, 210, 297, bandAId);

        Booklet inB = booklets.createBooklet(name.toUpperCase(), 150, 210, bandBId);
        assertThat(inB.getId()).isNotNull();
    }

    @Test
    void aBookletOfBandBIsInvisibleFromBandA() {
        Booklet foreign = booklets.createBooklet("Obca " + run, 150, 210, bandBId);

        assertThatThrownBy(() -> booklets.updateBooklet(foreign.getId(), null, 210, 297, bandAId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nie znaleziono książeczki");
        assertThatThrownBy(() -> booklets.deleteBooklet(foreign.getId(), bandAId))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ── ordered lists (utwory / tagi) ─────────────────────────────────────────────────────

    @Test
    void compositionsMoveAndRemoveInPrintOrder() {
        Long bookletId = newBookletId();
        Long songA = seedCompositionId(bandAId, "Utwór A " + run);
        Long songB = seedCompositionId(bandAId, "Utwór B " + run);

        booklets.addCompositionToBooklet(bookletId, songA, bandAId);
        booklets.addCompositionToBooklet(bookletId, songB, bandAId);
        booklets.moveCompositionInBooklet(bookletId, songA, 1, bandAId);

        Booklet after = bookletsRepo.findByIdAndBandId(bookletId, bandAId).orElseThrow();
        assertThat(after.compositionsInPrintOrder())
                .extracting(p -> p.getComposition().getTitle())
                .containsExactly("Utwór B " + run, "Utwór A " + run);

        booklets.removeCompositionFromBooklet(bookletId, songB, bandAId);
        after = bookletsRepo.findByIdAndBandId(bookletId, bandAId).orElseThrow();
        assertThat(after.compositionsInPrintOrder()).hasSize(1)
                .first().satisfies(p -> assertThat(p.getComposition().getTitle()).isEqualTo("Utwór A " + run));
    }

    @Test
    void addingTheSameCompositionTwiceFailsReadably() {
        Long bookletId = newBookletId();
        Long song = seedCompositionId(bandAId, "Jedyny " + run);
        booklets.addCompositionToBooklet(bookletId, song, bandAId);

        assertThatThrownBy(() -> booklets.addCompositionToBooklet(bookletId, song, bandAId))
                .isInstanceOf(Booklet.BookingConflictException.class)
                .hasMessageContaining("Jedyny " + run)
                .hasMessageContaining("już na liście");
    }

    @Test
    void tagsCanMoveAndDeduplicateToo() {
        Long bookletId = newBookletId();
        Long clarinet = seedTagId(bandAId, "Klarnet " + run);
        Long bassoon = seedTagId(bandAId, "Fagot " + run);

        booklets.addInstrumentToBooklet(bookletId, clarinet, bandAId);
        booklets.addInstrumentToBooklet(bookletId, bassoon, bandAId);
        booklets.moveInstrumentInBooklet(bookletId, clarinet, 1, bandAId);

        Booklet after = bookletsRepo.findByIdAndBandId(bookletId, bandAId).orElseThrow();
        assertThat(after.instrumentsInListOrder())
                .extracting(r -> r.getInstrument().getName())
                .containsExactly("Fagot " + run, "Klarnet " + run);

        assertThatThrownBy(() -> booklets.addInstrumentToBooklet(bookletId, clarinet, bandAId))
                .isInstanceOf(Booklet.BookingConflictException.class)
                .hasMessageContaining("Klarnet " + run);
    }

    // ── the five matrix states (T5–T7) ───────────────────────────────────────────────────

    @Test
    void matrixResolvesAllFiveStates() {
        Long bookletId = newBookletId();
        Composition work = seedComposition(bandAId, "Wielogłosowy " + run);

        // Canonical tag names (what the librarian wrote in the booklet's instrument list).
        String nameMatched = "testflet JEDEN " + run;                 // mixed case on purpose
        String nameAmbiguous = "Testrolax " + run;
        String nameMissing = "Testniema " + run;
        String nameOverride = "Testzastep " + run;
        String nameRest = "Testodpoczynek " + run;
        Instrument tagMatched = seedTag(bandAId, nameMatched);
        Instrument tagAmbiguous = seedTag(bandAId, nameAmbiguous);
        Instrument tagMissing = seedTag(bandAId, nameMissing);
        Instrument tagOverride = seedTag(bandAId, nameOverride);
        Instrument tagRest = seedTag(bandAId, nameRest);

        // Voice lines of the work. The matched role differs from its tag by CASE ONLY — after
        // normalization both read "testflet jeden <run>". The two ambiguous roles differ from the
        // tag by case AND a leading double space, so they are one after normalization.
        CompositionInstrument partFlat = partsRepo.save(CompositionInstrument.forComposition(
                work, tagMatched, "TESTFLET jeden " + run, 1, 2, null, PartSource.MANUAL, 1.0));
        partsRepo.save(CompositionInstrument.forComposition(
                work, tagAmbiguous, nameAmbiguous, 3, 4, null, PartSource.MANUAL, 1.0));
        partsRepo.save(CompositionInstrument.forComposition(
                work, tagAmbiguous, "  " + nameAmbiguous.toUpperCase(), 5, 6, null, PartSource.MANUAL, 1.0));

        booklets.addCompositionToBooklet(bookletId, work.getId(), bandAId);
        for (Instrument tag : List.of(tagMatched, tagAmbiguous, tagMissing, tagOverride, tagRest)) {
            booklets.addInstrumentToBooklet(bookletId, tag.getId(), bandAId);
        }

        // Manual decisions (V55): one concrete replacement + one "the player sits out".
        booklets.setOverride(bookletId, work.getId(), tagOverride.getId(), partFlat.getId(), bandAId);
        booklets.setOverride(bookletId, work.getId(), tagRest.getId(), null, bandAId);

        Map<String, MatrixCell> byTag = cellsByInstrumentName(matrixService.matrix(bookletId, bandAId));
        MatrixCell matched = byTag.get(nameMatched);
        MatrixCell ambiguous = byTag.get(nameAmbiguous);
        MatrixCell missing = byTag.get(nameMissing);
        MatrixCell overridden = byTag.get(nameOverride);
        MatrixCell resting = byTag.get(nameRest);

        assertThat(matched).isNotNull();
        assertThat(matched.state()).isEqualTo(State.MATCHED);
        assertThat(matched.resolvedPartId()).isEqualTo(partFlat.getId());
        assertThat(matched.resolvedRole()).isEqualTo("TESTFLET jeden " + run);

        assertThat(ambiguous.state()).isEqualTo(State.AMBIGUOUS);
        assertThat(ambiguous.candidates()).hasSize(2);      // both roles folded into one voice

        assertThat(missing.state()).isEqualTo(State.MISSING);
        assertThat(missing.candidates()).isEmpty();

        assertThat(overridden.state()).isEqualTo(State.OVERRIDDEN_ROLE);
        assertThat(overridden.resolvedPartId()).isEqualTo(partFlat.getId());

        assertThat(resting.state()).isEqualTo(State.REST);
    }

    @Test
    void clearingAnOverrideFallsBackToAutoMatchingAgain() {
        Long bookletId = newBookletId();
        Composition work = seedComposition(bandAId, "Powrót " + run);
        String tag = "Testczysc " + run;
        Instrument tagInst = seedTag(bandAId, tag);
        partsRepo.save(CompositionInstrument.forComposition(
                work, tagInst, tag, 1, 3, null, PartSource.MANUAL, 1.0));

        booklets.addCompositionToBooklet(bookletId, work.getId(), bandAId);
        booklets.addInstrumentToBooklet(bookletId, tagInst.getId(), bandAId);

        booklets.setOverride(bookletId, work.getId(), tagInst.getId(), null, bandAId);   // REST
        MatrixCell resting = cellByName(matrixService.matrix(bookletId, bandAId), tag);
        assertThat(resting.state()).isEqualTo(State.REST);

        booklets.clearOverride(bookletId, work.getId(), tagInst.getId());
        MatrixCell backToAuto = cellByName(matrixService.matrix(bookletId, bandAId), tag);
        assertThat(backToAuto.state()).isEqualTo(State.MATCHED);
    }

    // ── helpers ───────────────────────────────────────────────────────────────────────────

    private Map<String, MatrixCell> cellsByInstrumentName(List<MatrixCell> cells) {
        return cells.stream().collect(Collectors.toMap(MatrixCell::instrumentName, Function.identity()));
    }

    private MatrixCell cellByName(List<MatrixCell> cells, String name) {
        return cellsByInstrumentName(cells).get(name);
    }

    private Instrument seedTag(Long bandId, String name) {
        return tags.createInstrument(name, "", 10, bandId);
    }

    private Long seedTagId(Long bandId, String name) {
        return seedTag(bandId, name).getId();
    }

    private Composition seedComposition(Long bandId, String title) {
        CreateCompositionCommand cmd = new CreateCompositionCommand();
        cmd.setTitle(title);
        return compositions.create(cmd, bandId);
    }

    private Long seedCompositionId(Long bandId, String title) {
        return seedComposition(bandId, title).getId();
    }

    private Long newBookletId() {
        return booklets.createBooklet("Testowa " + run, 210, 297, bandAId).getId();
    }
}
