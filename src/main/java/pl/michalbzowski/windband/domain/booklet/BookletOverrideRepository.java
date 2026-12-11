package pl.michalbzowski.windband.domain.booklet;

import java.util.List;
import java.util.Optional;

/**
 * 2026-12-ksiazeczki — domain port for {@link BookletOverride} (V55). One decision per
 * (booklet, composition, instrument) triple — the exact cell of the verification matrix
 * ({@code uq_booklet_overrides}).
 */
public interface BookletOverrideRepository {

    BookletOverride save(BookletOverride override);

    void delete(BookletOverride override);

    Optional<BookletOverride> findByBookletIdAndCompositionIdAndInstrumentId(
            Long bookletId, Long compositionId, Long instrumentId);

    /** All decisions stored for one booklet (matrix refresh). */
    List<BookletOverride> findAllByBookletId(Long bookletId);
}
