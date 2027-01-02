package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysis;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysisRepository;
import pl.michalbzowski.windband.domain.event.EventInvitationRepository;
import pl.michalbzowski.windband.domain.event.NotificationStatus;
import pl.michalbzowski.windband.domain.llmkey.LlmApiKeyRepository;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.AppUserRepository;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Aggregation backend for the "Zdrowie integracji" system dashboard (#9):
 * LLM key hygiene (age, owner), score-analysis phase counters and
 * email invitation status counters. System-level view: no team scoping.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IntegrationHealthQueryService {

    private static final DateTimeFormatter UPDATED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final LlmApiKeyRepository llmApiKeyRepository;
    private final ScoreAnalysisRepository scoreAnalysisRepository;
    private final EventInvitationRepository eventInvitationRepository;
    private final AppUserRepository appUserRepository;

    /** One LLM key row — flat DTO for the template. */
    public record LlmKeyRow(String provider, String label, String keyHint, String ownerUsername,
                            long ageDays, String updatedAt) {}

    /** Flat view for the integracje template. */
    public record IntegrationHealthView(List<LlmKeyRow> llmKeys,
                                        long pendingAnalyses, long runningAnalyses,
                                        long succeededAnalyses, long failedAnalyses,
                                        long notSentEmails, long queuedEmails, long sentEmails, long failedEmails) {

        public static IntegrationHealthView empty() {
            return new IntegrationHealthView(List.of(), 0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    public IntegrationHealthView buildIntegrationHealth() {
        Map<Long, String> ownerNames = appUserRepository.findAll().stream()
                .collect(Collectors.toMap(AppUser::getId, AppUser::getUsername));

        List<LlmKeyRow> keys = llmApiKeyRepository.findAll().stream()
                .map(key -> new LlmKeyRow(key.getProvider().name(), key.getLabel(), key.getKeyHint(),
                        ownerNames.getOrDefault(key.getOwnerId(), "?"),
                        ageDays(key.getCreatedAt()), UPDATED_FORMAT.format(key.getUpdatedAt())))
                .sorted(Comparator.comparing(LlmKeyRow::ownerUsername)
                        .thenComparing(LlmKeyRow::provider))
                .collect(Collectors.toList());

        return new IntegrationHealthView(keys,
                scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.PENDING),
                scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.RUNNING),
                scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.SUCCEEDED),
                scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.FAILED),
                eventInvitationRepository.countByStatus(NotificationStatus.NOT_SENT),
                eventInvitationRepository.countByStatus(NotificationStatus.QUEUED),
                eventInvitationRepository.countByStatus(NotificationStatus.SENT),
                eventInvitationRepository.countByStatus(NotificationStatus.FAILED));
    }

    private static long ageDays(Instant createdAt) {
        return createdAt == null ? 0 : ChronoUnit.DAYS.between(createdAt, Instant.now());
    }
}