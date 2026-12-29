package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.support.ui.WebDriverWait;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issues #367 (spójny system ikon w menu) i #358 (dwa moduły inwentaryzacji
 * muszą być jednoznacznie rozróżnialne).
 *
 * <p>Root cause: menu mobilne/nawigacja mieszaly emoji-glify (🏠📅🎼👥📦🔑➕⚙️)
 * z systemem ikon SVG z {@code fragments/icons.html} używanym na ekranach;
 * dodatkowo oba moduły inwentaryzacji (wewnętrzna „Zasoby” i zewnętrzna
 * „Inwentaryzacja”) miały ten sam glif 📦.</p>
 *
 * <p>AC1 — każdy wiersz menu ma ikonę z biblioteki (span .ni-* renderowany
 * tłem SVG z app.css; zero emoji-glyfów).<br>
 * AC2 — górny pasek nawigacji również używa tych ikon, nie emoji.<br>
 * AC3 — „Inwentaryzacja” (zewnętrzna) i „Zasoby” (wewnętrzne) mają RÓŻNE
 * ikony (box vs award), więc module są jednoznacznie rozróżnialne.</p>
 */
class MenuIconConsistencyUiTest extends UiTestBase {


    @Test
    @DisplayName("#367/#358 — menu: ikony SVG z biblioteki, zero emoji; moduły inwentaryzacji różnią się ikoną")
    void menuUsesLibrarySvgIcons_and_inventoryModulesDiffer() {
        loginAndNavigateTo("/members");

        // Otwórz modal menu (ten sam kod, którego używa hamburger).
        ((JavascriptExecutor) driver).executeScript("openAppModal('menu-modal')");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(15));
        wait.until(d -> Boolean.TRUE.equals(
                ((JavascriptExecutor) d).executeScript(
                        "return document.getElementById('menu-modal').open")));

        // AC1 — każdy link w menu niesie ikonę (span .ni z klasy .ni-*, renderowaną
        // tłem SVG z app.css). (Wyloguj to przycisk w formularzu, nie link.)
        var links = driver.findElements(By.cssSelector("#menu-modal ul a[data-close]"));
        assertThat(links).as("wiersze menu z linkami").isNotEmpty();
        for (var link : links) {
            var icons = link.findElements(By.cssSelector("span.ni"));
            assertThat(icons)
                    .as("ikona dla wiersza: %s", link.getText())
                    .isNotEmpty();
            String cls = (String) icons.get(0).getAttribute("class");
            assertThat(cls).as("klasa ikony dla: %s", link.getText()).matches(".*ni-[a-z-]+.*");
        }

        // AC1 — brak emoji-glyfów w tekście menu (zamiast nich są teraz SVG).
        String emojiInMenu = firstEmojiLikeChar("(function () { return document.getElementById('menu-modal').textContent; })()");
        assertThat(emojiInMenu)
                .as("emoji-glyphy w menu (zabronione przez politykę ikon, issue #367)")
                .isNull();

        // Przycisk wylogowania też bez emoji.
        String logoutText = driver.findElement(By.cssSelector(".app-modal-logout")).getText();
        assertThat(logoutText).as("przycisk wyloguj").contains("Wyloguj");
        assertThat(firstEmojiLikeChar(jsLiteral(logoutText)))
                .as("emoji w przycisku wyloguj (issue #367)").isNull();

        // AC2 — realny pasek nawigacji (dashboard-header) i legacy top-nav: zero emoji.
        String emojiHeader = firstEmojiLikeChar(
                "(function () { var h = document.getElementById('dashboardHeader');" +
                        "return h ? h.textContent : ''; })()");
        assertThat(emojiHeader)
                .as("emoji w pasku nawigacji dashboard-header (issue #367)")
                .isNull();
        var legacyIcons = driver.findElements(By.cssSelector(".nav-primary a span.nav-icon"));
        for (var icon : legacyIcons) {
            String emojiNav = firstEmojiLikeChar(jsLiteral(icon.getText()));
            assertThat(emojiNav).as("emoji w legacy top-nav (issue #367): %s", icon.getText()).isNull();
        }

        // AC3 — moduły inwentaryzacji mają różne ikony (issue #358).
        String externalIcon = driver.findElement(
                By.cssSelector("#nav-inventory-external span.ni")).getAttribute("class");
        String internalClass = (String) ((JavascriptExecutor) driver).executeScript(
                "var a = Array.from(document.querySelectorAll('#menu-modal ul a'))" +
                        ".find(x => x.textContent.indexOf('Zasoby') !== -1);" +
                        "return a ? a.querySelector('span.ni').className : null;");
        assertThat(internalClass)
                .as("wiersz „Zasoby” musi mieć ikonę")
                .isNotNull();
        assertThat(externalIcon)
                .as("ikony modułów inwentaryzacji muszą się różnić (issue #358)")
                .isNotEqualTo(internalClass);
    }

    /** JS returns the first emoji character (surrogate pair / variation selector), or null. */
    private String firstEmojiLikeChar(String jsReturningTextOrLiteral) {
        String script = "(function () {" +
                "var t = " + jsReturningTextOrLiteral + ";" +
                "for (var i = 0; i < t.length; i++) {" +
                "  var c = t.charCodeAt(i);" +
                // Tylko Prawdziwe emoji (surrogate pairs z bloków U+1F000+) i sekwencje FE00–FE0F —
                // strzalki/znaki typograficzne (→ ✓ ☰) SNA dozwolone, bo to znakosc, nie emoji.
                "  if (((c & 0xFC00) === 0xD800) || (c >= 0xFE00 && c <= 0xFE0F)) return t[i];" +
                "}" +
                "return null;" +
                "})()";
        Object out = ((JavascriptExecutor) driver).executeScript(script);
        return out == null ? null : out.toString();
    }

    /** Zwraca tekst jako literal stringa JS (bezpieczne osadzenie). */
    private String jsLiteral(String text) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\' || c == '\n' || c == '\r') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.append('"').toString();
    }
}
