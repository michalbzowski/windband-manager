package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #357 — błąd po stronie serwera przy zapisie członka NIE może kasować wypełnionego
 * formularza: wcześniejszy skrypt {@code members/form.html} na odpowiedź 4xx/5xx wykonywał
 * dalszą logikę sukcesu (nawigacja do listy), przez co użytkownik tracił wszystkie wpisywane
 * wartości. Po fixie: formularz trwa z wartościami, a komunikat serwera pojawia się inline
 * ({@code .form-server-error}) nad paskiem przycisków.
 *
 * <p>Warianty błędu serwera są dla klienta identyczne (guard {@code !resp.ok}), więc testy
 * używają SCENARIUSZA DETERMINISTYCZNEGO w tym ekosystemie: walidacja Bean ({@code @NotBlank})
 * na puste imię → 400 z ciałem JSON od {@code GlobalExceptionHandler}. 500/409/403 przechodzą
 * przez tę samą gałąź kodu (dowód w testach diagnostycznych: guard obsłużył również 409).
 * Długa nazwa >VARCHAR NIE daje pewnego błędu, bo H2 w trybie PostgreSQL nie wymusza długości.
 */
class MemberFormErrorRetentionUiTest extends UiTestBase {

    private static final String FORM_SELECTOR = "#member-form";
    private static final String FIRST_NAME = "#member-form input[name='firstName']";
    private static final String LAST_NAME = "#member-form input[name='lastName']";
    private static final String ERROR_BOX = ".form-server-error";

    /** 400 (walidacja) przy CREATE: wartości trwają + inline komunikat wskazuje pole („Imię”). */
    @Test
    void validation400_onCreate_keepsValues_andShowsInlineMessage() {
        String surname = "Kowalski-" + UUID.randomUUID().toString().substring(0, 8);

        loginAndNavigateTo("/members");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(25));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        WebElement addBtn = wait.until(d -> d.findElement(By.id("add-member-btn")));
        addBtn.click();
        // Formularz ładowany przez htmx — czekamy aż faktycznie istnieje w DOM.
        WebElement lastInput = wait.until(d -> d.findElement(By.cssSelector(LAST_NAME)));

        // Puste imię -> 400 z GlobalExceptionHandler („Imię jest wymagane", @NotBlank).
        // Native `required` zablokowałby submit PRZED fetch, a celem testu jest walidacja
        // SERWERA — więc atrybut odbieramy, ale dopiero PO zaistnieniu formularza w DOM.
        js.executeScript("document.querySelectorAll('" + FORM_SELECTOR + " [required]').forEach(e => e.required = false);");

        WebElement firstInput = driver.findElement(By.cssSelector(FIRST_NAME));
        firstInput.clear();
        lastInput.clear();
        lastInput.sendKeys(surname);

        js.executeScript("document.querySelector('" + FORM_SELECTOR + " button[type=submit]').click();");

        // #357: inline komunikat błędu MUSI się pojawić z treścią od serwera.
        WebElement errorBox = wait.until(d -> {
            var el = d.findElements(By.cssSelector(ERROR_BOX)).stream()
                    .filter(e -> e.isDisplayed())
                    .findFirst();
            return el.orElse(null);
        });
        assertThat(errorBox.getText()).as("inline błąd walidacji od serwera")
                .containsIgnoringCase("Imię");

        // #357: formularz NIE może zniknąć — wpisywane wartości trwają w inputach.
        assertThat(driver.findElement(By.cssSelector(FORM_SELECTOR)).isDisplayed())
                .as("#357: formularz musi pozostać na ekranie po 400").isTrue();
        assertThat(driver.findElement(By.cssSelector(LAST_NAME)).getAttribute("value"))
                .as("#357: nazwisko musi zostać w polu")
                .isEqualTo(surname);

        // Dowód realnego błędu serwera: wiersz NIE może zaistnieć w tablicy.
        Long rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM members WHERE last_name = ?", Long.class, surname);
        assertThat(rows).as("serwer faktycznie odrzucił walidacją (dowód 400)").isZero();
    }

    /**
     * Błąd serwera przy EDIT (PUT do nieistniejącego członka — wyścig „usunął kto inny”,
     * 404 z {@code GlobalExceptionHandler}): formularz edycji trwa z wpisami, a wiersz
     * źródłowy NIE jest nadpisany. PUT członka nie ma ograniczeń Bean (puste imię = legalny
     * zapis), więc błąd deterministyczny = PUT do id spoza zakresu, nie walidacja pól.
     */
    @Test
    void serverError_onEdit_keepsTypedValues_andShowsInlineMessage() throws Exception {
        // sesja do GET-a edycji + seed wiersza źródłowego (band 1, imię „Jan”).
        loginAndNavigateTo("/members");
        String surname = "Edycja-" + UUID.randomUUID().toString().substring(0, 8);
        Long memberId = createTestBand1Member("Jan", surname, null);

        // Pełne renderowanie (bez htmx) — skrypt formularza na pewno się wykona.
        driver.get(baseUrl() + "/members/" + memberId + "/edit");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(25));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        WebElement firstInput = wait.until(d -> d.findElement(By.cssSelector(FIRST_NAME)));
        // Natywna walidacja `required` zablokowałaby submit PRZED fetch — odbieramy atrybuty PO renderze.
        js.executeScript("document.querySelectorAll('" + FORM_SELECTOR + " [required]').forEach(e => e.required = false);");
        firstInput.clear();
        // PUT trafi do NIEISTNIEJĄCEGO id -> 404 (not-found/scope), deterministyczny błąd serwera.
        js.executeScript("document.getElementById('member-form').setAttribute('data-member-id', '9999999');");

        js.executeScript("document.querySelector('" + FORM_SELECTOR + " button[type=submit]').click();");

        WebElement errorBox = wait.until(d -> {
            var el = d.findElements(By.cssSelector(ERROR_BOX)).stream()
                    .filter(e -> e.isDisplayed())
                    .findFirst();
            return el.orElse(null);
        });
        assertThat(errorBox.getText()).as("inline błąd od serwera (404 przy edycji)").isNotBlank();

        // #357: formularz NIE może zniknąć — wpisane wartości trwają w inputach.
        assertThat(driver.findElement(By.cssSelector(FORM_SELECTOR)).isDisplayed())
                .as("#357: formularz edycji musi pozostać na ekranie po błędzie").isTrue();
        assertThat(driver.findElement(By.cssSelector(LAST_NAME)).getAttribute("value"))
                .as("#357: nazwisko musi zostać w polu")
                .isEqualTo(surname);

        // Dowód realnego błędu: wiersz źródłowy NIE został nadpisany pustym imieniem.
        Long kept = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM members WHERE id = ? AND first_name = 'Jan'",
                Long.class, memberId);
        assertThat(kept).as("wiersz źródłowy musi pozostać nienaruszony").isEqualTo(1L);
    }
}