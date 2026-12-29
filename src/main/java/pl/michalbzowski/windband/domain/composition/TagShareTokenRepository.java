package pl.michalbzowski.windband.domain.composition;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pl.michalbzowski.windband.domain.member.Instrument;

/**
 * Domain repository port for {@link TagShareToken}.
 *
 * <p>Public tag reads resolve through {@link #findByToken(UUID)} ONLY — an unknown or
 * garbage token is indistinguishable from a revoked one (both → HTTP 404, fail closed).
 * {@link #findByCompositionAndInstrument} backs the idempotent lazy mint: a given tag group
 * holds at most one live credential.</p>
 */
public interface TagShareTokenRepository {

    TagShareToken save(TagShareToken token);

    Optional<TagShareToken> findByToken(UUID token);

    Optional<TagShareToken> findByCompositionAndInstrument(Composition composition, Instrument instrument);

    List<TagShareToken> findAllByCompositionId(Long compositionId);

    void delete(TagShareToken token);
}
