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

import java.time.Instant;
import java.util.Objects;

/**
 * 2026-12-ksiazeczki — one row of the booklet's ORDERED composition list (V54
 * {@code uq_booklet_parts_composition}): which work prints here and at which position.
 * Band isolation and no-duplicates are enforced by {@link Booklet#addComposition(Composition)}
 * before a row ever joins the aggregate; this class is the passive holder.
 */
@Entity
@Table(name = "booklet_parts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BookletPart {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "booklet_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Booklet booklet;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "composition_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Composition composition;

    /** 0-based print order inside the booklet (renumbered by {@code Booklet} list mutations). */
    @Column(nullable = false)
    private int position;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected BookletPart(Booklet booklet, Composition composition, int position) {
        this.booklet = booklet;
        this.composition = composition;
        this.position = position;
    }

    /** Factory for aggregate-internal row creation (band/duplicate checks happen in {@code Booklet}). */
    static BookletPart of(Booklet booklet, Composition composition, int position) {
        Objects.requireNonNull(booklet, "booklet is required");
        Objects.requireNonNull(composition, "composition is required");
        if (position < 0) {
            throw new IllegalArgumentException("Pozycja w książeczce nie może być ujemna.");
        }
        return new BookletPart(booklet, composition, position);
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
