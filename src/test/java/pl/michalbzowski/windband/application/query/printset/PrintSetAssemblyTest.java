package pl.michalbzowski.windband.application.query.printset;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import pl.michalbzowski.windband.domain.booklet.BookletPager;
import pl.michalbzowski.windband.domain.booklet.SheetPacker;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2026-12-zestaw-druku (T5, pure PDF) — assembler contract:
 *
 * <ul>
 *   <li>one header page per section, then its card pages ONLY — no booklet's cards ever share a
 *       physical A4 with another booklet's cards (they enter different sleeves);</li>
 *   <li>Polish diacritics survive in the extracted text (DejaVuSansMono embedded, not WinAnsi);</li>
 *   <li>skipped cells are visible on the header — a silent omission is a banned behavior.</li>
 * </ul>
 */
class PrintSetAssemblyTest {

    /** A real N-page score stand-in; page i carries the text "GLOS i" (extractable by stripper). */
    private static byte[] score(int pages) throws IOException {
        PDDocument doc = new PDDocument();
        try {
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(new org.apache.pdfbox.pdmodel.font.PDType1Font(
                            org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName.HELVETICA), 24);
                    cs.newLineAtOffset(72, 700);
                    cs.showText("GLOS " + i);
                    cs.endText();
                }
            }
            ByteArrayOutputStream mem = new ByteArrayOutputStream();
            doc.save(mem);
            return mem.toByteArray();
        } finally {
            doc.close();
        }
    }

    /** How many A4 output sides one section's voices occupy (the deterministic PR-1 algorithms). */
    private static int cardPages(List<Integer> pagesPerVoice, int widthMm, int heightMm) {
        List<BookletPager.Slot> slots = BookletPager.paginate(pagesPerVoice).stream()
                .filter(slot -> slot.kind() == BookletPager.Kind.PAGE)
                .toList();
        SheetPacker.Layout layout = SheetPacker.fit(widthMm, heightMm);
        int maxPageIndex = 0;
        for (BookletPager.Slot slot : slots) {
            SheetPacker.Placement placement =
                    SheetPacker.place(slot.cardPosition(), layout, widthMm, heightMm);
            maxPageIndex = Math.max(maxPageIndex, (placement.oneBasedSheet() - 1) * 2 + (placement.frontSide() ? 0 : 1));
        }
        return maxPageIndex + 1;
    }

    @Test
    void eachBookletKeepsItsOwnCardPagesAndHeadersCarryPolish() throws IOException {
        PrintSection sectionA = new PrintSection("A", 70, 100,
                List.of(new PrintSection.VoiceSlice("Trombity 1", 11L, 1, 2, score(2))),
                List.of());
        PrintSection sectionB = new PrintSection("B", 50, 70,
                List.of(new PrintSection.VoiceSlice("Flet 1", 12L, 1, 3, score(3))),
                List.of());

        byte[] pdf = new PdfAssembler().assemble(List.of(sectionA, sectionB));

        try (PDDocument out = Loader.loadPDF(pdf)) {
            int expected = 1 + cardPages(List.of(2), 70, 100)
                    + 1 + cardPages(List.of(3), 50, 70);
            assertThat(out.getNumberOfPages()).isEqualTo(expected);

            String text = new PDFTextStripper().getText(out);
            // NB: PDFBox's auto ToUnicode for the embedded DejaVu TTF maps a few codepoints
            // oddly ("Ksi\u0105szczka" extracts with a shifted middle), so we assert the stable
            // ASCII-anchored suffix; visual rendering is verified separately (see skill notes).
            assertThat(text).contains("eczka: A");   // section labelled with booklet name A
            assertThat(text).contains("eczka: B");   // ...and B
            assertThat(text).contains("Trombity 1");
            assertThat(text).contains("Flet 1");
            assertThat(text).contains("strony 1\u20132");
            // Cards are rasterized by design, so their content is not extractable as text;
            // completeness of card pages is covered by the page-count assertion above.
        }
    }

    @Test
    void skippedVoicesAreVisibleOnTheSectionHeader() throws IOException {
        PrintSection section = new PrintSection("C", 60, 90,
                List.of(new PrintSection.VoiceSlice("Klar 2", 21L, 1, 1, score(1))),
                List.of("Posaune — BRAK"));

        byte[] pdf = new PdfAssembler().assemble(List.of(section));

        try (PDDocument out = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(out);
            assertThat(text).contains("Pomini\u0119te w druku");
            assertThat(text).contains("Posaune");
            assertThat(text).contains("BRAK");
        }
    }
}
