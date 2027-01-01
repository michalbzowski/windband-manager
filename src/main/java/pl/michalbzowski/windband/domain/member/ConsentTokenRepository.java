package pl.michalbzowski.windband.domain.member;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsentTokenRepository {

    ConsentToken save(ConsentToken token);

    Optional<ConsentToken> findByToken(UUID token);
    Optional<ConsentToken> findByMember(Member member);
    List<ConsentToken> findAllByBandId(Long bandId);

    void delete(ConsentToken token);
}
