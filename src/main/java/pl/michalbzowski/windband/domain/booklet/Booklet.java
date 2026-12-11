package pl.michalbzowski.windband.domain.booklet;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 2026-12-ksiazeczki — a band's printable score booklet ("książeczka"): name, card format
 * (width × height in mm) and the two ORDERED lists it prints:
 *
 * <ul>
 *   <li>compositions (utwory from the score library) — {@code booklet_parts},</li>
 *   <li>instruments / tags (sub-tags allowed)        — {@code booklet_instruments}.</li>
 * </ul>
 *
 * <p>Invariants enforced by the factory / mutators (DB nets in V54):
 * <ul>
 *   <li>name required, non-blank, ≤ 100 chars; unique per band (case-insensitive);</li>
 *   <li>{@code widthMm}/{@code heightMm} within [10, 297] mm — a card that always fits the fixed
 *       A4 base sheet used for printing;</li>
 *   <li>strict band isolation: a composition / instrument row belongs to the same band as the
 *       booklet (checked before the row joins the aggregate);</li>
 *   <li>one entry per composition and per instrument — order lives in {@code position}, list
 *       mutations renumber positions 0..n-1.</li>
 * </ul>
 */
@Entity
@Table(name = "booklets")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Booklet {

    /** A4 is not an integer in cm; mm keeps format math exact against the print sheet (V54). */
    public static final int MIN_FORMAT_MM = 10;
    public static final int MAX_FORMAT_MM = 297;
    public static final int MAX_NAME_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    @Column(name = "width_mm", nullable = false)
    private int widthMm;

    @Column(name = "height_mm", nullable = false)
    private int heightMm;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "band_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Band band;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    /** 0-based print order of the compositions in this booklet (V54: uq_booklet_parts_composition). */
    @OneToMany(mappedBy = "booklet", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("position ASC")
    private List<BookletPart> parts = new ArrayList<>();

    /** 0-based print order of the instruments (tags) in this booklet (V54: uq_booklet_instruments). */
    @OneToMany(mappedBy = "booklet", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("position ASC")
    private List<BookletInstrument> bookletInstruments = new ArrayList<>();

    // SpotBugs CT_CONSTRUCTOR_THROW: no validation in the constructor — the factory owns it.
    protected Booklet(String name, int widthMm, int heightMm, Band band) {
        this.name = name;
        this.widthMm = widthMm;
        this.heightMm = heightMm;
        this.band = band;
    }

    /**
     * Creates a new booklet. Validates every invariant before the instance escapes (the factory
     * has not yet handed out a reference, so throwing here is safe).
     */
    public static Booklet create(String name, int widthMm, int heightMm, Band band) {
        return new Booklet(requireName(name), requireFormat(widthMm, "width"), requireFormat(heightMm, "height"),
                Objects.requireNonNull(band, "band required"));
    }

    /** Updates name / format; a {@code null} argument keeps the current value (patch semantics). */
    public void updatePresentation(String name, Integer widthMm, Integer heightMm) {
        if (name != null) {
            this.name = requireName(name);
        }
        if (widthMm != null) {
            this.widthMm = requireFormat(widthMm, "width");
        }
        if (heightMm != null) {
            this.heightMm = requireFormat(heightMm, "height");
        }
    }

    // ── Ordered composition list ────────────────────────────────────────────────────────

    public BookletPart addComposition(Composition composition) {
        Objects.requireNonNull(composition, "composition required");
        requireSameBand("utwór", composition.getBand());
        boolean exists = this.parts.stream().anyMatch(p -> sameId(p.getComposition(), composition));
        if (exists) {
            throw new BookingConflictException(
                    "Utwór '" + safeTitle(composition) + "' jest już na liście tej książeczki.");
        }
        BookletPart part = BookletPart.of(this, composition, this.parts.size());
        this.parts.add(part);
        return part;
    }

    public void removeComposition(Composition composition) {
        this.parts.removeIf(p -> sameId(p.getComposition(), composition));
        renumberParts();
    }

    /** Moves {@code composition} to 0-based index {@code targetIndex} in the print order (the index
     * is validated against the list BEFORE the row leaves it, so "move to the end" stays at the end). */
    public void moveComposition(Composition composition, int targetIndex) {
        BookletPart part = this.parts.stream()
                .filter(p -> sameId(p.getComposition(), composition))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Utwór nie należy do tej książeczki."));
        requireValidIndex(targetIndex, this.parts.size());
        this.parts.remove(part);
        int insertAt = Math.min(targetIndex, this.parts.size());   // legitimate "end" after removal
        this.parts.add(insertAt, part);
        renumberParts();
    }

    // ── Ordered instrument list ─────────────────────────────────────────────────────────

    public BookletInstrument addInstrument(Instrument instrument) {
        Objects.requireNonNull(instrument, "instrument required");
        requireSameBand("tag", instrument.getBand());
        boolean exists = this.bookletInstruments.stream().anyMatch(p -> sameId(p.getInstrument(), instrument));
        if (exists) {
            throw new BookingConflictException(
                    "Tag '" + safeName(instrument) + "' jest już na liście tej książeczki.");
        }
        BookletInstrument row = BookletInstrument.of(this, instrument, this.bookletInstruments.size());
        this.bookletInstruments.add(row);
        return row;
    }

    public void removeInstrument(Instrument instrument) {
        this.bookletInstruments.removeIf(p -> sameId(p.getInstrument(), instrument));
        renumberInstruments();
    }

    /** Moves {@code instrument} to 0-based index {@code targetIndex} (same tail-safe rule as utworów). */
    public void moveInstrument(Instrument instrument, int targetIndex) {
        BookletInstrument row = this.bookletInstruments.stream()
                .filter(p -> sameId(p.getInstrument(), instrument))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Tag nie należy do tej książeczki."));
        requireValidIndex(targetIndex, this.bookletInstruments.size());
        this.bookletInstruments.remove(row);
        int insertAt = Math.min(targetIndex, this.bookletInstruments.size());
        this.bookletInstruments.add(insertAt, row);
        renumberInstruments();
    }

    /** Compositions in print order (defensive copy; positions stable at the moment of the call). */
    public List<BookletPart> compositionsInPrintOrder() {
        // DB row order (see @OrderBy on the collection): positions ARE the print order.
        return this.parts.stream()
                .sorted(Comparator.comparingInt(BookletPart::getPosition))
                .toList();
    }

    /** Instruments in list order. */
    public List<BookletInstrument> instrumentsInListOrder() {
        return this.bookletInstruments.stream()
                .sorted(Comparator.comparingInt(BookletInstrument::getPosition))
                .toList();
    }

    // ── Internal helpers ────────────────────────────────────────────────────────────────

    private void renumberParts() {
        for (int i = 0; i < this.parts.size(); i++) {
            this.parts.get(i).setPosition(i);
        }
    }

    private void renumberInstruments() {
        for (int i = 0; i < this.bookletInstruments.size(); i++) {
            this.bookletInstruments.get(i).setPosition(i);
        }
    }

    /**
     * Enforces band isolation between the booklet and a row about to join it. When one side has no
     * resolvable band (legacy rows pre-dating band scoping) the rule degrades to accept — same
     * soft-invariant stance as {@link Instrument#setAliasOf}.
     */
    private void requireSameBand(String thing, Band otherBand) {
        if (otherBand == null || this.band == null) {
            return;
        }
        Long myId = this.band.getId();
        Long otherId = otherBand.getId();
        if (myId != null && otherId != null && !myId.equals(otherId)) {
            throw new BookingConflictException(
                    "Ten " + thing + " należy do innego zespołu i nie może zostać dodany do tej książeczki.");
        }
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Nazwa książeczki jest wymagana.");
        }
        String trimmed = name.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(
                    "Nazwa książeczki może mieć co najwyżej " + MAX_NAME_LENGTH + " znaki.");
        }
        return trimmed;
    }

    private static int requireFormat(int mm, String side) {
        if (mm < MIN_FORMAT_MM || mm > MAX_FORMAT_MM) {
            throw new IllegalArgumentException(String.format(
                    "%s.%s musi być w zakresie %d–%d mm (strona bazowa A4)", side, "mm", MIN_FORMAT_MM, MAX_FORMAT_MM));
        }
        return mm;
    }

    private static void requireValidIndex(int index, int size) {
        if (index < 0 || index >= size) {
            throw new IllegalArgumentException("Pozycja poza zakresem listy.");
        }
    }

    private static boolean sameId(Composition a, Composition b) {
        return a == b || (a != null && b != null && a.getId() != null && Objects.equals(a.getId(), b.getId()));
    }

    private static boolean sameId(Instrument a, Instrument b) {
        return a == b || (a != null && b != null && a.getId() != null && Objects.equals(a.getId(), b.getId()));
    }

    private static String safeTitle(Composition composition) {
        return composition.getTitle() == null ? "id=" + composition.getId() : composition.getTitle();
    }

    private static String safeName(Instrument instrument) {
        return instrument.getName() == null ? "id=" + instrument.getId() : instrument.getName();
    }

    @PrePersist
    void persist() {
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void update() {
        this.updatedAt = Instant.now();
    }

    /**
     * Thrown when a row cannot join the aggregate (duplicate in the list, or cross-band row).
     * Extends {@link IllegalStateException} so {@code GlobalExceptionHandler} answers 409 with
     * the message as the body — the message is Polish on purpose (user-facing toast text).
     */
    public static class BookingConflictException extends IllegalStateException {
        public BookingConflictException(String message) {
            super(message);
        }
    }
}
