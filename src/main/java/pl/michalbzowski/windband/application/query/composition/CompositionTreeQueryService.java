package pl.michalbzowski.windband.application.query.composition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import pl.michalbzowski.windband.application.command.composition.VoiceNameNormalizer;
import pl.michalbzowski.windband.application.dto.composition.CompositionInstrumentDto;
import pl.michalbzowski.windband.domain.member.Instrument;

/**
 * Drzewo tag → głosy (K1/K3) — the read model behind the composition detail page:
 * voices grouped under their TAG, tags in the band's defined order ({@code sort_priority}),
 * voices inside a tag by page number, plus the merge suggestion (two voices whose key-stripped
 * names agree — „Puzon 1 (Kl. Wiol)" + „Puzon 1").
 *
 * <p>Rules encoded here (single source of truth for the UI):</p>
 * <ul>
 *   <li>K3 — a tag with exactly ONE voice exposes its share action on the TAG header only;
 *       the voice row itself carries no separate share button (the {@code singleVoice} flag);</li>
 *   <li>a voice whose instrument is missing from the band catalog lands in {@code unassigned}
 *       (defensive — it can still be shared at voice level, never at tag level).</li>
 * </ul>
 */
@Service
public class CompositionTreeQueryService {

    /** One voice row inside a tag (or in the unassigned section). */
    public record VoiceNode(Long partId, String role, int pageFrom, int pageTo,
                            boolean verified, boolean mergeCandidate,
                            Long instrumentId, Long scoreFileId, String scoreFileName) {}

    /** One tag group: its voices in page order + whether a merge is suggested under it. */
    public record TagNode(Long instrumentId, String name, List<VoiceNode> voices,
                          boolean singleVoice, boolean mergeSuggested) {}

    /** The full tree: tags in band-defined order + the unassigned remainder. */
    public record CompositionTree(List<TagNode> tags, List<VoiceNode> unassigned) {}

    /**
     * @param parts            the composition's voice rows (already band-checked by the caller)
     * @param bandInstruments  the band catalog in {@code sort_priority} order (defines tag order)
     */
    public CompositionTree build(List<CompositionInstrumentDto> parts, List<Instrument> bandInstruments) {
        Map<Long, Integer> priorityById = new LinkedHashMap<>();
        if (bandInstruments != null) {
            for (Instrument instrument : bandInstruments) {
                if (instrument.getId() == null) {
                    continue;
                }
                Integer priority = instrument.getSortPriority();
                if (priority == null) {
                    priority = 1_000_000;
                }
                priorityById.put(instrument.getId(), priority);
            }
        }

        // Group voices by their tag (instrument id); unknown instruments → unassigned.
        Map<Long, List<CompositionInstrumentDto>> byTag = new LinkedHashMap<>();
        List<CompositionInstrumentDto> unassigned = new ArrayList<>();
        for (CompositionInstrumentDto part : parts) {
            if (part.instrumentId() == null || !priorityById.containsKey(part.instrumentId())) {
                unassigned.add(part);
            } else {
                byTag.computeIfAbsent(part.instrumentId(), k -> new ArrayList<>()).add(part);
            }
        }

        List<TagNode> tags = new ArrayList<>();
        for (Map.Entry<Long, List<CompositionInstrumentDto>> entry : byTag.entrySet()) {
            Long tagId = entry.getKey();
            List<CompositionInstrumentDto> voices = entry.getValue().stream()
                    .sorted(Comparator.<CompositionInstrumentDto>comparingInt(p -> p.pageFrom() == null ? 0 : p.pageFrom())
                            .thenComparingInt(p -> p.pageTo() == null ? 0 : p.pageTo()))
                    .toList();

            // Merge suggestion: ≥2 voices whose key-stripped names agree (K6 badge).
            Map<String, Long> nameCounts = new LinkedHashMap<>();
            for (CompositionInstrumentDto voice : voices) {
                String key = VoiceNameNormalizer.stripKeySuffix(voice.instrumentRole()).toLowerCase();
                nameCounts.merge(key, 1L, Long::sum);
            }
            boolean mergeSuggested = nameCounts.values().stream().anyMatch(count -> count >= 2);

            List<VoiceNode> nodes = voices.stream()
                    .map(v -> new VoiceNode(
                            v.id(), v.instrumentRole(),
                            v.pageFrom() == null ? 0 : v.pageFrom(),
                            v.pageTo() == null ? 0 : v.pageTo(),
                            v.verifiedBy() != null,
                            nameCounts.getOrDefault(
                                    VoiceNameNormalizer.stripKeySuffix(v.instrumentRole()).toLowerCase(), 0L) >= 2,
                            v.instrumentId(), v.scoreFileId(), v.scoreFileName()))
                    .toList();

            String name = bandInstruments == null ? null : bandInstruments.stream()
                    .filter(i -> tagId.equals(i.getId()))
                    .map(Instrument::getName)
                    .findFirst().orElse("Tag " + tagId);
            tags.add(new TagNode(tagId, name, nodes, voices.size() == 1, mergeSuggested));
        }

        // K1 — tags in the band's DEFINED order (sort_priority), not by first-seen voice.
        tags.sort(Comparator.<TagNode>comparingInt(t -> priorityById.getOrDefault(t.instrumentId(), Integer.MAX_VALUE))
                .thenComparing(TagNode::name, String.CASE_INSENSITIVE_ORDER));

        List<VoiceNode> unassignedNodes = unassigned.stream()
                .sorted(Comparator.<CompositionInstrumentDto>comparingInt(p -> p.pageFrom() == null ? 0 : p.pageFrom()))
                .map(v -> new VoiceNode(v.id(), v.instrumentRole(),
                        v.pageFrom() == null ? 0 : v.pageFrom(),
                        v.pageTo() == null ? 0 : v.pageTo(),
                        v.verifiedBy() != null, false,
                        v.instrumentId(), v.scoreFileId(), v.scoreFileName()))
                .toList();

        return new CompositionTree(tags, unassignedNodes);
    }
}
