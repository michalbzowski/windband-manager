package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.member.Member;
import pl.michalbzowski.windband.domain.rehearsal.AttendanceStatus;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-band (T2) — contract of the "Frekwencja prób"
 * dashboard aggregation: rolling 6-month window, member × month heatmap,
 * TOP/WORST rankings and planned-vs-held counters. Entities are built
 * through aggregate factories, never through reflection (except id assignment).
 */
class AttendanceHeatmapQueryServiceTest {

    private static final Long TEAM_ID = 1L;

    private RehearsalQueryService rehearsalQueryService;
    private AttendanceHeatmapQueryService service;
    private Band band;
    private long nextId;

    @BeforeEach
    void setUp() {
        rehearsalQueryService = mock(RehearsalQueryService.class);
        service = new AttendanceHeatmapQueryService(rehearsalQueryService);
        band = newBand();
        nextId = 1000L;
    }

    @Test
    void buildFrekwencjaReturnsEmptyViewWhenNoTeam() {
        AttendanceHeatmapQueryService.FrekwencjaView view = service.buildFrekwencja(null);

        assertThat(view.months()).isEmpty();
        assertThat(view.rows()).isEmpty();
        assertThat(view.worstAbsences()).isEmpty();
        assertThat(view.topAttendance()).isEmpty();
        assertThat(view.plannedRehearsals()).isZero();
        assertThat(view.heldRehearsals()).isZero();
        assertThat(view.avgAttendancePercentage()).isZero();
    }

    @Test
    void buildFrekwencjaBuildsHeatmapRowsRankingsAndCounters() {
        Member anna = newMember("Anna", "Nowak");
        Member jan = newMember("Jan", "Kowalski");
        Rehearsal held = rehearsal(LocalDate.now());
        held.recordAttendance(jan, AttendanceStatus.PRESENT);
        held.recordAttendance(anna, AttendanceStatus.UNEXCUSED);
        Rehearsal upcoming = rehearsal(LocalDate.now().plusDays(7));

        when(rehearsalQueryService.getPastRehearsals(TEAM_ID)).thenReturn(List.of(held));
        when(rehearsalQueryService.getUpcomingRehearsals(TEAM_ID)).thenReturn(List.of(upcoming));

        AttendanceHeatmapQueryService.FrekwencjaView view = service.buildFrekwencja(TEAM_ID);

        assertThat(view.months()).hasSize(AttendanceHeatmapQueryService.HEATMAP_MONTHS);
        assertThat(view.months().get(AttendanceHeatmapQueryService.HEATMAP_MONTHS - 1))
                .isEqualTo(YearMonth.now());
        // rows sorted by member name asc: Anna before Jan
        assertThat(view.rows()).hasSize(2);
        assertThat(view.rows().get(0).memberName()).isEqualTo("Anna Nowak");
        assertThat(view.rows().get(1).memberName()).isEqualTo("Jan Kowalski");

        AttendanceHeatmapQueryService.MemberHeatmapRow annaRow = view.rows().get(0);
        assertThat(annaRow.totalPresent()).isZero();
        assertThat(annaRow.totalUnexcused()).isEqualTo(1);
        // 0 present out of 1 record => 0%
        assertThat(annaRow.percentage()).isZero();

        AttendanceHeatmapQueryService.MemberHeatmapRow janRow = view.rows().get(1);
        assertThat(janRow.totalPresent()).isEqualTo(1);
        assertThat(janRow.percentage()).isEqualTo(100);

        assertThat(view.worstAbsences()).extracting(
                AttendanceHeatmapQueryService.MemberHeatmapRow::memberName)
                .containsExactly("Anna Nowak");
        assertThat(view.topAttendance()).extracting(
                AttendanceHeatmapQueryService.MemberHeatmapRow::memberName)
                .containsExactly("Jan Kowalski");
        assertThat(view.plannedRehearsals()).isEqualTo(1);
        assertThat(view.heldRehearsals()).isEqualTo(1);
        // 1 present out of 2 records in the window => 50%
        assertThat(view.avgAttendancePercentage()).isEqualTo(50);
    }

