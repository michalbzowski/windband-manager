package pl.michalbzowski.windband.application.command.composition;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pl.michalbzowski.windband.BaseIntegrationTest;
import pl.michalbzowski.windband.application.query.composition.PublicTagLinkQueryService;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.PartSource;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.composition.TagShareTokenRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Drzewo tag → głosy — the public TAG link over the REAL Spring context (shared Testcontainers PG):
 * token mint is lazy + idempotent per (composition, tag), the public read returns ONE PDF that is
 * the UNION of all voices' page ranges under the tag (page count asserted on the served bytes),
 * rotation revokes the old credential, and unknown tokens fail closed with a uniform 404.
 */
class TagShareTokenIT extends BaseIntegrationTest {

    @Autowired private BandRepository bandRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private CompositionRepository compositionRepository;
    @Autowired private CompositionInstrumentRepository partRepository;
    @Autowired private ScoreFileRepository scoreFileRepository;
    @Autowired private TagShareTokenRepository tokenRepository;
    @Autowired private TagShareTokenCommandService tokenService;
    @Autowired private PublicTagLinkQueryService publicService;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Path tempDir;
    private Long myCompositionId;

    @BeforeEach
    void makeTempDir() throws Exception {
        tempDir = Files.createTempDirectory("tag-share-it-");
    }

    @AfterEach
    void cleanup() {
        if (myCompositionId != null) {
            jdbcTemplate.update(
                    "DELETE FROM tag_share_tokens WHERE composition_id = ?", myCompositionId);
            jdbcTemplate.update("DELETE FROM composition_instruments WHERE composition_id = ?", myCompositionId);
            jdbcTemplate.update("DELETE FROM score_files WHERE composition_id = ?", myCompositionId);
            jdbcTemplate.update("DELETE FROM compositions WHERE id = ?", myCompositionId);
            myCompositionId = null;
        }
    }

    /** Band-1 seed fixture "Puzon" (tag); created once, reused across classes, never deleted. */
    private Instrument tubaTag() {
        return instrumentRepository.findByNameAndBandId("Puzon QA57", 1L)
                .orElseGet(() -> instrumentRepository.save(
                        Instrument.create("Puzon QA57", bandRepository.findById(1L).orElseThrow())));
    }

    /** composition + a 10-page PDF row + two voices under the tag: s. 2–3 and s. 5–6 (union = 4). */
    private Composition seedComposition() throws Exception {
        var band = bandRepository.findById(1L).orElseThrow();
        Composition c = compositionRepository.save(Composition.create("QA57 Tag-IT", null, null, null, band));
        myCompositionId = c.getId();

        byte[] tenPagePdf = TestPdfBuilder.generateLabelled(10);
        Path file = tempDir.resolve("score.pdf");
        Files.write(file, tenPagePdf);
        ScoreFile sf = scoreFileRepository.save(ScoreFile.forComposition(
                c, "application/pdf", "score.pdf", (long) tenPagePdf.length,
                "sha-" + System.nanoTime(), file.toAbsolutePath().toString(), 10));

        Instrument tag = tubaTag();
        partRepository.save(CompositionInstrument.forComposition(
                c, tag, "Puzon 1", 2, 3, null, sf, PartSource.MANUAL, 1.0));
        partRepository.save(CompositionInstrument.forComposition(
                c, tag, "Puzon 2", 5, 6, null, sf, PartSource.MANUAL, 1.0));
        return c;
    }

