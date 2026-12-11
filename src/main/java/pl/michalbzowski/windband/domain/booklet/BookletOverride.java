package pl.michalbzowski.windband.domain.booklet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.time.Instant;
import java.util.Objects;

/**
 * 2026-12-ksiazeczki (V55) — the explicit, per-(booklet, utwór, instrument) voice decision:
 * <ul>
 *   <li>{@code part != null} → "that voice of the work plays for this instrument" (manual pick,
 *       e.g. a sub-tag that is not in the work's part list, or a disambiguation),</li>
 *   <li>{@code part == null} → "brak w utworze" (REST — the player sits out the work).</li>
 * </ul>
 * No row at all means "no decision yet", and the resolver falls back to the normalized
 * role-name comparison (ZGODNY / BRAK / AMBIGUOS). The print generator is fail-closed on that
 * state — see 2026-12-ksiazeczki proposal §2.
 */
@Entity
@Table(name = "booklet_overrides")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BookletOverride {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booklet_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Booklet booklet;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "composition_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Composition composition;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Instrument instrument;

    /** The chosen voice of the work; {@code null} = "brak w utworze" (REST). */
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "composition_instrument_id")
    private CompositionInstrument part;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected BookletOverride(Booklet booklet, Composition composition, Instrument instrument,
                              CompositionInstrument part) {
        this.booklet = Objects.requireNonNull(booklet, "booklet required");
        this.composition = Objects.requireNonNull(composition, "composition required");
        this.instrument = Objects.requireNonNull(instrument, "instrument required");
        this.part = part;    // null is legal — REST (see class javadoc)
    }

    /**
     * Creates the decision row. Band isolation is enforced across all four entities, and when a
     * concrete voice is chosen it must belong to exactly the composition of the cell (a cross-work
     * voice would print foreign music under this work's name — the single worst possible failure
     * mode of this feature).
     */
    public static BookletOverride forBooklet(Booklet booklet, Composition composition, Instrument instrument,
                                             CompositionInstrument part) {
        requireSameBand(booklet, composition, instrument);
        if (part != null && !composition.getId().equals(part.getComposition().getId())) {
            throw new IllegalArgumentException("Wybrany głos nie należy do tego utworu.");
        }
        return new BookletOverride(booklet, composition, instrument, part);
    }

    static void requireSameBand(Booklet booklet, Composition composition, Instrument instrument) {
        Long bookletId = bandId(booklet.getBand());
        Long compId = bandId(composition.getBand());
        Long instId = bandId(instrument.getBand());
        if (bookletId != null && compId != null && !bookletId.equals(compId)) {
            throw new IllegalArgumentException("Utwór należy do innego zespołu niż książeczka.");
        }
        if (bookletId != null && instId != null && !bookletId.equals(instId)) {
            throw new IllegalArgumentException("Tag należy do innego zespołu niż książeczka.");
        }
    }

    private static Long bandId(pl.michalbzowski.windband.domain.band.Band band) {
        return band == null ? null : band.getId();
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
}