    @Test
    void buildFrekwencjaCountsEveryAttendanceStatus() {
        // Rehearsal.recordAttendance dedupes per member (unique rehearsal+member),
        // so each status needs its own member. Two rehearsals inside the same
        // month give Piotr and Ola multi-count cells (present+excused /
        // present+noResponse), which pins the per-status counters.
        Member present = newMember("Piotr", "Wiśniewski");
        Member excused = newMember("Ola", "Duda");
        Member unexcused = newMember("Maja", "Sowa");
        Member noResponse = newMember("Kaja", "Lis");
        Rehearsal first = rehearsal(LocalDate.now().withDayOfMonth(1));
        Rehearsal second = rehearsal(LocalDate.now().withDayOfMonth(2));
        Rehearsal third = rehearsal(LocalDate.now().withDayOfMonth(3));
        Rehearsal fourth = rehearsal(LocalDate.now().withDayOfMonth(4));
        first.recordAttendance(present, AttendanceStatus.PRESENT);
        first.recordAttendance(excused, AttendanceStatus.PRESENT);
        first.recordAttendance(unexcused, AttendanceStatus.UNEXCUSED);
        first.recordAttendance(noResponse, AttendanceStatus.NO_RESPONSE);
        second.recordAttendance(present, AttendanceStatus.EXCUSED);
        second.recordAttendance(excused, AttendanceStatus.EXCUSED);
        third.recordAttendance(excused, AttendanceStatus.UNEXCUSED);
        // Ola's fourth record gives her cell all four counters nonzero, so the
        // row-total sum (present+excused+unexcused+noResponse) is observable
        fourth.recordAttendance(excused, AttendanceStatus.NO_RESPONSE);

        when(rehearsalQueryService.getPastRehearsals(TEAM_ID))
                .thenReturn(List.of(first, second, third, fourth));
        when(rehearsalQueryService.getUpcomingRehearsals(TEAM_ID)).thenReturn(List.of());

        AttendanceHeatmapQueryService.FrekwencjaView view = service.buildFrekwencja(TEAM_ID);

        assertThat(view.rows()).hasSize(4);
        // 2 present out of 8 records => 25%
        assertThat(view.avgAttendancePercentage()).isEqualTo(25);
        assertThat(view.heldRehearsals()).isEqualTo(4);
        // rows sorted by member name: Kaja, Maja, Ola, Piotr
        assertThat(view.rows()).extracting(
                AttendanceHeatmapQueryService.MemberHeatmapRow::memberName)
                .containsExactly("Kaja Lis", "Maja Sowa", "Ola Duda", "Piotr Wiśniewski");
        // Maja and Ola each have one unexcused record; tie broken by name
        assertThat(view.worstAbsences()).extracting(
                AttendanceHeatmapQueryService.MemberHeatmapRow::memberName)
                .containsExactly("Maja Sowa", "Ola Duda");
        // Piotr and Ola each have 1 present record; tie broken by name
        assertThat(view.topAttendance()).extracting(
                AttendanceHeatmapQueryService.MemberHeatmapRow::memberName)
                .containsExactly("Ola Duda", "Piotr Wiśniewski");

        // multi-count cells pin the per-status counters (excused / noResponse)
        YearMonth month = YearMonth.from(first.getDate());
        AttendanceHeatmapQueryService.MemberHeatmapRow olaRow = view.rows().get(2);
        AttendanceHeatmapQueryService.MonthCell olaCell = cellOf(olaRow, month);
        assertThat(olaCell.present()).isEqualTo(1);
        assertThat(olaCell.excused()).isEqualTo(1);
        assertThat(olaCell.unexcused()).isEqualTo(1);
        assertThat(olaCell.noResponse()).isEqualTo(1);
        assertThat(olaCell.percentage()).isEqualTo(25);
        AttendanceHeatmapQueryService.MemberHeatmapRow piotrRow = view.rows().get(3);
        AttendanceHeatmapQueryService.MonthCell piotrCell = cellOf(piotrRow, month);
        assertThat(piotrCell.present()).isEqualTo(1);
        assertThat(piotrCell.excused()).isEqualTo(1);
        assertThat(piotrCell.percentage()).isEqualTo(50);
    }

    @Test
    void buildFrekwencjaExcludesRehearsalsOlderThanWindow() {
        Member member = newMember("Ewa", "Zając");
        Rehearsal old = rehearsal(LocalDate.now().minusDays(400));
        old.recordAttendance(member, AttendanceStatus.PRESENT);
        Rehearsal recent = rehearsal(LocalDate.now().minusDays(10));
        recent.recordAttendance(member, AttendanceStatus.PRESENT);

        // repository returns most-recent-first; window filter must drop the old one
        when(rehearsalQueryService.getPastRehearsals(TEAM_ID))
                .thenReturn(List.of(recent, old));
        when(rehearsalQueryService.getUpcomingRehearsals(TEAM_ID)).thenReturn(List.of());

        AttendanceHeatmapQueryService.FrekwencjaView view = service.buildFrekwencja(TEAM_ID);

        assertThat(view.heldRehearsals()).isEqualTo(1);
        assertThat(view.rows()).hasSize(1);
        assertThat(view.rows().get(0).totalPresent()).isEqualTo(1);
    }

    @Test
    void buildFrekwencjaAlignsCellsToMonthColumns() {
        Member member = newMember("Klaudia", "Sowa");
        Rehearsal twoMonthsAgo = rehearsal(LocalDate.now().minusMonths(2));
        twoMonthsAgo.recordAttendance(member, AttendanceStatus.PRESENT);

        when(rehearsalQueryService.getPastRehearsals(TEAM_ID))
                .thenReturn(List.of(twoMonthsAgo));
        when(rehearsalQueryService.getUpcomingRehearsals(TEAM_ID)).thenReturn(List.of());

        AttendanceHeatmapQueryService.FrekwencjaView view = service.buildFrekwencja(TEAM_ID);

        AttendanceHeatmapQueryService.MemberHeatmapRow row = view.rows().get(0);
        assertThat(row.cells()).hasSize(AttendanceHeatmapQueryService.HEATMAP_MONTHS);
        int column = view.months().indexOf(YearMonth.from(twoMonthsAgo.getDate()));
        assertThat(column).isGreaterThanOrEqualTo(0);
        assertThat(row.cells().get(column).month()).isEqualTo(YearMonth.from(twoMonthsAgo.getDate()));
        assertThat(row.cells().get(column).present()).isEqualTo(1);
        assertThat(row.cells().get(column).percentage()).isEqualTo(100);
        // months without records show 0% but the column still exists
        assertThat(row.cells().get(0).percentage()).isZero();
    }

    // === helpers ===

    private Rehearsal rehearsal(LocalDate date) {
        return Rehearsal.schedule(date, LocalTime.of(18, 0), "OS", band);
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

    private static AttendanceHeatmapQueryService.MonthCell cellOf(
            AttendanceHeatmapQueryService.MemberHeatmapRow row, YearMonth month) {
        return row.cells().stream()
                .filter(cell -> cell.month().equals(month))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Brak komórki heatmapy dla " + month));
    }
}