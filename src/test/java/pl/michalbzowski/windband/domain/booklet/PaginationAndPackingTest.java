package pl.michalbzowski.windband.domain.booklet;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2026-12-ksiazeczki (T8, pure domain) — the two deterministic algorithms of the print path:
 *
 * <ul>
 *   <li>{@link BookletPager}: every composition starts on a RECTO page (odd 1-based slot); when
 *       the next start would fall onto a verso slot, one BLANK card is inserted ("pozwalam pominąć
 *       jedną kartkę");</li>
 *   <li>{@link SheetPacker}: N-up tiling of booklet cards on an A4 side and where card k lives
 *       (sheet number / side / grid cell + mm origin). No card rotation; both faces used.</li>
 * </ul>
 */
class PaginationAndPackingTest {

    // ── BookletPager ──────────────────────────────────────────────────────────────────────

    @Test
    void theFirstCompositionAlwaysStartsOnCardOne() {
        List<BookletPager.Slot> slots = BookletPager.paginate(List.of(3));
        assertThat(slots).hasSize(3);
        assertThat(slots.get(0)).isEqualTo(new BookletPager.Slot(1, BookletPager.Kind.PAGE, 0));
    }

    @Test
    void compositionsStartOnlyOnOddSlots() {
        // 3 pages + 2 pages: composition two would start at slot 4 (verse) → one BLANK card is
        // pushed in first, so it truly opens on the right-hand page (slot 5, recto).
        List<BookletPager.Slot> slots = BookletPager.paginate(List.of(3, 2));
        assertThat(slots).hasSize(6);

        BookletPager.Slot filler = slots.get(3);
        assertThat(filler.kind()).isEqualTo(BookletPager.Kind.BLANK);
        assertThat(filler.compositionIndex()).isEqualTo(-1);

        BookletPager.Slot secondStart = slots.get(4);
        assertThat(secondStart.cardPosition()).isOdd().isEqualTo(5);
        assertThat(secondStart.kind()).isEqualTo(BookletPager.Kind.PAGE);
        assertThat(secondStart.compositionIndex()).isEqualTo(1);

        for (int i = 0; i < slots.size(); i++) {
            assertThat(slots.get(i).cardPosition()).isEqualTo(i + 1);    // contiguous, 1-based
        }
    }

    @Test
    void anEvenNumberOfPagesNeedsNoBlankCard() {
        List<BookletPager.Slot> slots = BookletPager.paginate(List.of(2, 2));
        assertThat(slots).allMatch(s -> s.kind() == BookletPager.Kind.PAGE);
        assertThat(slots).hasSize(4);
    }

    @Test
    void zeroOrNegativePageCountsAreRefused() {
        assertThatThrownBy(() -> BookletPager.paginate(List.of(0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("co najmniej 1");
    }

    // ── SheetPacker ───────────────────────────────────────────────────────────────────────

    @Test
    void aFullA4BookletPrintsOneCardPerSide() {
        SheetPacker.Layout layout = SheetPacker.fit(210, 297);
        assertThat(layout.cellsPerSide()).isEqualTo(1);
        assertThat(SheetPacker.place(0, layout, 210, 297).frontSide()).isTrue();
        assertThat(SheetPacker.place(0, layout, 210, 297).oneBasedSheet()).isEqualTo(1);
    }

    @Test
    void aFifteenByTwentyCardPrintsCenteredAlonePerSide() {
        // 150×210 (< half A4's width) tiles 1×1 per side — the card is centred, leaving symmetric
        // margins (x = (210-150)/2, y from bottom = (297-210)/2) for a clean cut.
        SheetPacker.Layout layout = SheetPacker.fit(150, 210);
        assertThat(layout.cols()).isEqualTo(1);
        assertThat(layout.rows()).isEqualTo(1);
        SheetPacker.Placement p = SheetPacker.place(0, layout, 150, 210);
        assertThat(p.originXmm()).isEqualTo(30.0);
        assertThat(p.originYmmFromBottom()).isEqualTo(43.5);
    }

    @Test
    void aSmallCardTilesTheWholeSheetAndFillsBothFaces() {
        // 100×141: fits 2 columns (210/100=2) × 2 rows (297/141=2) = 4 cards per side.
        SheetPacker.Layout layout = SheetPacker.fit(100, 141);
        assertThat(layout.cellsPerSide()).isEqualTo(4);

        // cards 0..3 fill the front of sheet 1 (row-major), 4..7 the back
        for (int k = 0; k < 8; k++) {
            SheetPacker.Placement p = SheetPacker.place(k, layout, 100, 141);
            assertThat(p.oneBasedSheet()).isEqualTo(1);
            assertThat(p.frontSide()).isEqualTo(k < 4);
            int expectedCol = k % 2;
            int expectedRow = (k % 4) / 2;
            assertThat(p.zeroBasedCol()).isEqualTo(expectedCol);
            assertThat(p.zeroBasedRow()).isEqualTo(expectedRow);
        }

        SheetPacker.Placement ninth = SheetPacker.place(8, layout, 100, 141);
        assertThat(ninth.oneBasedSheet()).isEqualTo(2);
        assertThat(ninth.frontSide()).isTrue();
    }

    @Test
    void cardOriginsStayInsideTheSheet() {
        SheetPacker.Layout layout = SheetPacker.fit(90, 128);   // 2×2 grid
        double maxX = (double) SheetPacker.A4_WIDTH_MM - 90;
        double maxY = (double) SheetPacker.A4_HEIGHT_MM - 128;
        for (int k = 0; k < 4; k++) {
            SheetPacker.Placement p = SheetPacker.place(k, layout, 90, 128);
            assertThat(p.originXmm()).isBetween(0.0d, maxX);
            assertThat(p.originYmmFromBottom()).isBetween(0.0d, maxY);
        }
    }

    @Test
    void formatsLargerThanASheetAreRefused() {
        assertThatThrownBy(() -> SheetPacker.fit(300, 210))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("A4");
        assertThatThrownBy(() -> SheetPacker.fit(4, 6))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void negativeCardIndicesAreRefused() {
        SheetPacker.Layout layout = SheetPacker.fit(100, 141);
        assertThatThrownBy(() -> SheetPacker.place(-1, layout, 100, 141))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
