package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.event.BandEvent;
import pl.michalbzowski.windband.domain.event.EventParticipation;
import pl.michalbzowski.windband.domain.event.EventParticipationRepository;
import pl.michalbzowski.windband.domain.event.EventType;
import pl.michalbzowski.windband.domain.event.PaymentType;
import pl.michalbzowski.windband.domain.member.Member;
import pl.michalbzowski.windband.domain.member.MemberRepository;
import pl.michalbzowski.windband.domain.rehearsal.AttendanceStatus;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-system (T5) — contract of the "Porównanie zespołów"
 * dashboard (#10): one sorted row per band with active-member count,
 * attendance percentage and paid/pending finance sums.
 */
class BandComparisonQueryServiceTest {

    private BandRepository bandRepository;
    private MemberRepository memberRepository;
    private RehearsalQueryService rehearsalQueryService;
    private EventParticipationRepository eventParticipationRepository;
    private BandComparisonQueryService service;
    private long nextId;

    @BeforeEach
    void setUp() {
        bandRepository = mock(BandRepository.class);
        memberRepository = mock(MemberRepository.class);
        rehearsalQueryService = mock(RehearsalQueryService.class);
        eventParticipationRepository = mock(EventParticipationRepository.class);
        service = new BandComparisonQueryService(bandRepository, memberRepository,
                rehearsalQueryService, eventParticipationRepository);
        nextId = 1000L;
    }

    @Test
    void buildComparisonReturnsEmptyViewWhenNoBands() {
        when(bandRepository.findAll()).thenReturn(List.of());

        BandComparisonQueryService.BandComparisonView view = service.buildComparison();

        assertThat(view.rows()).isEmpty();
    }

    @Test
    void buildComparisonComparesBandsByMembersAttendanceAndFinances() {
        Band alpha = newBand("Alpha Band");
        Band beta = newBand("Beta Band");
        // unordered input — the service must sort rows by band name
        when(bandRepository.findAll()).thenReturn(List.of(beta, alpha));

        Member anna = newMember(alpha);
        Member jan = newMember(alpha);
        Member ola = newMember(beta);
        Member ewa = newMember(beta);
        when(memberRepository.findAllActiveByBandId(alpha.getId())).thenReturn(List.of(anna, jan));
        when(memberRepository.findAllActiveByBandId(beta.getId())).thenReturn(List.of(ola, ewa));

        // Beta: one held rehearsal with 3 PRESENT + 1 EXCUSED → 75.0%
        Rehearsal held = Rehearsal.schedule(LocalDate.now(), LocalTime.of(18, 0), "sala", beta);
        held.recordAttendance(ola, AttendanceStatus.PRESENT);
        held.recordAttendance(ewa, AttendanceStatus.PRESENT);
        held.recordAttendance(anna, AttendanceStatus.PRESENT);
        held.recordAttendance(jan, AttendanceStatus.EXCUSED);
        when(rehearsalQueryService.getAllRehearsals(beta.getId())).thenReturn(List.of(held));
        when(rehearsalQueryService.getAllRehearsals(alpha.getId())).thenReturn(List.of());

        // Finances: Beta has PAID 50.00 + PENDING 30.00; Alpha has none.
        BandEvent concert = BandEvent.create("Koncert", LocalDate.now(), LocalTime.of(19, 0),
                null, EventType.CONCERT, beta, PaymentType.PAID_TO_TEAM, new BigDecimal("50.00"));
        assignId(concert, "id", ++nextId);
        concert.inviteMember(ola);
        concert.recordPayment(ola, new BigDecimal("50.00"));
        concert.markPaymentPaid(ola);
        concert.inviteMember(ewa);
        concert.recordPayment(ewa, new BigDecimal("30.00")); // stays PENDING
        List<EventParticipation> betaParticipations = new ArrayList<>(concert.getParticipations());
        when(eventParticipationRepository.findAllByBandId(beta.getId())).thenReturn(betaParticipations);
        when(eventParticipationRepository.findAllByBandId(alpha.getId())).thenReturn(List.of());

        BandComparisonQueryService.BandComparisonView view = service.buildComparison();

        assertThat(view.rows()).extracting(BandComparisonQueryService.BandRow::bandName)
                .containsExactly("Alpha Band", "Beta Band");

        BandComparisonQueryService.BandRow alphaRow = view.rows().get(0);
        assertThat(alphaRow.activeMembers()).isEqualTo(2);
        assertThat(alphaRow.attendancePercentage()).isZero();
        assertThat(alphaRow.collected()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(alphaRow.pending()).isEqualByComparingTo(BigDecimal.ZERO);

        BandComparisonQueryService.BandRow betaRow = view.rows().get(1);
        assertThat(betaRow.activeMembers()).isEqualTo(2);
        assertThat(betaRow.attendancePercentage()).isEqualTo(75.0);
        assertThat(betaRow.collected()).isEqualByComparingTo("50.00");
        assertThat(betaRow.pending()).isEqualByComparingTo("30.00");
    }

    private Band newBand(String name) {
        Band band = Band.create(name, "slug-" + (++nextId));
        assignId(band, "id", nextId);
        return band;
    }

    private Member newMember(Band band) {
        Member member = Member.create("Imie" + (++nextId), "Nazwisko" + nextId,
                LocalDate.of(2000, 1, 1), band);
        assignId(member, "id", ++nextId);
        return member;
    }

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