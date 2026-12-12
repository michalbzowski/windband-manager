package pl.michalbzowski.windband.application.query.printset;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import pl.michalbzowski.windband.application.command.composition.PdfPageExtractor;
import pl.michalbzowski.windband.application.query.composition.CompositionQueryService;
import pl.michalbzowski.windband.application.query.composition.PartLinkQueryService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletOverride;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.domain.composition.ScoreFileRepository;
import pl.michalbzowski.windband.domain.member.Instrument;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2026-12-zestaw-druku (T5, service contract) — planowanie zestawu z fail-closed:
 * happy path (sekcja z głosem), brakujący plik blokująca CAŁOŚĆ z PL listą, brak dopasowań
 * i REST nad auto-odpowiedzią.
 */
@ExtendWith(MockitoExtension.class)
class PrintSetQueryServiceTest {

    private static final long BAND_ID = 1L;
    private static final long COMPOSITION_ID = 7L;
    private static final long PART_ID = 9L;
    private static final long FILE_ID = 55L;

    @TempDir
    Path dir;

    @Mock private CompositionQueryService compositionQueryService;
    @Mock private BookletRepository bookletRepository;
    @Mock private CompositionInstrumentRepository partsRepository;
    @Mock private pl.michalbzowski.windband.domain.booklet.BookletOverrideRepository overrideRepository;
    @Mock private PartLinkQueryService partLinkQueryService;
    @Mock private ScoreFileRepository scoreFileRepository;

    private Band band;
    private Composition composition;
    private Instrument tag;
    private Booklet bookletA;
    private CompositionInstrument part;
    private PrintSetQueryService service;

    @BeforeEach
    void setUp() {
        band = mock(Band.class);
        when(band.getId()).thenReturn(BAND_ID);
        composition = mock(Composition.class);
        lenient().when(composition.getId()).thenReturn(COMPOSITION_ID);
        tag = mock(Instrument.class);
        lenient().when(tag.getName()).thenReturn("Trombita 1");
        when(tag.getBand()).thenReturn(band);
        bookletA = Booklet.create("A", 70, 100, band);
        bookletA.addInstrument(tag);
        part = mock(CompositionInstrument.class);
        lenient().when(part.getId()).thenReturn(PART_ID);
        lenient().when(part.getInstrumentRole()).thenReturn("Trombita 1");
        service = new PrintSetQueryService(compositionQueryService, bookletRepository, partsRepository,
                overrideRepository, partLinkQueryService, scoreFileRepository,
                new PdfPageExtractor(), new PdfAssembler());
    }

