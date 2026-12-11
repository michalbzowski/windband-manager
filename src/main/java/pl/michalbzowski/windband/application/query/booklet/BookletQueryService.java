package pl.michalbzowski.windband.application.query.booklet;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

import java.util.List;

/**
 * 2026-12-ksiazeczki (T4 read path) — band-scoped reads for the booklets pages: the list, the
 * aggregate detail and the two SELECT pools (utwory / tagi) that feed the "add to booklet" UI.
 *
 * <p>The tag pool deliberately keeps sub-tags and hides ALIASES: a player picks what is printed in
 * the booklet ("Klarnet 2") — an alias row ("Kornet" → "Trąbka") would only duplicate the same
 * voice line. Roots and sub-tags are ordered by sort priority then name, with sub-tags grouped
 * after their parent for scanning (the tag page shows the grouping; here order is enough).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookletQueryService {

    private final BookletRepository bookletRepository;
    private final BandRepository bandRepository;
    private final CompositionRepository compositionRepository;
    private final InstrumentRepository instrumentRepository;

    /** Booklets of the active band, newest activity first. */
    public List<Booklet> listBooklets(Long teamId) {
        if (teamId == null) {
            return List.of();
        }
        return bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(teamId);
    }

    /** Band-scoped lookup — a cross-band id behaves the same as a missing one. */
    public Booklet getBooklet(Long id, Long teamId) {
        return bookletRepository.findByIdAndBandId(id, teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono książeczki: " + id));
    }

    /** All scores of the band (the "choose utwór" pool), name-ordered for stable UI lists. */
    public List<Composition> compositionsForSelection(Long teamId) {
        Band band = requireBand(teamId);
        List<Composition> compositions = compositionRepository.findAllByBand(band);
        compositions.sort(java.util.Comparator.comparing(
                (Composition c) -> c.getTitle() == null ? "" : c.getTitle(),
                String.CASE_INSENSITIVE_ORDER));
        return compositions;
    }

    /** All non-alias tags of the band (roots + sub-tags), print-list order friendly. */
    public List<Instrument> tagsForSelection(Long teamId) {
        if (teamId == null) {
            return List.of();
        }
        List<Instrument> all = instrumentRepository.findAllOrderBySortPriorityByBandId(teamId);
        return all.stream()
                .filter(t -> t.getAliasOf() == null)          // hide alias rows; "Klarnet 2" (sub-tag) stays
                .toList();
    }

    /** All sub-tags under {@code parent} (the tag-page grouping), name-ordered. */
    public List<Instrument> subtagsOf(Long parentId, Long teamId) {
        if (parentId == null || teamId == null) {
            return List.of();
        }
        Instrument parent = instrumentRepository.findByIdAndBandId(parentId, teamId).orElse(null);
        if (parent == null) {
            return List.of();
        }
        // children of a band-scoped root stay in the same band; the filter is only belt-and-braces
        return instrumentRepository.findSubtagsByParent(parent).stream()
                .filter(t -> t.getBand() == null || teamId.equals(t.getBand().getId()))
                .toList();
    }

    private Band requireBand(Long teamId) {
        if (teamId == null) {
            throw new IllegalArgumentException("Aktywny zespół jest wymagany.");
        }
        return bandRepository.findById(teamId)
                .orElseThrow(() -> new IllegalArgumentException("Nie znaleziono zespołu: " + teamId));
    }
}
