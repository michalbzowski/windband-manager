package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issues #362 (przycisk „Wyślij prośbę o zgodę" był nieczynny) oraz
 * #363 (nieaktywny członek nadal oferował akcje modyfikujące).
 *
 * <p>Root cause #362: przycisk wywoływał {@code sendWelcomeEmail(this)}, ale żaden skrypt
 * nie definiował tej funkcji — każde kliknięcie kończyło się ReferenceError w konsoli, a
 * żądanie nigdy nie opuszczało przeglądarki. Naprawa: funkcja zdefiniowana w
 * {@code members/detail.html} i wywołuje istniejący endpoint
 * {@code POST /api/members/{id}/resend-welcome} przez fetchWithToast (czytelny toast).</p>
 *
 * <p>Root cause #363: widok szczegółów pokazywał „Nieaktywny”, a mimo to oferował „Edytuj"
 * i „Wyślij prośbę o zgodę". Naprawa: akcje modyfikujące ukryte dla {@code member.active} = false
 * + jawna naklejka wyjaśniająca regułę.</p>
 */
class MemberConsentAndInactiveUiTest extends UiTestBase {

    private Long createEmailMember() {
        Long id = createTestBand1Member("Ola", "Zgodowa", LocalDate.of(1990, 5, 15));
        addEmailPhoneToMember(id, "ola.zgodowa@example.com", "501501501");
        return id;
    }

    @Test
    @DisplayName("#362 — przycisk zgody definiuje i wywołuje request do resend-welcome (wcześniej: ReferenceError)")
    void consentButtonSendsRequestInsteadOfReferenceError() {
        Long memberId = createEmailMember();
        loginAndNavigateTo("/members/" + memberId + "/detail");

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        WebElement btn = wait.until(ExpectedConditions.visibilityOf(
                driver.findElement(By.xpath("//button[contains(@onclick,'sendWelcomeEmail')]"))));

        // Root cause: przed naprawą funkcja istniała tylko w onclick — typeof == "undefined".
        String fnType = (String) ((JavascriptExecutor) driver).executeScript(
                "return typeof sendWelcomeEmail");
        assertThat(fnType).as("sendWelcomeEmail musi być zdefiniowana (issue #362)").isEqualTo("function");

        // Obserwator fetcha: zamiast klikać „na ślepo", sprawdzamy realne wyjście z przeglądarki.
        ((JavascriptExecutor) driver).executeScript(
                "window.__fetchCalls = [];" +
                "var orig = window.fetch;" +
                "window.fetch = function (url, opts) {" +
                "  window.__fetchCalls.push(String(url));" +
                "  return orig.call(window, url, opts);" +
                "};");

        btn.click();

        wait.until(d -> {
            var calls = ((java.util.List<String>) ((JavascriptExecutor) d).executeScript("return window.__fetchCalls"));
            return calls.stream().anyMatch(u -> u.endsWith("/resend-welcome"));
        });

        String sentTo = (String) ((JavascriptExecutor) driver).executeScript(
                "return window.__fetchCalls.filter(function (u) { return u.indexOf('resend-welcome') !== -1; })[0]");
        assertThat(sentTo)
                .as("żądanie trafia do endpointu członka z #362")
                .endsWith("/api/members/" + memberId + "/resend-welcome");
    }

    @Test
    @DisplayName("#363 — nieaktywny członek: bez akcji modyfikujących, z jawną naklejką reguły")
    void inactiveMemberHidesMutatingActions_and_showsRuleBanner() {
        Long memberId = createEmailMember();
        loginAndNavigateTo("/members/" + memberId + "/detail");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));

        // Sanity: aktywny członek MA akcje.
        assertThat(driver.findElements(By.xpath("//button[contains(@onclick,'sendWelcomeEmail')]")))
                .as("aktywny członek ma przycisk zgody").isNotEmpty();
        assertThat(driver.findElements(By.cssSelector("#member-detail-content a[title='Edytuj dane członka']")))
                .as("aktywny członek ma link edycji").isNotEmpty();

        // Soft-delete przez API (ten sam ściek, którego używa UI).
        Object status = ((JavascriptExecutor) driver).executeScript(
                "var x = new XMLHttpRequest();" +
                "x.open('DELETE', '/api/members/" + memberId + "', false);" +
                "x.send(); return x.status;");
        assertThat(status).as("DELETE /api/members/{id} zwraca 204").isEqualTo(204L);

        // Odśwież widok szczegółów (pełny reload strony, nie tylko fragment).
        driver.get(baseUrl() + "/members/" + memberId + "/detail");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#member-detail-content")));

        // Reguła explicite + brak akcji modyfikujących.
        WebElement banner = driver.findElement(By.cssSelector(".role-status-inactive"));
        assertThat(banner.isDisplayed()).as("naklejka z regułą widoczna (issue #363)").isTrue();
        assertThat(banner.getText()).containsIgnoringCase("nieaktywny");

        List<WebElement> editLinks = driver.findElements(
                By.cssSelector("#member-detail-content a[title='Edytuj dane członka']"));
        assertThat(editLinks.isEmpty())
                .as("link „Edytuj” NIE może istnieć dla nieaktywnego członka (issue #363)")
                .isTrue();

        List<WebElement> consentButtons = driver.findElements(
                By.xpath("//button[contains(@onclick,'sendWelcomeEmail')]"));
        assertThat(consentButtons.isEmpty())
                .as("przycisk zgody NIE może istnieć dla nieaktywnego członka (issue #363)")
                .isTrue();

        // Status w siatce danych nadal czytelny (brak ukrywania informacji).
        String infoText = driver.findElement(By.cssSelector("#member-detail-content")).getText();
        assertThat(infoText).containsIgnoringCase("Nieaktywny");
    }
}
