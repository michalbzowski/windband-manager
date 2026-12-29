package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;
import pl.michalbzowski.windband.util.PlDateFormatter;

import java.time.Duration;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #360 — niestandaryzowane formaty dat („piątek, 11 grudnia 2026" vs "01-11-2026").
 * Naprawa: centralny {@link PlDateFormatter} (pełna data PL) wywoływany ze wszystkich
 * szablonów Thymeleaf (członkowie lista/szczegóły, audyt wydarzeń) oraz raportu Jasper.
 * Asercje są bezwzględne (fakty kalendarzowe), a nie cyrkularne przez formatter.
 */
class UnifiedDateUiTest extends UiTestBase {

    /** Dopełniacz miesięcy PL — zbudowany niezależnie od formatera, jako źródło prawdy asercji. */
    private static final String[] MONTHS_GENITIVE = {
            "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
            "lipca", "sierpnia", "września", "października", "listopada", "grudnia"
    };
    private static final Map<DayOfWeek, String> WEEKDAYS = Map.of(
            DayOfWeek.MONDAY, "poniedziałek",
            DayOfWeek.TUESDAY, "wtorek",
            DayOfWeek.WEDNESDAY, "środa",
            DayOfWeek.THURSDAY, "czwartek",
            DayOfWeek.FRIDAY, "piątek",
            DayOfWeek.SATURDAY, "sobota",
            DayOfWeek.SUNDAY, "niedziela"
    );

    private String expectedFull(LocalDate d) {
        return WEEKDAYS.get(d.getDayOfWeek()) + ", " + d.getDayOfMonth() + " " + MONTHS_GENITIVE[d.getMonthValue() - 1] + " " + d.getYear();
    }

    @Test
    @DisplayName("#360 — lista członków: data dołączenia w pełnym formacie PL, nie DD-MM-RRRR")
    void memberListShowsFullPolishDates() {
        LocalDate dob = LocalDate.of(1985, 4, 2);
        Long id = createTestBand1Member("Piotr", "Jednostajny", dob);
        loginAndNavigateTo("/members");

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#member-list-region")));
        String page = driver.findElement(By.cssSelector("#member-list-region")).getText();

        // joinedDate = dzisiaj (createTestBand1Member): pełna data PL wg PlDateFormatter.
        assertThat(page).as("data dołączenia w spójnym formacie (issue #360)")
                .contains(PlDateFormatter.full(LocalDate.now()));
        // Negacja starego formatu: żaden fragment "RRDD-MM-YYYY" / "DD-MM-RYYY" nie może wystąpić.
        assertThat(page)
                .as("brak starych formatów dat (issue #360)")
                .doesNotMatch("\\d{2}-\\d{2}-\\d{4}");

        // Szczegóły: data urodzenia w tym samym spójnym formacie (1985-04-02).
        driver.get(baseUrl() + "/members/" + id + "/detail");
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("#member-detail-content")));
        String detail = driver.findElement(By.cssSelector("#member-detail-content")).getText();
        assertThat(detail).as("data urodzenia: pełna data PL (issue #360)").contains(expectedFull(dob));
        assertThat(detail)
                .as("brak starych formatów dat na szczegółach (issue #360)")
                .doesNotMatch("\\d{2}-\\d{2}-\\d{4}");
    }
}
