package pl.michalbzowski.windband.application.query.composition;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.application.command.composition.PdfPageExtractor;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.composition.TagShareToken;
import pl.michalbzowski.windband.domain.composition.TagShareTokenRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

/**
 * Read path behind the PUBLIC tag link {@code GET /public/tags/{token}} — the tag-level twin of
 * {@link PublicPartLinkQueryService}.
 *
 * <p>Resolves an opaque UUIDv4 token → the tag group's voices (the tag itself plus its sub-tags,
 * depth ≤ 1) → ONE physical PDF containing the union of all their page ranges in ascending
 * source order. Everything happens inside one {@code REQUIRES_NEW} transaction: the PDF is read
 * from disk and sliced eagerly, so the adapter receives finished bytes + scalars only.</p>
 *
 * <p><b>No band-id input at all</b> — the token IS the authorization. Unknown/garbage/rotated
 * token → {@link TokenNotFoundException} (HTTP 404). A tag group with no voices, or whose pages
 * match no uploaded PDF → {@code PartLinkQueryService.NoCoveringFileException} (HTTP 409, same
 * contract as the per-voice path).</p>
 */
@Service
public class PublicTagLinkQueryService {

    private final TagShareTokenRepository tokenRepository;
    private final CompositionInstrumentRepository partRepository;
    private final InstrumentRepository instrumentRepository;
    private final ScoreFileRepository scoreFileRepository;
    private final PdfPageExtractor pageExtractor;

    public PublicTagLinkQueryService(TagShareTokenRepository tokenRepository,
                                     CompositionInstrumentRepository partRepository,
                                     InstrumentRepository instrumentRepository,
                                     ScoreFileRepository scoreFileRepository,
                                     PdfPageExtractor pageExtractor) {
        this.tokenRepository      = Objects.requireNonNull(tokenRepository);
        this.partRepository       = Objects.requireNonNull(partRepository);
        this.instrumentRepository = Objects.requireNonNull(instrumentRepository);
        this.scoreFileRepository  = Objects.requireNonNull(scoreFileRepository);
        this.pageExtractor        = Objects.requireNonNull(pageExtractor);
    }

    /** Flat result for the adapter: merged bytes + scalar metadata. No entities escape. */
    public record PublicTag(String compositionTitle, String tagName, int pageFrom, int pageTo,
                            String mimeType, byte[] pdfBytes) {}

    /** Raised for unknown/garbage/rotated tokens — mapped to HTTP 404 (fail closed, uniform). */
    public static class TokenNotFoundException extends RuntimeException {
        public TokenNotFoundException() { super("Ten link do tagu nie istnieje lub wygasł."); }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public PublicTag openByToken(UUID token) {
        if (token == null) {
            throw new TokenNotFoundException();
        }
        TagShareToken share = tokenRepository.findByToken(token)
                .orElseThrow(TokenNotFoundException::new);

        Instrument tag = share.getInstrument();
        // The group = the tag itself plus its sub-tags (depth ≤ 1 in this data model).
        java.util.Set<Long> groupIds = new java.util.HashSet<>();
        groupIds.add(tag.getId());
        for (Instrument sub : instrumentRepository.findSubtagsByParent(tag)) {
            if (sub.getId() != null) {
                groupIds.add(sub.getId());
            }
        }

        List<CompositionInstrument> voices = partRepository.findAllByComposition(share.getComposition())
                .stream()
                .filter(p -> p.getInstrument() != null && groupIds.contains(p.getInstrument().getId()))
                .sorted(Comparator.comparingInt(CompositionInstrument::getPageFrom)
                        .thenComparingInt(CompositionInstrument::getPageTo))
                .toList();
        if (voices.isEmpty()) {
            throw new PartLinkQueryService.NoCoveringFileException(
                    "Tag „" + tag.getName() + "” nie ma jeszcze przyjętych głosów w tym utworze.");
        }

        int minPage = Integer.MAX_VALUE;
        int maxPage = 0;
        List<int[]> ranges = new java.util.ArrayList<>();
        for (CompositionInstrument voice : voices) {
            minPage = Math.min(minPage, voice.getPageFrom());
            maxPage = Math.max(maxPage, voice.getPageTo());
            ranges.add(new int[]{voice.getPageFrom(), voice.getPageTo()});
        }
        final int unionMin = minPage;
        final int unionMax = maxPage;

        // Same file resolution as the per-voice path: largest PDF whose pageCount covers the union.
        List<ScoreFile> candidates = scoreFileRepository.findAllByComposition(share.getComposition());
        Comparator<ScoreFile> byIdDesc = (a, b) -> Long.compare(b.getId(), a.getId());
        ScoreFile best = candidates.stream()
                .filter(f -> f.getId() != null)
                .sorted(byIdDesc)
                .filter(f -> f.getPageCount() != null && f.getPageCount() >= unionMax)
                .findFirst()
                .orElseThrow(() -> new PartLinkQueryService.NoCoveringFileException(
                        "Żaden wgrany plik nut nie obejmuje stron " + unionMin + "–" + unionMax
                                + " utworu o id=" + share.getComposition().getId()));

        String storagePath = best.getStoragePath();
        if (storagePath == null) {
            throw new TokenNotFoundException();   // stale row — uniform 404, nothing leaks
        }
        Path path = Path.of(storagePath);
        if (!Files.exists(path) || !Files.isReadable(path)) {
            throw new TokenNotFoundException();
        }
        byte[] full;
        try (InputStream in = Files.newInputStream(path)) {
            full = in.readAllBytes();
        } catch (IOException e) {
            throw new TokenNotFoundException();
        }

        byte[] slice = pageExtractor.extractPages(full, ranges);
        if (slice == null) {
            throw new PartLinkQueryService.NoCoveringFileException(
                    "Wgrany plik nie obejmuje już stron " + minPage + "–" + maxPage);
        }

        return new PublicTag(share.getComposition().getTitle(), tag.getName(),
                minPage, maxPage,
                Objects.requireNonNullElse(best.getMimeType(), "application/pdf"), slice);
    }
}
