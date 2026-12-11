package pl.michalbzowski.windband.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import pl.michalbzowski.windband.domain.booklet.BookletOverride;
import pl.michalbzowski.windband.domain.booklet.BookletOverrideRepository;

import java.util.List;
import java.util.Optional;

/**
 * 2026-12-ksiazeczki (T3b) — JPA adapter implementing the domain port
 * {@link BookletOverrideRepository} on top of
 * {@link SpringDataBookletOverrideRepository} (V55).
 */
@Component
@RequiredArgsConstructor
public class BookletOverrideRepositoryAdapter implements BookletOverrideRepository {

    private final SpringDataBookletOverrideRepository springData;

    @Override
    public BookletOverride save(BookletOverride override) {
        return springData.save(override);
    }

    @Override
    public void delete(BookletOverride override) {
        springData.delete(override);
    }

    @Override
    public Optional<BookletOverride> findByBookletIdAndCompositionIdAndInstrumentId(
            Long bookletId, Long compositionId, Long instrumentId) {
        return springData.findByBookletIdAndCompositionIdAndInstrumentId(bookletId, compositionId, instrumentId);
    }

    @Override
    public List<BookletOverride> findAllByBookletId(Long bookletId) {
        return springData.findAllByBookletId(bookletId);
    }
}
