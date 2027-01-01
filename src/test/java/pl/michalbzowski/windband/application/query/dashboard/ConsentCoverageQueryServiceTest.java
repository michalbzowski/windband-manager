package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.application.query.member.MemberQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.member.Consent;
import pl.michalbzowski.windband.domain.member.ConsentRepository;
import pl.michalbzowski.windband.domain.member.ConsentToken;
import pl.michalbzowski.windband.domain.member.ConsentTokenRepository;
import pl.michalbzowski.windband.domain.member.ConsentType;
import pl.michalbzowski.windband.domain.member.Member;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-band (T3) — contract of the "Zgodności i RODO"
 * dashboard aggregation: coverage per consent type, per-member rows and the
 * two compliance counters (no consent at all, token without response).
 */
class ConsentCoverageQueryServiceTest {

    private static final Long TEAM_ID = 1L;

    private MemberQueryService memberQueryService;
    private ConsentRepository consentRepository;
    private ConsentTokenRepository consentTokenRepository;
    private ConsentCoverageQueryService service;
    private Band band;
    private long nextId;

    @BeforeEach
    void setUp() {
        memberQueryService = mock(MemberQueryService.class);
        consentRepository = mock(ConsentRepository.class);
        consentTokenRepository = mock(ConsentTokenRepository.class);
        service = new ConsentCoverageQueryService(
                memberQueryService, consentRepository, consentTokenRepository);
        band = newBand();
        nextId = 1000L;
    }

    @Test
    void buildZgodnosciReturnsEmptyViewWhenNoTeam() {
        ConsentCoverageQueryService.ZgodnosciView view = service.buildZgodnosci(null);

        assertThat(view.rows()).isEmpty();
        assertThat(view.coverage()).isEmpty();
        assertThat(view.membersWithoutAnyConsent()).isZero();
        assertThat(view.tokensWithoutResponse()).isZero();
    }

    @Test
    void buildZgodnosciComputesCoveragePerTypeAndCounters() {
        Member anna = newMember("Anna", "Nowak");
        Member jan = newMember("Jan", "Kowalski");
        when(memberQueryService.findAllActiveMembers(TEAM_ID)).thenReturn(List.of(jan, anna));

        Consent annaEvents = Consent.create(anna, ConsentType.EVENTS);
        annaEvents.grant();
        Consent annaMessages = Consent.create(anna, ConsentType.MANAGER_MESSAGES);
        annaMessages.grant();
        Consent janEvents = Consent.create(jan, ConsentType.EVENTS);
        janEvents.deny();
        when(consentRepository.findAllByBandId(TEAM_ID))
                .thenReturn(List.of(annaEvents, annaMessages, janEvents));

        // Jan got a consent token but never responded
        ConsentToken janToken = ConsentToken.create(jan);
        when(consentTokenRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of(janToken));

        ConsentCoverageQueryService.ZgodnosciView view = service.buildZgodnosci(TEAM_ID);

        assertThat(view.rows()).hasSize(2);
        // rows sorted by member name asc: Anna before Jan
        assertThat(view.rows().get(0).memberName()).isEqualTo("Anna Nowak");
        assertThat(view.rows().get(0).events()).isTrue();
        assertThat(view.rows().get(0).managerMessages()).isTrue();
        assertThat(view.rows().get(0).inventorySummary()).isFalse();
        assertThat(view.rows().get(0).anyConsent()).isTrue();
        assertThat(view.rows().get(0).hasToken()).isFalse();

        assertThat(view.rows().get(1).memberName()).isEqualTo("Jan Kowalski");
        assertThat(view.rows().get(1).events()).isFalse();
        assertThat(view.rows().get(1).anyConsent()).isTrue(); // a denied consent is still a record
        assertThat(view.rows().get(1).hasToken()).isTrue();

        assertThat(view.coverage()).hasSize(ConsentType.values().length);
        ConsentCoverageQueryService.TypeCoverage events = coverageOf(view, ConsentType.EVENTS);
        assertThat(events.granted()).isEqualTo(1);
        assertThat(events.total()).isEqualTo(2);
        assertThat(events.percentage()).isEqualTo(50);
        ConsentCoverageQueryService.TypeCoverage messages = coverageOf(view, ConsentType.MANAGER_MESSAGES);
        assertThat(messages.granted()).isEqualTo(1);
        assertThat(messages.percentage()).isEqualTo(50);
        ConsentCoverageQueryService.TypeCoverage summary = coverageOf(view, ConsentType.INVENTORY_SUMMARY);
        assertThat(summary.granted()).isZero();
        assertThat(summary.percentage()).isZero();

        // Jan has a token but only a denied consent record -> still "without any
        // granted consent"? No: anyConsent counts records, token-without-response
        // counts members that hold a token and have NO consent record at all.
        assertThat(view.membersWithoutAnyConsent()).isZero();
        assertThat(view.tokensWithoutResponse()).isZero();
    }

