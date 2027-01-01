package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.query.member.MemberQueryService;
import pl.michalbzowski.windband.domain.member.Consent;
import pl.michalbzowski.windband.domain.member.ConsentRepository;
import pl.michalbzowski.windband.domain.member.ConsentToken;
import pl.michalbzowski.windband.domain.member.ConsentTokenRepository;
import pl.michalbzowski.windband.domain.member.ConsentType;
import pl.michalbzowski.windband.domain.member.Member;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aggregation backend for the "Zgodności i RODO" admin dashboard: consent coverage
 * per {@link ConsentType}, per-member consent rows and two compliance counters —
 * members without any consent record and consent tokens that never got a response.
 * All aggregation happens here — the template only renders flat DTO records.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConsentCoverageQueryService {

    private final MemberQueryService memberQueryService;
    private final ConsentRepository consentRepository;
    private final ConsentTokenRepository consentTokenRepository;

    /** One row per active member: granted flags per consent type plus counters. */
    public record MemberConsentRow(Long memberId, String memberName, boolean events,
                                    boolean managerMessages, boolean inventorySummary,
                                    boolean anyConsent, boolean hasToken) {}

    /** Coverage of a single consent type across the active roster. */
    public record TypeCoverage(ConsentType consentType, long granted, long total, int percentage) {}

    /** Flat view for the zgodnosci template. */
    public record ZgodnosciView(List<MemberConsentRow> rows, List<TypeCoverage> coverage,
                                 long membersWithoutAnyConsent, long tokensWithoutResponse) {

        public static ZgodnosciView empty() {
            return new ZgodnosciView(List.of(), List.of(), 0, 0);
        }
    }

    public ZgodnosciView buildZgodnosci(Long teamId) {
        if (teamId == null) {
            return ZgodnosciView.empty();
        }
        List<Member> members = memberQueryService.findAllActiveMembers(teamId);
        List<Consent> consents = consentRepository.findAllByBandId(teamId);
        List<ConsentToken> tokens = consentTokenRepository.findAllByBandId(teamId);

        Set<Long> activeIds = new HashSet<>();
        for (Member member : members) {
            if (member.getId() != null) {
                activeIds.add(member.getId());
            }
        }

        // Only consents of active members count towards coverage (a resigned
        // member must not push the granted percentage above 100%).
        Map<Long, Set<ConsentType>> grantedByMember = new HashMap<>();
        Map<Long, Boolean> respondedByMember = new HashMap<>();
        for (Consent consent : consents) {
            Member member = consent.getMember();
            if (member == null || member.getId() == null
                    || !activeIds.contains(member.getId())) {
                continue;
            }
            respondedByMember.put(member.getId(), Boolean.TRUE);
            if (consent.isGranted()) {
                grantedByMember.computeIfAbsent(member.getId(), key -> new HashSet<>())
                        .add(consent.getConsentType());
            }
        }

        Set<Long> tokenMemberIds = new HashSet<>();
        for (ConsentToken token : tokens) {
            Member member = token.getMember();
            if (member != null && member.getId() != null && activeIds.contains(member.getId())) {
                tokenMemberIds.add(member.getId());
            }
        }

        List<MemberConsentRow> rows = new ArrayList<>(members.size());
        long membersWithoutAnyConsent = 0;
        long tokensWithoutResponse = 0;
        Map<ConsentType, Long> grantedPerType = new EnumMap<>(ConsentType.class);
        for (ConsentType type : ConsentType.values()) {
            grantedPerType.put(type, 0L);
        }

        List<Member> sorted = new ArrayList<>(members);
        sorted.sort(Comparator.comparing(ConsentCoverageQueryService::memberName,
                Comparator.nullsFirst(Comparator.naturalOrder())));
        for (Member member : sorted) {
            Set<ConsentType> granted = grantedByMember.getOrDefault(member.getId(), Set.of());
            boolean anyConsent = respondedByMember.containsKey(member.getId());
            boolean hasToken = tokenMemberIds.contains(member.getId());
            rows.add(new MemberConsentRow(member.getId(), memberName(member),
                    granted.contains(ConsentType.EVENTS),
                    granted.contains(ConsentType.MANAGER_MESSAGES),
                    granted.contains(ConsentType.INVENTORY_SUMMARY),
                    anyConsent, hasToken));
            for (ConsentType type : granted) {
                grantedPerType.merge(type, 1L, Long::sum);
            }
            if (!anyConsent) {
                membersWithoutAnyConsent++;
            }
            if (hasToken && !anyConsent) {
                tokensWithoutResponse++;
            }
        }

        List<TypeCoverage> coverage = new ArrayList<>(ConsentType.values().length);
        long total = activeIds.size();
        for (ConsentType type : ConsentType.values()) {
            long granted = grantedPerType.get(type);
            coverage.add(new TypeCoverage(type, granted, total, percentage(granted, total)));
        }

        return new ZgodnosciView(rows, coverage, membersWithoutAnyConsent, tokensWithoutResponse);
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