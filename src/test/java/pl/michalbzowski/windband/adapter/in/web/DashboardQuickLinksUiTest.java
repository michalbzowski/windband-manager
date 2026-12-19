package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #364 — Karty szybkiego startu na dashboardzie: etykiety celowe
 * („Dodaj członka", „Zaplanuj próbę", „Dodaj zamówienie") zamiast formy
 * jednorazowej („Nowy członek"/„Nowa próba"/„Nowe zamówienie") + liczby
 * kontekstowe aktywnego zespołu. Cele zakotwiczeń pozostają bez zmian.
 */
class DashboardQuickLinksUiTest extends UiTestBase {

    @Test
    void quickLinksUseGoalOrientedLabelsWithContextCounts() {
        loginAndNavigateTo("/");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        wait.until(d -> !d.findElements(By.cssSelector(".quick-grid article")).isEmpty());

        List<WebElement> cards = driver.findElements(By.cssSelector(".quick-grid article"));
        assertThat(cards).as("dashboard should render 3 quick-start cards").hasSize(3);

        String bodyText = String.join("\n", cards.stream().map(WebElement::getText).toList());

        // AC2 — etykiety celowe (działania powtarzalne, bez „Nowy/Nowa/Nowe")
        assertThat(bodyText)
                .as("karta członka: przycisk celowy")
                .contains("Dodaj członka");
        assertThat(bodyText)
                .as("karta próby: przycisk celowy")
                .contains("Zaplanuj próbę");
        assertThat(bodyText)
                .as("karta zamówień: tytuł/przycisk celowy")
                .contains("Dodaj zamówienie");

        // AC4 — brak etykiet sugerujących „pierwszy raz"
        assertThat(bodyText).as("etykiety first-run znikają ze szybkiego startu")
                .doesNotContain("Nowy członek", "Nowa próba", "Nowe zamówienie");

        // AC3 — liczby kontekstowe (odcinki etykiet przy wartościach)
        assertThat(bodyText).as("karta członka: kontekst w zespole")
                .contains("aktywnych w zespole");
        assertThat(bodyText).as("karta próby: kontekst tygodnia")
                .contains("zaplanowanych w tym tygodniu");
        assertThat(bodyText).as("karta zamówień: kontekst aktywnych")
                .contains("aktywnych zamówień");

        // AC1 — cele zakotwiczeń bez zmian (kolejność kart: członek, próba, zamówienie).
        // Uwaga: dla <a> Selenium zwraca href jako URL bezwzględny — porównujemy względem baseUrl().
        List<String> hrefs = driver.findElements(By.cssSelector(".quick-grid article a[role=\"button\"]"))
                .stream()
                .map(a -> a.getAttribute("href"))
                .toList();
        assertThat(hrefs).containsExactly(
            baseUrl() + "/members/new",
            baseUrl() + "/rehearsals/new",
            baseUrl() + "/inventory");
    }
}
