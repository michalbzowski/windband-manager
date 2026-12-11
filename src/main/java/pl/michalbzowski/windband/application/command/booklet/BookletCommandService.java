package pl.michalbzowski.windband.application.command.booklet;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletOverride;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.booklet.BookletOverrideRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

/**
 * 2026-12-ksiazeczki (T4–T7) — write path for the {@link Booklet} aggregate: CRUD, maintenance of
 * the two ordered lists (utwory / tagi) and the manual per-cell voice decisions
 * ({@link BookletOverride}, V53).
 *
 * <p>Band isolation: every mutation resolves its target through a band-scoped lookup first — a
 * cross-booklet / cross-work / cross-tag write answers "not found" (no existence leak), mirroring
 * the {@code InstrumentCommandService.resolveVisibleInstrument} discipline.
 *
 * <p>User-facing business errors are Polish ({@link DuplicateBookletNameException},
 * {@code Booklet.BookingConflictException}) and extend the base types that
 * {@code GlobalExceptionHandler} already maps (IAE → 400, ISE → 409), so no handler changes are
 * needed for them; print-time failures get a dedicated 422 (see {@code BookletPrintQueryService}).
 */
@Service
@RequiredArgsConstructor
@Transactional
public class BookletCommandService {

    /** Issue #269 discipline, Polish because the user sees it verbatim in a toast. */
    private static final String DUPLICATE_NAME_MESSAGE = "Książeczka o nazwie '%s' już istnieje w tym zespole.";

    private final BookletRepository bookletRepository;
    private final BookletOverrideRepository overrideRepository;
    private final BandRepository bandRepository;
    private final CompositionRepository compositionRepository;
    private final CompositionInstrumentRepository partsRepository;
    private final InstrumentRepository instrumentRepository;

    // ── CRUD ───────────────────────────────────────────────────────────────────────────────

    public Booklet createBooklet(String name, int widthMm, int heightMm, Long teamId) {
        Band band = requireBand(teamId);
        String trimmed = trim(name);
        requireFreeName(trimmed, teamId, null);
        return bookletRepository.save(Booklet.create(trimmed, widthMm, heightMm, band));
    }

    /** Patches name / format; a {@code null} argument keeps the current value. */
    public Booklet updateBooklet(Long id, String name, Integer widthMm, Integer heightMm, Long teamId) {
        Booklet booklet = requireBooklet(id, teamId);
        if (name != null) {
            String trimmed = trim(name);
            requireFreeName(trimmed, teamId, booklet);
        }
        booklet.updatePresentation(name == null ? null : name.trim(), widthMm, heightMm);
        return bookletRepository.save(booklet);
    }

    /** Deletes the booklet; parts / instruments / overrides rows disappear via V52/V53 cascades. */
    public void deleteBooklet(Long id, Long teamId) {
        bookletRepository.delete(requireBooklet(id, teamId));
    }

    // ── Ordered composition list (utwory) ──────────────────────────────────────────────────

    public Booklet addCompositionToBooklet(Long bookletId, Long compositionId, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Composition composition = requireCompositionInScope(compositionId, teamId);
        booklet.addComposition(composition);    // duplicate / cross-band → BookingConflictException (PL)
        return bookletRepository.save(booklet);
    }

    public Booklet removeCompositionFromBooklet(Long bookletId, Long compositionId, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Composition composition = requireCompositionInScope(compositionId, teamId);
        booklet.removeComposition(composition);
        return bookletRepository.save(booklet);
    }

    public Booklet moveCompositionInBooklet(Long bookletId, Long compositionId, int targetIndex, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Composition composition = requireCompositionInScope(compositionId, teamId);
        booklet.moveComposition(composition, targetIndex);
        return bookletRepository.save(booklet);
    }

    // ── Ordered instrument list (tagi) ─────────────────────────────────────────────────────

    public Booklet addInstrumentToBooklet(Long bookletId, Long instrumentId, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Instrument instrument = requireInstrumentInScope(instrumentId, teamId);
        booklet.addInstrument(instrument);      // duplicate / cross-band → BookingConflictException (PL)
        return bookletRepository.save(booklet);
    }

    public Booklet removeInstrumentFromBooklet(Long bookletId, Long instrumentId, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Instrument instrument = requireInstrumentInScope(instrumentId, teamId);
        booklet.removeInstrument(instrument);
        return bookletRepository.save(booklet);
    }

