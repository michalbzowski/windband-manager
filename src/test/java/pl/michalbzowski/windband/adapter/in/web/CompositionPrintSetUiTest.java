package pl.michalbzowski.windband.adapter.in.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import pl.michalbzowski.windband.UiTestBase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * US zestaw-druku (T6) — kontrakt widoczności przycisku „Przygotuj do druku zestaw dla książki"
 * i jego efekt: pobrany PDF zawiera sekcję książeczki z głosem zgodnym, a książeczka z głosem
 * BRAK nie miesza swoich kart w cudzą sekcję (reguła izolacji kart per książeczka).
 */
class CompositionPrintSetUiTest extends UiTestBase {

    private static final Duration WAIT = Duration.ofSeconds(30);

    private static final String NAME_A = "Zestaw A";
    private static final String NAME_B = "Zestaw B";

    /** Shared per-class download sink — created once, at driver launch (before any @Test). */
    private static Path downloadSink;

    private long compositionId;

    @Override
    protected void customizeChromeOptions(ChromeOptions options) {
        try {
            downloadSink = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"),
                    "wm-printset-dl-" + UUID.randomUUID()));
        } catch (IOException e) {
            throw new IllegalStateException("Nie udało się przygotować katalogu testowych pobrań", e);
        }
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("download.default_directory", downloadSink.toString());
        prefs.put("download.prompt_for_download", false);
        options.setExperimentalOption("prefs", prefs);
    }

    @Test
    @DisplayName("zestaw do druku: przycisk pobiera PDF — sekcja A z głosem zgodnym, sekcja B (brak) nie wchodzi do karty")
    void buttonVisibleAndClickDownloadsSectionedPdf() throws Exception {
        seedPrintableComposition();

        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement button = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("print-set-btn")));
        assertThat(button.isEnabled()).describedAs("przycisk pobierania musi być aktywny").isTrue();

        button.click();
        Path pdf = waitForDownloadedPdf(30_000L);

        byte[] bytes = Files.readAllBytes(pdf);
        assertThat(bytes).hasSizeGreaterThan(1024);
        assertThat(new String(bytes, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");

        try (PDDocument doc = Loader.loadPDF(bytes)) {
            // Sekcja A: nagłówek + karty stron źródłowych 1–3 głosu; siatka 70×100 mm = 6 cel na stronę,
            // więc 3 karty mieszczą się na JEDNYM arkuszu → dokładnie 2 strony.
            // Sekcja B (głos BRAK w utworze) — całość pominięta: zero stron, zero tej nazwy w tekście.
            assertThat(doc.getNumberOfPages())
                    .describedAs("nagłówek sekcji A + jeden arkusz kart")
                    .isEqualTo(2);
            String text = new PDFTextStripper().getText(doc).replace('\n', ' ');
            // Kotwica ASCII celowa (decyzja T5: aserty na stabilnym fragmencie bez polskiej diakrytyki).
            assertThat(text).contains("eczka: " + NAME_A);
            assertThat(text).doesNotContain(NAME_B);
        }
    }

    @Test
    @DisplayName("zestaw do druku: bez żadnej książeczki przycisk nie jest renderowany")
    void buttonHiddenWhenBandHasNoBooklets() {
        String title = "Zestaw druku pusty-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO compositions (title, description, composer, arranger, status, band_id, created_at, updated_at) "
                        + "VALUES (?, 'Seed: utwór bez książeczek', null, null, 'DRAFT', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                title);
        compositionId = jdbcTemplate.queryForObject(
                "SELECT id FROM compositions WHERE band_id = 1 AND title = ?", Long.class, title);

        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        wait.until(d -> "complete".equals(js.executeScript("return document.readyState;")));

        List<WebElement> buttons = driver.findElements(By.id("print-set-btn"));
        if (!buttons.isEmpty()) {
            // Forensics only: make the next flake name the table state (who leaked a booklet row).
            System.err.println("[diag] przycisk widoczny przy pustej liście? wiersze booklets: "
                    + jdbcTemplate.queryForList("SELECT id, band_id, name FROM booklets ORDER BY id"));
        }
        assertThat(buttons).describedAs("th:if=hasBooklets musi ukryć przycisk przy pustej liście").isEmpty();
    }

    /** Utwór + 8-stronicowy plik nut na dysku + partia (1–3) na dedykowanym głosie; książeczka A → zgodny, B → BRAK. */
    private void seedPrintableComposition() throws Exception {
        String title = "Zestaw druku testowy-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO compositions (title, description, composer, arranger, status, band_id, created_at, updated_at) "
                        + "VALUES (?, 'Seed: utwór dla zestawu do druku', null, null, 'DRAFT', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                title);
        compositionId = jdbcTemplate.queryForObject(
                "SELECT id FROM compositions WHERE band_id = 1 AND title = ?", Long.class, title);

        Path scorePdf = Path.of(System.getProperty("java.io.tmpdir"), "wm-printset-src-" + UUID.randomUUID() + ".pdf");
        writeScoreLikePdf(scorePdf, 8);
        String sha = "c".repeat(64);
        jdbcTemplate.update(
                "INSERT INTO score_files (composition_id, mime_type, size_bytes, sha256, storage_path, original_name, page_count, created_at) "
                        + "VALUES (?, 'application/pdf', ?, ?, ?, 'Partytura testowa.pdf', 8, CURRENT_TIMESTAMP)",
                compositionId, Files.size(scorePdf), sha, scorePdf.toString());
        Long fileId = jdbcTemplate.queryForObject(
                "SELECT id FROM score_files WHERE composition_id = ?", Long.class, compositionId);

        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String voiceName = "Trombity drukowe " + suffix;
        Long voiceInstrumentId = createTestBand1Instrument(voiceName, 60);
        jdbcTemplate.update("""
                INSERT INTO composition_instruments
                    (composition_id, instrument_id, instrument_role, page_from, page_to,
                     score_file_id, source, confidence_score, verified_by, verified_at,
                     created_at, updated_at)
                VALUES (?, ?, ?, 1, 3, ?, 'MANUAL', 0.9, 'seed', CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)""",
                compositionId, voiceInstrumentId, voiceName, fileId);

        Long restVoiceInstrumentId = createTestBand1Instrument("Flet drukowy " + suffix, 61);

        Long bookletA = insertBooklet(NAME_A, 70, 100);
        jdbcTemplate.update(
                "INSERT INTO booklet_instruments (booklet_id, instrument_id, position, created_at, updated_at) "
                        + "VALUES (?, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                bookletA, voiceInstrumentId);

        Long bookletB = insertBooklet(NAME_B, 210, 297);
        jdbcTemplate.update(
                "INSERT INTO booklet_instruments (booklet_id, instrument_id, position, created_at, updated_at) "
                        + "VALUES (?, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                bookletB, restVoiceInstrumentId);
    }

    private Long insertBooklet(String name, int widthMm, int heightMm) {
        jdbcTemplate.update(
                "INSERT INTO booklets (name, width_mm, height_mm, band_id, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                name, widthMm, heightMm);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM booklets WHERE band_id = 1 AND name = ?", Long.class, name);
    }

    /** Rzeczywisty, w pełni poprawny PDF z N stron A4 (PDFBox) — generator zestawu drukuje go jako karty. */
    private static void writeScoreLikePdf(Path target, int pages) throws IOException {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(helvetica, 18);
                    cs.newLineAtOffset(72, 780);
                    cs.showText("Sample score page " + i);
                    cs.endText();
                }
            }
            doc.save(target.toString());
        }
    }

    /** Chrome zapisuje najpierw *.crdownload, potem finalizeuje nazwę — czekamy na stabilny rozmiar .pdf. */
    private Path waitForDownloadedPdf(long timeoutMs) throws InterruptedException, IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Path candidate = null;
            try (Stream<Path> paths = Files.list(downloadSink)) {
                candidate = paths.filter(p -> p.toString().endsWith(".pdf")).findFirst().orElse(null);
            }
            if (candidate != null && Files.size(candidate) > 0) {
                long firstSize = Files.size(candidate);
                Thread.sleep(400L); // bufor: stream może się jeszcze domykać po finalnej nazwie pliku
                if (Files.size(candidate) == firstSize) {
                    return candidate;
                }
            }
            Thread.sleep(250L);
        }
        throw new AssertionError("Brak pobranego PDF w katalogu: " + downloadSink);
    }
}
