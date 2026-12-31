package pl.michalbzowski.windband.adapter.in.web;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;
import pl.michalbzowski.windband.UiTestBase;
import pl.michalbzowski.windband.application.command.composition.CompositionCommandService;
import pl.michalbzowski.windband.application.command.composition.CreateCompositionCommand;
import pl.michalbzowski.windband.domain.composition.Composition;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2026-12-ksiazeczki (T5) — Selenium UI tests for the admin "📖 Książeczki" screen:
 * booklet create/edit/delete cycle, the works + voice-role lists with the rendered
 * compliance matrix, and the sub-tag suggestion chip end-to-end (POST apply → parent_tag_id).
 * Uses the real admin login so {@code requireBandAccess} runs through the actual security chain.
 */
class BookletManagementUiTest extends UiTestBase {

    private static final String PAGE = "/bands/1/booklets";

    @Autowired
    private CompositionCommandService compositions;

    /** Waits (polling) until a scalar SQL query returns {@code expected}. */
    private void waitDb(String sql, Object expected, Object... args) {
        Awaitility.await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(300))
                .until(() -> expected.equals(jdbcTemplate.queryForObject(sql, Object.class, args)));
    }

    /**
     * Polls for the booklet row created through the UI form. The submit is fire-and-forget, so the
     * commit may still be in flight; the assertion below keeps a genuine create failure (validation
     * error page) loud and distinct from slow timing.
     */
    private Long awaitBookletRow(String name) {
        String[] found = new String[1];
        Awaitility.await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(200))
                .until(() -> {
                    List<Long> rows = jdbcTemplate.queryForList(
                            "SELECT id FROM booklets WHERE band_id = 1 AND name = ?", Long.class, name);
                    // more than one row is a real failure (duplicate name), not slow timing — fail fast
                    assertThat(rows)
                            .describedAs("książeczka „" + name + "” powinna co najwyżej raz istnieć po zapisie")
                            .hasSizeLessThanOrEqualTo(1);
                    found[0] = rows.isEmpty() ? null : String.valueOf(rows.get(0));
                    return !rows.isEmpty();
                });
        assertThat(found[0]).describedAs("książeczka „" + name + "” ma istnieć po zapisie przez formularz").isNotNull();
        return Long.valueOf(found[0]);
    }

    @BeforeEach
    void removeBandBookletRows() {
        // booklet_parts / booklet_instruments cascade from booklets (V54), so deleting the parent is enough
        jdbcTemplate.execute("DELETE FROM booklets WHERE band_id = 1");
    }

    /**
     * Shared H2 contract: no class may leave band-1 rows in {@code booklets} — e.g. {@code
     * CompositionPrintSetUiTest#buttonHiddenWhenBandHasNoBooklets} asserts the empty state on a
     * page that renders whatever survives from earlier classes. Mirrors the {@link BeforeEach} wipe.
     */
    @AfterEach
    void removeBandBookletRowsAfterTest() {
        jdbcTemplate.execute("DELETE FROM booklets WHERE band_id = 1");
    }

    /** Seed one band-1 booklet deterministically — form interactions stay the focus of each test. */
    private Long seedBooklet(String name) {
        jdbcTemplate.update(
                "INSERT INTO booklets (name, width_mm, height_mm, band_id, created_at, updated_at) " +
                        "VALUES (?, 210, 297, 1, now(), now())", name);
        return jdbcTemplate.queryForObject(
                "SELECT id FROM booklets WHERE band_id = 1 AND name = ?", Long.class, name);
    }

    private Composition seedComposition(String title) {
        CreateCompositionCommand cmd = new CreateCompositionCommand();
        cmd.setTitle(title);
        return compositions.create(cmd, 1L);
    }

    @Test
    void adminCanCreateRenameAndDeleteABooklet() {
        String name = "UI-TEST-" + UUID.randomUUID().toString().substring(0, 8);
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        loginAndNavigateTo(PAGE);

        // empty state invites the create
        wait.until(d -> d.findElement(By.id("booklets-empty")));

        driver.findElement(By.id("booklet-name")).sendKeys(name);
        driver.findElement(By.id("booklet-width")).sendKeys("210");
        driver.findElement(By.id("booklet-height")).sendKeys("297");
        js.executeScript("arguments[0].requestSubmit();", driver.findElement(By.id("create-booklet-form")));

        Long id = awaitBookletRow(name);
        wait.until(d -> d.findElement(By.id("booklet-" + id)));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT width_mm || 'x' || height_mm FROM booklets WHERE id = ?", String.class, id))
                .isEqualTo("210x297");

        // rename through the per-booklet edit form (inside a collapsed <details> — open it first)
        String newName = name + " B";
        driver.findElement(By.cssSelector("#booklet-" + id + " .booklet-settings summary")).click();
        driver.findElement(By.cssSelector("#booklet-" + id + " input[name='name']")).clear();
        driver.findElement(By.cssSelector("#booklet-" + id + " input[name='name']")).sendKeys(newName);
        WebElement heightField = driver.findElement(By.cssSelector("#booklet-" + id + " input[name='heightMm']"));
        WebElement editForm = (WebElement) js.executeScript("return arguments[0].form;", heightField);
        js.executeScript("arguments[0].requestSubmit();", editForm);

        wait.until(d -> d.findElements(By.cssSelector("#booklet-" + id + " > h3")).stream()
                .anyMatch(el -> el.getText().contains(newName)));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT name FROM booklets WHERE id = ?", String.class, id)).isEqualTo(newName);

        // delete again — the row (and its cascaded children) is gone
        // requestSubmit must target the FORM (delete button carries a confirm() guard)
        WebElement deleteForm = driver.findElement(
                By.cssSelector("#booklet-" + id + " form[role='group']"));
        js.executeScript("arguments[0].requestSubmit();", deleteForm);
        waitDb("SELECT COALESCE(MIN(id), 0) FROM booklets WHERE band_id = 1 AND id = ?", 0L, id);
    }

    @Test
    void worksAndVoiceRolesAppearInListsAndTheMatrixRenders() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Long workId = seedComposition("Marsz " + suffix).getId();
        String roleAName = "Saksofon " + suffix;
        Long roleA = createTestBand1Instrument(roleAName);
        Long id = seedBooklet("Karta " + suffix);
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        loginAndNavigateTo(PAGE);
        wait.until(d -> d.findElement(By.id("booklet-" + id)));

        // add the work via the per-booklet "Dodaj utwór" form (select is pre-filled with band works)
        WebElement workSelect = driver.findElement(By.cssSelector("#add-work-" + id + " select[name='compositionId']"));
        assertThat(workSelect.getText()).contains("Marsz " + suffix);
        js.executeScript("arguments[0].value = arguments[1];", workSelect, String.valueOf(workId));
        js.executeScript("arguments[0].requestSubmit();", driver.findElement(By.cssSelector("#add-work-" + id + " form")));
        waitDb("SELECT COUNT(*) FROM booklet_parts WHERE booklet_id = ? AND composition_id = ?", 1L, id, workId);

        // add one voice role the same way
        WebElement roleSelect = driver.findElement(By.cssSelector("#add-role-" + id + " select[name='instrumentId']"));
        js.executeScript("arguments[0].value = arguments[1];", roleSelect, String.valueOf(roleA));
        js.executeScript("arguments[0].requestSubmit();", driver.findElement(By.cssSelector("#add-role-" + id + " form")));
        waitDb("SELECT COUNT(*) FROM booklet_instruments WHERE booklet_id = ? AND instrument_id = ?", 1L, id, roleA);

        // both appear in the ordered lists…
        assertThat(driver.findElement(By.cssSelector("#booklet-works-" + id)).getText()).contains("Marsz " + suffix);
        assertThat(driver.findElement(By.cssSelector("#booklet-roles-" + id)).getText()).contains(roleAName);

        // …and with one work + one role the matrix renders. The fresh composition has no parts,
        // so the cell falls back to the readable "missing" state instead of a broken selection.
        WebElement matrix = wait.until(d -> d.findElement(By.id("matrix-" + id)));
        assertThat(matrix.getText()).contains("Brak głosu");
    }

    @Test
    void subtagSuggestionIsShownAndApplyingPersistsTheParentLink() {
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        // suggestForBand rule: the child's name must start with the parent's full name at a word boundary
        String parentName = "Subtag" + suffix;
        Long parent = createTestBand1Instrument(parentName);
        Long child = createTestBand1Instrument(parentName + " 1");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));

        loginAndNavigateTo(PAGE);
        wait.until(d -> d.findElement(By.id("suggestion-" + child)));

        // apply the chip — POST suggestions/apply with the hidden childId/parentId pair
        ((JavascriptExecutor) driver).executeScript("arguments[0].requestSubmit();",
                driver.findElement(By.cssSelector("#suggestion-" + child + " form")));

        waitDb("SELECT COALESCE(parent_tag_id, -1) FROM instruments WHERE id = ?", parent, child);
    }

    @Test
    void movingAWorkKeepsTheNewPrintOrderAfterReload() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Long first = seedComposition("Pierwszy " + suffix).getId();
        Long second = seedComposition("Drugi " + suffix).getId();
        Long id = seedBooklet("Kolejność " + suffix);
        // both works start at print order (first, second)
        jdbcTemplate.update(
                "INSERT INTO booklet_parts (booklet_id, composition_id, position, created_at, updated_at) VALUES (?, ?, 0, now(), now())",
                id, first);
        jdbcTemplate.update(
                "INSERT INTO booklet_parts (booklet_id, composition_id, position, created_at, updated_at) VALUES (?, ?, 1, now(), now())",
                id, second);
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));

        loginAndNavigateTo(PAGE);
        wait.until(d -> d.findElement(By.cssSelector("#booklet-works-" + id)));
        WebElement works = driver.findElement(By.cssSelector("#booklet-works-" + id));
        int firstBefore = works.getText().indexOf("Pierwszy " + suffix);
        int secondBefore = works.getText().indexOf("Drugi " + suffix);
        assertThat(firstBefore).isNotNegative();
        assertThat(secondBefore).isGreaterThan(firstBefore);

        // move the second work up one position. The dir parameter rides on the submit button,
        // so a real click is needed (requestSubmit() would not carry named-button values).
        driver.findElement(By.cssSelector("#work-" + second
                + " form[aria-label='Przesuń utwór w górę'] button")).click();

        // after the full page re-render the new order is visible and persisted in the DB.
        // The wait must ignore the in-flight document swap (stale handles from the pre-navigation
        // DOM): that moment is simply "not ready yet", not an error.
        wait.until(d -> {
            try {
                String t = d.findElement(By.cssSelector("#booklet-works-" + id)).getText();
                int firstIdx = t.indexOf("Pierwszy " + suffix);
                int secondIdx = t.indexOf("Drugi " + suffix);
                return firstIdx >= 0 && secondIdx >= 0 && firstIdx > secondIdx;
            } catch (org.openqa.selenium.StaleElementReferenceException e) {
                return false;
            } catch (org.openqa.selenium.WebDriverException e) {
                // Chrome under load sometimes reports the in-flight document swap as a
                // generic inspector error ("Node with given id does not belong to the
                // document") instead of StaleElementReferenceException — same "not ready
                // yet" semantics, so treat it identically. Anything else propagates.
                String msg = e.getMessage();
                if (msg != null && msg.contains("does not belong to the document")) {
                    return false;
                }
                throw e;
            }
        });
        String after = driver.findElement(By.cssSelector("#booklet-works-" + id)).getText();
        assertThat(after.indexOf("Drugi " + suffix)).isLessThan(after.indexOf("Pierwszy " + suffix));
        Long posSecond = jdbcTemplate.queryForObject(
                "SELECT position FROM booklet_parts WHERE booklet_id = ? AND composition_id = ?",
                Long.class, id, second);
        Long posFirst = jdbcTemplate.queryForObject(
                "SELECT position FROM booklet_parts WHERE booklet_id = ? AND composition_id = ?",
                Long.class, id, first);
        assertThat(posSecond).isLessThan(posFirst);
    }

    @Test
    void ambiguousCellGetsAManualDecisionAndItCanBeCleared() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        // a work with TWO parts sharing the same voice role name → AMBIGUOUS cell
        Long workId = seedComposition("Muzylet " + suffix).getId();
        String roleName = "Fagot " + suffix;
        Long role = createTestBand1Instrument(roleName);
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role, " +
                        "page_from, page_to, source, confidence_score, created_at, updated_at) " +
                        "VALUES (?, ?, ?, 1, 1, 'MANUAL', 1.0, now(), now())",
                workId, role, roleName);
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role, " +
                        "page_from, page_to, source, confidence_score, created_at, updated_at) " +
                        "VALUES (?, ?, ?, 2, 3, 'MANUAL', 0.8, now(), now())",
                workId, role, roleName);
        Long id = seedBooklet("Decyzje " + suffix);
        jdbcTemplate.update(
                "INSERT INTO booklet_parts (booklet_id, composition_id, position, created_at, updated_at) VALUES (?, ?, 0, now(), now())",
                id, workId);
        jdbcTemplate.update(
                "INSERT INTO booklet_instruments (booklet_id, instrument_id, position, created_at, updated_at) VALUES (?, ?, 0, now(), now())",
                id, role);
        Long secondPart = jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM composition_instruments WHERE composition_id = ?", Long.class, workId);
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(30));

        loginAndNavigateTo(PAGE);

        // ambiguous cell: both candidates selectable (plus the explicit "rest" blank option)
        wait.until(d -> d.findElements(
                By.cssSelector("#matrix-" + id + " select[name='partId'] option")).size() == 3);

        // pick the second candidate (page 2–3) — cell form hidden fields carry the decision context
        ((JavascriptExecutor) driver).executeScript("arguments[0].value = arguments[1];",
                driver.findElement(By.cssSelector("#matrix-" + id + " select[name='partId']")),
                String.valueOf(secondPart));
        ((JavascriptExecutor) driver).executeScript("arguments[0].requestSubmit();",
                driver.findElement(By.cssSelector("#matrix-" + id + " form.cell-form")));

        waitDb("SELECT COALESCE(composition_instrument_id, -1) FROM booklet_overrides WHERE booklet_id = ? AND composition_id = ?",
                secondPart, id, workId);
        // overridden cell shows the chosen role with the "(ręcznie)" marker and a clear button
        wait.until(d -> d.findElement(By.id("matrix-" + id)).getText().contains("(ręcznie)"));

        // clear the decision — the cell returns to its ambiguous state (decision select back)
        ((JavascriptExecutor) driver).executeScript("arguments[0].requestSubmit();",
                driver.findElement(By.cssSelector("#matrix-" + id + " .cell-form form")));
        waitDb("SELECT COUNT(*) FROM booklet_overrides WHERE booklet_id = ? AND composition_id = ?", 0L, id, workId);
        wait.until(d -> d.findElements(
                By.cssSelector("#matrix-" + id + " select[name='partId'] option")).size() == 3);
    }
}
