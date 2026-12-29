package pl.michalbzowski.windband.domain.composition;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import pl.michalbzowski.windband.domain.member.Instrument;

/**
 * Opaque public share token for one composed TAG (= instrument group) of a composition.
 *
 * <p>The tag link a musician receives is {@code /public/tags/{token}} — the token is a random
 * UUIDv4 (122 bits, unguessable, sequential-id-free), exactly like the per-voice
 * {@link PartShareToken} it complements. Tag level = "Puzon" sharing ALL its voices in one
 * document; voice level stays the fine-grained alternative.</p>
 *
 * <p>One live token per (composition, tag): the unique constraint below guarantees no two
 * credentials for the same tag group, and rotation ({@link #rotate}) replaces the single row
 * in place — the old UUID stops resolving immediately (revoke).</p>
 */
@Entity
@Table(name = "tag_share_tokens",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_tag_share_tokens_composition_tag",
                        columnNames = {"composition_id", "instrument_id"})
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TagShareToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The opaque public credential. UUIDv4 — random, unguessable, sequential-ID-free. */
    @Column(name = "token", nullable = false, unique = true, columnDefinition = "uuid")
    private UUID token;

    /** The composition whose pages this tag link serves (cascade: deleting the score kills it). */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "composition_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Composition composition;

    /** The tag (instrument group) bundled behind this link. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "instrument_id", nullable = false)
    private Instrument instrument;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** E-mail (or "system") of whoever minted/rotated this token — audit only. */
    @Column(name = "created_by", length = 255)
    private String createdBy;

    /** Factory: mints one fresh random token for a tag group, stamped with who/when. */
    public static TagShareToken issue(Composition composition, Instrument instrument,
                                      String createdBy, Instant now) {
        Objects.requireNonNull(composition, "composition");
        Objects.requireNonNull(instrument, "instrument");
        if (composition.getId() == null || instrument.getId() == null) {
            throw new IllegalArgumentException("Tag share token requires persisted composition and tag.");
        }
        TagShareToken t = new TagShareToken();
        t.token        = UUID.randomUUID();
        t.composition  = composition;
        t.instrument   = instrument;
        t.createdBy    = createdBy;
        t.createdAt    = now == null ? Instant.now() : now;
        return t;
    }

    /** Rotation (revoke): replaces the live credential in place; the old UUID stops resolving. */
    public TagShareToken rotate(String newCreatedBy, Instant now) {
        this.token     = UUID.randomUUID();
        this.createdBy = newCreatedBy;
        this.createdAt = now == null ? Instant.now() : now;
        return this;
    }
}
