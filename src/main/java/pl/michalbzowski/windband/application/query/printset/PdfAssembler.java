package pl.michalbzowski.windband.application.query.printset;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;

import pl.michalbzowski.windband.domain.booklet.BookletPager;
import pl.michalbzowski.windband.domain.booklet.SheetPacker;

/**
 * 2026-12-zestaw-druku — the pure PDF side of the print set (no Spring web, no Spring data):
 * sections A→F → one A4 document. Layout rules (grilling 2026-12-12):
 *
 * <ul>
 *   <li>a booklet's cards NEVER share a physical A4 with another booklet's cards — different
 *       booklets enter different physical sleeves, so sections own separate page runs;</li>
 *   <li>cards tile row-major left→right (first source page always top-left = "po lewej"),
 *       both faces of each sheet via {@link BookletPager} slots + {@link SheetPacker};</li>
 *   <li>one header page per non-empty section: name, format, voice list, skipped cells.</li>
 * </ul>
 *
 * <p>Raster route confirmed by spike (PrintSetPdfSpikeTest): PDFBox 3.0.7 has no vector N-up
 * ({@code drawImage} accepts only PDImageXObject/PDInlineImage) → source pages render to 150 DPI
 * images placed on the sheet grid. Critical: ONE PDPageContentStream per output page — multiple
 * streams on one page silently drop earlier draws in PDFBox 3 (spike-verified).
 */
@Service
public final class PdfAssembler {

    /** Rasterization resolution for score pages (print-durable, spike: ~26 kB for three cards). */
    public static final int RENDER_DPI = 150;

    private static final double MM_TO_PT = 72.0d / 25.4d;

    /** Embedded TTF (LGPL) with full Latin-2 coverage — WinAnsi base-14 lacks Polish diacritics. */
    private static final String HEADER_FONT_RESOURCE = "/fonts/DejaVuSansMono.ttf";

