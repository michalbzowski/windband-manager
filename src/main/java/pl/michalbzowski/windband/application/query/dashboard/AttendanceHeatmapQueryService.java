package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.member.Member;
import pl.michalbzowski.windband.domain.rehearsal.Attendance;
import pl.michalbzowski.windband.domain.rehearsal.AttendanceStatus;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregation backend for the "Frekwencja prób" admin dashboard: member × month
 * attendance heatmap over a rolling window, TOP/WORST absence rankings and a
 * planned-vs-held rehearsal counter. All aggregation happens here — the template
 * only renders flat DTO records.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttendanceHeatmapQueryService {

    /** Rolling window size in months, current month included. */
    static final int HEATMAP_MONTHS = 6;
    private static final int RANKING_SIZE = 5;

    private final RehearsalQueryService rehearsalQueryService;

    /** One heatmap column: a member's attendance counts inside a single month. */
    public record MonthCell(YearMonth month, int present, int excused, int unexcused,
                            int noResponse, int percentage) {}

    /** One heatmap row: a member across the whole window. */
    public record MemberHeatmapRow(Long memberId, String memberName, List<MonthCell> cells,
                                    int totalPresent, int totalUnexcused, int percentage) {}

    /** Flat view for the frekwencja template. */
    public record FrekwencjaView(List<YearMonth> months, List<MemberHeatmapRow> rows,
                                  List<MemberHeatmapRow> worstAbsences,
                                  List<MemberHeatmapRow> topAttendance,
                                  long plannedRehearsals, long heldRehearsals,
                                  int avgAttendancePercentage) {

        public static FrekwencjaView empty() {
            return new FrekwencjaView(List.of(), List.of(), List.of(), List.of(), 0, 0, 0);
        }
    }

    public FrekwencjaView buildFrekwencja(Long teamId) {
        if (teamId == null) {
            return FrekwencjaView.empty();
        }
        List<YearMonth> months = recentMonths();
        LocalDate windowStart = months.get(0).atDay(1);

        List<Rehearsal> held = rehearsalQueryService.getPastRehearsals(teamId).stream()
                .filter(rehearsal -> rehearsal.getDate() != null)
                .filter(rehearsal -> !rehearsal.getDate().isBefore(windowStart))
                .toList();
        long planned = rehearsalQueryService.getUpcomingRehearsals(teamId).size();

        Map<Long, String> memberNames = new LinkedHashMap<>();
        Map<Long, Map<YearMonth, int[]>> countsByMember = new LinkedHashMap<>();
        long totalPresent = 0;
        long totalRecords = 0;

        for (Rehearsal rehearsal : held) {
            for (Attendance attendance : rehearsal.getAttendances()) {
                Member member = attendance.getMember();
                if (member == null || member.getId() == null) {
                    continue;
                }
                memberNames.putIfAbsent(member.getId(), memberName(member));
                int[] counts = countsByMember
                        .computeIfAbsent(member.getId(), key -> newCountsByMonth(months))
                        .computeIfAbsent(YearMonth.from(rehearsal.getDate()), key -> new int[4]);
                bump(counts, attendance.getStatus());
                if (attendance.getStatus() == AttendanceStatus.PRESENT) {
                    totalPresent++;
                }
                totalRecords++;
            }
        }

        List<MemberHeatmapRow> rows = countsByMember.entrySet().stream()
                .map(entry -> toRow(entry.getKey(), memberNames.get(entry.getKey()),
                        entry.getValue(), months))
                .sorted(Comparator.comparing(MemberHeatmapRow::memberName,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();

        List<MemberHeatmapRow> worst = rows.stream()
                .filter(row -> row.totalUnexcused() > 0)
                .sorted(Comparator.comparingInt(MemberHeatmapRow::totalUnexcused).reversed()
                        .thenComparing(MemberHeatmapRow::memberName,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .limit(RANKING_SIZE)
                .toList();
        List<MemberHeatmapRow> top = rows.stream()
                .filter(row -> row.totalPresent() > 0)
                .sorted(Comparator.comparingInt(MemberHeatmapRow::totalPresent).reversed()
                        .thenComparing(MemberHeatmapRow::memberName,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .limit(RANKING_SIZE)
                .toList();

        int avg = percentage(totalPresent, totalRecords);
        return new FrekwencjaView(months, rows, worst, top, planned, held.size(), avg);
    }

    private static List<YearMonth> recentMonths() {
        YearMonth current = YearMonth.now();
        List<YearMonth> months = new ArrayList<>(HEATMAP_MONTHS);
        for (int offset = HEATMAP_MONTHS - 1; offset >= 0; offset--) {
            months.add(current.minusMonths(offset));
        }
        return months;
    }

    private static Map<YearMonth, int[]> newCountsByMonth(List<YearMonth> months) {
        Map<YearMonth, int[]> counts = new LinkedHashMap<>();
        for (YearMonth month : months) {
            counts.put(month, new int[4]);
        }
        return counts;
    }

    private static void bump(int[] counts, AttendanceStatus status) {
        switch (status) {
            case PRESENT -> counts[0]++;
            case EXCUSED -> counts[1]++;
            case UNEXCUSED -> counts[2]++;
            case NO_RESPONSE -> counts[3]++;
            default -> throw new IllegalStateException(
                    "Nieobsługiwany status frekwencji: " + status);
        }
    }

    private static MemberHeatmapRow toRow(Long memberId, String memberName,
                                           Map<YearMonth, int[]> countsByMonth,
                                           List<YearMonth> months) {
        List<MonthCell> cells = new ArrayList<>(months.size());
        int totalPresent = 0;
        int totalUnexcused = 0;
        int totalRecords = 0;
        for (YearMonth month : months) {
            int[] counts = countsByMonth.getOrDefault(month, new int[4]);
            int present = counts[0];
            int excused = counts[1];
            int unexcused = counts[2];
            int noResponse = counts[3];
            int total = present + excused + unexcused + noResponse;
            cells.add(new MonthCell(month, present, excused, unexcused, noResponse,
                    percentage(present, total)));
            totalPresent += present;
            totalUnexcused += unexcused;
            totalRecords += total;
        }
        return new MemberHeatmapRow(memberId, memberName, cells, totalPresent, totalUnexcused,
                percentage(totalPresent, totalRecords));
    }

    private static String memberName(Member member) {
        String first = member.getFirstName() == null ? "" : member.getFirstName();
        String last = member.getLastName() == null ? "" : member.getLastName();
        return (first + " " + last).trim();
    }

    private static int percentage(long part, long total) {
        return total > 0 ? (int) Math.round(part * 100.0 / total) : 0;
    }
}