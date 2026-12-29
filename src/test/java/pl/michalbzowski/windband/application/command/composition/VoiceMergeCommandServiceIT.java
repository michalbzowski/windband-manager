package pl.michalbzowski.windband.application.command.composition;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pl.michalbzowski.windband.BaseIntegrationTest;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.PartSource;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Drzewo tag → głosy — the EXPLICIT merge of two key-variant voices (K6) over the REAL Spring
 * context: contiguity is enforced ({15}∪{16} ✓, {15}∪{20} ✗), overlap is rejected, cross-tag and
 * cross-composition merges are rejected, the surviving row carries the merged range + HYBRID
 * source + the actor's audit pair, and #407 semantics hold — nothing merges by itself.
 */
class VoiceMergeCommandServiceIT extends BaseIntegrationTest {

    @Autowired private BandRepository bandRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private CompositionRepository compositionRepository;
    @Autowired private CompositionInstrumentRepository partRepository;
    @Autowired private ScoreFileRepository scoreFileRepository;
    @Autowired private VoiceMergeCommandService mergeService;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Path tempDir;
    private Long myCompositionId;

    @BeforeEach
    void makeTempDir() throws Exception {
        tempDir = Files.createTempDirectory("voice-merge-it-");
    }

    @AfterEach
    void cleanup() {
        if (myCompositionId != null) {
            jdbcTemplate.update("DELETE FROM composition_instruments WHERE composition_id = ?", myCompositionId);
            jdbcTemplate.update("DELETE FROM score_files WHERE composition_id = ?", myCompositionId);
            jdbcTemplate.update("DELETE FROM compositions WHERE id = ?", myCompositionId);
            myCompositionId = null;
        }
    }

    private Instrument tag() {
        return instrumentRepository.findByNameAndBandId("Puzon QA58", 1L)
                .orElseGet(() -> instrumentRepository.save(
                        Instrument.create("Puzon QA58", bandRepository.findById(1L).orElseThrow())));
    }

    private Composition seed() {
        var band = bandRepository.findById(1L).orElseThrow();
        Composition c = compositionRepository.save(Composition.create("QA58 Merge-IT", null, null, null, band));
        myCompositionId = c.getId();
        return c;
    }

    private ScoreFile seedScoreFile(Composition c) throws Exception {
        byte[] pdf = TestPdfBuilder.generateLabelled(20);
        Path file = tempDir.resolve("score.pdf");
        Files.write(file, pdf);
        return scoreFileRepository.save(ScoreFile.forComposition(
                c, "application/pdf", "score.pdf", (long) pdf.length,
                "sha-" + System.nanoTime(), file.toAbsolutePath().toString(), 20));
    }

    private CompositionInstrument voice(Composition c, ScoreFile sf, String role, int from, int to) {
        return partRepository.save(CompositionInstrument.forComposition(
                c, tag(), role, from, to, null, sf, PartSource.MANUAL, 1.0));
    }

    @Test
    @DisplayName("contiguous key variants merge into one voice: range union, HYBRID source, actor audit")
    void contiguousMerge_succeeds() throws Exception {
        Composition c = seed();
        ScoreFile sf = seedScoreFile(c);
        CompositionInstrument a = voice(c, sf, "Puzon 1 (Kl. Wiol)", 15, 15);
        CompositionInstrument b = voice(c, sf, "Puzon 1", 16, 16);

        CompositionInstrument merged = mergeService.merge(1L, c.getId(), a.getId(), b.getId(), "Puzon 1", "it@test");

        assertThat(merged.getPageFrom()).isEqualTo(15);
        assertThat(merged.getPageTo()).isEqualTo(16);
        assertThat(merged.getInstrumentRole()).isEqualTo("Puzon 1");
        assertThat(merged.getSource()).isEqualTo(PartSource.HYBRID);
        assertThat(merged.getVerifiedBy()).isEqualTo("it@test");
        // Exactly one row left under the tag — the other was deleted.
        assertThat(partRepository.findAllByComposition(c)).hasSize(1);
        assertThat(partRepository.findById(b.getId())).isEmpty();
    }

