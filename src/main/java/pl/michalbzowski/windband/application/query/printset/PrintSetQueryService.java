package pl.michalbzowski.windband.application.query.printset;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.command.composition.PdfPageExtractor;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService;
import pl.michalbzowski.windband.application.query.composition.CompositionQueryService;
import pl.michalbzowski.windband.application.query.composition.PartLinkQueryService;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletInstrument;
import pl.michalbzowski.windband.domain.booklet.BookletOverride;
import pl.michalbzowski.windband.domain.booklet.BookletOverrideRepository;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.member.Instrument;

/**
 * 2026-12-zestaw-druku — "Przygotuj do druku zestaw dla książki": one composition → one A4 PDF
 * containing a section per booklet (A→F, alphabetically), each laid out in THAT booklet's card
 * format. Decyzje z grillingu 2026-12-12:
 *
 * <ul>
 *   <li>wchodzą do druku głosy ZGODNY + RĘCZNIE_WYBRANY; BRAK / NIEJEDNOZNAWNYY (or REST)
 *       widoczne na nagłówku sekcji jako pominięte;</li>
 *   <li>sekcja bez żadnego pasującego głosu w ogóle nie spala stron;</li>
 *   <li>FAIL-CLOSED: jeśli którykolwiek głos do druku nie ma pliku nut pokrywającego strony →
 *       {@link MissingFilesException} z PL listą braków (422), żaden częściowy PDF — zgodnie
 *       z zapowiedzią w {@code BookletResolutionQueryService} i kontraktami US-7.10/7.14.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class PrintSetQueryService {

    private final CompositionQueryService compositionQueryService;
    private final BookletRepository bookletRepository;
    private final CompositionInstrumentRepository partsRepository;
    private final BookletOverrideRepository overrideRepository;
    private final PartLinkQueryService partLinkQueryService;
    private final ScoreFileRepository scoreFileRepository;
    private final PdfPageExtractor pageExtractor;
    private final PdfAssembler pdfAssembler;

    /** Fail-closed: at least one printable voice lacks a covering score file — 422 z listą. */
    public static class MissingFilesException extends RuntimeException {
        public MissingFilesException(String message) { super(message); }
    }

    /** Fail-closed: no booklet of the band matches this composition (or none defined at all). */
    public static class EmptyPrintSetException extends RuntimeException {
        public EmptyPrintSetException(String message) { super(message); }
    }

    /** One printable card's worth of data plus the cell decision that produced it. */
    private record ResolvedCell(Instrument tag, CompositionInstrument part) {}

    /**
     * Build the whole print set PDF for one composition: sections A→F (per-booklet card format),
     * each voice sliced out of its covering score file. Any missing-file gap blocks the ENTIRE
     * set with an actionable list — a partial booklet is worse than none (pages would be inserted
     * and only later found incomplete at rehearsal).
     */
    @Transactional(readOnly = true)
    public byte[] buildPdf(Long bandId, Long compositionId) {
        if (bandId == null || compositionId == null) {
            throw new IllegalArgumentException("Id zespołu i utworu są wymagane.");
        }
        Composition composition = compositionQueryService.get(compositionId, bandId);
        List<Booklet> booklets = bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(bandId).stream()
                .sorted(Comparator.comparing(
                        (Booklet b) -> b.getName() == null ? "" : b.getName(),
                        String.CASE_INSENSITIVE_ORDER))
                .toList();

        List<PrintSection> sections = new ArrayList<>();
        List<String> missingFiles = new ArrayList<>();
        for (Booklet booklet : booklets) {
            buildSection(booklet, composition, bandId, sections, missingFiles);
        }

        if (!missingFiles.isEmpty()) {
            throw new MissingFilesException(
                    "Niekompletne zestawienie do druku — uzupełnij pliki nut i spróbuj ponownie: "
                            + String.join("; ", missingFiles));
        }
        if (sections.isEmpty()) {
            throw new EmptyPrintSetException(
                    booklets.isEmpty()
                            ? "Zespół nie ma jeszcze żadnej książeczki — dodaj najpierw listy."
                            : "Żadna z książeczek nie ma pasującego głosu dla tego utworu.");
        }
        return pdfAssembler.assemble(List.copyOf(sections));
    }

    /** Resolve one booklet against the composition; an empty section is dropped (no wasted page). */
    private void buildSection(Booklet booklet, Composition composition, Long bandId,
                              List<PrintSection> sections, List<String> missingFiles) {
        String label = "Książeczka " + safe(booklet.getName());
        List<PrintSection.VoiceSlice> voices = new ArrayList<>();
        List<String> skipped = new ArrayList<>();

        Map<BookletResolutionQueryService.CellKey, BookletOverride> decisions = new HashMap<>();
        for (BookletOverride decision : overrideRepository.findAllByBookletId(booklet.getId())) {
            Long compId = decision.getComposition() == null ? null : decision.getComposition().getId();
            Long instId = decision.getInstrument() == null ? null : decision.getInstrument().getId();
            decisions.put(new BookletResolutionQueryService.CellKey(compId, instId), decision);
        }
        // DB-fresh parts — getParts() is an EL1 snapshot that a long-lived session may keep stale.
        List<CompositionInstrument> freshParts = partsRepository.findAllByComposition(composition);

        for (BookletInstrument entry : booklet.instrumentsInListOrder()) {
            Instrument tag = entry.getInstrument();
            String tagLabel = safe(tag.getName());
            ResolvedCell cell = resolveCell(composition, tag, decisions, freshParts);
            if (cell == null) {
                skipped.add(tagLabel + " — " + skippedReason(booklet, composition, tag));
                continue;
            }
            try {
                voices.add(sliceVoice(label, tagLabel, cell.part(), composition, bandId));
            } catch (PartLinkQueryService.NoCoveringFileException | ScoreFileUnavailableException e) {
                missingFiles.add(label + " — " + tagLabel + ": " + e.getMessage());
            }
        }

        if (voices.isEmpty()) {
            return; // sekcja pusta — pomijamy całość (decyzja z grillingu: zero straty papieru)
        }
        sections.add(new PrintSection(booklet.getName(), booklet.getWidthMm(), booklet.getHeightMm(),
                List.copyOf(voices), List.copyOf(skipped)));
    }

    private PrintSection.VoiceSlice sliceVoice(String sectionLabel, String tagLabel,
                                               CompositionInstrument part, Composition composition,
                                               Long bandId) {
        // Reuse the US-7.10 contract: ownership + "largest covering file" selection, one place.
        PartLinkQueryService.PartLink link = partLinkQueryService.open(part.getId(), composition.getId(), bandId);
        ScoreFile file = scoreFileRepository.findById(link.fileId())
                .orElseThrow(() -> new ScoreFileUnavailableException(
                        sectionLabel + " — " + tagLabel + ": plik nut nie istnieje (id=" + link.fileId() + ")"));
        String storagePath = file.getStoragePath();
        if (storagePath == null || !isReadable(storagePath)) {
            throw new ScoreFileUnavailableException(
                    sectionLabel + " — " + tagLabel + ": plik nut jest nieodczytalny na dysku");
        }
        byte[] full;
        try {
            full = Files.readAllBytes(Path.of(storagePath));
        } catch (IOException e) {
            throw new ScoreFileUnavailableException(
                    sectionLabel + " — " + tagLabel + ": nie udało się odczytać pliku nut");
        }
        byte[] slice = pageExtractor.extractPages(full, link.pageFrom(), link.pageTo());
        if (slice == null) {
            throw new ScoreFileUnavailableException(
                    sectionLabel + " — " + tagLabel + ": wgrany plik nie obejmuje stron "
                            + link.pageFrom() + "–" + link.pageTo());
        }
        return new PrintSection.VoiceSlice(
                part.getInstrumentRole() == null || part.getInstrumentRole().isBlank() ? "głos" : part.getInstrumentRole(),
                part.getId(), link.pageFrom(), link.pageTo(), slice);
    }

    /** PL reason for the visible header line when a cell did not resolve to a printable voice. */
    private String skippedReason(Booklet booklet, Composition composition, Instrument tag) {
        String want = BookletResolutionQueryService.normalizeRole(tag.getName());
        List<CompositionInstrument> freshParts = partsRepository.findAllByComposition(composition);
        long candidates = freshParts.stream()
                .filter(p -> p.getInstrumentRole() != null
                        && want.equals(BookletResolutionQueryService.normalizeRole(p.getInstrumentRole())))
                .count();
        if (candidates == 0) {
            return BookletResolutionQueryService.State.MISSING.label();
        }
        if (candidates > 1) {
            return BookletResolutionQueryService.State.AMBIGUOUS.label();
        }
        // one candidate but an explicit decision removed it — REST.
        return BookletResolutionQueryService.State.REST.label();
    }

    /**
     * Mirror of the PR-1 cell precedence (override role &gt; override REST &gt; unique auto &gt; none);
     * the normalizer + states live in {@code BookletResolutionQueryService} — one rule set, two features.
     */
    private ResolvedCell resolveCell(Composition composition, Instrument tag,
                                     Map<BookletResolutionQueryService.CellKey, BookletOverride> decisions,
                                     List<CompositionInstrument> freshParts) {
        String want = BookletResolutionQueryService.normalizeRole(tag.getName());
        List<CompositionInstrument> candidates = freshParts.stream()
                .filter(p -> p.getInstrumentRole() != null
                        && want.equals(BookletResolutionQueryService.normalizeRole(p.getInstrumentRole())))
                .sorted(Comparator
                        .comparingInt((CompositionInstrument p) -> p.getPageFrom() == null ? 0 : p.getPageFrom())
                        .thenComparing(CompositionInstrument::getId,
                                Comparator.nullsFirst(Long::compareTo)))
                .toList();

        BookletOverride decision = decisions.get(
                new BookletResolutionQueryService.CellKey(composition.getId(), tag.getId()));
        if (decision != null) {
            return decision.getPart() == null ? null : new ResolvedCell(tag, decision.getPart());
        }
        if (candidates.size() == 1) {
            return new ResolvedCell(tag, candidates.get(0));
        }
        return null;
    }

    private static boolean isReadable(String storagePath) {
        Path path = Path.of(storagePath);
        return Files.exists(path) && Files.isReadable(path);
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    /** Raised when bytes are known to the DB row but cannot actually be read — 422-able, PL. */
    public static class ScoreFileUnavailableException extends RuntimeException {
        public ScoreFileUnavailableException(String message) { super(message); }
    }
}