    private static int pageCount(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        }
    }

    @Test
    @DisplayName("tokenFor mints lazily and is idempotent per (composition, tag); openByToken serves the 4-PAGE union")
    void lazyMint_publicReadIsTheUnionOfVoices() throws Exception {
        Composition c = seedComposition();
        Instrument tag = tubaTag();

        UUID first = tokenService.tokenFor(1L, c.getId(), tag.getId(), "it@test");
        UUID again = tokenService.tokenFor(1L, c.getId(), tag.getId(), "it@test");
        assertThat(again).isEqualTo(first);   // stable link, not per-read re-mint

        PublicTagLinkQueryService.PublicTag served = publicService.openByToken(first);
        assertThat(served.pdfBytes()).isNotEmpty();
        // THE acceptance: the tag link streams ONE document = union of s.2–3 + s.5–6 = 4 pages.
        assertThat(pageCount(served.pdfBytes())).isEqualTo(4);
        assertThat(served.pageFrom()).isEqualTo(2);
        assertThat(served.pageTo()).isEqualTo(6);
        assertThat(served.mimeType()).isEqualTo("application/pdf");
        assertThat(served.compositionTitle()).isEqualTo("QA57 Tag-IT");
        assertThat(served.tagName()).isEqualTo("Puzon QA57");
    }

    @Test
    @DisplayName("rotate swaps the credential: the old token stops resolving, the new one serves the union")
    void rotate_revokesTheOldLink() throws Exception {
        Composition c = seedComposition();
        Instrument tag = tubaTag();
        UUID oldToken = tokenService.tokenFor(1L, c.getId(), tag.getId(), "it@test");

        UUID fresh = tokenService.rotate(1L, c.getId(), tag.getId(), "rot@test");
        assertThat(fresh).isNotEqualTo(oldToken);
        assertThat(tokenRepository.findByToken(oldToken)).isEmpty();

        assertThat(pageCount(publicService.openByToken(fresh).pdfBytes())).isEqualTo(4);
        assertThatThrownBy(() -> publicService.openByToken(oldToken))
                .isInstanceOf(PublicTagLinkQueryService.TokenNotFoundException.class);
    }

    @Test
    @DisplayName("unknown token → TokenNotFoundException (uniform 404 — no existence oracle)")
    void unknownToken_failsClosed() {
        assertThatThrownBy(() -> publicService.openByToken(UUID.randomUUID()))
                .isInstanceOf(PublicTagLinkQueryService.TokenNotFoundException.class);
    }

    @Test
    @DisplayName("foreign tag (different band) → rejected, no token minted")
    void foreignTag_rejected() throws Exception {
        Composition c = seedComposition();
        // A tag that belongs to ANOTHER band must not mint a credential for this composition.
        Instrument foreign = instrumentRepository.save(
                Instrument.create("Puzon QA57 foreign", bandRepository.findById(2L).orElseThrow()));
        assertThatThrownBy(() -> tokenService.tokenFor(1L, c.getId(), foreign.getId(), "it@test"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(tokenRepository.findAllByCompositionId(c.getId())).isEmpty();
    }

    @Test
    @DisplayName("sub-tag voices join the parent tag's union (depth ≤ 1)")
    void subtagVoices_joinParentUnion() throws Exception {
        Composition c = seedComposition();
        Instrument parent = tubaTag();
        // A sub-tag of the same band; its voice must be served by the PARENT's token.
        Instrument sub = instrumentRepository.save(
                Instrument.create("Puzon QA57 sub", bandRepository.findById(1L).orElseThrow()));
        sub.setParentTag(parent);
        instrumentRepository.save(sub);

        byte[] tenPagePdf = TestPdfBuilder.generateLabelled(10);
        Path file = tempDir.resolve("score2.pdf");
        Files.write(file, tenPagePdf);
        ScoreFile sf = scoreFileRepository.save(ScoreFile.forComposition(
                c, "application/pdf", "score2.pdf", (long) tenPagePdf.length,
                "sha-" + System.nanoTime(), file.toAbsolutePath().toString(), 10));
        partRepository.save(CompositionInstrument.forComposition(
                c, sub, "Puzon 3", 8, 9, null, sf, PartSource.MANUAL, 1.0));

        UUID token = tokenService.tokenFor(1L, c.getId(), parent.getId(), "it@test");
        // Union now: s.2–3 + s.5–6 + s.8–9 = 6 pages.
        assertThat(pageCount(publicService.openByToken(token).pdfBytes())).isEqualTo(6);
    }
}
