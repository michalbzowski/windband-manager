package pl.michalbzowski.windband.adapter.out.persistence.member;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import pl.michalbzowski.windband.domain.member.ConsentToken;
import pl.michalbzowski.windband.domain.member.Member;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConsentTokenJpaRepository extends JpaRepository<ConsentToken, UUID> {
    Optional<ConsentToken> findByToken(UUID token);
    Optional<ConsentToken> findByMember(Member member);
    List<ConsentToken> findAllByMember_Band_Id(Long bandId);
}
