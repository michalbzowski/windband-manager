package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drzewo tag → głosy (2026-12-29) — the composition detail page renders voices GROUPED under
 * their TAG:
 * <ul>
 *   <li>K1 — tags in the band's DEFINED order ({@code sort_priority}), not by first-seen voice;</li>
 *   <li>K3 — a single-voice tag (Perkusja rule) exposes its share action on the TAG header only,
 *       while a multi-voice tag keeps per-voice 📤 buttons;</li>
 *   <li>K6 — two key-variant voices under one tag surface a merge suggestion; confirming it
 *       collapses them into ONE voice with the union page range.</li>
 * </ul>
 */
class CompositionDetailTreeUiTest extends UiTestBase {

    private static final Duration WAIT = Duration.ofSeconds(15);

    private Long compositionId;

    @BeforeEach
    void seedCompositionWithTreeParts() throws Exception {
        String title = "Tree UI-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO compositions (title, description, composer, arranger, status, band_id, created_at, updated_at) " +
                        "VALUES (?, 'drzewo tag-glosy', null, null, 'DRAFT', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                title);
        compositionId = jdbcTemplate.queryForObject(
                "SELECT id FROM compositions WHERE band_id = 1 AND title = ?", Long.class, title);

        // K1: Saksofon (priority 3) is inserted FIRST — the tree must still render Trąbka (1) first.
        Long saksofonId = jdbcTemplate.queryForObject(
                "SELECT id FROM instruments WHERE band_id = 1 AND name = 'Saksofon'", Long.class);
        Long trabkaId = jdbcTemplate.queryForObject(
                "SELECT id FROM instruments WHERE band_id = 1 AND name = 'Trąbka'", Long.class);

        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role," +
                        " page_from, page_to, score_file_id, source, confidence_score, created_at, updated_at) VALUES " +
                        "(?, ?, 'Saksofon alt', 3, 4, NULL, 'MANUAL', 1.0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, saksofonId);

        // Trąbka: TWO key-variant voices (K6) — „Trąbka B 1 (Kl. Wiol)" + „Trąbka B 1".
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role," +
                        " page_from, page_to, score_file_id, source, confidence_score, created_at, updated_at) VALUES " +
                        "(?, ?, 'Trąbka B 1 (Kl. Wiol)', 5, 5, NULL, 'MANUAL', 1.0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, trabkaId);
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role," +
                        " page_from, page_to, score_file_id, source, confidence_score, created_at, updated_at) VALUES " +
                        "(?, ?, 'Trąbka B 1', 6, 7, NULL, 'MANUAL', 1.0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, trabkaId);
    }

