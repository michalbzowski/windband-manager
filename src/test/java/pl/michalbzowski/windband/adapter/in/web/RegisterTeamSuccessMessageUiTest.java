package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test for issue #366: the success screen after creating a team
 * must show the team NAME, not its slug.
 *
 * <p>Root cause: {@code register.html} filled {@code #success-team-name} with
 * {@code result.teamSlug}; the API ({@code POST /api/auth/teams}) already
 * returns {@code teamName} in the 201 body, so this is purely a front-end
 * contract. The visible "toast" of success is the {@code #register-success}
 * panel ("Twój zespół X został utworzony.") — {@code fetchWithToast} itself
 * does not emit a toast here because no {@code toastMessage} is passed.</p>
 */
class RegisterTeamSuccessMessageUiTest extends UiTestBase {

    private WebDriverWait wait;
    private String createdSlug;

    @BeforeEach
    void initWait() {
        wait = new WebDriverWait(driver, Duration.ofSeconds(15));
    }

    /**
     * Remove the band created by this test so it cannot leak into neighboring
     * classes (cleanDatabase intentionally keeps seed bands; ours must go).
     * Order: children first ({@code user_team_roles} -> {@code bands}).
     */
    @AfterEach
    void cleanupCreatedBand() {
        if (createdSlug == null) {
            return;
        }
        jdbcTemplate.update(
                "DELETE FROM user_team_roles WHERE team_id = (SELECT id FROM bands WHERE slug = ?)",
                createdSlug);
        int removed = jdbcTemplate.update("DELETE FROM bands WHERE slug = ?", createdSlug);
        System.out.println("[cleanup] issue-366: removed test band with slug=" + createdSlug + " (rows: " + removed + ")");
    }

    @Test
    @DisplayName("Issue #366 — team creation success message shows the team name, not the slug")
    void successMessageShowsTeamNameNotSlug() {
        final String teamName = "Orkiestra Dęta Testowa Zebra";
        createdSlug = "ork-test-" + UUID.randomUUID().toString().substring(0, 8);

        // loginOnly() (not loginAndNavigateTo): /register has none of the page-ready markers
        // (#content / compositions-content) that helper waits for.
        loginOnly();
        driver.get(baseUrl() + "/register");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("teamName")));

        fillInput("#teamName", teamName);
        fillInput("#teamSlug", createdSlug);

        // Submit via JS click (Selenium .click() on form submits can be
        // intercepted by overlays; the page's handler intercepts submit anyway).
        ((JavascriptExecutor) driver).executeScript(
                "document.getElementById('register-btn').click();");

        // Real signal of success: the panel's inline display flips from
        // "none" to "block" (set by register.html's 201 handler).
        wait.until(d -> {
            Object display = ((JavascriptExecutor) d).executeScript(
                    "var el = document.getElementById('register-success');" +
                    " return el ? getComputedStyle(el).display : 'missing';");
            return !"none".equals(display);
        });

        WebElement shownName = driver.findElement(By.id("success-team-name"));
        String shownText = shownName.getText();
        assertThat(shownText)
                .as("komunikat sukcesu musi pokazywać nazwę zespołu, a nie slug (issue #366)")
                .isEqualTo(teamName);

        String panelText = driver.findElement(By.id("register-success")).getText();
        assertThat(panelText)
                .as("pełny tekst komunikatu sukcesu nie może zawierać sluga")
                .doesNotContain(createdSlug);
    }

    /** Clears and types into a text input identified by CSS selector. */
    private void fillInput(String cssSelector, String value) {
        WebElement el = driver.findElement(By.cssSelector(cssSelector));
        el.clear();
        el.sendKeys(value);
    }
}
