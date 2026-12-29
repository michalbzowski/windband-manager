package pl.michalbzowski.windband.application.command.composition;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.TagShareToken;
import pl.michalbzowski.windband.domain.composition.TagShareTokenRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

/**
 * Lifecycle of the opaque share token attached to one TAG group (tag = instrument) of a
 * composition — the tag-level twin of {@link PartShareTokenCommandService}.
 *
 * <p>{@link #tokenFor} is <b>idempotent and lazy</b>: the first reader mints a UUIDv4 on demand,
 * every later read returns the same stable credential (one live token per (composition, tag) —
 * enforced by the unique constraint). {@link #rotate} replaces it in place: the old link stops
 * resolving immediately (revoke).</p>
 *
 * <p>Band isolation is enforced at BOTH ends of the lookup: the composition and the tag must
 * belong to the caller's band — a foreign id never mints a credential.</p>
 */
@Service
public class TagShareTokenCommandService {

    private final TagShareTokenRepository tokenRepository;
    private final CompositionRepository compositionRepository;
    private final InstrumentRepository instrumentRepository;

    public TagShareTokenCommandService(TagShareTokenRepository tokenRepository,
                                       CompositionRepository compositionRepository,
                                       InstrumentRepository instrumentRepository) {
        this.tokenRepository     = Objects.requireNonNull(tokenRepository);
        this.compositionRepository = Objects.requireNonNull(compositionRepository);
        this.instrumentRepository  = Objects.requireNonNull(instrumentRepository);
    }

    @Transactional
    public UUID tokenFor(long bandId, long compositionId, long instrumentId, String actor) {
        return findOrCreate(bandId, compositionId, instrumentId, actor).getToken();
    }

    @Transactional
    public UUID rotate(long bandId, long compositionId, long instrumentId, String actor) {
        TagShareToken live = findOrCreate(bandId, compositionId, instrumentId, actor);
        return tokenRepository.save(live.rotate(actor, Instant.now())).getToken();
    }

    private TagShareToken findOrCreate(long bandId, long compositionId, long instrumentId, String actor) {
        Composition composition = compositionRepository.findByIdAndBandId(compositionId, bandId)
                .orElseThrow(() -> new IllegalArgumentException("Utwór " + compositionId + " nie istnieje."));
        Instrument tag = instrumentRepository.findByIdAndBandId(instrumentId, bandId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Tag " + instrumentId + " nie należy do zespołu utworu."));
        return tokenRepository.findByCompositionAndInstrument(composition, tag)
                .orElseGet(() -> tokenRepository.save(
                        TagShareToken.issue(composition, tag, actor, Instant.now())));
    }
}
