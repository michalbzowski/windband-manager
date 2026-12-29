package pl.michalbzowski.windband.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.michalbzowski.windband.domain.composition.TagShareToken;

/**
 * Spring Data adapter for {@link TagShareToken}.
 *
 * <p>Token lookup fetches both associations upfront — the public tag path immediately walks
 * {@code token.getComposition()} / {@code token.getInstrument()} and must not lazy-load
 * outside the read transaction (same reasoning as the per-voice part link).</p>
 */
public interface SpringDataTagShareTokenRepository extends JpaRepository<TagShareToken, Long> {

    @Query("""
            SELECT t FROM TagShareToken t
            JOIN FETCH t.composition c
            JOIN FETCH t.instrument i
            WHERE t.token = :token""")
    Optional<TagShareToken> findByToken(@Param("token") UUID token);

    @Query("""
            SELECT t FROM TagShareToken t
            JOIN FETCH t.composition c
            JOIN FETCH t.instrument i
            WHERE t.composition.id = :compositionId AND t.instrument.id = :instrumentId""")
    Optional<TagShareToken> findByCompositionIdAndInstrumentId(@Param("compositionId") Long compositionId,
                                                               @Param("instrumentId") Long instrumentId);

    List<TagShareToken> findAllByCompositionId(Long compositionId);
}
