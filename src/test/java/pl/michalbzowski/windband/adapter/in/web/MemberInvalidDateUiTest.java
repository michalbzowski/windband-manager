package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #353 — symptom QA (prod, 11.12.2026) odwzorowany w przeglądarce: formularz
 * członka z niepoprawną datą urodzenia (5-cyfrowy rok "61101-02-20").
 *
 * <p>Kontrakt UI po fixie (dwie warstwy — obie muszą być uprzejme):
 * <ol>
 *   <li><b>Guard klienta</b> (form.html): zepsuta data NIGDY nie opuszcza przeglądarki —
 *       użytkownik od razu dostaje komunikat PL o wymaganym formacie, żądania
 *       {@code /api/members} po prostu nie ma.</li>
 *   <li><b>Jednolita warstwa tłumaczenia</b> (GlobalExceptionHandler): gdyby zepsute
 *       dane mimo wszystko dotarły do serwera (inne klienty API), odpowiedź to 400 z
 *       wiadomością PL bez nazw klas — i to JEST ten tekst, który formularz pokazuje
 *       w inline boxie / toastach.</li>
 * </ol>
 *
 * <p>Niezależnie od warstwy, która złapała błąd: UI NIGDY nie wyświetla surowych nazw
 * klas Java ({@code LocalDate}, {@code java.time}, {@code DateTimeParseException}),
 * indeksów Jacksona ani "JSON parse error"; wypełniony formularz przetrwa z danymi
 * (#357); w bazie NIE pojawia się połowicznie utworzony członek.
 *
 * <p>Technika deterministyczna: native {@code <input type="date">} Chrome sam odrzuca
 * nieformalną wartość — symulujemy ścieżkę QA (wartość nie-ISO w polu formularza)
 * przez chwilowe przestawienie pola na tekstowe + wstawienie zepsutej daty i submit.
 */
class MemberInvalidDateUiTest extends UiTestBase {

    private static final String FORM = "#member-form";
    private static final String DATE_INPUT = FORM + " input[name='dateOfBirth']";
    private static final String FIRST_NAME = FORM + " input[name='firstName']";
    private static final String LAST_NAME = FORM + " input[name='lastName']";
    private static final List<String> UI_CHANNELS = List.of(".form-server-error", "#toast-container");

    /** #353: antywzorce, które NIGDY nie mogą pojawić się w widocznym komunikacie UE. */
    private static final String[] JAVA_ARTIFACTS = {
            "LocalDate", "java.time", "DateTimeParseException", "JSON parse error", "index 0"
    };

    @Test
    void invalidDateOnCreate_showsPolishMessage_withoutJavaInternals_formSurvives() {
        loginAndNavigateTo("/members");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(25));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        String surname = "Surowa" + UUID.randomUUID().toString().substring(0, 8);

        WebElement addBtn = wait.until(d -> d.findElement(By.id("add-member-btn")));
        addBtn.click();
        // wait.until konwertuje NoSuchElementException na TimeoutException — formularz MUSI być
        wait.until((org.openqa.selenium.SearchContext d) ->
                d.findElement(By.cssSelector(LAST_NAME)).isDisplayed());

        driver.findElement(By.cssSelector(FIRST_NAME)).sendKeys("Test");
        driver.findElement(By.cssSelector(LAST_NAME)).sendKeys(surname);

        // Ścieżka QA: niepoprawna data (rok 5-cyfrowy) w polu formularza.
        js.executeScript(
                "var el = document.querySelector(\"" + DATE_INPUT + "\");"
                        + "el.type = 'text';"
                        + "el.removeAttribute('required');"
                        + "el.value = '61101-02-20';"
                        + "return el.value;");

        js.executeScript("document.querySelector('" + FORM + " button[type=submit]').click();");

        // Ktokolwiek złapał błąd (guard klienta LUB serwer 400), użytkownik MUSI zobaczyć
        // czytelny komunikat — sprawdzamy oba kanały, w które ten formularz wypisuje błędy.
        String visibleMessage = wait.until(d -> firstVisibleUiMessage(d, UI_CHANNELS));
        System.out.println("[#353] widoczny komunikat o błędzie daty: " + visibleMessage);
        assertThat(visibleMessage)
                .as("#353: użytkownik musi zobaczyć jakiś czytelny komunikat").isNotBlank();
        for (String artifact : JAVA_ARTIFACTS) {
            assertThat(visibleMessage)
                    .as("#353: NIGDY surowa wewnętrzność Java w UI: '%s'", artifact)
                    .doesNotContain(artifact);
        }

        // #357 (towarzysz): formularz trwa z wypełnionymi wartościami.
        assertThat(driver.findElement(By.cssSelector(FORM)).isDisplayed())
                .as("#357: formularz musi pozostać po błędzie").isTrue();
        assertThat(driver.findElement(By.cssSelector(LAST_NAME)).getAttribute("value"))
                .as("#357: wpisane nazwisko musi przetrwać")
                .isEqualTo(surname);

        // Dowód realnego odrzucenia: wiersz NIE powstał.
        Long rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM members WHERE last_name = ?", Long.class, surname);
        assertThat(rows).as("błędna data nie może utworzyć członka").isZero();
    }

    /** Pierwszy WIDOCZNY kanał błędu (inline box lub toast) z nietekstową treścią. */
    private static String firstVisibleUiMessage(WebDriver driverArg, List<String> selectors) {
        for (String sel : selectors) {
            for (WebElement el : driverArg.findElements(By.cssSelector(sel))) {
                if (el.isDisplayed() && !el.getText().isBlank()) {
                    return el.getText();
                }
            }
        }
        throw new org.openqa.selenium.TimeoutException("żaden kanał błędu nie jest widoczny");
    }
}
