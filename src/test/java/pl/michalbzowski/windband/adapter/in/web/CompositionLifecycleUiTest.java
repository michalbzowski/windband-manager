package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchElementException;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;
import pl.michalbzowski.windband.UiTestBase;
import pl.michalbzowski.windband.application.command.composition.CreateCompositionCommand;
import pl.michalbzowski.windband.application.command.composition.CompositionCommandService;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #355 — utwory: pełny CRUD z UI (szczegóły, zmiana statusu, usunięcie z potwierdzeniem).
 * Funkcja jest już wdrożona na mainie, ale pokrycia UI brakowało (jedyne testy szczegółów
 * utworu są wyłączone — security context); ten klasifikuje i zamraża zachowanie.
 */
class CompositionLifecycleUiTest extends UiTestBase {

    private static final Long BAND_A = 1L; // seed „Test Band" (src/test/resources/data.sql)

    @Autowired
    private CompositionCommandService compositionCommandService;

    private Long compositionId;
    private String compositionTitle;

    private WebDriverWait waitUntil() {
        return new WebDriverWait(driver, Duration.ofSeconds(20));
    }

    private boolean present(By by) {
        try {
            driver.findElement(by);
            return true;
        } catch (NoSuchElementException e) {
            return false;
        }
    }

    private boolean jsBool(String script, Object... args) {
        return Boolean.TRUE.equals(((JavascriptExecutor) driver).executeScript(script, args));
    }

    @BeforeEach
    void createDraftComposition() {
        compositionTitle = "Lifecycle UI " + System.nanoTime();
        var cmd = new CreateCompositionCommand();
        cmd.setTitle(compositionTitle);
        cmd.setComposer("Kompozytor UI");
        compositionId = compositionCommandService.create(cmd, BAND_A).getId();
    }

    @Test
    void detailShowsComposerAndDraftStatus() {
        loginAndNavigateTo("/bands/" + BAND_A + "/compositions/" + compositionId);
        waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("composition-detail")));
        String page = driver.findElement(By.cssSelector("#content")).getText();

        assertThat(page).as("tytuł utworu").contains(compositionTitle);
        assertThat(page).as("kompozytor w szczegółach (issue #355)").contains("Kompozytor UI");
        assertThat(driver.findElement(By.cssSelector(".badge")).getText())
                .as("status DRAFT etykietą polską").contains("Szkic");
    }

    @Test
    void archiveThenRestoreRoundTrip() {
        loginAndNavigateTo("/bands/" + BAND_A + "/compositions/" + compositionId);
        waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("composition-detail")));

        // Archiwizacja: dialog potwierdzenia z nazwą utworu, potem stan Zarchiwizowany.
        assertThat(present(By.id("archive-composition-btn")))
                .as("przycisk archiwizacji widoczny dla DRAFT (issue #355)").isTrue();
        driver.findElement(By.id("archive-composition-btn")).click();

        String dlg = waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("lifecycle-dialog"))).getText();
        assertThat(dlg).as("dialog potwierdzenia archiwizacji").contains("Archiwizować utwór?").contains(compositionTitle);
        driver.findElement(By.id("lifecycle-confirm-btn")).click();

        waitUntil().until(d -> jsBool("return document.body.innerText.indexOf('Zarchiwizowany') !== -1;"));
        assertThat(present(By.id("restore-composition-btn")))
                .as("po archiwizacji przycisk przywracania (issue #355)").isTrue();

        // Przywrócenie wraca do Szkicu.
        driver.findElement(By.id("restore-composition-btn")).click();
        String restoreDlg = waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("lifecycle-dialog"))).getText();
        assertThat(restoreDlg).contains("Przywrócić utwór?");
        driver.findElement(By.id("lifecycle-confirm-btn")).click();
        waitUntil().until(d -> {
            Boolean archiveVisible = (Boolean) ((JavascriptExecutor) d).executeScript(
                    "var b=document.getElementById('archive-composition-btn');" +
                    "return !!b && getComputedStyle(b).display !== 'none';");
            return Boolean.TRUE.equals(archiveVisible);
        });
        assertThat(present(By.id("archive-composition-btn")))
                .as("po przywróceniu utwór znów aktywny (issue #355)").isTrue();
    }

    @Test
    void deleteRequiresConfirmationAndRemovesFromList() {
        loginAndNavigateTo("/bands/" + BAND_A + "/compositions/" + compositionId);
        waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("composition-detail")));

        // Dialog usuwania: zapowiedź nieodwracalności.
        driver.findElement(By.id("delete-composition-btn")).click();
        String dlg = waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("lifecycle-dialog"))).getText();
        assertThat(dlg).as("dialog usuwania ostrzega o nieodwracalności (issue #355)")
                .contains("bezpowrotnie").contains(compositionTitle);

        // Anulowanie NIE usuwa utworu.
        driver.findElement(By.id("lifecycle-cancel-btn")).click();
        driver.get(baseUrl() + "/bands/" + BAND_A + "/compositions");
        waitUntil().until(d -> jsBool("return document.body.innerText.indexOf(arguments[0]) !== -1;", compositionTitle));

        // Liczba wierszy przed usunięciem (deterministyczne warliko usunięcia).
        int rowsBefore = driver.findElements(By.cssSelector("#compositions-content tbody tr")).size();

        // Potwierdzenie faktycznie usuwa — utwór znika z listy.
        driver.get(baseUrl() + "/bands/" + BAND_A + "/compositions/" + compositionId);
        waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("composition-detail")));
        driver.findElement(By.id("delete-composition-btn")).click();
        waitUntil().until(ExpectedConditions.visibilityOfElementLocated(By.id("lifecycle-dialog")));
        driver.findElement(By.id("lifecycle-confirm-btn")).click();

        driver.get(baseUrl() + "/bands/" + BAND_A + "/compositions");
        // Czeka na faktyczne usunięcie wiersza — nie na "brak tekstu" (może zostać np. w panelu filtrów).
        // Flake pod obciążeniem (CI + lokalnie): po POST-DELETE lista bywała stale i zostawała w tym stanie;
        // każda niewiadoma próba = pełny reload listy, aż stan się ustabilizuje (kommit DELETE jest synchroniczny).
        waitUntil().until(d -> {
            int rows = d.findElements(By.cssSelector("#compositions-content tbody tr")).size();
            if (rows != rowsBefore - 1) {
                driver.get(baseUrl() + "/bands/" + BAND_A + "/compositions");
                return false;
            }
            return true;
        });
        assertThat(driver.findElements(By.cssSelector("#compositions-content tbody tr")).size())
                .as("utwór usunięty z listy po potwierdzeniu (issue #355)")
                .isEqualTo(rowsBefore - 1);
    }
}
