package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #267 — spójny obszar członków: po przejściu lista → szczegóły i
 * szczegóły → edycja górny pasek z przyciskiem ☰ znika (do odświeżenia strony).
 *
 * <p>Mechanizm (zweryfikowany na {@code origin/main}): link na imię członka w
 * {@code members/list.html} oraz przycisk „✏️ Edytuj" w {@code members/detail.html}
 * mają {@code hx-target="#content"}, a endpointy {@code /members/{id}/detail} i
 * {@code /members/{id}/edit} zwracają dla żądań HTMX sam fragment
 * ({@code members/detail :: member-detail-content} / {@code #members-content}) — bez
 * nagłówka. Nagłówek ({@code <header id="dashboardHeader">} z przyciskiem ☰) żyje
 * WEWNĄTRZ {@code <main id="content">}, więc innerHTML-swap wyrzuca go razem z resztą.
 *
 * <p>Kontrolery mają już gałęzie pełna-strona/fragment (nagłówek renderuje wariant
 * pełny), dlatego test wymaga pełnej strony z działającym menu po obu przejściach —
 * a nie samego fragmentu zamienionego do {@code #content}.
 *
 * <p>Ścieżka z oryginalnego zgłoszenia (dodaj członka → zapis → lista) pokrywa
 * oddzielnie klasa {@link MemberMenuAfterSaveUiTest} (PR #309).
 */
class MemberDetailEditMenuSurvivalUiTest extends UiTestBase {

    @Test
    void topBarWithMenuSurvivesNavigationToMemberDetail() {
        loginAndNavigateTo("/members");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(25));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        assertThat(driver.findElements(By.id("dashboardHeader")))
                .as("baseline: górny pasek z ☰ jest na liście członków")
                .isNotEmpty();

        // KLIK NA IMIĘ — pierwsze seeded wiersze pochodzą z data.sql.
        WebElement nameLink = wait.until(d -> d.findElement(By.cssSelector("#members-content a[href*='/detail']")));
        js.executeScript("arguments[0].click();", nameLink);

        // wait na wyrenderowany widok szczegółów (pełna strona po fixie)
        wait.until(d -> d.findElements(By.id("member-detail-content")).stream()
                .anyMatch(WebElement::isDisplayed));

        assertThat(driver.findElements(By.id("dashboardHeader")))
                .as("górny pasek z ☰ musi pozostać po przejściu na szczegóły członka (issue #267)")
                .isNotEmpty();

        assertMenuButtonWorks(wait);
    }

    @Test
    void topBarWithMenuSurvivesEditFromMemberDetail() {
        loginAndNavigateTo("/members");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(25));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        WebElement nameLink = wait.until(d -> d.findElement(By.cssSelector("#members-content a[href*='/detail']")));
        js.executeScript("arguments[0].click();", nameLink);
        wait.until(d -> d.findElements(By.id("member-detail-content")).stream()
                .anyMatch(WebElement::isDisplayed));

        // ✏️ Edytuj na widoku szczegółów — po fixie pełna strona formularza edycji.
        WebElement edit = firstElementWithText(wait, "#member-detail-content a, #member-detail-content button", "Edytuj");
        js.executeScript("arguments[0].click();", edit);
        wait.until(d -> d.findElement(By.cssSelector("#member-form input[name='firstName']")));

        assertThat(driver.findElements(By.id("dashboardHeader")))
                .as("górny pasek z ☰ musi pozostać po przejściu szczegóły → edycja (issue #267)")
                .isNotEmpty();

        assertMenuButtonWorks(wait);
    }

    @Test
    void listRowEditFlowKeepsTopBar() {
        // Strażnik AC5: „Edytuj" w wierszu listy hx-uje fragment do #members-content —
        // pasek (poza regionem) musi przetrwać, jak już dziś. Bez zmian po fixie.
        loginAndNavigateTo("/members");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(25));
        JavascriptExecutor js = (JavascriptExecutor) driver;

        WebElement editBtn = wait.until(d -> {
            for (WebElement b : d.findElements(By.cssSelector("#member-list-region button"))) {
                if ("Edytuj".equals(b.getText().trim())) {
                    return b;
                }
            }
            throw new org.openqa.selenium.NoSuchElementException("brak przycisku Edytuj w wierszu listy");
        });
        js.executeScript("arguments[0].click();", editBtn);
        wait.until(d -> d.findElement(By.cssSelector("#member-form input[name='firstName']")));

        assertThat(driver.findElements(By.id("dashboardHeader")))
                .as("górny pasek z ☰ musi przetrwać edycję otwieraną htmx z wiersza listy")
                .isNotEmpty();
    }

    // ------------------------------------------------------------------ helpers

    private void assertMenuButtonWorks(WebDriverWait wait) {
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebElement menuButton = driver.findElement(By.cssSelector("#dashboardHeader .menu-btn"));
        assertThat(menuButton.isDisplayed()).as("przycisk ☰ widoczny").isTrue();
        js.executeScript("arguments[0].click();", menuButton);
        wait.until(d -> {
            WebElement modal = d.findElement(By.id("menu-modal"));
            return modal.isDisplayed() ? modal : null;
        });
    }

    private WebElement firstElementWithText(WebDriverWait wait, String css, String textPart) {
        return wait.until(d -> d.findElements(By.cssSelector(css)).stream()
                .filter(el -> el.getText().contains(textPart))
                .findFirst().orElse(null));
    }
}
