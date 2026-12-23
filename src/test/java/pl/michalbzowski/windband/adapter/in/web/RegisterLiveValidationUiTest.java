package pl.michalbzowski.windband.adapter.in.web;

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

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test for issue #368: the team-registration form must give LIVE
 * feedback on name/slug length while typing, not only after submit.
 *
 * <p>Root cause: {@code register.html} validated the name length only in the
 * submit handler ({@code doCreateTeam}) and silently truncated an over-long
 * slug to 64 chars — the user discovered both defects as a toast error after
 * clicking "Utwórz zespół". Now: {@code validateTeamName()} runs on every
 * keystroke (inline message under the field) and {@code generateSlug()} shows
 * a hint when it had to truncate the slug.</p>
 */
class RegisterLiveValidationUiTest extends UiTestBase {

    private WebDriverWait wait;

    @BeforeEach
    void initWait() {
        wait = new WebDriverWait(driver, Duration.ofSeconds(15));
    }

    @Test
    @DisplayName("Issue #368 — too-short team name shows an inline error immediately, cleared when fixed")
    void shortNameShowsLiveInlineError() {
        // loginOnly(): /register has no page-ready marker that loginAndNavigateTo waits for.
        loginOnly();
        driver.get(baseUrl() + "/register");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("teamName")));

        WebElement name = driver.findElement(By.id("teamName"));
        name.clear();
        // 1 char: valid typing, invalid length — the error must appear WITHOUT a submit.
        name.sendKeys("A");

        WebElement error = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id("teamName-error")));
        assertThat(error.getText())
                .as("inline błąd za krótkiej nazwy (issue #368)")
                .contains("za krótka");

        // Complete the name to a valid value — the live error must disappear.
        name.sendKeys("a Dęta Test");
        wait.until(d -> "none".equals(computedDisplay(By.id("teamName-error"))));
    }

    @Test
    @DisplayName("Issue #368 — over-long slug is truncated AND a live hint tells the user")
    void longSlugShowsTruncationHint() {
        loginOnly();
        driver.get(baseUrl() + "/register");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("teamName")));

        // 90-char name -> slug well over 64 chars; the auto-generated slug gets cut
        // and #teamSlug-status (hint) must become visible — this was silent before.
        String longName = "a".repeat(90);
        WebElement name = driver.findElement(By.id("teamName"));
        name.clear();
        name.sendKeys(longName);

        WebElement hint = wait.until(
                ExpectedConditions.visibilityOfElementLocated(By.id("teamSlug-cut")));
        assertThat(hint.getText())
                .as("hint o obcięciu sluga (issue #368)")
                .contains("obci");
        String slugValue = driver.findElement(By.id("teamSlug")).getAttribute("value");
        assertThat(slugValue.length()).as("slug w polu nie może przekraczać 64 znaków").isLessThanOrEqualTo(64);
    }

    private String computedDisplay(By locator) {
         WebElement el = driver.findElement(locator);
        Object display = ((JavascriptExecutor) driver).executeScript(
                "return getComputedStyle(arguments[0]).display;", el);
        return String.valueOf(display);
    }
}
