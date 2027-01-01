package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.application.dto.MemberDto;
import pl.michalbzowski.windband.application.query.member.MemberQueryService;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.event.BandEvent;
import pl.michalbzowski.windband.domain.event.EventParticipation;
import pl.michalbzowski.windband.domain.event.EventParticipationRepository;
import pl.michalbzowski.windband.domain.event.EventType;
import pl.michalbzowski.windband.domain.event.PaymentType;
import pl.michalbzowski.windband.domain.member.Member;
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
 * 2027-01-01-admin-dashboards (T5) — contract of the admin insight
 * aggregations: member counters, instrument distribution (null-safe),
 * attendance trend ordering, payment sums per event, empty/null-team states.
 * Participations are built through the BandEvent aggregate public API,
 * never through reflection.
 */
class AdminInsightsQueryServiceTest {

    private static final Long TEAM_ID = 1L;

    private MemberQueryService memberQueryService;
    private RehearsalQueryService rehearsalQueryService;
    private EventParticipationRepository participationRepository;
    private AdminInsightsQueryService service;

    @BeforeEach
    void setUp() {
        memberQueryService = mock(MemberQueryService.class);
        rehearsalQueryService = mock(RehearsalQueryService.class);
        participationRepository = mock(EventParticipationRepository.class);
        service = new AdminInsightsQueryService(
                memberQueryService, rehearsalQueryService, participationRepository);
    }

    // === Puls zespołu ===

    @Test
    void buildPulsReturnsEmptyViewWhenNoTeam() {
        AdminInsightsQueryService.PulsView view = service.buildPuls(null);

        assertThat(view.activeMembers()).isZero();
        assertThat(view.instrumentDistribution()).isEmpty();
        assertThat(view.attendanceTrend()).isEmpty();
    }

    @Test
    void buildPulsCountsMembersAndSortsInstrumentsByCountDesc() {
        when(memberQueryService.getActiveMemberCount(TEAM_ID)).thenReturn(5L);
        when(memberQueryService.getInactiveMemberCount(TEAM_ID)).thenReturn(2L);
        when(memberQueryService.getMinorCount(TEAM_ID)).thenReturn(3L);
        when(memberQueryService.getSeniorCount(TEAM_ID)).thenReturn(1L);
        when(memberQueryService.getAllActiveMembers(TEAM_ID)).thenReturn(List.of(
                memberDto("Trąbka"), memberDto("Perełki"), memberDto(null),
                memberDto("Trąbka"), memberDto("  "), memberDto(" flet ")));
        when(rehearsalQueryService.getPastRehearsals(TEAM_ID)).thenReturn(List.of());

        AdminInsightsQueryService.PulsView view = service.buildPuls(TEAM_ID);

        assertThat(view.activeMembers()).isEqualTo(5);
        assertThat(view.inactiveMembers()).isEqualTo(2);
        assertThat(view.minors()).isEqualTo(3);
        assertThat(view.seniors()).isEqualTo(1);
        // null and blank filtered out; count desc, then name asc (String order:
        // " flet " < "Perełki" because space sorts before letters)
        assertThat(view.instrumentDistribution())
                .extracting(AdminInsightsQueryService.InstrumentCount::instrument)
                .containsExactly("Trąbka", " flet ", "Perełki");
        assertThat(view.instrumentDistribution().get(0).count()).isEqualTo(2);
    }

    @Test
    void buildPulsAttendanceTrendIsChronologicalAndPercentComputed() {
        Band band = newBand();
        Rehearsal older = Rehearsal.schedule(LocalDate.now().minusDays(14),
                LocalTime.of(18, 0), "OS", band);
        Rehearsal newer = Rehearsal.schedule(LocalDate.now().minusDays(1),
                LocalTime.of(18, 0), "OS", band);
        Member present = newMember("Jan", "Kowalski", band);
        Member absent = newMember("Anna", "Nowak", band);
        older.recordAttendance(present, AttendanceStatus.PRESENT);
        older.recordAttendance(absent, AttendanceStatus.UNEXCUSED);
        newer.recordAttendance(present, AttendanceStatus.UNEXCUSED);

        when(memberQueryService.getActiveMemberCount(TEAM_ID)).thenReturn(1L);
        when(memberQueryService.getInactiveMemberCount(TEAM_ID)).thenReturn(0L);
        when(memberQueryService.getMinorCount(TEAM_ID)).thenReturn(0L);
        when(memberQueryService.getSeniorCount(TEAM_ID)).thenReturn(0L);
        when(memberQueryService.getAllActiveMembers(TEAM_ID)).thenReturn(List.of());
        // repository returns most-recent-first; aggregation must flip to chronological
        when(rehearsalQueryService.getPastRehearsals(TEAM_ID)).thenReturn(List.of(newer, older));

        AdminInsightsQueryService.PulsView view = service.buildPuls(TEAM_ID);

        assertThat(view.attendanceTrend()).hasSize(2);
        assertThat(view.attendanceTrend().get(0).date()).isEqualTo(older.getDate());
        assertThat(view.attendanceTrend().get(1).date()).isEqualTo(newer.getDate());
        assertThat(view.attendanceTrend().get(0).present()).isEqualTo(1);
        assertThat(view.attendanceTrend().get(0).total()).isEqualTo(2);
        // total=2 rozstrzyga dzielenie od mnożenia (mutant PIT): 1/2 => 50, nie 200
        assertThat(view.attendanceTrend().get(0).percentage()).isEqualTo(50);
    }