    public Booklet moveInstrumentInBooklet(Long bookletId, Long instrumentId, int targetIndex, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Instrument instrument = requireInstrumentInScope(instrumentId, teamId);
        booklet.moveInstrument(instrument, targetIndex);
        return bookletRepository.save(booklet);
    }

    // ── Manual voice decisions (booklet_overrides, V53) ────────────────────────────────────

    /**
     * Writes the explicit decision for the matrix cell (utwór × tag): {@code partId != null} —
     * that voice plays; {@code partId == null} — "brak w utworze" (REST). Upsert semantics: one
     * row per cell ({@code uq_booklet_overrides}).
     */
    public BookletOverride setOverride(Long bookletId, Long compositionId, Long instrumentId,
                                       Long partId, Long teamId) {
        Booklet booklet = requireBooklet(bookletId, teamId);
        Composition composition = requireCompositionInScope(compositionId, teamId);
        Instrument instrument = requireInstrumentInScope(instrumentId, teamId);
        CompositionInstrument part = partId == null ? null : requirePartOfComposition(composition, partId);
        BookletOverride decision = BookletOverride.forBooklet(booklet, composition, instrument, part);
        deleteCellDecision(bookletId, compositionId, instrumentId);
        return overrideRepository.save(decision);
    }

    /** Clears the decision for the cell — the resolver falls back to role-name matching again. */
    public void clearOverride(Long bookletId, Long compositionId, Long instrumentId) {
        deleteCellDecision(bookletId, compositionId, instrumentId);
    }

    private void deleteCellDecision(Long bookletId, Long compositionId, Long instrumentId) {
        overrideRepository.findByBookletIdAndCompositionIdAndInstrumentId(bookletId, compositionId, instrumentId)
                .ifPresent(overrideRepository::delete);
    }

    // ── Internal helpers ───────────────────────────────────────────────────────────────────

    private Booklet requireBooklet(Long id, Long teamId) {
        return bookletRepository.findByIdAndBandId(id, teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono książeczki: " + id));
    }

    private Composition requireCompositionInScope(Long compositionId, Long teamId) {
        if (teamId == null) {
            throw new IllegalArgumentException("Aktywny zespół jest wymagany.");
        }
        return compositionRepository.findByIdAndBandId(compositionId, teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono utworu: " + compositionId));
    }

    private Instrument requireInstrumentInScope(Long instrumentId, Long teamId) {
        if (teamId == null) {
            throw new IllegalArgumentException("Aktywny zespół jest wymagany.");
        }
        return instrumentRepository.findByIdAndBandId(instrumentId, teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono tagu: " + instrumentId));
    }

    /** A chosen voice must belong to exactly the cell's composition (checked again at the entity level). */
    private CompositionInstrument requirePartOfComposition(Composition composition, Long partId) {
        // DB-fresh lookup, not composition.getParts(): a long-lived transaction may hold a stale
        // first-level snapshot of the parts collection.
        return partsRepository.findAllByComposition(composition).stream()
                .filter(part -> part.getId() != null && part.getId().equals(partId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Ten głos nie należy do tego utworu."));
    }

    /** Issue #269 discipline: unique per band, case-insensitive; the row being renamed is exempt. */
    private void requireFreeName(String name, Long teamId, Booklet self) {
        if (teamId == null || name == null || name.isBlank()) {
            throw new IllegalArgumentException("Nazwa książeczki jest wymagana.");
        }
        bookletRepository.findByNameIgnoreCaseAndBandId(name, teamId)
                .filter(other -> self == null || !other.getId().equals(self.getId()))
                .ifPresent(other -> {
                    throw new DuplicateBookletNameException(name);
                });
    }

    private Band requireBand(Long teamId) {
        if (teamId == null) {
            throw new IllegalArgumentException("Aktywny zespół jest wymagany.");
        }
        return bandRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono zespołu: " + teamId));
    }

    private static String trim(String name) {
        return name == null ? null : name.trim();
    }

    /**
     * A booklet name already used in the band → 409 with the message as the body (IllegalStateException),
     * Issue #269 style: readable PL toast instead of the raw DB unique-constraint text.
     */
    public static class DuplicateBookletNameException extends IllegalStateException {
        private final String bookletName;

        public DuplicateBookletNameException(String bookletName) {
            super(String.format(DUPLICATE_NAME_MESSAGE, bookletName));
            this.bookletName = bookletName;
        }

        public String getBookletName() {
            return bookletName;
        }
    }
}