    @Test
    @DisplayName("non-contiguous pages (a gap) are rejected with a Polish message naming both voices")
    void gap_rejected() throws Exception {
        Composition c = seed();
        ScoreFile sf = seedScoreFile(c);
        CompositionInstrument a = voice(c, sf, "Puzon 1 (Kl. Wiol)", 15, 15);
        CompositionInstrument b = voice(c, sf, "Puzon 1", 20, 20);

        assertThatThrownBy(() -> mergeService.merge(1L, c.getId(), a.getId(), b.getId(), "Puzon 1", "it@test"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nie są ciągłe");
        // Nothing changed.
        assertThat(partRepository.findAllByComposition(c)).hasSize(2);
    }

    @Test
    @DisplayName("overlapping pages are rejected")
    void overlap_rejected() throws Exception {
        Composition c = seed();
        ScoreFile sf = seedScoreFile(c);
        CompositionInstrument a = voice(c, sf, "Puzon 1 (Kl. Wiol)", 15, 16);
        CompositionInstrument b = voice(c, sf, "Puzon 1", 16, 17);

        assertThatThrownBy(() -> mergeService.merge(1L, c.getId(), a.getId(), b.getId(), "Puzon 1", "it@test"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pokrywają");
    }

    @Test
    @DisplayName("cross-tag merge is rejected (a merge never re-homes a voice)")
    void crossTag_rejected() throws Exception {
        Composition c = seed();
        ScoreFile sf = seedScoreFile(c);
        Instrument otherTag = instrumentRepository.findByNameAndBandId("Tuba QA58", 1L)
                .orElseGet(() -> instrumentRepository.save(
                        Instrument.create("Tuba QA58", bandRepository.findById(1L).orElseThrow())));
        CompositionInstrument a = voice(c, sf, "Puzon 1 (Kl. Wiol)", 15, 15);
        CompositionInstrument b = partRepository.save(CompositionInstrument.forComposition(
                c, otherTag, "Tuba 1", 16, 16, null, sf, PartSource.MANUAL, 1.0));

        assertThatThrownBy(() -> mergeService.merge(1L, c.getId(), a.getId(), b.getId(), "Puzon 1", "it@test"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("różnymi tagami");
    }

    @Test
    @DisplayName("a voice from another composition cannot be merged in")
    void foreignComposition_rejected() throws Exception {
        Composition c = seed();
        ScoreFile sf = seedScoreFile(c);
        CompositionInstrument a = voice(c, sf, "Puzon 1 (Kl. Wiol)", 15, 15);

        var band = bandRepository.findById(1L).orElseThrow();
        Composition other = compositionRepository.save(Composition.create("QA58 other", null, null, null, band));
        Long otherId = other.getId();
        byte[] pdf = TestPdfBuilder.generateLabelled(20);
        Path file = tempDir.resolve("other.pdf");
        Files.write(file, pdf);
        ScoreFile sf2 = scoreFileRepository.save(ScoreFile.forComposition(
                other, "application/pdf", "other.pdf", (long) pdf.length,
                "sha-" + System.nanoTime(), file.toAbsolutePath().toString(), 20));
        CompositionInstrument b = partRepository.save(CompositionInstrument.forComposition(
                other, tag(), "Puzon 1", 16, 16, null, sf2, PartSource.MANUAL, 1.0));

        assertThatThrownBy(() -> mergeService.merge(1L, c.getId(), a.getId(), b.getId(), "Puzon 1", "it@test"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nie należy do tego utworu");
        jdbcTemplate.update("DELETE FROM composition_instruments WHERE composition_id = ?", otherId);
        jdbcTemplate.update("DELETE FROM score_files WHERE composition_id = ?", otherId);
        jdbcTemplate.update("DELETE FROM compositions WHERE id = ?", otherId);
    }

    @Test
    @DisplayName("#407 regression: two DIFFERENT voices under one tag stay separate without an explicit merge")
    void noImplicitMerge() throws Exception {
        Composition c = seed();
        ScoreFile sf = seedScoreFile(c);
        voice(c, sf, "Tuba I", 5, 6);
        voice(c, sf, "Tuba II", 7, 8);

        // No merge action was taken — both rows must still exist, untouched.
        assertThat(partRepository.findAllByComposition(c)).hasSize(2);
    }
}
