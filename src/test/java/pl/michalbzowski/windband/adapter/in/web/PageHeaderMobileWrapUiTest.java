package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regresja (mobile 375x812) ujednoliczonego nagłówka (fragments/page-header.html).
 *
 * Historia buga: poprawka do #369 dodała {@code .page-header { flex-wrap: wrap }} dla
 * opisu widoku (warianty v2). Klasę {@code page-header} niosą WSZYSTKIE warianty,
 * także A/B/C — na wąskim ekranie ostatni element belki przesuwany był na drugą linię.
 * W widoku szczegółów to przycisk ⋮: trafiał w lewy róg, a menu overflow
 * zakotwiczone {@code right:0} względem ⋮ otwierało się częściowo POZA ekranem (mierzono: left = -136 px).
 *
 * Umowa po naprawie (testy 1–3):
 *   • warianty A/B/C — belka JEDNA linia, tytuł skracany elipsą; ⋮ na tym samym rzędzie,
 *     menu po naciśnięciu w całości wzdłużnie i pionowo w viewport;
 *   • warianty v2 (tutaj v2c /meetings/new) — opis pozostaje na własnej linii pod tytułem.
 */
class PageHeaderMobileWrapUiTest extends pl.michalbzowski.windband.UiTestBase {

    @Autowired private pl.michalbzowski.windband.application.command.event.EventCommandService eventCommandService;
    @Autowired private pl.michalbzowski.windband.application.command.rehearsal.RehearsalCommandService rehearsalCommandService;

    @BeforeEach
    void mobileViewport() {
        // 375x812 — szerokość iPhone-ish; headless Chrome: okno = viewport.
        driver.manage().window().setSize(new Dimension(375, 812));
    }

    @AfterEach
    void restoreViewport() {
        driver.manage().window().setSize(new Dimension(1280, 800));
    }

    // ------------------------------------------------------------------
    //  Wariant A — events/detail (zgłoszony widok)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("mobile: events/detail — belka jednej linii, ⋮ obok tytułu, menu w całości na ekranie")
    void eventsDetailMobile_singleRowMenuInViewport() {
        Long eventId = createEvent();
        loginAndNavigateTo("/events/" + eventId);

        fluentWait(10).until(present("nav.detail-actions-bar"));
        WebElement bar = driver.findElement(By.cssSelector("nav.detail-actions-bar"));

        assertSameRow(bar, "all header items on a single row");

        openOverflowMenu(bar);
        WebElement menu = driver.findElement(By.cssSelector(".overflow-menu.open"));
        assertMenuInViewport(menu);
    }

    // ------------------------------------------------------------------
    //  Wariant A — rehearsals/detail (ta sama belka, ten sam fragment)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("mobile: rehearsals/detail — belka jednej linii, ⋮ obok tytułu, menu w całości na ekranie")
    void rehearsalsDetailMobile_singleRowMenuInViewport() {
        Long rehearsalId = createRehearsal();
        loginAndNavigateTo("/rehearsals/" + rehearsalId);

        fluentWait(10).until(present("nav.detail-actions-bar"));
        WebElement bar = driver.findElement(By.cssSelector("nav.detail-actions-bar"));

        assertSameRow(bar, "all header items on a single row");

        openOverflowMenu(bar);
        WebElement menu = driver.findElement(By.cssSelector(".overflow-menu.open"));
        assertMenuInViewport(menu);
    }

    // ------------------------------------------------------------------
    //  Wariant B — listy (akcja + tytuł, bez ⋮) nadal mieści się w linii
    // ------------------------------------------------------------------

    @Test
    @DisplayName("mobile: /members (lista) — 'Członkowie' + akcja Dodaj członka na jednej linii")
    void membersListMobile_singleRowActionVisible() {
        establishSessionOnly();
        driver.get(baseUrl() + "/members");
        fluentWait(10).until(present("nav.detail-actions-bar"));
        WebElement bar = driver.findElement(By.cssSelector("nav.detail-actions-bar"));

        assertSameRow(bar, "list header items on a single row");

        // akcja nie wyjechała poza prawą krawędź ekranu
        Object r = ((JavascriptExecutor) driver).executeScript(
                "var b=arguments[0].querySelector('.ph-primary-action'); if(!b) return null;" +
                "var x=b.getBoundingClientRect(); return {right:x.right, vw:window.innerWidth};", bar);
        assertThat(r).as("primary action element rendered").isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> box = (Map<String, Object>) r;
        double right = ((Number) box.get("right")).doubleValue();
        double vw = ((Number) box.get("vw")).doubleValue();
        assertThat(right).as("primary action fully inside viewport (right=%.1f, vw=%.1f)", right, vw)
                .isLessThanOrEqualTo(vw - 8.0);
    }

    // ------------------------------------------------------------------
    //  Wariant v2c — #369 musi zostać zachowane: opis na własnej linii
    // ------------------------------------------------------------------

