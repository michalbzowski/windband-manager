package pl.michalbzowski.windband.application.query.booklet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletInstrument;
import pl.michalbzowski.windband.domain.booklet.BookletOverride;
import pl.michalbzowski.windband.domain.booklet.BookletOverrideRepository;
import pl.michalbzowski.windband.domain.booklet.BookletPart;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 2026-12-ksiazeczki (T5–T7) — the verification matrix "utwór × wypisane głosy": for every
 * (composition, instrument) cell of a booklet it reports one state:
 *
 * <pre>
 *   ZGODNY             exactly one voice role normalizes to the tag name → auto substitution
 *   BRAK               no voice matches                                    → override or REST needed
 *   NIEJEDNOZNAWNYY    several voices normalize to the same name           → user must pick one
 *   RĘCZNIE_WYBRANY    explicit override names a concrete voice            → wins over auto matching
 *   BRAK_W_UTWORZE     (REST) explicit override "the player sits out"
 * </pre>
 *
 * <p>Matching normalizes both sides (casefold + diacritic strip + whitespace collapse):
 * "Klarnet 1", "KLARNET 1" and a librarian's stray double space all name the same voice line.
 * An explicit decision always wins over auto matching — that is the whole point of the override
 * table (V55). The print generator reuses {@link #normalizeRole} and is FAIL-CLOSED: any cell
 * still in BRAK / NIEJEDZNOZNAWNYY state blocks the PDF with an actionable list (422).
 */
@Service
public class BookletResolutionQueryService {

    private final BookletRepository bookletRepository;
    private final BookletOverrideRepository overrideRepository;
    private final CompositionInstrumentRepository partsRepository;

    public BookletResolutionQueryService(BookletRepository bookletRepository,
                                         BookletOverrideRepository overrideRepository,
                                         CompositionInstrumentRepository partsRepository) {
        this.bookletRepository = bookletRepository;
        this.overrideRepository = overrideRepository;
        this.partsRepository = partsRepository;
    }

    /** Matrix cell states (labels are the UI text — Polish by convention). */
    public enum State {
        MATCHED("Zgodny"),
        MISSING("Brak głosu w utworze"),
        AMBIGUOUS("Wiele pasujących głosów"),
        OVERRIDDEN_ROLE("Ręcznie wybrany głos"),
        REST("Brak w utworze (odpoczynek)");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A candidate voice of the work (one row of composition_instruments), identifiers + scalars only. */
    public record Candidate(Long partId, String role, int pageFrom, int pageTo) {}

    /** One resolved cell — flat rows in (utwór order × tag order); the controller groups by index. */
    public record MatrixCell(int compositionIndex, Long compositionId, String compositionTitle,
                             int instrumentIndex, Long instrumentId, String instrumentName,
                             State state, List<Candidate> candidates,
                             Long resolvedPartId, String resolvedRole) {}

    /** Map key for (utwór, tag) decisions — value semantics of records are exactly what we need. */
    public record CellKey(Long compositionId, Long instrumentId) {}

    @Transactional(readOnly = true)
    public List<MatrixCell> matrix(Long bookletId, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        List<BookletPart> compositions = booklet.compositionsInPrintOrder();
        List<BookletInstrument> instruments = booklet.instrumentsInListOrder();
        if (compositions.isEmpty() || instruments.isEmpty()) {
            return List.of();
        }

        Map<CellKey, BookletOverride> decisions = new HashMap<>();
        for (BookletOverride decision : overrideRepository.findAllByBookletId(booklet.getId())) {
            Long compId = decision.getComposition() == null ? null : decision.getComposition().getId();
            Long instId = decision.getInstrument() == null ? null : decision.getInstrument().getId();
            decisions.put(new CellKey(compId, instId), decision);
        }

        // DB-fresh parts per work: composition.getParts() is a first-level snapshot that a
        // long-lived transaction can keep stale — the repository read is always current.
        Map<Long, List<CompositionInstrument>> partsByComposition = new HashMap<>();
        for (BookletPart entry : compositions) {
            Composition c = entry.getComposition();
            partsByComposition.putIfAbsent(c.getId(), partsRepository.findAllByComposition(c));
        }

        List<MatrixCell> cells = new ArrayList<>(compositions.size() * instruments.size());
        for (int ci = 0; ci < compositions.size(); ci++) {
            Composition composition = compositions.get(ci).getComposition();
            for (int ii = 0; ii < instruments.size(); ii++) {
                Instrument tag = instruments.get(ii).getInstrument();
                cells.add(resolveCell(ci, composition, ii, tag, decisions, partsByComposition));
            }
        }
        return List.copyOf(cells);
    }

    private MatrixCell resolveCell(int ci, Composition composition, int ii, Instrument tag,
                                   Map<CellKey, BookletOverride> decisions,
                                   Map<Long, List<CompositionInstrument>> partsByComposition) {
        String want = normalizeRole(tag.getName());
        List<CompositionInstrument> freshParts = partsByComposition.getOrDefault(composition.getId(), List.of());
        List<Candidate> candidates = freshParts.stream()
                .filter(p -> p.getInstrumentRole() != null && want.equals(normalizeRole(p.getInstrumentRole())))
                .sorted(Comparator.comparingInt((CompositionInstrument p) -> p.getPageFrom())
                        .thenComparing(Comparator.comparing(CompositionInstrument::getId,
                                Comparator.nullsFirst(Long::compareTo))))
                .map(p -> new Candidate(p.getId(), p.getInstrumentRole(), p.getPageFrom(), p.getPageTo()))
                .toList();

        BookletOverride decision = decisions.get(new CellKey(composition.getId(), tag.getId()));
        if (decision != null && decision.getPart() != null) {
            CompositionInstrument part = decision.getPart();
            return new MatrixCell(ci, composition.getId(), safeTitle(composition), ii, tag.getId(),
                    safeName(tag), State.OVERRIDDEN_ROLE, candidates,
                    part.getId() == null ? null : part.getId(), part.getInstrumentRole());
        }
        if (decision != null) {
            return new MatrixCell(ci, composition.getId(), safeTitle(composition), ii, tag.getId(),
                    safeName(tag), State.REST, List.of(), null, null);
        }
        if (candidates.size() == 1) {
            Candidate match = candidates.get(0);
            return new MatrixCell(ci, composition.getId(), safeTitle(composition), ii, tag.getId(),
                    safeName(tag), State.MATCHED, candidates, match.partId(), match.role());
        }
        if (candidates.isEmpty()) {
            return new MatrixCell(ci, composition.getId(), safeTitle(composition), ii, tag.getId(),
                    safeName(tag), State.MISSING, List.of(), null, null);
        }
        return new MatrixCell(ci, composition.getId(), safeTitle(composition), ii, tag.getId(),
                safeName(tag), State.AMBIGUOUS, candidates, null, null);
    }

    /**
     * Normalizer shared with the tag-grouping suggestions — one rule set, two features.
     * Casefold + diacritic strip (NFD decompose, remove combining marks) + whitespace collapse:
     * "klarnet 1" == "Klarnet&nbsp;1" == (after strip) "klarnet 1".
     */
    public static String normalizeRole(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{Mn}", "");
        String lower = decomposed.toLowerCase(Locale.ROOT).trim();
        StringBuilder sb = new StringBuilder(lower.length());
        boolean lastSpace = true;
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isWhitespace(ch)) {
                if (!lastSpace) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else {
                sb.append(ch);
                lastSpace = false;
            }
        }
        return sb.toString();
    }

    private Booklet requireBooklet(Long id, Long teamId) {
        return bookletRepository.findByIdAndBandId(id, teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono książeczki: " + id));
    }

    private static String safeTitle(Composition composition) {
        return composition.getTitle() == null ? "id=" + composition.getId() : composition.getTitle();
    }

    private static String safeName(Instrument instrument) {
        return instrument.getName() == null ? "id=" + instrument.getId() : instrument.getName();
    }
}
