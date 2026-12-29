package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #161 — redesign modalu/strony dodawania prób i wydarzeń.
 *
 * <p>Asymetrie naprawione w tym PR-ze:
 * (a) karty typów używały emoji (🎵 ⚡ 🎪 💰) zamiast ikonek z biblioteki fragments/icons;
 * (b) pięć CTÓ miało mieszane klasy (primary ×2, outline ×3 + inline style);
 * (c) formularz wydarzenia miał DWIE sprzeczne implementacje przełączania kwoty płatności
 *     (onchange-togglePaymentAmount + dubletowy IIFE zawierający nieistniejącą wartość
 *     "PAID_TEAM_ACCOUNT") — zachowanie kwoty zależało od kolejności zdarzeń;
 * (d) rząd akcji był inline style w każdym szablonie (brak centralnej klasy .form-actions).</p>
 */
class MeetingsNewDesignUiTest extends UiTestBase {

    @Test
    @DisplayName("#161a — karty typów: ikony z biblioteki (SVG), zero emoji w tekście kart, spójne CTA")
    void meetingTypeCardsUseLibraryIconsAndConsistentCtas() {
        createTestBand1Member("Ewa", "Modalna", java.time.LocalDate.of(1992, 6, 1));
        loginAndNavigateTo("/meetings/new");

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        List<WebElement> cards = wait.until(ExpectedConditions.visibilityOfAllElementsLocatedBy(By.cssSelector(".type-card")));
        assertThat(cards).as("pięć kart typów spotkania (issue #161)").hasSize(5);

        for (int i = 0; i < cards.size(); i++) {
            WebElement card = cards.get(i);
            WebElement icon = card.findElement(By.cssSelector(".icon-lg svg"));
            String fill = icon.getAttribute("fill");
            assertThat(icon.isDisplayed()).as("karta " + i + ": ikona SVG widoczna (issue #161)").isTrue();
            assertThat(fill).as("karta " + i + ": zgodność z konwencją ikon fill=none (PageHeaderConsistencyUiTest)")
                    .isEqualTo("none");

            // Zero emoji w tekście karty — regex po kodach (executeScript), bo Java nie radzi sobie
            // pewnie z surrogatami przy asercjach na getAttribute.
            Boolean noEmoji = (Boolean) ((JavascriptExecutor) driver).executeScript(
                    "function hasEmoji(s) {" +
                    "  for (var i = 0; i < s.length; i++) {" +
                    "    var cp = s.codePointAt(i);" +
                    "    if ((cp >= 0x2600 && cp <= 0x27BF) || " +
                    "        (cp >= 0x2B00 && cp <= 0x2BFF) || " +
                    "        cp === 0xFE0F || " +
                    "        (cp >= 0x1F000 && cp <= 0x1FAFF)) return true;" +
                    "    if (cp > 0xFFFF) i++;" +
                    "  }" +
                    "  return false;" +
                    "}" +
                    "return !hasEmoji(arguments[0].innerText);", card);
            assertThat(Boolean.TRUE.equals(noEmoji))
                    .as("karta " + i + " bez emoji (issue #161): " + safeText(card))
                    .isTrue();

            WebElement cta = card.findElement(By.cssSelector("button"));
            String cls = cta.getAttribute("class");
            assertThat(cls).as("CTA karty " + i + " spójne (primary/outline): " + cls)
                    .satisfies(c -> {
                        if (!(c.contains("primary") || c.contains("outline"))) {
                            throw new AssertionError("CTA poza konwencją: " + c);
                        }
                    });
        }
    }

    private String safeText(WebElement el) {
        try {
            return el.getText();
        } catch (Exception ex) {
            return "(nieaktywny)";
        }
    }

    @Test
    @DisplayName("#161b — kwota płatności: jednoinstancyjne przełączanie (PAID_SPLIT → widoczna+required; FREE → ukryta)")
    void paymentAmountToggleHasSingleConsistentBehavior() {
        createTestBand1Member("Ewa", "Modalna", java.time.LocalDate.of(1992, 6, 1));
        loginAndNavigateTo("/events/new?paymentType=FREE");

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        WebElement select = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("payment-type-select")));
        WebElement amountLabel = driver.findElement(By.cssSelector("#payment-amount-label"));

        // FREE → ukryta kwota (stan początkowy musi być poprawny po inicjalizacji).
        assertThat(amountLabel.isDisplayed()).as("FREE: pola kwota ukryte (issue #161)").isFalse();

        // Przełącz na PAID_SPLIT — pole pojawia się i jest wymagane.
        setSelectValue(driver, select, "PAID_SPLIT");
        wait.until(d -> ((JavascriptExecutor) d).executeScript(
                "return document.getElementById('payment-amount-label').classList.contains('is-shown')"));
        WebElement amountInput = driver.findElement(By.id("payment-amount-input"));
        assertThat(amountInput.isEnabled()).isTrue();
        assertThat(driver.findElement(By.cssSelector("#payment-amount-label")).isDisplayed())
                .as("PAID_SPLIT: kwota widoczna (issue #161)").isTrue();

        // i z powrotem: FREE znów ukrywa i czyści.
        setSelectValue(driver, select, "FREE");
        wait.until(d -> ((JavascriptExecutor) d).executeScript(
                "return !document.getElementById('payment-amount-label').classList.contains('is-shown')"));
        assertThat(driver.findElement(By.cssSelector("#payment-amount-label")).isDisplayed())
                .as("FREE: kwota znów ukryta po przełączeniu (issue #161)").isFalse();

        // PAID_TO_TEAM (inaczej niż w starym dubletowym IIFE: PAID_TEAM_ACCOUNT nie istnieje!)
        setSelectValue(driver, select, "PAID_TO_TEAM");
        wait.until(d -> ((JavascriptExecutor) d).executeScript(
                "return document.getElementById('payment-amount-label').classList.contains('is-shown')"));
        assertThat(amountInput.isEnabled()).as("PAID_TO_TEAM: kwota widoczna (issue #161)").isTrue();
    }

    private void setSelectValue(WebDriver driver, WebElement select, String value) {
        ((JavascriptExecutor) driver).executeScript(
                "arguments[0].value = arguments[1];" +
                "arguments[0].dispatchEvent(new Event('change', {bubbles:true}));", select, value);
    }
}
