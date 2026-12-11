package pl.michalbzowski.windband.application.query.instrument;

import org.springframework.stereotype.Service;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

import java.util.ArrayList;
import java.util.List;

/**
 * 2026-12-ksiazeczki (T2) — the "Zaproponuj grupowanie" helper: for every still top-level tag it
 * proposes the longest other top-level tag whose (normalized) name is a word prefix of the
 * candidate, e.g. "Klarnet" → ("Klarnet 1", "Klarnet 2", "Klarnet Basowy").
 *
 * <p>Rules, deliberately conservative:
 * <ul>
 *   <li>a candidate must currently be top-level (no parent yet) — already grouped tags are skipped;</li>
 *   <li>the match is case- and diacritic-insensitive ("trąbka" ~ "TRABKA") using the same normalizer
 *       as the voice-matching matrix ({@link BookletResolutionQueryService#normalizeRole});</li>
 *   <li>a boundary is required after the prefix (whitespace or a digit) so "Klarnet" never claims
 *       "Klarnecista", and "Klarnet" is never its own parent;</li>
 *   <li>the LONGEST matching root wins when several do ("Klarnet B" over "Klarnet").</li>
 * </ul>
 * The result is SUGGESTION data only — the UI applies each row through the regular
 * {@code updateParentTag} write path, so all invariants (band scope, depth ≤ 1) get re-checked.
 */
@Service
public class TagSuggestionQueryService {

    private final InstrumentRepository instrumentRepository;

    public TagSuggestionQueryService(InstrumentRepository instrumentRepository) {
        this.instrumentRepository = instrumentRepository;
    }

    /** One row of the suggestion table (an id/name pair so the adapter never leaks entities). */
    public record Suggestion(Long childId, String childName, Long parentId, String parentName) {}

    public List<Suggestion> suggestForBand(Long bandId) {
        if (bandId == null) {
            return List.of();
        }
        List<Instrument> all = instrumentRepository.findAllOrderBySortPriorityByBandId(bandId);
        List<Instrument> roots = all.stream().filter(t -> t.getParentTag() == null).toList();

        List<Suggestion> out = new ArrayList<>();
        for (Instrument candidate : all) {
            if (candidate.getParentTag() != null || candidate.getId() == null) {
                continue;    // already grouped or unsaved — nothing to suggest
            }
            String normalized = BookletResolutionQueryService.normalizeRole(candidate.getName());
            Instrument best = null;
            int bestLength = -1;
            for (Instrument root : roots) {
                if (root.getId() == null || root.getId().equals(candidate.getId())) {
                    continue;
                }
                String key = BookletResolutionQueryService.normalizeRole(root.getName());
                if (key.isEmpty() || !normalized.startsWith(key)) {
                    continue;
                }
                char boundary = normalized.charAt(key.length());
                if (boundary != ' ' && !Character.isDigit(boundary)) {
                    continue;    // no word boundary — "Klarnet" must not claim "Klarnecista"
                }
                int length = root.getName() == null ? 0 : root.getName().length();
                if (length > bestLength) {
                    best = root;
                    bestLength = length;
                }
            }
            if (best != null) {
                out.add(new Suggestion(candidate.getId(), candidate.getName(), best.getId(), best.getName()));
            }
        }
        return out;
    }
}