    // === Wpływy i rozliczenia ===

    @Test
    void buildWplywyReturnsEmptyViewWhenNoTeamOrNoParticipations() {
        assertThat(service.buildWplywy(null).events()).isEmpty();
        assertThat(service.buildWplywy(null).totalCollected()).isEqualByComparingTo(BigDecimal.ZERO);

        when(participationRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of());
        AdminInsightsQueryService.WplywyView view = service.buildWplywy(TEAM_ID);
        assertThat(view.events()).isEmpty();
        assertThat(view.totalPaidCount()).isZero();
    }

    @Test
    void buildWplywySumsPaidAndPendingPerEventAndGlobally() {
        Band band = newBand();
        BandEvent concert = newEvent("Koncert", LocalDate.now().plusDays(7), band,
                PaymentType.PAID_SPLIT, new BigDecimal("50.00"));
        BandEvent other = newEvent("Accademia", LocalDate.now().plusDays(30), band,
                PaymentType.PAID_TO_TEAM, new BigDecimal("30.00"));

        Member m1 = newMember("Jan", "Kowalski", band);
        Member m2 = newMember("Anna", "Nowak", band);

        concert.inviteMember(m1);
        concert.inviteMember(m2);
        concert.recordPayment(m1, new BigDecimal("50.00"));
        concert.markPaymentPaid(m1);
        // m2 has NO participation payment recorded -> NOT_APPLICABLE, counted nowhere

        other.inviteMember(m1);
        other.recordPayment(m1, new BigDecimal("30.00"));
        other.markPaymentPaid(m1);

        List<EventParticipation> all = new ArrayList<>(concert.getParticipations());
        all.addAll(other.getParticipations());
        when(participationRepository.findAllByBandId(TEAM_ID)).thenReturn(all);

        AdminInsightsQueryService.WplywyView view = service.buildWplywy(TEAM_ID);

        assertThat(view.events()).hasSize(2);
        // sorted by date desc — the later event first
        assertThat(view.events().get(0).eventName()).isEqualTo("Accademia");
        assertThat(view.events().get(1).eventName()).isEqualTo("Koncert");

        AdminInsightsQueryService.EventPayments concertRow = view.events().get(1);
        assertThat(concertRow.paidCount()).isEqualTo(1);
        assertThat(concertRow.collected()).isEqualByComparingTo(new BigDecimal("50.00"));
        assertThat(concertRow.pendingCount()).isZero();
        assertThat(concertRow.pendingAmount()).isEqualByComparingTo(BigDecimal.ZERO);

        assertThat(view.totalPaidCount()).isEqualTo(2);
        assertThat(view.totalCollected()).isEqualByComparingTo(new BigDecimal("80.00"));
        assertThat(view.totalPendingCount()).isZero();
        assertThat(view.totalPendingAmount()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void buildWplywyCountsPendingAndIgnoresNullAmounts() {
        Band band = newBand();
        BandEvent event = newEvent("Koncert", LocalDate.now().plusDays(7), band,
                PaymentType.PAID_SPLIT, null);
        Member m1 = newMember("Jan", "Kowalski", band);

        event.inviteMember(m1);
        event.recordPayment(m1, new BigDecimal("40.00")); // PENDING

        when(participationRepository.findAllByBandId(TEAM_ID))
                .thenReturn(new ArrayList<>(event.getParticipations()));

        AdminInsightsQueryService.WplywyView view = service.buildWplywy(TEAM_ID);

        assertThat(view.totalPendingCount()).isEqualTo(1);
        assertThat(view.totalPendingAmount()).isEqualByComparingTo(new BigDecimal("40.00"));
        assertThat(view.totalPaidCount()).isZero();
        assertThat(view.totalCollected()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // === helpers ===

    private static MemberDto memberDto(String primaryInstrument) {
        return new MemberDto(1L, "Jan", "Kowalski", LocalDate.of(2000, 1, 1),
                26, false, false, "jan@example.com", null, true,
                primaryInstrument, List.of(), null, null, null, null, false);
    }

    private static long nextId = 1000L;

    /**
     * Unsaved entities carry id == null; Member uses @EqualsAndHashCode(of = "id")
     * so two unsaved members compare equal and groupingBy chokes on null keys.
     * Assign deterministic ids the way persistence would.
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

    private static Band newBand() {
        Band band = Band.create("Test band", "test-" + (++nextId));
        assignId(band, "id", nextId);
        return band;
    }

    private static Member newMember(String firstName, String lastName, Band band) {
        Member member = Member.create(firstName, lastName, LocalDate.of(2000, 1, 1), band);
        assignId(member, "id", ++nextId);
        return member;
    }

    private static BandEvent newEvent(String name, LocalDate date, Band band,
                                       PaymentType paymentType, BigDecimal amount) {
        BandEvent event = BandEvent.create(name, date, LocalTime.of(19, 0),
                null, EventType.CONCERT, band, paymentType, amount);
        assignId(event, "id", ++nextId);
        return event;
    }
}