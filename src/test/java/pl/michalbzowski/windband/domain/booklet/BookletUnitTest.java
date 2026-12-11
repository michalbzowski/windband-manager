package pl.michalbzowski.windband.domain.booklet;

import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.Instrument.SubtagValidationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2026-12-ksiazeczki — aggregate invariants of {@link Booklet} (T4) and the sub-tag rules on
 * {@link Instrument} (T1): ordered lists with deterministic positions, duplicates rejected with a
 * readable Polish message, depth ≤ 1, self-parent refused, "utwór/tag does not belong" guards.
 */
class BookletUnitTest {

    private static Band band() {
        return Band.create("Orkiestra D", "ork-d-ut");
    }

    private static Composition composition(String title) {
        return Composition.create(title, "", null, null, band());
    }

    @Test
    void createRejectsBlankName() {
        assertThatThrownBy(() -> Booklet.create("  ", 210, 297, band()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nazwa");
    }

    @Test
    void createTrimsTheName() {
        Booklet booklet = Booklet.create("  Koncert zimowy  ", 210, 297, band());
        assertThat(booklet.getName()).isEqualTo("Koncert zimowy");
    }

    @Test
    void createRejectsFormatsOutsideA4() {
        assertThatThrownBy(() -> Booklet.create("Za mała", 5, 8, band()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Booklet.create("Za duża", 210, 400, band()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A4");
    }

    @Test
    void renameKeepsTrimmedNameAndRejectsBlank() {
        Booklet booklet = Booklet.create("Start", 210, 297, band());
        booklet.updatePresentation("  Nowa nazwa ", null, null);
        assertThat(booklet.getName()).isEqualTo("Nowa nazwa");
        assertThatThrownBy(() -> booklet.updatePresentation("   ", null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nazwa");
    }

    @Test
    void addingTheSameCompositionTwiceIsRejectedReadably() {
        Booklet booklet = Booklet.create("K", 210, 297, band());
        Composition song = composition("Oda do radości");
        booklet.addComposition(song);
        assertThat(booklet.compositionsInPrintOrder()).hasSize(1);

        assertThatThrownBy(() -> booklet.addComposition(song))
                .isInstanceOf(Booklet.BookingConflictException.class)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Oda do radości")
                .hasMessageContaining("już na liście");
    }

    @Test
    void addingTheSameTagTwiceIsRejectedReadably() {
        Booklet booklet = Booklet.create("K", 210, 297, band());
        Instrument clarinet = Instrument.create("Klarnet", band());
        booklet.addInstrument(clarinet);

        assertThatThrownBy(() -> booklet.addInstrument(clarinet))
                .isInstanceOf(Booklet.BookingConflictException.class)
                .hasMessageContaining("Klarnet")
                .hasMessageContaining("już na liście");
    }

    @Test
    void moveCompositionRenumbersPositionsAndKeepsSetOfRows() {
        Booklet booklet = Booklet.create("K", 210, 297, band());
        Composition first = composition("Utwór A");
        Composition second = composition("Utwór B");
        Composition third = composition("Utwór C");
        booklet.addComposition(first);
        booklet.addComposition(second);
        booklet.addComposition(third);

        booklet.moveComposition(first, 2);    // to the end

        assertThat(booklet.compositionsInPrintOrder())
                .extracting(p -> p.getComposition().getTitle())
                .containsExactly("Utwór B", "Utwór C", "Utwór A");
        assertThat(booklet.compositionsInPrintOrder())
                .extracting(BookletPart::getPosition)
                .containsExactly(0, 1, 2);
    }

    @Test
    void removingACompositionClosesThePositionGap() {
        Booklet booklet = Booklet.create("K", 210, 297, band());
        Composition first = composition("Utwór A");
        Composition second = composition("Utwór B");
        Composition third = composition("Utwór C");
        booklet.addComposition(first);
        booklet.addComposition(second);
        booklet.addComposition(third);

        booklet.removeComposition(second);

        assertThat(booklet.compositionsInPrintOrder())
                .extracting(p -> p.getComposition().getTitle())
                .containsExactly("Utwór A", "Utwór C");
        assertThat(booklet.compositionsInPrintOrder())
                .extracting(BookletPart::getPosition)
                .containsExactly(0, 1);
    }

    @Test
    void movingToAnOutOfRangeIndexFailsReadably() {
        Booklet booklet = Booklet.create("K", 210, 297, band());
        Composition first = composition("Utwór A");
        Composition second = composition("Utwór B");
        booklet.addComposition(first);
        booklet.addComposition(second);

        assertThatThrownBy(() -> booklet.moveComposition(first, 99))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Pozycja poza zakresem");
    }

    @Test
    void movingToTheVeryEndKeepsItLast() {
        Booklet booklet = Booklet.create("K", 210, 297, band());
        Composition first = composition("Utwór A");
        Composition second = composition("Utwór B");
        booklet.addComposition(first);
        booklet.addComposition(second);

        booklet.moveComposition(first, 1);   // index of the (pre-removal) last slot

        assertThat(booklet.compositionsInPrintOrder())
                .extracting(p -> p.getComposition().getTitle())
                .containsExactly("Utwór B", "Utwór A");
    }

    // ── Instrument sub-tag rules (T1) ────────────────────────────────────────────────────

    @Test
    void subtagHierarchyIsAllowedToDepthOneOnly() {
        Band band = band();
        Instrument root = Instrument.create("Klarnet", band);
        Instrument clarinet1 = Instrument.create("Klarnet 1", band);
        Instrument clarinet2 = Instrument.create("Klarnet 2", band);

        clarinet1.setParentTag(root);
        assertThat(clarinet1.isSubtag()).isTrue();
        assertThat(clarinet1.getParentTag()).isSameAs(root);

        // depth two is refused — a sub-tag cannot group other sub-tags
        assertThatThrownBy(() -> clarinet2.setParentTag(clarinet1))
                .isInstanceOf(SubtagValidationException.class)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Klarnet 1")
                .hasMessageContaining("pod-tagi nie grupują");

        clarinet1.clearParentTag();
        assertThat(clarinet1.isSubtag()).isFalse();
        assertThat(clarinet1.getParentTag()).isNull();
    }

    @Test
    void aTagCannotBeItsOwnParent() {
        Instrument solo = Instrument.create("Sobolus", band());
        assertThatThrownBy(() -> solo.setParentTag(solo))
                .isInstanceOf(SubtagValidationException.class)
                .hasMessageContaining("rodzicem samego siebie");
    }

    @Test
    void aSubtagCannotBeUnlinkedFromItsParentByReassignmentParadox() {
        // Sanity: re-parenting to ANOTHER root is allowed — the guard only limits depth and identity.
        Band band = band();
        Instrument familyA = Instrument.create("Klarnet", band);
        Instrument familyB = Instrument.create("Baset", band);
        Instrument clarinet1 = Instrument.create("Klarnet 1", band);

        clarinet1.setParentTag(familyA);
        clarinet1.setParentTag(familyB);   // root → root: depth still one, allowed

        assertThat(clarinet1.getParentTag()).isSameAs(familyB);
    }
}
