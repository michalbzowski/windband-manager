package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.query.team.TeamQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletPart;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysis;
import pl.michalbzowski.windband.domain.composition.ScoreAnalysisRepository;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aggregation backend for the "Biblioteka nut — przepływ" admin dashboard:
 * one row per composition tracking the score -> parts -> booklet pipeline,
 * plus bottleneck counters (compositions without parts, parts missing from
 * every booklet) and the age of the latest score analysis.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScoreLibraryFlowQueryService {

    private final TeamQueryService teamQueryService;
    private final CompositionRepository compositionRepository;
    private final CompositionInstrumentRepository compositionInstrumentRepository;
    private final ScoreAnalysisRepository scoreAnalysisRepository;
    private final BookletRepository bookletRepository;

    /** One row per composition: pipeline position and analysis state. */
    public record CompositionFlowRow(Long compositionId, String title, String status,
                                      int partsCount, String analysisPhase, Long analysisAgeDays,
                                      boolean inBooklet, boolean bottleneck) {}

    /** Flat view for the nuty template. */
    public record NutyView(List<CompositionFlowRow> rows, long totalCompositions,
                           long withoutParts, long missingBooklet, long failedAnalyses,
                           long oldestAnalysisDays) {

        public static NutyView empty() {
            return new NutyView(List.of(), 0, 0, 0, 0, 0);
        }
    }

    public NutyView buildNuty(Long teamId) {
        if (teamId == null) {
            return NutyView.empty();
        }
        Band band = teamQueryService.getTeamById(teamId);
        if (band == null) {
            return NutyView.empty();
        }

        List<Composition> compositions = compositionRepository.findAllByBand(band);
        Map<Long, Integer> partsCountByComposition = countParts(band);
        Map<Long, ScoreAnalysis> latestAnalysis = latestAnalysisByComposition(compositions);
        Set<Long> bookletCompositionIds = bookletCompositionIds(teamId);

        List<CompositionFlowRow> rows = new ArrayList<>(compositions.size());
        long withoutParts = 0;
        long missingBooklet = 0;
        long failedAnalyses = 0;
        long oldestAnalysisDays = 0;

        List<Composition> sorted = new ArrayList<>(compositions);
        sorted.sort(Comparator.comparing(Composition::getTitle,
                Comparator.nullsFirst(Comparator.naturalOrder())));
        for (Composition composition : sorted) {
            int partsCount = partsCountByComposition.getOrDefault(composition.getId(), 0);
            ScoreAnalysis analysis = latestAnalysis.get(composition.getId());
            Long ageDays = analysisAgeDays(analysis);
            boolean inBooklet = bookletCompositionIds.contains(composition.getId());
            boolean bottleneck = partsCount == 0 || !inBooklet;

            rows.add(new CompositionFlowRow(composition.getId(), composition.getTitle(),
                    composition.getStatus() == null ? null : composition.getStatus().getDisplayName(),
                    partsCount,
                    analysis == null ? null : phaseLabel(analysis.getPhase()),
                    ageDays, inBooklet, bottleneck));

            if (partsCount == 0) {
                withoutParts++;
            } else if (!inBooklet) {
                missingBooklet++;
            }
            if (analysis != null && analysis.getPhase() == ScoreAnalysis.Phase.FAILED) {
                failedAnalyses++;
            }
            if (ageDays != null && ageDays > oldestAnalysisDays) {
                oldestAnalysisDays = ageDays;
            }
        }

        return new NutyView(rows, rows.size(), withoutParts, missingBooklet, failedAnalyses,
                oldestAnalysisDays);
    }

    private Map<Long, Integer> countParts(Band band) {
        Map<Long, Integer> counts = new HashMap<>();
        for (CompositionInstrument part : compositionInstrumentRepository.findAllByBand(band)) {
            if (part.getComposition() != null && part.getComposition().getId() != null) {
                counts.merge(part.getComposition().getId(), 1, Integer::sum);
            }
        }
        return counts;
    }

    private Map<Long, ScoreAnalysis> latestAnalysisByComposition(List<Composition> compositions) {
        Set<Long> compositionIds = new HashSet<>();
        for (Composition composition : compositions) {
            if (composition.getId() != null) {
                compositionIds.add(composition.getId());
            }
        }
        if (compositionIds.isEmpty()) {
            return Map.of();
        }
        List<ScoreAnalysis> analyses =
                scoreAnalysisRepository.findAllByCompositionIdInOrderByIdAsc(compositionIds);
        Map<Long, ScoreAnalysis> latest = new LinkedHashMap<>();
        for (ScoreAnalysis analysis : analyses) {
            if (analysis.getComposition() != null && analysis.getComposition().getId() != null) {
                // ordered by id asc — the last write per composition wins
                latest.put(analysis.getComposition().getId(), analysis);
            }
        }
        return latest;
    }

    private Set<Long> bookletCompositionIds(Long teamId) {
        Set<Long> ids = new HashSet<>();
        for (Booklet booklet : bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(teamId)) {
            for (BookletPart part : booklet.getParts()) {
                if (part.getComposition() != null && part.getComposition().getId() != null) {
                    ids.add(part.getComposition().getId());
                }
            }
        }
        return ids;
    }

    private static Long analysisAgeDays(ScoreAnalysis analysis) {
        if (analysis == null) {
            return null;
        }
        Instant base = analysis.getFinishedAt() != null
                ? analysis.getFinishedAt() : analysis.getStartedAt();
        return base == null ? null : ChronoUnit.DAYS.between(base, Instant.now());
    }

    private static String phaseLabel(ScoreAnalysis.Phase phase) {
        if (phase == null) {
            return null;
        }
        return switch (phase) {
            case PENDING -> "Oczekuje";
            case RUNNING -> "W toku";
            case SUCCEEDED -> "Udana";
            case FAILED -> "Nieudana";
        };
    }
}