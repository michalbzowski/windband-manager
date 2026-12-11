package pl.michalbzowski.windband.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import pl.michalbzowski.windband.domain.booklet.BookletOverride;

import java.util.List;
import java.util.Optional;

/**
 * 2026-12-ksiazeczki (T3b, V53) — Spring Data interface behind the domain port
 * {@link BookletOverride}. The derived lookups compile to plain equality predicates on the three
 * scalar FKs and hit the unique index {@code uq_booklet_overrides}
 * {@code (booklet_id, composition_id, instrument_id)} directly.
 */
public interface SpringDataBookletOverrideRepository extends JpaRepository<BookletOverride, Long> {

    Optional<BookletOverride> findByBookletIdAndCompositionIdAndInstrumentId(
            Long bookletId, Long compositionId, Long instrumentId);

    List<BookletOverride> findAllByBookletId(Long bookletId);
}
