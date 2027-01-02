package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.query.rehearsal.RehearsalQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.event.EventParticipation;
import pl.michalbzowski.windband.domain.event.EventParticipationRepository;
import pl.michalbzowski.windband.domain.event.PaymentStatus;
import pl.michalbzowski.windband.domain.member.MemberRepository;
import pl.michalbzowski.windband.domain.rehearsal.AttendanceStatus;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Aggregation backend for the "Porównanie zespołów" system dashboard (#10):
 * one row per band — active members, attendance rate and collected/pending
 * finances. System-level view across all bands (no team scoping).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BandComparisonQueryService {

    private final BandRepository bandRepository;
    private final MemberRepository memberRepository;
    private final RehearsalQueryService rehearsalQueryService;
    private final EventParticipationRepository eventParticipationRepository;

    /** One band row — flat DTO for the template. */
    public record BandRow(String bandName, long activeMembers, double attendancePercentage,
                          BigDecimal collected, BigDecimal pending) {}

    /** Flat view for the zespoly template. */
    public record BandComparisonView(List<BandRow> rows) {

        public static BandComparisonView empty() {
            return new BandComparisonView(List.of());
        }
    }

    public BandComparisonView buildComparison() {
        List<Band> bands = bandRepository.findAll();
        if (bands.isEmpty()) {
            return BandComparisonView.empty();
        }
        List<BandRow> rows = bands.stream()
                .map(band -> new BandRow(band.getName(),
                        memberRepository.findAllActiveByBandId(band.getId()).size(),
                        attendancePercentage(band.getId()),
                        sumPayments(band.getId(), PaymentStatus.PAID),
                        sumPayments(band.getId(), PaymentStatus.PENDING)))
                .sorted(Comparator.comparing(BandRow::bandName,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        return new BandComparisonView(rows);
    }

    private double attendancePercentage(Long bandId) {
        List<Rehearsal> rehearsals = rehearsalQueryService.getAllRehearsals(bandId);
        long total = rehearsals.stream()
                .mapToLong(rehearsal -> rehearsal.getAttendances().size())
                .sum();
        if (total == 0) {
            return 0.0;
        }
        long present = rehearsals.stream()
                .flatMap(rehearsal -> rehearsal.getAttendances().stream())
                .filter(attendance -> attendance.getStatus() == AttendanceStatus.PRESENT)
                .count();
        return Math.round(present * 1000.0 / total) / 10.0;
    }

    private BigDecimal sumPayments(Long bandId, PaymentStatus status) {
        return eventParticipationRepository.findAllByBandId(bandId).stream()
                .filter(participation -> participation.getPaymentStatus() == status)
                .map(EventParticipation::getPaymentAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}