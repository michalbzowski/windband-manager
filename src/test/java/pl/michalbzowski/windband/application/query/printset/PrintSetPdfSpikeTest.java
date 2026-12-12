package pl.michalbzowski.windband.application.query.printset;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;

import javax.imageio.ImageIO;

import pl.michalbzowski.windband.domain.booklet.SheetPacker;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spike (decyzja 2026-12-12): PDFBox 3.0.7 + SheetPacker — czy kafelkowanie kart na A4
 * dwustronne domyka się wyłącznie publicznym API (render strony źródłowej → drawImage w siatce).
 * Karta 100×200 mm = dokładnie 2 na stronę; głos 3-stronicowy → przód 2 karty + tył 1 karta.
 */
class PrintSetPdfSpikeTest {

    private static final double MM_TO_PT = 72.0d / 25.4d;
    private static final int CARD_W_MM = 100;
    private static final int CARD_H_MM = 200;

    /** Zapełnia stronę nuty prostokątami (wymiary w punktac) — treść do weryfikacji pikselowo. */
    private static void addScorePage(PDDocument doc, int pageIndex) throws Exception {
        PDPage page = new PDPage(new PDRectangle(420f, 595f));
        doc.addPage(page);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            cs.setNonStrokingColor(Color.BLACK);
            for (int i = 0; i < 6; i++) {
                cs.addRect(40 + i * 8f, 120 + i * 60f, 320, 28);
                cs.fill();
            }
        }
    }

    @Test
    void tilesThreeCardsOfOneVoiceOntoDuplexA4() throws Exception {
        PDDocument source = new PDDocument();
        addScorePage(source, 0);
        addScorePage(source, 1);
        addScorePage(source, 2);

        SheetPacker.Layout layout = SheetPacker.fit(CARD_W_MM, CARD_H_MM);
        assertThat(layout.cellsPerSide()).isEqualTo(2).as("karta 100×200 → 2 na stronę");

        int cardCount = 3;
        PDDocument out = new PDDocument();
        List<SheetPacker.Placement> placements = new java.util.ArrayList<>();
        for (int k = 0; k < cardCount; k++) {
            placements.add(SheetPacker.place(k, layout, CARD_W_MM, CARD_H_MM));
        }
        int maxSheet = placements.stream().mapToInt(SheetPacker.Placement::oneBasedSheet).max().orElse(1);
        for (int sheet = 1; sheet <= maxSheet; sheet++) {
            out.addPage(new PDPage(PDRectangle.A4));          // przód arkusza
            out.addPage(new PDPage(PDRectangle.A4));          // tył (nawet pusty → parzysta liczba)
        }

        float wPt = (float) (CARD_W_MM * MM_TO_PT);
        float hPt = (float) (CARD_H_MM * MM_TO_PT);
        int maxPageIndex = 0;
        for (SheetPacker.Placement pl : placements) {
            maxPageIndex = Math.max(maxPageIndex, (pl.oneBasedSheet() - 1) * 2 + (pl.frontSide() ? 0 : 1));
        }
        // JEDEN strumień zawartości na stronę PDF — wszystkie kafle tej strony w jednej sesji.
        for (int pageIndex = 0; pageIndex <= maxPageIndex; pageIndex++) {
            try (PDPageContentStream cs = new PDPageContentStream(out, out.getPage(pageIndex))) {
                for (int k = 0; k < cardCount; k++) {
                    SheetPacker.Placement pl = placements.get(k);
                    int target = (pl.oneBasedSheet() - 1) * 2 + (pl.frontSide() ? 0 : 1);
                    if (target != pageIndex) {
                        continue;
                    }
                    BufferedImage rendered =
                            new PDFRenderer(source).renderImageWithDPI(k, 150, ImageType.RGB);
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    ImageIO.write(rendered, "png", png);
                    PDImageXObject image =
                            PDImageXObject.createFromByteArray(out, png.toByteArray(), "card-" + k);
                    float xPt = (float) (pl.originXmm() * MM_TO_PT);
                    float yPt = (float) (pl.originYmmFromBottom() * MM_TO_PT);
                    cs.drawImage(image, xPt, yPt, wPt, hPt);
                }
            }
        }

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        out.save(bytes);
        byte[] pdf = bytes.toByteArray();
        System.out.println("[spike] rozmiar pliku: " + pdf.length / 1024 + " kB (3 karty @150dpi)");

        assertThat(new String(pdf, 0, 4)).startsWith("%PDF");
        assertThat(out.getNumberOfPages()).isEqualTo(2).as("przód + tył = 2 strony PDF");
        System.out.println("[spike] content p0: " + contentsOf(out.getPage(0)));
        System.out.println("[spike] content p1: " + contentsOf(out.getPage(1)));

        // Weryfikacja pikselowa: render wynik @50dpi i sprawdzaj treść w komórkach kart.
        BufferedImage front = new PDFRenderer(Loader.loadPDF(pdf)).renderImageWithDPI(0, 50, ImageType.RGB);
        BufferedImage back = new PDFRenderer(Loader.loadPDF(pdf)).renderImageWithDPI(1, 50, ImageType.RGB);
        dump(front, "PRZÓD");
        dump(back, "TYŁ");

        assertThat(hasInk(front, 55, 148.5)).as("przód: karta lewa (col 0)").isTrue();
        assertThat(hasInk(front, CARD_W_MM + 5 + 50, 148.5)).as("przód: karta prawa (col 1)").isTrue();
        assertThat(hasInk(back, 55, 148.5)).as("tył: karta col 0").isTrue();
        assertThat(hasInk(back, CARD_W_MM + 5 + 50, 148.5)).as("tył: col 1 pusty").isFalse();

        source.close();
        out.close();
    }

    /**
     * true, jeśli wewnątrz komórki karty (środkowe 60% wokół podanego środka w mm)
     * istnieje treść: siatka 5×5 punktów, wymagane ≥3 ciemne.
     */
    private static boolean hasInk(BufferedImage img, double centerXmm, double centerYFromTopMm) {
        double pxPerMm = img.getWidth() / (double) SheetPacker.A4_WIDTH_MM;
        int hits = 0;
        for (int gx = -2; gx <= 2; gx++) {
            for (int gy = -2; gy <= 2; gy++) {
                double xmMm = centerXmm + gx * (CARD_W_MM * 0.15);
                double ymMm = centerYFromTopMm + gy * (CARD_H_MM * 0.15);
                int px = (int) (xmMm * pxPerMm);
                int py = (int) (ymMm * pxPerMm);
                if (isInk(img, px, py)) {
                    hits++;
                }
            }
        }
        return hits >= 3;
    }

    /** true = piksel ciemny (treść nut na pozycji karty), false = papier. */
    private static boolean isInk(BufferedImage img, int x, int y) {
        int rgb = img.getRGB(x, y);
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return (r + g + b) / 3 < 128;
    }

    /** Wypisuje ASCII-mapę ciemności strony (48×33) — diagnostyka układu kart. */
    static void dump(BufferedImage img, String label) {
        int w = img.getWidth();
        int h = img.getHeight();
        StringBuilder sb = new StringBuilder("\n=== " + label + " ===\n");
        for (int i = 0; i < 33; i++) {
            for (int j = 0; j < 48; j++) {
                sb.append(isInk(img, j * w / 48, i * h / 33) ? '#' : '.');
            }
            sb.append('\n');
        }
        System.out.println(sb);
    }

    /** Tekst strumieni zawartości strony (operator cm/Do) — diagnostyka. */
    static String contentsOf(org.apache.pdfbox.pdmodel.PDPage page) {
        StringBuilder sb = new StringBuilder();
        try {
            java.util.Iterator<org.apache.pdfbox.pdmodel.common.PDStream> it = page.getContentStreams();
            while (it.hasNext()) {
                var s = it.next();
                sb.append(new String(s.toByteArray())).append(" | ");
            }
            if (sb.isEmpty()) {
                sb.append("(brak zawartości)");
            }
        } catch (Exception e) {
            sb.append("BLAD: ").append(e.getClass().getSimpleName());
        }
        return sb.toString();
    }
}
