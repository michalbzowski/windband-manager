package pl.michalbzowski.windband.domain.booklet;

/**
 * 2026-12-ksiazeczki (T8) — N-up packing of booklet cards onto A4 sheets ("oszczędny" print):
 * a booklet card of {@code width × height} mm tiles an A4 sheet, cards fill row-major
 * (left→right, then down — the reading order), and BOTH faces of the paper are used, so a small
 * booklet prints halves / quarters per page (the 15×10 example from the proposal).
 *
 * <p>Both faces print normally (no imposition math): the booklet is assembled by cutting along
 * the grid and sliding the pages into the sleeve («wkładanie stron do koszulek»), therefore
 * card k simply occupies cell ⌊k / cellsPerSide⌋ on sheet number ⌊k / (2·cellsPerSide)⌋ + 1.
 * The card is never rotated; it must fit within the A4 bounds in its natural orientation, and
 * leftover margin around the grid block stays symmetrical so the cut line is clean.
 */
public final class SheetPacker {

    /** A4 sheet size in millimetres (portrait: 210 wide × 297 high). */
    public static final int A4_WIDTH_MM = 210;

    public static final int A4_HEIGHT_MM = 297;

    private SheetPacker() {
        // value object
    }

    /** How the booklet card grid sits on ONE side of an A4 sheet (portrait sheet). */
    public record Layout(int cols, int rows, int cellsPerSide) {
    }

    /** Where logical card index k (0-based, booklet order) lands. */
    public record Placement(int oneBasedSheet, boolean frontSide, int zeroBasedCol, int zeroBasedRow,
                            double originXmm, double originYmmFromBottom) {
    }

    /**
     * @param bookletWidthMm  card width (reading direction), mm; must be ≤ the A4 width it maps to
     * @param bookletHeightMm card height, mm
     */
    public static Layout fit(int bookletWidthMm, int bookletHeightMm) {
        if (bookletWidthMm < 10 || bookletHeightMm < 10) {
            throw new IllegalArgumentException("Format książeczki jest za mały na arkusz A4.");
        }
        // The card keeps its natural orientation: width maps to the wider usable edge only when it
        // genuinely is the long side — a 150×210 card rides portrait, a 210×150 card rides landscape.
        int sheetW;
        int sheetH;
        if (bookletWidthMm <= bookletHeightMm) {
            sheetW = A4_WIDTH_MM;
            sheetH = A4_HEIGHT_MM;
        } else {
            sheetW = A4_HEIGHT_MM;
            sheetH = A4_WIDTH_MM;
        }
        if (bookletWidthMm > sheetW || bookletHeightMm > sheetH) {
            throw new IllegalArgumentException("Format karty nie mieści się na arkuszu A4.");
        }
        int cols = Math.max(1, sheetW / bookletWidthMm);
        int rows = Math.max(1, sheetH / bookletHeightMm);
        return new Layout(cols, rows, cols * rows);
    }

    /**
     * Card k (0-based) → its sheet (1-based), side and mm origin.
     *
     * @param logicalCardIndex booklet card index in print order
     * @param layout           grid from {@link #fit}, as printed for this card format
     */
    public static Placement place(int logicalCardIndex, Layout layout, int bookletWidthMm, int bookletHeightMm) {
        if (logicalCardIndex < 0) {
            throw new IllegalArgumentException("Numer karty nie może być ujemny.");
        }
        if (layout == null) {
            throw new IllegalArgumentException("Layout A4 jest wymagany.");
        }
        int cells = layout.cellsPerSide();
        int group = logicalCardIndex / cells;          // 0..n-1, each group fills one side
        int within = logicalCardIndex % cells;         // row-major cell inside the side
        int col = within % layout.cols();
        int row = within / layout.cols();

        int sheetW = (bookletWidthMm <= bookletHeightMm) ? A4_WIDTH_MM : A4_HEIGHT_MM;
        int sheetH = (bookletWidthMm <= bookletHeightMm) ? A4_HEIGHT_MM : A4_WIDTH_MM;
        double offsetX = (sheetW - layout.cols() * bookletWidthMm) / 2.0 + col * bookletWidthMm;
        double offsetYTop = (sheetH - layout.rows() * bookletHeightMm) / 2.0 + row * bookletHeightMm;
        // PDF y grows upward: convert "from top" to "from bottom".
        double originYBottom = sheetH - offsetYTop - bookletHeightMm;

        return new Placement(group / 2 + 1, group % 2 == 0, col, row, offsetX, originYBottom);
    }
}
