package pl.michalbzowski.windband.application.command.composition;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;

/**
 * Drzewo tag → głosy — the EXPLICIT merge of two key-variant voices into one (K6).
 *
 * <p>„Puzon 1 (Kl. Wiol)" s. 15 + „Puzon 1" s. 16 are ONE musical part in two transpositions;
 * the librarian decides to join them. The merge is a deliberate human action — it NEVER happens
 * implicitly during AI acceptance (#407 semantics: AI = truth of the reports, different roles
 * stay separate parts). Rules enforced here, all with Polish messages naming both voices:</p>
 * <ul>
 *   <li>both voices belong to the same composition AND the same tag (instrument);</li>
 *   <li>their page ranges do not overlap;</li>
 *   <li>their union is CONTIGUOUS — {15} ∪ {16} → 15–16 ✓, but {15} ∪ {20} ✗ (a gap would make
 *       the merged PDF skip pages silently);</li>
 *   <li>no third voice under the composition already carries the target name (the DB unique
 *       index on lower(role) is the last line of defence).</li>
 * </ul>
 *
 * <p>Mechanics: the second row is deleted FIRST (flushed immediately — its role name is freed),
 * then the first row is updated in place to the merged range + target name and marked
 * {@code HYBRID} with the merging actor as the audit pair. Part tokens of both rows cascade away;
 * the merged voice gets a fresh one on first share (lazy mint, unchanged contract).</p>
 */
@Service
public class VoiceMergeCommandService {

    private final CompositionRepository compositionRepository;
    private final CompositionInstrumentRepository partRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public VoiceMergeCommandService(CompositionRepository compositionRepository,
                                    CompositionInstrumentRepository partRepository) {
        this.compositionRepository = Objects.requireNonNull(compositionRepository);
        this.partRepository        = Objects.requireNonNull(partRepository);
    }

    /**
     * Merges {@code partAId} + {@code partBId} into one voice under the same tag.
     *
     * @param targetRole the merged display name (e.g. „Puzon 1"); key suffixes are stripped
     * @return the surviving (updated) part row
     */
    @Transactional
    public CompositionInstrument merge(long bandId, long compositionId,
                                       long partAId, long partBId, String targetRole, String actor) {
        if (actor == null || actor.isBlank()) {
            throw new IllegalArgumentException("Wymagana jest tożsamość osoby scalającej.");
        }
        Composition composition = compositionRepository.findByIdAndBandId(compositionId, bandId)
                .orElseThrow(() -> new IllegalArgumentException("Utwór " + compositionId + " nie istnieje."));

        CompositionInstrument a = requirePartOf(partAId, composition);
        CompositionInstrument b = requirePartOf(partBId, composition);
        if (a.getId().equals(b.getId())) {
            throw new IllegalArgumentException("To ten sam głos — wybierz dwa różne.");
        }

        // Same tag (instrument) — a merge across tags would silently re-home the voice.
        if (a.getInstrument() == null || b.getInstrument() == null
                || !Objects.equals(a.getInstrument().getId(), b.getInstrument().getId())) {
            throw new IllegalArgumentException(
                    "Głosy „" + a.getInstrumentRole() + "” i „" + b.getInstrumentRole()
                            + "” są pod różnymi tagami — scalanie tylko w ramach jednego tagu.");
        }

        int aFrom = a.getPageFrom();
        int aTo   = a.getPageTo();
        int bFrom = b.getPageFrom();
        int bTo   = b.getPageTo();
        if (aFrom <= bTo && bFrom <= aTo) {
            throw new IllegalArgumentException(
                    "Strony głosów „" + a.getInstrumentRole() + "” (s. " + aFrom + "–" + aTo
                            + ") i „" + b.getInstrumentRole() + "” (s. " + bFrom + "–" + bTo
                            + ") się pokrywają — najpierw popraw zakresy.");
        }
        int lo = Math.min(aFrom, bFrom);
        int hi = Math.max(aTo, bTo);
        if (hi - lo + 1 != (aTo - aFrom + 1) + (bTo - bFrom + 1)) {
            throw new IllegalArgumentException(
                    "Strony „" + a.getInstrumentRole() + "” (s. " + aFrom + "–" + aTo
                            + ") i „" + b.getInstrumentRole() + "” (s. " + bFrom + "–" + bTo
                            + ") nie są ciągłe — po scaleniu powstałaby luka w PDF.");
        }

        String role = VoiceNameNormalizer.stripKeySuffix(targetRole);
        if (role.isBlank()) {
            throw new IllegalArgumentException("Podaj nazwę scalonego głosu.");
        }
        // Early, friendly collision check (the DB unique index on lower(role) is the backstop).
        boolean collides = partRepository.findAllByComposition(composition).stream()
                .filter(p -> p.getId() != null && !p.getId().equals(a.getId()) && !p.getId().equals(b.getId()))
                .anyMatch(p -> VoiceNameNormalizer.sameVoiceName(p.getInstrumentRole(), role));
        if (collides) {
            throw new IllegalArgumentException("Głos o nazwie „" + role + "” już istnieje w tym utworze.");
        }

        // Delete the second row FIRST and flush immediately: its role name is freed before the
        // first row takes it (Hibernate's default flush order runs updates before deletes).
        partRepository.delete(b);
        entityManager.flush();

        a.updateMapping(a.getInstrument(), role, lo, hi, a.getScoreFile());
        a.markMerged(actor.trim(), Instant.now());
        return partRepository.save(a);
    }

    private CompositionInstrument requirePartOf(long partId, Composition composition) {
        CompositionInstrument part = partRepository.findById(partId)
                .orElseThrow(() -> new IllegalArgumentException("Głos o id " + partId + " nie istnieje."));
        if (part.getComposition() == null || !composition.getId().equals(part.getComposition().getId())) {
            throw new IllegalArgumentException(
                    "Głos „" + part.getInstrumentRole() + "” nie należy do tego utworu.");
        }
        return part;
    }
}
