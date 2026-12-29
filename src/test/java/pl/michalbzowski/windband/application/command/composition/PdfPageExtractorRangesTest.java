package pl.michalbzowski.windband.application.command.composition;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

/**
 * Multi-range variant (drzewo tag→głosy): one document may gather several disjoint page
 * ranges of a composition — e.g. tag Puzon = voice Solo s. 35 + voice Puzon 1 s. 15–16.
 * Every assertion round-trips the bytes through PDFBox (pages counted, source text kept),
 * exactly like {@link PdfPageExtractorTest}.
 */
class PdfPageExtractorRangesTest {

    private final PdfPageExtractor extractor = new PdfPageExtractor();

    private static int pageCount(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        }
    }

    /** Page n of a TestPdfBuilder document contains the text "PAGE-n" (see builder). */
    private static String docText(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
        }
    }

    @Test
    void multipleRanges_mergesIntoOneDocumentInAscendingOrder() throws Exception {
        byte[] ten = TestPdfBuilder.generateLabelled(10);
        // tag Puzon shape: {35 analog → page 8} ∪ {15–16 analog → pages 2–3}: ascending result 2,3,8
        byte[] cut = extractor.extractPages(ten, List.of(new int[]{2, 3}, new int[]{8, 8}));

        assertThat(cut).isNotNull();
        assertThat(pageCount(cut)).isEqualTo(3);
        // Order must be source-ascending even though the caller listed the 35-like range last:
        // the merged book contains exactly the text of pages 2, 3 and 8 — nothing else.
        String text = docText(cut);
        assertThat(text).contains("PAGE-2").contains("PAGE-3").contains("PAGE-8");
        assertThat(text).doesNotContain("PAGE-4").doesNotContain("PAGE-5").doesNotContain("PAGE-6");
    }

    @Test
    void overlappingRanges_mergeWithoutDuplicatingPages() throws Exception {
        byte[] cut = extractor.extractPages(TestPdfBuilder.generateLabelled(10),
                List.of(new int[]{2, 4}, new int[]{3, 5}));

        assertThat(cut).isNotNull();
        // Union {2..5} = 4 pages — the shared page 3–4 must NOT appear twice.
        assertThat(pageCount(cut)).isEqualTo(4);
    }

    @Test
    void unsortedCallerInput_isNormalised() throws Exception {
        byte[] src = TestPdfBuilder.generateLabelled(10);
        byte[] cut = extractor.extractPages(src, List.of(new int[]{7, 7}, new int[]{2, 3}));

        assertThat(cut).isNotNull();
        assertThat(pageCount(cut)).isEqualTo(3);
        String text = docText(cut);
        assertThat(text).contains("PAGE-2").contains("PAGE-7");
        assertThat(text).doesNotContain("PAGE-4").doesNotContain("PAGE-5").doesNotContain("PAGE-6");
    }

    @Test
    void singleRange_behavesLikeTwoArgExtract() throws Exception {
        byte[] src = TestPdfBuilder.generateLabelled(6);
        byte[] cut = extractor.extractPages(src, List.of(new int[]{4, 5}));

        assertThat(cut).isNotNull();
        assertThat(pageCount(cut)).isEqualTo(2);
        String text = docText(cut);
        assertThat(text).contains("PAGE-4").contains("PAGE-5");
        assertThat(text).doesNotContain("PAGE-6");
    }

    @Test
    void rangeBeyondPageCount_returnsNullFailClosed() {
        assertThat(extractor.extractPages(TestPdfBuilder.generate(3),
                List.of(new int[]{1, 2}, new int[]{9, 10}))).isNull();
    }

    @Test
    void invertedOrInvalidRange_returnsNull() {
        assertThat(extractor.extractPages(TestPdfBuilder.generate(5),
                List.of(new int[]{3, 3}, new int[]{6, 2}))).isNull();
        assertThat(extractor.extractPages(TestPdfBuilder.generate(5),
                List.of(new int[]{0, 3}))).isNull();
    }

    @Test
    void nullOrEmptyInput_returnsNull() {
        assertThat(extractor.extractPages(null, List.of(new int[]{1, 2}))).isNull();
        assertThat(extractor.extractPages(TestPdfBuilder.generate(3), List.of())).isNull();
        assertThat(extractor.extractPages(TestPdfBuilder.generate(3), List.<int[]>of())).isNull();
    }

    @Test
    void nullEntryInList_returnsNull() {
        // Defensive: a malformed entry fails closed instead of an NPE 500 later.
        assertThat(extractor.extractPages(TestPdfBuilder.generate(3), java.util.Arrays.asList(new int[]{1, 2}, null)))
                .isNull();
    }
}
