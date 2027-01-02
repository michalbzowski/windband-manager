package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysis;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysisRepository;
import pl.michalbzowski.windband.domain.event.EventInvitationRepository;
import pl.michalbzowski.windband.domain.event.NotificationStatus;
import pl.michalbzowski.windband.domain.llmkey.LlmApiKey;
import pl.michalbzowski.windband.domain.llmkey.LlmApiKeyRepository;
import pl.michalbzowski.windband.domain.llmkey.LlmProvider;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.AppUserRepository;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-system (T4) — contract of the "Zdrowie integracji"
 * dashboard (#9): LLM key rows with owner names and ages, score-analysis
 * phase counters and email status counters. Ciphertext never leaves the service.
 */
class IntegrationHealthQueryServiceTest {

    private LlmApiKeyRepository llmApiKeyRepository;
    private ScoreAnalysisRepository scoreAnalysisRepository;
    private EventInvitationRepository eventInvitationRepository;
    private AppUserRepository appUserRepository;
    private IntegrationHealthQueryService service;

    @BeforeEach
    void setUp() {
        llmApiKeyRepository = mock(LlmApiKeyRepository.class);
        scoreAnalysisRepository = mock(ScoreAnalysisRepository.class);
        eventInvitationRepository = mock(EventInvitationRepository.class);
        appUserRepository = mock(AppUserRepository.class);
        service = new IntegrationHealthQueryService(llmApiKeyRepository, scoreAnalysisRepository,
                eventInvitationRepository, appUserRepository);
    }

    @Test
    void buildIntegrationHealthReturnsEmptyViewWhenNothingConfigured() {
        when(llmApiKeyRepository.findAll()).thenReturn(List.of());
        when(appUserRepository.findAll()).thenReturn(List.of());

        IntegrationHealthQueryService.IntegrationHealthView view =
                service.buildIntegrationHealth();

        assertThat(view.llmKeys()).isEmpty();
        assertThat(view.pendingAnalyses()).isZero();
        assertThat(view.runningAnalyses()).isZero();
        assertThat(view.succeededAnalyses()).isZero();
        assertThat(view.failedAnalyses()).isZero();
        assertThat(view.notSentEmails()).isZero();
        assertThat(view.queuedEmails()).isZero();
        assertThat(view.sentEmails()).isZero();
        assertThat(view.failedEmails()).isZero();
    }

    @Test
    void buildIntegrationHealthAggregatesKeysPhasesAndEmails() {
        AppUser owner = AppUser.create("anna", "anna@example.com", "hash");
        try {
            java.lang.reflect.Field field = AppUser.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(owner, 7L);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }

        LlmApiKey fresh = LlmApiKey.create(7L, LlmProvider.OPENROUTER, "prod", "abcd", "secret-ciphertext");
        LlmApiKey stale = LlmApiKey.create(99L, LlmProvider.OPENROUTER, "legacy", "wxyz", "other-secret");
        ReflectionTestUtils.setField(stale, "createdAt", Instant.now().minusSeconds(10L * 24 * 3600));

        when(appUserRepository.findAll()).thenReturn(List.of(owner));
        when(llmApiKeyRepository.findAll()).thenReturn(List.of(fresh, stale));
        when(scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.PENDING)).thenReturn(2L);
        when(scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.RUNNING)).thenReturn(1L);
        when(scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.SUCCEEDED)).thenReturn(5L);
        when(scoreAnalysisRepository.countByPhase(ScoreAnalysis.Phase.FAILED)).thenReturn(3L);
        when(eventInvitationRepository.countByStatus(NotificationStatus.NOT_SENT)).thenReturn(1L);
        when(eventInvitationRepository.countByStatus(NotificationStatus.QUEUED)).thenReturn(2L);
        when(eventInvitationRepository.countByStatus(NotificationStatus.SENT)).thenReturn(10L);
        when(eventInvitationRepository.countByStatus(NotificationStatus.FAILED)).thenReturn(4L);

        IntegrationHealthQueryService.IntegrationHealthView view =
                service.buildIntegrationHealth();

        assertThat(view.llmKeys()).hasSize(2);
        // sorted by owner username then provider: "?" (ASCII 0x3F) sorts before "anna"
        assertThat(view.llmKeys()).extracting(IntegrationHealthQueryService.LlmKeyRow::ownerUsername)
                .containsExactly("?", "anna");
        assertThat(view.llmKeys().get(0).provider()).isEqualTo("OPENROUTER");
        assertThat(view.llmKeys().get(0).label()).isEqualTo("legacy");
        assertThat(view.llmKeys().get(0).keyHint()).isEqualTo("wxyz");
        assertThat(view.llmKeys().get(0).ageDays()).isEqualTo(10);
        assertThat(view.llmKeys().get(1).label()).isEqualTo("prod");
        assertThat(view.llmKeys().get(1).keyHint()).isEqualTo("abcd");
        assertThat(view.llmKeys().get(1).ageDays()).isZero();
        assertThat(view.llmKeys().get(1).updatedAt()).isNotNull();
        // ciphertext must never surface in the view
        assertThat(view.llmKeys().toString())
                .doesNotContain("secret-ciphertext")
                .doesNotContain("other-secret");

        assertThat(view.pendingAnalyses()).isEqualTo(2);
        assertThat(view.runningAnalyses()).isEqualTo(1);
        assertThat(view.succeededAnalyses()).isEqualTo(5);
        assertThat(view.failedAnalyses()).isEqualTo(3);
        assertThat(view.notSentEmails()).isEqualTo(1);
        assertThat(view.queuedEmails()).isEqualTo(2);
        assertThat(view.sentEmails()).isEqualTo(10);
        assertThat(view.failedEmails()).isEqualTo(4);
    }
}