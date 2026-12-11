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
import pl.michalbzowski.windband.domain.member.Instrument;

import java.time.Instant;
import java.util.Objects;

/**
 * 2026-12-ksiazeczki — one row of the booklet's ORDERED instrument list (V54
 * {@code uq_booklet_instruments}): which tag / sub-tag prints in this booklet and at which
 * position. Sub-tags are first-class citizens here ("Klarnet 1" is a legitimate entry even though
 * it groups under "Klarnet"). Band isolation and no-duplicates live in
 * {@link Booklet#addInstrument(Instrument)}; this class is the passive holder.
 */
@Entity
@Table(name = "booklet_instruments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BookletInstrument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booklet_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Booklet booklet;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Instrument instrument;

    /** 0-based position in the list (renumbered by {@code Booklet} list mutations). */
    @Column(nullable = false)
    private int position;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected BookletInstrument(Booklet booklet, Instrument instrument, int position) {
        this.booklet = booklet;
        this.instrument = instrument;
        this.position = position;
    }

    /** Factory for aggregate-internal row creation (band/duplicate checks happen in {@code Booklet}). */
    static BookletInstrument of(Booklet booklet, Instrument instrument, int position) {
        Objects.requireNonNull(booklet, "booklet is required");
        Objects.requireNonNull(instrument, "instrument is required");
        if (position < 0) {
            throw new IllegalArgumentException("Pozycja w książeczce nie może być ujemna.");
        }
        return new BookletInstrument(booklet, instrument, position);
    }

    /** Internal renumbering hook — only {@code Booklet} list mutations call this. */
    void setPosition(int position) {
        if (position < 0) {
            throw new NullPointerException("position must be >= 0");
        }
        this.position = position;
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