    @Test
    void tree_rendersTagsInDefinedOrder_withK3SharePlacement_andMergeSuggestion() {
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        JavascriptExecutor js = (JavascriptExecutor) driver;

        wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("#existing-parts tbody tr.tag-row")));

        // ── K1: tag order follows sort_priority — Trąbka (1) before Saksofon (3), ─────────
        // even though the Saksofon part was inserted first.
        List<WebElement> tagRows = driver.findElements(By.cssSelector("#existing-parts tbody tr.tag-row"));
        assertThat(tagRows).as("two tag headers are rendered").hasSize(2);
        assertThat(tagRows.get(0).getText()).as("first tag header (priority 1)")
                .containsIgnoringCase("Trąbka");
        assertThat(tagRows.get(1).getText()).as("second tag header (priority 3)")
                .containsIgnoringCase("Saksofon");

        // ── K3: Saksofon is a SINGLE-voice tag — 📤 on the header, none on the voice row. ──
        WebElement saksofonTag = tagRows.get(1);
        assertThat(saksofonTag.findElements(By.cssSelector(".tag-share-btn")))
                .as("single-voice tag keeps its share action on the header").hasSize(1);
        WebElement saksofonVoice = voiceRowsAfter(saksofonTag).get(0);
        assertThat(saksofonVoice.findElements(By.cssSelector(".part-share-btn")))
                .as("K3 — no per-voice share button under a single-voice tag").isEmpty();

        // ── Multi-voice tag: Trąbka has TWO voices, each with its own 📤. ────────────────
        WebElement trabkaTag = tagRows.get(0);
        List<WebElement> trabkaVoices = voiceRowsAfter(trabkaTag);
        assertThat(trabkaVoices).as("Trąbka carries both key-variant voices").hasSize(2);
        for (WebElement voice : trabkaVoices) {
            assertThat(voice.findElements(By.cssSelector(".part-share-btn")))
                    .as("multi-voice tag keeps per-voice share buttons").hasSize(1);
        }

        // ── K6: the key variants surface a merge suggestion (badge on the tag header, ─────
        // action in the dedicated merge row beneath the tag's voices).
        assertThat(trabkaTag.findElements(By.cssSelector(".merge-badge")))
                .as("merge badge for the key-variant pair").hasSize(1);
        WebElement mergeBtn = driver.findElement(By.cssSelector("#existing-parts tbody tr.merge-row .merge-voices-btn"));
        assertThat(mergeBtn.getText()).as("the 'Scal głosy…' action is offered").contains("Scal głosy");

        // ── K6 flow: open the dialog, confirm, and the two voices collapse into one. ─────
        mergeBtn.click();
        wait.until(driver -> {
            Boolean open = (Boolean) js.executeScript(
                    "var d = document.getElementById('merge-voices-dialog');" +
                    "return d && (d.open === true || d.hasAttribute('open'));");
            return Boolean.TRUE.equals(open);
        });
        String targetRole = (String) js.executeScript(
                "return document.getElementById('merge-target-role').value;");
        assertThat(targetRole).as("the default merge name strips the key suffix")
                .isEqualToIgnoringWhitespace("Trąbka B 1");

        driver.findElement(By.id("merge-confirm-btn")).click();

        // The server redirects to the detail page — wait for the tree to re-render with ONE voice.
        wait.until(wd -> {
            List<WebElement> rows = wd.findElements(By.cssSelector("#existing-parts tbody tr.voice-row"));
            return rows.size() == 2;   // Trąbka (merged) + Saksofon
        });
        Integer trabkaVoiceCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM composition_instruments WHERE composition_id = ?",
                Integer.class, compositionId);
        assertThat(trabkaVoiceCount).as("the two key variants collapsed into one voice row")
                .isEqualTo(2);

        // The merged voice carries the UNION range 5–7.
        Integer pageFrom = jdbcTemplate.queryForObject(
                "SELECT MIN(page_from) FROM composition_instruments WHERE composition_id = ?",
                Integer.class, compositionId);
        Integer pageTo = jdbcTemplate.queryForObject(
                "SELECT MAX(page_to) FROM composition_instruments WHERE composition_id = ?",
                Integer.class, compositionId);
        assertThat(pageFrom).isEqualTo(3);   // Saksofon 3–4 is the min
        // The Trąbka voice specifically:
        Long trabkaId = jdbcTemplate.queryForObject(
                "SELECT id FROM instruments WHERE band_id = 1 AND name = 'Trąbka'", Long.class);
        Integer mergedFrom = jdbcTemplate.queryForObject(
                "SELECT page_from FROM composition_instruments WHERE composition_id = ? AND instrument_id = ?",
                Integer.class, compositionId, trabkaId);
        Integer mergedTo = jdbcTemplate.queryForObject(
                "SELECT page_to FROM composition_instruments WHERE composition_id = ? AND instrument_id = ?",
                Integer.class, compositionId, trabkaId);
        assertThat(mergedFrom).as("merged voice starts at the first variant's page").isEqualTo(5);
        assertThat(mergedTo).as("merged voice ends at the second variant's page").isEqualTo(7);

        // And the merge suggestion is gone (no more key variants under Trąbka).
        List<WebElement> badges = driver.findElements(By.cssSelector("#existing-parts .merge-badge"));
        assertThat(badges).as("no merge suggestion after the merge").isEmpty();
    }

    private List<WebElement> voiceRowsAfter(WebElement tagRow) {
        // Collect the consecutive .voice-row siblings following the given tag header.
        String script =
                "var out = [];" +
                "var sib = arguments[0].nextElementSibling;" +
                "while (sib && sib.classList.contains('voice-row')) { out.push(sib); sib = sib.nextElementSibling; }" +
                "return out;";
        return (List<WebElement>) ((JavascriptExecutor) driver).executeScript(script, tagRow);
    }
}
