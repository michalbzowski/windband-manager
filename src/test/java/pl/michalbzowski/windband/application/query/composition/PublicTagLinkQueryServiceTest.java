package pl.michalbzowski.windband.application.query.composition;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.michalbzowski.windband.application.command.composition.PdfPageExtractor;
import pl.michalbzowski.windband.application.command.composition.TestPdfBuilder;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.composition.TagShareToken;
import pl.michalbzowski.windband.domain.composition.TagShareTokenRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Drzewo tag → głosy — the PUBLIC tag read service, branch by branch (mocked ports):
 * unknown token fails closed (404), a tag with no voices or no covering PDF is a 409 conflict,
 * and the happy path returns the merged slice with correct metadata.
 */
@ExtendWith(MockitoExtension.class)
class PublicTagLinkQueryServiceTest {

    @Mock private TagShareTokenRepository tokenRepository;
    @Mock private CompositionInstrumentRepository partRepository;
    @Mock private InstrumentRepository instrumentRepository;
    @Mock private ScoreFileRepository scoreFileRepository;
    @Mock private PdfPageExtractor pageExtractor;

    @TempDir Path tempDir;

    private PublicTagLinkQueryService service() {
        return new PublicTagLinkQueryService(tokenRepository, partRepository,
                instrumentRepository, scoreFileRepository, pageExtractor);
    }

    private TagShareToken share(Composition composition, Instrument tag) {
        TagShareToken t = mock(TagShareToken.class);
        when(t.getComposition()).thenReturn(composition);
        when(t.getInstrument()).thenReturn(tag);
        return t;
    }

    @Test
    @DisplayName("unknown token → TokenNotFoundException (uniform 404, no oracle)")
    void unknownToken_failsClosed() {
        when(tokenRepository.findByToken(any(UUID.class))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service().openByToken(UUID.randomUUID()))
                .isInstanceOf(PublicTagLinkQueryService.TokenNotFoundException.class);
    }

    @Test
    @DisplayName("tag with no accepted voices → 409 conflict (nothing to serve)")
    void emptyGroup_conflict() {
        UUID token = UUID.randomUUID();
        Composition composition = mock(Composition.class);
        Instrument tag = mock(Instrument.class);
        TagShareToken t = share(composition, tag);
        when(tokenRepository.findByToken(token)).thenReturn(Optional.of(t));
        when(instrumentRepository.findSubtagsByParent(tag)).thenReturn(List.of());
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of());

        assertThatThrownBy(() -> service().openByToken(token))
                .isInstanceOf(PartLinkQueryService.NoCoveringFileException.class);
    }

    @Test
    @DisplayName("no uploaded PDF covers the union → 409 conflict")
    void noCoveringFile_conflict() throws Exception {
        UUID token = UUID.randomUUID();
        Composition composition = mock(Composition.class);
        Instrument tag = mock(Instrument.class);
        TagShareToken t = share(composition, tag);
        when(tokenRepository.findByToken(token)).thenReturn(Optional.of(t));
        when(instrumentRepository.findSubtagsByParent(tag)).thenReturn(List.of());

        CompositionInstrument voice = mock(CompositionInstrument.class);
        when(voice.getInstrument()).thenReturn(tag);
        when(voice.getPageFrom()).thenReturn(2);
        when(voice.getPageTo()).thenReturn(3);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(voice));

        ScoreFile small = mock(ScoreFile.class);
        when(small.getId()).thenReturn(9L);
        when(small.getPageCount()).thenReturn(1);   // too small for pages 2–3
        when(scoreFileRepository.findAllByComposition(composition)).thenReturn(List.of(small));

        assertThatThrownBy(() -> service().openByToken(token))
                .isInstanceOf(PartLinkQueryService.NoCoveringFileException.class);
    }

    @Test
    @DisplayName("happy path: merged slice served with correct metadata")
    void happyPath_servesMergedSlice() throws Exception {
        UUID token = UUID.randomUUID();
        Composition composition = mock(Composition.class);
        when(composition.getTitle()).thenReturn("QA57");
        Instrument tag = mock(Instrument.class);
        when(tag.getId()).thenReturn(3L);
        when(tag.getName()).thenReturn("Puzon QA57");
        TagShareToken t = share(composition, tag);
        when(tokenRepository.findByToken(token)).thenReturn(Optional.of(t));
        when(instrumentRepository.findSubtagsByParent(tag)).thenReturn(List.of());

        CompositionInstrument voice = mock(CompositionInstrument.class);
        when(voice.getInstrument()).thenReturn(tag);
        when(voice.getPageFrom()).thenReturn(2);
        when(voice.getPageTo()).thenReturn(3);
        when(partRepository.findAllByComposition(composition)).thenReturn(List.of(voice));

        byte[] fullPdf = TestPdfBuilder.generateLabelled(10);
        Path file = tempDir.resolve("score.pdf");
        Files.write(file, fullPdf);
        ScoreFile sf = mock(ScoreFile.class);
        when(sf.getId()).thenReturn(9L);
        when(sf.getPageCount()).thenReturn(10);
        when(sf.getStoragePath()).thenReturn(file.toAbsolutePath().toString());
        when(sf.getMimeType()).thenReturn("application/pdf");
        when(scoreFileRepository.findAllByComposition(composition)).thenReturn(List.of(sf));

        byte[] slice = new byte[]{1, 2, 3};
        when(pageExtractor.extractPages(any(byte[].class), anyList())).thenReturn(slice);

        PublicTagLinkQueryService.PublicTag served = service().openByToken(token);
        assertThat(served.pdfBytes()).isEqualTo(slice);
        assertThat(served.pageFrom()).isEqualTo(2);
        assertThat(served.pageTo()).isEqualTo(3);
        assertThat(served.compositionTitle()).isEqualTo("QA57");
        assertThat(served.tagName()).isEqualTo("Puzon QA57");
        assertThat(served.mimeType()).isEqualTo("application/pdf");
    }
}
