package pl.michalbzowski.windband.application.query.meeting;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.michalbzowski.windband.application.dto.UpcomingItemDto;
import pl.michalbzowski.windband.application.query.event.EventQueryService;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.event.BandEvent;
import pl.michalbzowski.windband.domain.event.EventType;
import pl.michalbzowski.windband.domain.event.PaymentType;
import pl.michalbzowski.windband.domain.rehearsal.AttendanceStatus;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.member.Member;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MeetingQueryServiceTest {

    @Mock
    private RehearsalQueryService rehearsalQueryService;

    @Mock
    private EventQueryService eventQueryService;

    @InjectMocks
    private MeetingQueryService meetingQueryService;

    @Test
    void getUpcomingMeetings_mergesRehearsalsAndEvents_sortedByDateThenTime() {
        // Given
        Long teamId = 1L;
        LocalDate today = LocalDate.now();
        LocalDate tomorrow = today.plusDays(1);

        // Rehearsal tomorrow 18:00
        Rehearsal r1 = createRehearsal(1L, tomorrow, LocalTime.of(18, 0), "Sala A");
        // Event today 19:00
        BandEvent e1 = createEvent(10L, "Koncert", today, LocalTime.of(19, 0), "Rynek", EventType.CONCERT, PaymentType.FREE);
        // Rehearsal today 17:00
        Rehearsal r2 = createRehearsal(2L, today, LocalTime.of(17, 0), "Sala B");

        when(rehearsalQueryService.getUpcomingRehearsals(teamId)).thenReturn(List.of(r1, r2));
        when(eventQueryService.getUpcomingEvents(teamId)).thenReturn(List.of(e1));

        // When
        List<UpcomingItemDto> result = meetingQueryService.getUpcomingMeetings(teamId);

        // Then - sorted by date asc, then time asc
        assertThat(result).hasSize(3);
        assertThat(result.get(0).kind()).isEqualTo("REHEARSAL");
        assertThat(result.get(0).title()).isEqualTo("Próba");
        assertThat(result.get(0).date()).isEqualTo(today);
        assertThat(result.get(0).startTime()).isEqualTo(LocalTime.of(17, 0));

        assertThat(result.get(1).kind()).isEqualTo("EVENT");
        assertThat(result.get(1).title()).isEqualTo("Koncert");
        assertThat(result.get(1).date()).isEqualTo(today);
        assertThat(result.get(1).startTime()).isEqualTo(LocalTime.of(19, 0));

        assertThat(result.get(2).kind()).isEqualTo("REHEARSAL");
        assertThat(result.get(2).date()).isEqualTo(tomorrow);
    }

    @Test
    void getPastMeetings_mergesAndSortsDesc() {
        // Given
        Long teamId = 1L;
        LocalDate today = LocalDate.now();
        LocalDate yesterday = today.minusDays(1);
        LocalDate twoDaysAgo = today.minusDays(2);

        Rehearsal r1 = createRehearsal(1L, yesterday, LocalTime.of(18, 0), "Sala A");
        BandEvent e1 = createEvent(10L, "Koncert", twoDaysAgo, LocalTime.of(19, 0), "Rynek", EventType.CONCERT, PaymentType.FREE);
        Rehearsal r2 = createRehearsal(2L, twoDaysAgo, LocalTime.of(17, 0), "Sala B");

        when(rehearsalQueryService.getPastRehearsals(teamId)).thenReturn(List.of(r1, r2));
        when(eventQueryService.getPastEvents(teamId)).thenReturn(List.of(e1));

        // When
        List<UpcomingItemDto> result = meetingQueryService.getPastMeetings(teamId);

        // Then - sorted by date desc (most recent first), then time ASC (earlier first)
        assertThat(result).hasSize(3);
        assertThat(result.get(0).date()).isEqualTo(yesterday);
        assertThat(result.get(1).date()).isEqualTo(twoDaysAgo);
        assertThat(result.get(1).startTime()).isEqualTo(LocalTime.of(17, 0)); // rehearsal first (earlier time)
        assertThat(result.get(2).date()).isEqualTo(twoDaysAgo);
        assertThat(result.get(2).startTime()).isEqualTo(LocalTime.of(19, 0)); // event second (later time)
    }

    @Test
    void rehearsalWithTitleShowsItsNameInMeetingRow() {
        // GitHub Issue #356: named rehearsals must show their actual title
        // in /meetings instead of the static "Próba".
        Long teamId = 1L;
        LocalDate today = LocalDate.now();

        Rehearsal r = createRehearsal(1L, today, LocalTime.of(18, 0), "Sala A");
        r.updateTitle("Próba z akompaniamentem");

        when(rehearsalQueryService.getUpcomingRehearsals(teamId)).thenReturn(List.of(r));
        when(eventQueryService.getUpcomingEvents(teamId)).thenReturn(List.of());

        List<UpcomingItemDto> result = meetingQueryService.getUpcomingMeetings(teamId);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).kind()).isEqualTo("REHEARSAL");
        assertThat(result.get(0).title()).isEqualTo("Próba z akompaniamentem");
    }


    @Test
    void rehearsalRowShowsExactAttendancePercentageAndLabel() {
        // PIT: dokładna arytmetyka frekwencji (2 z 4 = 50%) + gałęŹ etykiety "Dziś"
        LocalDate today = LocalDate.now();
        Band band = Band.create("Test Band", "test-band");
        Rehearsal r = Rehearsal.schedule(today, LocalTime.of(18, 0), "Sala A", band);
        setField(r, 1L);
        Member m1 = newMember("Ala", band, 1L);
        Member m2 = newMember("Basia", band, 2L);
        Member m3 = newMember("Celina", band, 3L);
        Member m4 = newMember("Daniela", band, 4L);
        r.recordAttendance(m1, AttendanceStatus.PRESENT);
        r.recordAttendance(m2, AttendanceStatus.PRESENT);
        r.recordAttendance(m3, AttendanceStatus.EXCUSED);
        r.recordAttendance(m4, AttendanceStatus.NO_RESPONSE);

        when(rehearsalQueryService.getUpcomingRehearsals(1L)).thenReturn(List.of(r));
        when(eventQueryService.getUpcomingEvents(1L)).thenReturn(List.of());

        UpcomingItemDto row = meetingQueryService.getUpcomingMeetings(1L).get(0);
        assertThat(row.attendancePercentage()).isEqualTo(50);
        assertThat(row.badge()).isEqualTo("Dziś");
    }

    @Test
    void upcomingFutureRehearsalUsesRelativeLabel() {
        // PIT: gałęź negacji warunku date.isEqual(today) — przyszła data ≠ "Dziś"
        Band band = Band.create("Test Band", "test-band");
        Rehearsal r = Rehearsal.schedule(LocalDate.now().plusDays(1), LocalTime.of(18, 0), "Sala A", band);
        setField(r, 3L);

        when(rehearsalQueryService.getUpcomingRehearsals(1L)).thenReturn(List.of(r));
        when(eventQueryService.getUpcomingEvents(1L)).thenReturn(List.of());

        assertThat(meetingQueryService.getUpcomingMeetings(1L).get(0).badge()).isEqualTo("Jutro");
    }

    @Test
    void rehearsalWithoutAttendancesHasZeroPercent() {
        // PIT: granica total>0 (brak frekwencji = 0%, bez dzielenia przez zero)
        Band band = Band.create("Test Band", "test-band");
        Rehearsal r = Rehearsal.schedule(LocalDate.now().plusDays(2), LocalTime.of(18, 0), "Sala A", band);
        setField(r, 7L);

        when(rehearsalQueryService.getUpcomingRehearsals(1L)).thenReturn(List.of(r));
        when(eventQueryService.getUpcomingEvents(1L)).thenReturn(List.of());

        assertThat(meetingQueryService.getUpcomingMeetings(1L).get(0).attendancePercentage()).isEqualTo(0);
    }

    @Test
    void pastRehearsalRowKeepsCustomTitleAndPercent() {
        // PIT: gałęŹ title-or-"Próba" + % w przeszłych
        Band band = Band.create("Test Band", "test-band");
        Rehearsal r = Rehearsal.schedule(LocalDate.now().minusDays(1), LocalTime.of(18, 0), "Sala B", band);
        setField(r, 2L);
        Member m1 = newMember("Ala", band, 1L);
        Member m2 = newMember("Basia", band, 2L);
        r.recordAttendance(m1, AttendanceStatus.PRESENT);
        r.recordAttendance(m2, AttendanceStatus.EXCUSED);
        r.updateTitle("Próba generalna");

        when(rehearsalQueryService.getPastRehearsals(1L)).thenReturn(List.of(r));
        when(eventQueryService.getPastEvents(1L)).thenReturn(List.of());

        UpcomingItemDto row = meetingQueryService.getPastMeetings(1L).get(0);
        assertThat(row.title()).isEqualTo("Próba generalna");
        assertThat(row.attendancePercentage()).isEqualTo(50);
    }

    @Test
    void eventRowsShowBadgesAndFallbackSubtitle() {
        // PIT: badge FREE / PAID_SPLIT + fallback subtitle gdy lokalizacja pusta
        Band band = Band.create("Test Band", "test-band");
        BandEvent free = BandEvent.create("Koncert A", LocalDate.now(), LocalTime.of(19, 0), "",
                EventType.CONCERT, band, PaymentType.FREE, new BigDecimal("0"));
        setField(free, 11L);
        when(rehearsalQueryService.getUpcomingRehearsals(1L)).thenReturn(List.of());
        when(eventQueryService.getUpcomingEvents(1L)).thenReturn(List.of(free));

        UpcomingItemDto freeRow = meetingQueryService.getUpcomingMeetings(1L).get(0);
        assertThat(freeRow.badge()).contains("bezpłatny");
        assertThat(freeRow.subtitle()).isEqualTo("CONCERT");

        BandEvent paid = BandEvent.create("Koncert B", LocalDate.now(), LocalTime.of(19, 0), "Zał",
                EventType.CONCERT, band, PaymentType.PAID_SPLIT, new BigDecimal("10"));
        setField(paid, 12L);
        when(eventQueryService.getUpcomingEvents(1L)).thenReturn(List.of(paid));

        UpcomingItemDto paidRow = meetingQueryService.getUpcomingMeetings(1L).get(0);
        assertThat(paidRow.badge()).contains("podział");
        assertThat(paidRow.subtitle()).isEqualTo("Zał");
    }

    @Test
    void formatRelativeLabel_coversEveryBranch() {
        // PIT: warunki days<=0 / ==1 / <7 oraz fallback ISO
        MeetingQueryService svc = new MeetingQueryService(rehearsalQueryService, eventQueryService);
        LocalDate from = LocalDate.now();
        assertThat((String) ReflectionTestUtils.invokeMethod(svc, "formatRelativeLabel", from.minusDays(1), from))
                .isEqualTo("Dziś");
        assertThat((String) ReflectionTestUtils.invokeMethod(svc, "formatRelativeLabel", from, from))
                .isEqualTo("Dziś");
        assertThat((String) ReflectionTestUtils.invokeMethod(svc, "formatRelativeLabel", from.plusDays(1), from))
                .isEqualTo("Jutro");
        assertThat((String) ReflectionTestUtils.invokeMethod(svc, "formatRelativeLabel", from.plusDays(3), from))
                .isEqualTo("Za 3 dni");
        // granica: dokładnie 7 dni → ISO (mutant <=7 dałby "Za 7 dni")
        assertThat((String) ReflectionTestUtils.invokeMethod(svc, "formatRelativeLabel", from.plusDays(7), from))
                .isEqualTo(from.plusDays(7).toString());
        assertThat((String) ReflectionTestUtils.invokeMethod(svc, "formatRelativeLabel", from.plusDays(30), from))
                .isEqualTo(from.plusDays(30).toString());
    }

    @Test
    void pastEventRowFallsBackToEventTypeSubtitleWhenLocationBlank() {
        // PIT: negacje warunku lokalizacji przy wydarzeniach przeszłych
        Band band = Band.create("Test Band", "test-band");
        BandEvent ev = BandEvent.create("Wieczór kolęd", LocalDate.now().minusDays(3), LocalTime.of(19, 0), "",
                EventType.CONCERT, band, PaymentType.FREE, new BigDecimal("0"));
        setField(ev, 21L);

        when(rehearsalQueryService.getPastRehearsals(1L)).thenReturn(List.of());
        when(eventQueryService.getPastEvents(1L)).thenReturn(List.of(ev));

        UpcomingItemDto row = meetingQueryService.getPastMeetings(1L).get(0);
        assertThat(row.subtitle()).isEqualTo("CONCERT");
    }

    private static Member newMember(String first, Band band, long id) {
        Member m = Member.create(first, "T", LocalDate.now().minusYears(20), band);
        setField(m, id);
        return m;
    }

    private static void setField(Object entity, long id) {
        ReflectionTestUtils.setField(entity, "id", id);
    }

    private Rehearsal createRehearsal(Long id, LocalDate date, LocalTime time, String location) {
        Band band = Band.create("Test Band", "test-band");
        Rehearsal r = Rehearsal.schedule(date, time, location, band);
        // Set ID via reflection since it's package-private
        setId(r, id);
        // Add dummy attendances for subtitle
        Member m = Member.create("Jan", "Kowalski", LocalDate.now().minusYears(20), band);
        setId(m, 1L);
        r.recordAttendance(m, AttendanceStatus.PRESENT);
        return r;
    }

    private BandEvent createEvent(Long id, String name, LocalDate date, LocalTime time,
                                   String location, EventType type, PaymentType paymentType) {
        Band band = Band.create("Test Band", "test-band");
        BandEvent e = BandEvent.create(name, date, time, location, type, band, paymentType, BigDecimal.ZERO);
        setId(e, id);
        return e;
    }

    private void setId(Object entity, Long id) {
        try {
            var field = entity.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}