    /** Compose all sections into one document; each section keeps its own card size + page run. */
    public byte[] assemble(List<PrintSection> sections) {
        if (sections == null || sections.isEmpty()) {
            throw new IllegalArgumentException("Przynajmniej jedna sekcja jest wymagana.");
        }
        PDDocument out = new PDDocument();
        PDType0Font headerFont = null;
        try {
            headerFont = loadHeaderFont(out);
            for (int sectionIndex = 0; sectionIndex < sections.size(); sectionIndex++) {
                assembleSection(out, sections.get(sectionIndex), sectionIndex, headerFont);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            out.save(bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Nie udało się złożyć zestawu PDF do druku.", e);
        } finally {
            closeQuietly(out);
        }
    }

    /** One shared TTF instance per document — re-loading it per section corrupted early pages. */
    private PDType0Font loadHeaderFont(PDDocument out) throws IOException {
        try (InputStream fontStream = PdfAssembler.class.getResourceAsStream(HEADER_FONT_RESOURCE)) {
            if (fontStream == null) {
                throw new IOException("Brak zasobu fontu: " + HEADER_FONT_RESOURCE);
            }
            return PDType0Font.load(out, fontStream);
        }
    }

    private void assembleSection(PDDocument out, PrintSection section, int sectionIndex,
                                 PDType0Font headerFont) throws IOException {
        drawHeaderPage(out, section, headerFont);

        int voiceCount = section.voices().size();
        PDDocument[] sources = new PDDocument[voiceCount];
        List<Integer> pagesPerVoice = new ArrayList<>(voiceCount);
        try {
            for (int i = 0; i < voiceCount; i++) {
                sources[i] = Loader.loadPDF(section.voices().get(i).scoreSliceBytes());
                pagesPerVoice.add(sources[i].getNumberOfPages());
            }

            // Card slots: each voice is one "composition" of the pager → recto starts + blank fillers
            // between voices (PR-1 T8 rules, unchanged component).
            List<BookletPager.Slot> allSlots = BookletPager.paginate(pagesPerVoice);
            List<Integer> pageCardSlotIndexes = new ArrayList<>();
            for (int i = 0; i < allSlots.size(); i++) {
                if (allSlots.get(i).kind() == BookletPager.Kind.PAGE) {
                    pageCardSlotIndexes.add(i);
                }
            }
            List<Integer> voiceOrdinalInVoice = new ArrayList<>(pageCardSlotIndexes.size());
            for (int card = 0; card < pageCardSlotIndexes.size(); card++) {
                int slotIndex = pageCardSlotIndexes.get(card);
                int voiceIndex = allSlots.get(slotIndex).compositionIndex();
                int ordinal = 0;
                for (int earlier = 0; earlier < slotIndex; earlier++) {
                    if (allSlots.get(earlier).compositionIndex() == voiceIndex
                            && allSlots.get(earlier).kind() == BookletPager.Kind.PAGE) {
                        ordinal++;
                    }
                }
                voiceOrdinalInVoice.add(ordinal);
            }

            SheetPacker.Layout layout = SheetPacker.fit(section.widthMm(), section.heightMm());
            boolean landscape = section.widthMm() > section.heightMm();
            double sheetWmm = landscape ? SheetPacker.A4_HEIGHT_MM : SheetPacker.A4_WIDTH_MM;
            double sheetHmm = landscape ? SheetPacker.A4_WIDTH_MM : SheetPacker.A4_HEIGHT_MM;

            int maxPageIndex = 0;
            for (int card = 0; card < pageCardSlotIndexes.size(); card++) {
                BookletPager.Slot slot = allSlots.get(pageCardSlotIndexes.get(card));
                SheetPacker.Placement pl = SheetPacker.place(slot.cardPosition(), layout,
                        section.widthMm(), section.heightMm());
                maxPageIndex = Math.max(maxPageIndex, (pl.oneBasedSheet() - 1) * 2 + (pl.frontSide() ? 0 : 1));
            }
            int baseGlobalPage = out.getNumberOfPages(); // header page is the first page of this section
            for (int pageIndex = 0; pageIndex <= maxPageIndex; pageIndex++) {
                addCardPage(out, section, sources, allSlots, pageCardSlotIndexes, voiceOrdinalInVoice,
                        layout, sheetWmm, sheetHmm, baseGlobalPage, pageIndex);
            }
        } finally {
            for (PDDocument source : sources) {
                closeQuietly(source);
            }
        }
    }

    /** ONE content stream per output page — all its card draws happen inside that single session. */
    private void addCardPage(PDDocument out, PrintSection section, PDDocument[] sources,
                             List<BookletPager.Slot> allSlots, List<Integer> pageCardSlotIndexes,
                             List<Integer> voiceOrdinalInVoice, SheetPacker.Layout layout,
                             double sheetWmm, double sheetHmm, int baseGlobalPage, int pageIndex)
            throws IOException {
        out.addPage(new PDPage(new PDRectangle((float) (sheetWmm * MM_TO_PT), (float) (sheetHmm * MM_TO_PT))));
        float cardWPt = (float) (section.widthMm() * MM_TO_PT);
        float cardHPt = (float) (section.heightMm() * MM_TO_PT);
        // pageIndex is SECTION-local; the document page is base (header) + pageIndex.
        try (PDPageContentStream cs = new PDPageContentStream(out, out.getPage(baseGlobalPage + pageIndex))) {
            for (int card = 0; card < pageCardSlotIndexes.size(); card++) {
                int slotIndex = pageCardSlotIndexes.get(card);
                BookletPager.Slot slot = allSlots.get(slotIndex);
                SheetPacker.Placement pl = SheetPacker.place(slot.cardPosition(), layout,
                        section.widthMm(), section.heightMm());
                int target = (pl.oneBasedSheet() - 1) * 2 + (pl.frontSide() ? 0 : 1);
                if (target != pageIndex) {
                    continue;
                }
                PDImageXObject image = rasterCard(out, section, sources, allSlots, slotIndex,
                        voiceOrdinalInVoice.get(card));
                cs.drawImage(image, (float) (pl.originXmm() * MM_TO_PT),
                        (float) (pl.originYmmFromBottom() * MM_TO_PT), cardWPt, cardHPt);
            }
        }
    }

    private PDImageXObject rasterCard(PDDocument out, PrintSection section, PDDocument[] sources,
                                      List<BookletPager.Slot> allSlots, int slotIndex, int ordinal)
            throws IOException {
        int voiceIndex = allSlots.get(slotIndex).compositionIndex();
        BufferedImage rendered = new PDFRenderer(sources[voiceIndex])
                .renderImageWithDPI(ordinal, RENDER_DPI, ImageType.RGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(rendered, "png", png);
        String name = String.format("card-s-v%d-p%d", voiceIndex, ordinal);
        return PDImageXObject.createFromByteArray(out, png.toByteArray(), name);
    }

    /** Header page: section identity + what prints + what was skipped (visible, not silent). */
    private void drawHeaderPage(PDDocument out, PrintSection section, PDType0Font font)
            throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        out.addPage(page);
        float marginPt = (float) (25.0 * MM_TO_PT);
        double cursorMm = 32;
        try (PDPageContentStream cs = new PDPageContentStream(out, page)) {
            cs.setNonStrokingColor(Color.BLACK);
            cursorMm = headerLine(cs, font, marginPt, 18f, cursorMm,
                    "Książeczka: " + nullIfBlank(section.bookletName()));
            cursorMm = headerLine(cs, font, marginPt, 11f, cursorMm,
                    "Format karty: " + section.widthMm() + "×" + section.heightMm() + " mm");
            cursorMm += 4;
            cursorMm = headerLine(cs, font, marginPt, 11f, cursorMm,
                    "Głosy w tym zestawie (strony źródłowe):");
            for (PrintSection.VoiceSlice voice : section.voices()) {
                cursorMm = headerLine(cs, font, marginPt, 11f, cursorMm,
                        "  • " + nullIfBlank(voice.role()) + " — strony "
                                + voice.pageFrom() + "–" + voice.pageTo());
            }
            if (!section.skipped().isEmpty()) {
                cursorMm += 4;
                cursorMm = headerLine(cs, font, marginPt, 11f, cursorMm, "Pominięte w druku:");
                for (String skipped : section.skipped()) {
                    cursorMm = headerLine(cs, font, marginPt, 11f, cursorMm, "  − " + skipped);
                }
            }
        }
    }

    private double headerLine(PDPageContentStream cs, PDType0Font font, float marginPt,
                              float sizePt, double topMm, String text) throws IOException {
        cs.beginText();
        cs.setFont(font, sizePt);
        cs.newLineAtOffset(marginPt, (float) ((SheetPacker.A4_HEIGHT_MM - topMm) * MM_TO_PT));
        cs.showText(text);
        cs.endText();
        return topMm + sizePt * 1.6 / 72.0 * 25.4;
    }

    private static String nullIfBlank(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static void closeQuietly(PDDocument doc) {
        if (doc != null) {
            try {
                doc.close();
            } catch (IOException ignored) {
                // closing is best-effort in a finally path; the save already happened
            }
        }
    }
}
