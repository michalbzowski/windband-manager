package pl.michalbzowski.windband.domain.event;

import java.util.List;
import java.util.Optional;

public interface EventParticipationRepository {

    EventParticipation save(EventParticipation participation);

    Optional<EventParticipation> findByEventIdAndMemberId(Long eventId, Long memberId);

    List<EventParticipation> findAllByBandId(Long bandId);

    void delete(EventParticipation participation);
}