    /** A real N-page score on disk (the extractor reads the true file). */
    private Path writeScore(int pages) throws IOException {
        PDDocument doc = new PDDocument();
        try {
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 20);
                    cs.newLineAtOffset(72, 700);
                    cs.showText("STRONA-" + i);
                    cs.endText();
                }
            }
            Path score = dir.resolve("score.pdf");
            doc.save(score.toFile());
            return score;
        } finally {
            doc.close();
        }
    }

    private ScoreFile scoreFile(Path path) {
        ScoreFile file = mock(ScoreFile.class);
        when(file.getStoragePath()).thenReturn(path.toAbsolutePath().toString());
        return file;
    }

    private PartLinkQueryService.PartLink link(int from, int to) {
        return new PartLinkQueryService.PartLink(PART_ID, COMPOSITION_ID, BAND_ID, FILE_ID,
                "score.pdf", "application/pdf", 123L, "XYZ", "Trombita 1", from, to);
    }

    @Test
    void happyPath_printsMatchingVoice_withHeaderNamingBookletAndRole() throws Exception {
        when(compositionQueryService.get(COMPOSITION_ID, BAND_ID)).thenReturn(composition);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(BAND_ID))
                .thenReturn(List.of(bookletA));
        when(overrideRepository.findAllByBookletId(any())).thenReturn(List.of());
        when(partsRepository.findAllByComposition(composition)).thenReturn(List.of(part));
        when(partLinkQueryService.open(PART_ID, COMPOSITION_ID, BAND_ID)).thenReturn(link(1, 3));
        ScoreFile file = scoreFile(writeScore(3));
        when(scoreFileRepository.findById(FILE_ID)).thenReturn(Optional.of(file));

        byte[] pdf = service.buildPdf(BAND_ID, COMPOSITION_ID);
        assertThat(pdf).isNotEmpty();

        try (var out = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            String text = new org.apache.pdfbox.text.PDFTextStripper().getText(out);
            // "eczka" anchors the booklet name (the diacritic-heavy prefix maps unstably in
            // PDFBox's auto ToUnicode for the embedded TTF; rendering itself is verifiably correct).
            assertThat(text).contains("eczka: A");
            assertThat(text).contains("Trombita 1");
            assertThat(text).doesNotContain("Pomini\u0119te w druku");
        }
    }

    @Test
    void missingCoveringFile_blocksWholeSet_withPolishList() throws Exception {
        when(compositionQueryService.get(COMPOSITION_ID, BAND_ID)).thenReturn(composition);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(BAND_ID))
                .thenReturn(List.of(bookletA));
        when(overrideRepository.findAllByBookletId(any())).thenReturn(List.of());
        when(partsRepository.findAllByComposition(composition)).thenReturn(List.of(part));
        when(partLinkQueryService.open(PART_ID, COMPOSITION_ID, BAND_ID)).thenReturn(link(2, 4));
        // the score on disk has only ONE page — pages 2–4 cannot be covered: fail closed.
        ScoreFile file = scoreFile(writeScore(1));
        when(scoreFileRepository.findById(FILE_ID)).thenReturn(Optional.of(file));

        assertThatThrownBy(() -> service.buildPdf(BAND_ID, COMPOSITION_ID))
                .isInstanceOf(PrintSetQueryService.MissingFilesException.class)
                .hasMessageContaining("Trombita 1")
                .hasMessageContaining("Niekompletne");
    }

    @Test
    void noMatchingPart_atAll_noSectionNoPdf() {
        when(compositionQueryService.get(COMPOSITION_ID, BAND_ID)).thenReturn(composition);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(BAND_ID))
                .thenReturn(List.of(bookletA));
        when(overrideRepository.findAllByBookletId(any())).thenReturn(List.of());
        when(partsRepository.findAllByComposition(composition)).thenReturn(List.of());

        assertThatThrownBy(() -> service.buildPdf(BAND_ID, COMPOSITION_ID))
                .isInstanceOf(PrintSetQueryService.EmptyPrintSetException.class)
                .hasMessageContaining("pasuj");
    }

    @Test
    void noBooklets_atAll_explicitMessage() {
        when(compositionQueryService.get(COMPOSITION_ID, BAND_ID)).thenReturn(composition);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(BAND_ID))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.buildPdf(BAND_ID, COMPOSITION_ID))
                .isInstanceOf(PrintSetQueryService.EmptyPrintSetException.class)
                .hasMessageContaining("listy");
    }

    @Test
    void restOverride_beatsAutoMatch_andRemovesTheSection() {
        when(compositionQueryService.get(COMPOSITION_ID, BAND_ID)).thenReturn(composition);
        when(bookletRepository.findAllByBandIdOrderByUpdatedAtDesc(BAND_ID))
                .thenReturn(List.of(bookletA));
        BookletOverride rest = mock(BookletOverride.class);
        when(rest.getPart()).thenReturn(null);
        when(rest.getComposition()).thenReturn(composition);
        when(rest.getInstrument()).thenReturn(tag);
        when(overrideRepository.findAllByBookletId(any())).thenReturn(List.of(rest));
        when(partsRepository.findAllByComposition(composition)).thenReturn(List.of(part));
        when(tag.getId()).thenReturn(31L);

        // One candidate would have auto-matched (BRAK is NOT the case) — but the explicit REST
        // decision must win: no voice prints, hence an empty set, not a silent inclusion.
        assertThatThrownBy(() -> service.buildPdf(BAND_ID, COMPOSITION_ID))
                .isInstanceOf(PrintSetQueryService.EmptyPrintSetException.class);
    }
}
