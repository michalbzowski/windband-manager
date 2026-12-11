package pl.michalbzowski.windband.domain.booklet;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 2026-12-ksiazeczki (T8) — booklet pagination: one composition starts on a RECTO page, i.e. an
 * ODD 1-based position (the right-hand page of the open booklet), and the next composition starts
 * after its pages end. If the next start would land on an EVEN (verso) position, a BLANK card is
 * inserted before it — that is the "intelligent" rule of the proposal: a two-page score may then
 * open as a spread across the two half-cards without turning a page.
 *
 * <p>The result is ordered, 1-based "card" slots (a slot = one face to pack onto an A4 sheet).
 */
public final class BookletPager {

    private BookletPager() {
        // value object
    }

    /** What to print on one card: a real page of the given composition, or a blank filler. */
    public record Slot(int cardPosition, Kind kind, int compositionIndex) {
        public static Slot page(int cardPosition, int compositionIndex) {
            return new Slot(cardPosition, Kind.PAGE, compositionIndex);
        }

        public static Slot blank(int cardPosition) {
            return new Slot(cardPosition, Kind.BLANK, -1);
        }
    }

    public enum Kind {
        PAGE,
        BLANK
    }

    /**
     * @param pagesPerComposition i-th entry = how many source PDF pages composition i occupies
     *                            (each ≥ 1, in print order)
     * @return ordered card slots of the booklet (recto starts, blanks inserted as needed)
     */
    public static List<Slot> paginate(List<Integer> pagesPerComposition) {
        Objects.requireNonNull(pagesPerComposition, "Strony utworów są wymagane");
        List<Slot> slots = new ArrayList<>();
        int cursor = 1;
        for (int i = 0; i < pagesPerComposition.size(); i++) {
            Integer pages = pagesPerComposition.get(i);
            if (pages == null || pages < 1) {
                throw new IllegalArgumentException(
                        "Liczba stron utworu nr " + (i + 1) + " musi wynosić co najmniej 1.");
            }
            if (cursor % 2 == 0) {
                slots.add(Slot.blank(cursor));
                cursor++;
            }
            for (int k = 0; k < pages; k++) {
                slots.add(Slot.page(cursor, i));
                cursor++;
            }
        }
        return List.copyOf(slots);
    }
}
