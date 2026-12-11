package pl.michalbzowski.windband.adapter.out.persistence;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;

import java.util.List;
import java.util.Optional;

/**
 * 2026-12-ksiazeczki (T3) — JPA adapter implementing the domain port
 * {@link BookletRepository} on top of {@link SpringDataBookletRepository} (V54).
 */
@Component
@RequiredArgsConstructor
public class BookletRepositoryAdapter implements BookletRepository {

    private final SpringDataBookletRepository springData;

    @Override
    public Booklet save(Booklet booklet) {
        return springData.save(booklet);
    }

    @Override
    public void delete(Booklet booklet) {
        springData.delete(booklet);
    }

    @Override
    public Optional<Booklet> findById(Long id) {
        return springData.findById(id);
    }

    @Override
    public Optional<Booklet> findByIdAndBandId(Long id, Long bandId) {
        return springData.findBookletByIdAndBandId(id, bandId);
    }

    @Override
    public List<Booklet> findAllByBandIdOrderByUpdatedAtDesc(Long bandId) {
        return springData.findByBandIdOrderByUpdatedAtDesc(bandId);
    }

    @Override
    public Optional<Booklet> findByNameIgnoreCaseAndBandId(String name, Long bandId) {
        return springData.findBookletByNameIgnoreCaseAndBandId(name, bandId);
    }
}
