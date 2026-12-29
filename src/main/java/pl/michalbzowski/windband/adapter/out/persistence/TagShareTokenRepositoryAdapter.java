package pl.michalbzowski.windband.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.TagShareToken;
import pl.michalbzowski.windband.domain.composition.TagShareTokenRepository;
import pl.michalbzowski.windband.domain.member.Instrument;

/**
 * JPA adapter for the {@link TagShareTokenRepository} domain port.
 * Thin delegation to {@link SpringDataTagShareTokenRepository}.
 */
@Component
public class TagShareTokenRepositoryAdapter implements TagShareTokenRepository {

    private final SpringDataTagShareTokenRepository springData;

    public TagShareTokenRepositoryAdapter(SpringDataTagShareTokenRepository springData) {
        this.springData = springData;
    }

    @Override public TagShareToken save(TagShareToken token) { return springData.save(token); }

    @Override public Optional<TagShareToken> findByToken(UUID token) { return springData.findByToken(token); }

    @Override
    public Optional<TagShareToken> findByCompositionAndInstrument(Composition composition, Instrument instrument) {
        if (composition == null || instrument == null
                || composition.getId() == null || instrument.getId() == null) {
            return Optional.empty();   // transient (unsaved) aggregates have no live token yet
        }
        return springData.findByCompositionIdAndInstrumentId(composition.getId(), instrument.getId());
    }

    @Override public List<TagShareToken> findAllByCompositionId(Long compositionId) {
        return springData.findAllByCompositionId(compositionId);
    }

    @Override public void delete(TagShareToken token) { springData.delete(token); }
}