    @Test
    void buildZgodnosciCountsMembersWithoutAnyConsentAndTokensWithoutResponse() {
        Member anna = newMember("Anna", "Nowak");
        Member jan = newMember("Jan", "Kowalski");
        Member ewa = newMember("Ewa", "Zając");
        when(memberQueryService.findAllActiveMembers(TEAM_ID)).thenReturn(List.of(ewa, jan, anna));

        Consent annaEvents = Consent.create(anna, ConsentType.EVENTS);
        annaEvents.grant();
        when(consentRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of(annaEvents));

        // Ewa holds a token and has no consent record at all -> both counters = 1
        ConsentToken ewaToken = ConsentToken.create(ewa);
        when(consentTokenRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of(ewaToken));

        ConsentCoverageQueryService.ZgodnosciView view = service.buildZgodnosci(TEAM_ID);

        assertThat(view.membersWithoutAnyConsent()).isEqualTo(2); // Jan and Ewa
        assertThat(view.tokensWithoutResponse()).isEqualTo(1); // Ewa
        assertThat(view.rows()).hasSize(3);
        assertThat(view.rows().get(0).memberName()).isEqualTo("Anna Nowak");
        assertThat(view.rows().get(0).anyConsent()).isTrue();
    }

    @Test
    void buildZgodnosciIgnoresConsentsOfMembersOutsideActiveRoster() {
        Member active = newMember("Anna", "Nowak");
        Member resigned = newMember("Były", " Członek");
        when(memberQueryService.findAllActiveMembers(TEAM_ID)).thenReturn(List.of(active));

        Consent activeConsent = Consent.create(active, ConsentType.EVENTS);
        activeConsent.grant();
        Consent resignedConsent = Consent.create(resigned, ConsentType.EVENTS);
        resignedConsent.grant();
        when(consentRepository.findAllByBandId(TEAM_ID))
                .thenReturn(List.of(activeConsent, resignedConsent));
        when(consentTokenRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of());

        ConsentCoverageQueryService.ZgodnosciView view = service.buildZgodnosci(TEAM_ID);

        // resigned member's consent must not push coverage above the active roster
        assertThat(view.coverage()).hasSize(ConsentType.values().length);
        ConsentCoverageQueryService.TypeCoverage events = coverageOf(view, ConsentType.EVENTS);
        assertThat(events.granted()).isEqualTo(1);
        assertThat(events.total()).isEqualTo(1);
        assertThat(events.percentage()).isEqualTo(100);
        assertThat(view.rows()).hasSize(1);
    }

    // === helpers ===

    private static ConsentCoverageQueryService.TypeCoverage coverageOf(
            ConsentCoverageQueryService.ZgodnosciView view, ConsentType type) {
        return view.coverage().stream()
                .filter(cov -> cov.consentType() == type)
                .findFirst()
                .orElseThrow();
    }

    private Band newBand() {
        Band band = Band.create("Test band", "test-" + (++nextId));
        assignId(band, "id", nextId);
        return band;
    }

    private Member newMember(String firstName, String lastName) {
        Member member = Member.create(firstName, lastName, LocalDate.of(2000, 1, 1), band);
        assignId(member, "id", ++nextId);
        return member;
    }

    /**
     * Unsaved entities carry id == null; assign deterministic ids the way
     * persistence would (same pattern as AdminInsightsQueryServiceTest).
     */
    private static void assignId(Object entity, String fieldName, Long id) {
        try {
            java.lang.reflect.Field field = entity.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}