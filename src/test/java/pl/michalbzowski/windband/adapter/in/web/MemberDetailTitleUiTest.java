package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #365: pełne otwarcie `/members/{id}/detail` zwracało tylko fragment
 * treści (bez &lt;head&gt;), więc dokument miał pusty &lt;title&gt;; w karcie
 * przeglądarki widoczna była sama ikona aplikacji (🐴 favicon).
 *
 * <p>AC1 — pełne załadowanie (bez HX-Request) zwraca pełny dokument HTML
 * z tytułem: {imię} {nazwisko} — Członkowie — Team Manager.
 * <p>AC2 — żądanie HTMX (HX-Request: true) nadal zwraca goły fragment
 * treści do swapu (bez &lt;title&gt;/&lt;head&gt;), jak przed zmianą.
 */
class MemberDetailTitleUiTest extends UiTestBase {

    @Test
    void fullPageLoad_returnsCompleteDocumentWithMemberSectionTitle() {
        loginAndNavigateTo("/members");
        Long memberId = createTestBand1Member("Tytus", "Członkowicz", LocalDate.of(1990, 5, 15));

        driver.get(baseUrl() + "/members/" + memberId + "/detail");

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        wait.until(d -> "complete".equals(
                (String) ((JavascriptExecutor) d).executeScript("return document.readyState")));

        // Tytuł karty przeglądarki: imię + nazwisko + sekcja + nazwa produktu.
        String title = driver.getTitle();
        assertThat(title).isEqualTo("Tytus Członkowicz — Członkowie — Team Manager");

        // Dokument jest pełny (renderowany jak strona aplikacji, nie goły fragment):
        // arkusz stylów podpięty + zawartość karty członka widoczna.
        Boolean hasStylesheet = (Boolean) ((JavascriptExecutor) driver).executeScript(
                "return document.querySelectorAll('link[rel=\"stylesheet\"]').length > 0;");
        assertThat(hasStylesheet).isTrue();

        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#member-detail-content")));
    }

    @Test
    void htmxFragmentRequest_stillReturnsContentFragmentOnly() {
        loginAndNavigateTo("/members");
        Long memberId = createTestBand1Member("Tytus", "Członkowicz", LocalDate.of(1990, 5, 15));

        String body = (String) ((JavascriptExecutor) driver).executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('GET', '/members/" + memberId + "/detail', false);" +
                "xhr.setRequestHeader('HX-Request', 'true');" +
                "xhr.send();" +
                "return xhr.status === 200 ? xhr.responseText : null;");

        assertThat(body).isNotNull();
        // Fragment treści (cel swapu) nadal jest zwracany...
        assertThat(body).contains("member-detail-content");
        // ...ale bez szkieletu całego dokumentu.
        assertThat(body).doesNotContain("<head>");
        assertThat(body).doesNotContain("<title>");
    }
}
