package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.dto.MemberDto;
import pl.michalbzowski.windband.application.query.member.MemberQueryService;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.event.EventParticipation;
import pl.michalbzowski.windband.domain.event.EventParticipationRepository;
import pl.michalbzowski.windband.domain.event.PaymentStatus;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Aggregation backend for the admin insight dashboards (Puls zespołu,
 * Wpływy i rozliczenia). All aggregation happens here — templates only
 * render flat DTO records, never lazy entities (open-in-view is false).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminInsightsQueryService {

    private static final int ATTENDANCE_TREND_SIZE = 10;

    private final MemberQueryService memberQueryService;
    private final RehearsalQueryService rehearsalQueryService;
    private final EventParticipationRepository participationRepository;

    // === Puls zespołu ===

    public record InstrumentCount(String instrument, long count) {}

    public record AttendancePoint(Long rehearsalId, String title, LocalDate date,
                                  int present, int total, int percentage) {}

    public record PulsView(long activeMembers, long inactiveMembers, long minors, long seniors,
                           List<InstrumentCount> instrumentDistribution,
                           List<AttendancePoint> attendanceTrend) {

        public static PulsView empty() {
            return new PulsView(0, 0, 0, 0, List.of(), List.of());
        }
    }

    public PulsView buildPuls(Long teamId) {
        if (teamId == null) {
            return PulsView.empty();
        }
        long active = memberQueryService.getActiveMemberCount(teamId);
        long inactive = memberQueryService.getInactiveMemberCount(teamId);
        long minors = memberQueryService.getMinorCount(teamId);
        long seniors = memberQueryService.getSeniorCount(teamId);

        // Filter nulls BEFORE groupingBy — null keys would throw NPE (see skill pitfalls).
        List<InstrumentCount> distribution = memberQueryService.getAllActiveMembers(teamId).stream()
                .map(MemberDto::primaryInstrument)
                .filter(Objects::nonNull)
                .filter(instrument -> !instrument.isBlank())
                .collect(Collectors.groupingBy(instrument -> instrument, Collectors.counting()))
                .entrySet().stream()
                .map(entry -> new InstrumentCount(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingLong(InstrumentCount::count).reversed()
                        .thenComparing(InstrumentCount::instrument))
                .collect(Collectors.toList());

        // Past rehearsals come most-recent-first; flip to chronological for the trend.
        List<AttendancePoint> trend = rehearsalQueryService.getPastRehearsals(teamId).stream()
                .limit(ATTENDANCE_TREND_SIZE)
                .sorted(Comparator.comparing(Rehearsal::getDate))
                .map(AdminInsightsQueryService::toAttendancePoint)
                .collect(Collectors.toList());

        return new PulsView(active, inactive, minors, seniors, distribution, trend);
    }

    private static AttendancePoint toAttendancePoint(Rehearsal rehearsal) {
        int total = rehearsal.getAttendances().size();
        int present = (int) rehearsal.getPresentCount();
        int percentage = total > 0 ? (int) Math.round(present * 100.0 / total) : 0;
        String title = rehearsal.getTitle() == null || rehearsal.getTitle().isBlank()
                ? "Próba" : rehearsal.getTitle();
        return new AttendancePoint(rehearsal.getId(), title, rehearsal.getDate(),
                present, total, percentage);
    }

    // === Wpływy i rozliczenia ===

    public record EventPayments(Long eventId, String eventName, LocalDate eventDate,
                                long paidCount, BigDecimal collected,
                                long pendingCount, BigDecimal pendingAmount) {}

    public record WplywyView(List<EventPayments> events,
                             long totalPaidCount, BigDecimal totalCollected,
                             long totalPendingCount, BigDecimal totalPendingAmount) {

        public static WplywyView empty() {
            return new WplywyView(List.of(), 0, BigDecimal.ZERO, 0, BigDecimal.ZERO);
        }
    }

    public WplywyView buildWplywy(Long teamId) {
        if (teamId == null) {
            return WplywyView.empty();
        }
        List<EventParticipation> participations = participationRepository.findAllByBandId(teamId);
        if (participations.isEmpty()) {
            return WplywyView.empty();
        }

        Map<Long, List<EventParticipation>> byEvent = participations.stream()
                .collect(Collectors.groupingBy(participation -> participation.getBandEvent().getId()));

        List<EventPayments> events = byEvent.values().stream()
                .map(AdminInsightsQueryService::summarizeEvent)
                .sorted(Comparator.comparing(EventPayments::eventDate).reversed())
                .collect(Collectors.toList());

        long totalPaidCount = events.stream().mapToLong(EventPayments::paidCount).sum();
        long totalPendingCount = events.stream().mapToLong(EventPayments::pendingCount).sum();
        BigDecimal totalCollected = events.stream()
                .map(EventPayments::collected)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalPendingAmount = events.stream()
                .map(EventPayments::pendingAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new WplywyView(events, totalPaidCount, totalCollected,
                totalPendingCount, totalPendingAmount);
    }

    private static EventPayments summarizeEvent(List<EventParticipation> eventParticipations) {
        EventParticipation first = eventParticipations.get(0);
        long paidCount = eventParticipations.stream()
                .filter(participation -> participation.getPaymentStatus() == PaymentStatus.PAID)
                .count();
        long pendingCount = eventParticipations.stream()
                .filter(participation -> participation.getPaymentStatus() == PaymentStatus.PENDING)
                .count();
        BigDecimal collected = sumAmounts(eventParticipations, PaymentStatus.PAID);
        BigDecimal pendingAmount = sumAmounts(eventParticipations, PaymentStatus.PENDING);
        return new EventPayments(first.getBandEvent().getId(),
                first.getBandEvent().getName(),
                first.getBandEvent().getDate(),
                paidCount, collected, pendingCount, pendingAmount);
    }

    private static BigDecimal sumAmounts(List<EventParticipation> participations, PaymentStatus status) {
        return participations.stream()
                .filter(participation -> participation.getPaymentStatus() == status)
                .map(EventParticipation::getPaymentAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}