    @Test
    @DisplayName("mobile: /meetings/new (v2c) — opis widoku pod tytułem, nie w linii")
    void meetingsNewMobile_descriptionOnOwnLine() {
        establishSessionOnly();
        driver.get(baseUrl() + "/meetings/new");
        fluentWait(10).until(present(".page-header-desc"));
        WebElement bar = driver.findElement(By.cssSelector("nav.detail-actions-bar"));
        WebElement title = bar.findElement(By.cssSelector(".detail-title"));
        WebElement desc = bar.findElement(By.cssSelector(".page-header-desc"));

        Object geo = ((JavascriptExecutor) driver).executeScript(
                "var t=arguments[0].getBoundingClientRect();" +
                "var d=arguments[1].getBoundingClientRect();" +
                "return {tBottom:t.bottom, dTop:d.top};", title, desc);
        @SuppressWarnings("unchecked")
        Map<String, Object> g = (Map<String, Object>) geo;
        double tBottom = ((Number) g.get("tBottom")).doubleValue();
        double dTop = ((Number) g.get("dTop")).doubleValue();
        assertThat(dTop).as("description line starts below the title (tBottom=%.1f, dTop=%.1f)",
                tBottom, dTop).isGreaterThanOrEqualTo(tBottom - 1.0);
    }

    // ==================================================================
    //  helpers
    // ==================================================================

    private org.openqa.selenium.support.ui.FluentWait<org.openqa.selenium.WebDriver> fluentWait(long seconds) {
        return new WebDriverWait(driver, Duration.ofSeconds(seconds)).pollingEvery(Duration.ofMillis(100));
    }

    /** Presence condition for the fluent wait (keeps call sites short). */
    private org.openqa.selenium.support.ui.ExpectedCondition<WebElement> present(String css) {
        return ExpectedConditions.presenceOfElementLocated(By.cssSelector(css));
    }

    /** All direct children of the bar share one line (top edges within 4px). */
    private void assertSameRow(WebElement bar, String message) {
        Object row = ((JavascriptExecutor) driver).executeScript(
                "var kids=Array.prototype.slice.call(arguments[0].children);" +
                "if(!kids.length) return null;" +
                "var tops=kids.map(function(k){return k.getBoundingClientRect().top;});" +
                "return {min:Math.min.apply(null,tops), max:Math.max.apply(null,tops)," +
                "n:kids.length, texts:kids.map(function(k){return (k.textContent||'').trim().slice(0,24);})};", bar);
        assertThat(row).as("header bar has items to measure").isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) row;
        double min = ((Number) m.get("min")).doubleValue();
        double max = ((Number) m.get("max")).doubleValue();
        int n = ((Number) m.get("n")).intValue();
        System.out.println("[MOBILE-ROW] n=" + n + " tops=" + m.get("texts") + " spread=" + (max - min));
        // B-base views (e.g. /members) have no back link: bar = [title, action].
        assertThat(n).as("header renders title + at least one control").isGreaterThanOrEqualTo(2);
        assertThat(max - min)
                .as(message + " (spread=%.1f px; item texts=%s)", max - min, m.get("texts"))
                .isLessThanOrEqualTo(4.0);
    }

    private void openOverflowMenu(WebElement bar) {
        fluentWait(10).until(ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector("[data-detail-action='toggle-more']")));
        WebElement dots = bar.findElement(By.cssSelector("[data-detail-action='toggle-more']"));
        dots.click();
        fluentWait(10).until(ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector(".overflow-menu.open")));
    }

    private void assertMenuInViewport(WebElement menu) {
        Object r = ((JavascriptExecutor) driver).executeScript(
                "var b=arguments[0].getBoundingClientRect();" +
                "return {left:b.left, right:b.right, top:b.top, bottom:b.bottom," +
                "vw:window.innerWidth, vh:window.innerHeight};", menu);
        @SuppressWarnings("unchecked")
        Map<String, Object> box = (Map<String, Object>) r;
        double left = ((Number) box.get("left")).doubleValue();
        double right = ((Number) box.get("right")).doubleValue();
        double top = ((Number) box.get("top")).doubleValue();
        double bottom = ((Number) box.get("bottom")).doubleValue();
        double vw = ((Number) box.get("vw")).doubleValue();
        double vh = ((Number) box.get("vh")).doubleValue();
        System.out.println("[MOBILE-MENU] " + box);
        assertThat(left).as("menu not cut off the left edge (left=%.1f)", left).isGreaterThanOrEqualTo(-0.5);
        assertThat(right).as("menu not cut off the right edge (right=%.1f, vw=%.1f)", right, vw)
                .isLessThanOrEqualTo(vw + 0.5);
        assertThat(top).as("menu below the top of the viewport").isGreaterThanOrEqualTo(-0.5);
        assertThat(bottom).as("menu not cut off the bottom (bottom=%.1f, vh=%.1f)", bottom, vh)
                .isLessThanOrEqualTo(vh + 0.5);
    }

    private Long createEvent() {
        var cmd = new pl.michalbzowski.windband.application.command.event.CreateEventCommand();
        cmd.setName("MobileWrapTest " + System.nanoTime());
        cmd.setDate(LocalDate.now().plusDays(5));
        cmd.setStartTime(LocalTime.of(18, 0));
        cmd.setEventType("CONCERT");
        cmd.setPaymentType("FREE");
        cmd.setPaymentAmount(java.math.BigDecimal.ZERO);
        return eventCommandService.createEvent(cmd, 1L).getId();
    }

    private Long createRehearsal() {
        var cmd = new pl.michalbzowski.windband.application.command.rehearsal.ScheduleRehearsalCommand();
        cmd.setDate(LocalDate.now().plusDays(30));
        cmd.setStartTime(LocalTime.of(18, 0));
        cmd.setLocation("Sala");
        return rehearsalCommandService.scheduleRehearsal(cmd, 1L).getId();
    }
}
