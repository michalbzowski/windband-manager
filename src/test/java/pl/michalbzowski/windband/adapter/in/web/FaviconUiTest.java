package pl.michalbzowski.windband.adapter.in.web;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import pl.michalbzowski.windband.UiTestBase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Favicon aplikacji — znak brandu: para spiętych nutek ♫ na zaokrąglonym kafelku
 * w kolorze primary Pico (#0172ad), spójna z ikoną „music" z fragments/icons.
 * <ul>
 *   <li>AC1 — każda pełna strona deklaruje {@code <link rel="icon">} (SVG + PNG 16/32),
 *       apple-touch-icon i theme-color; żądanie favicon nie blokuje renderu layoutu.</li>
 *   <li>AC2 — aktyw assetów przechodzi przez {@code permitAll} (/img/**, /favicon.ico):
 *       anonim (czysty MockMvc bez sesji) dostaje 200 z Content-Type image/*.</li>
 *   <li>AC3 — w realnym Chromium favicon ładuje się synchronicznie (status + content-type),
 *       tak jak robi to karta przeglądarki.</li>
 * </ul>
 */
@AutoConfigureMockMvc // daje bean MockMvc do testu AC2 (UiTestBase go nie deklaruje)
class FaviconUiTest extends UiTestBase {

    @Autowired private MockMvc mvc;

    @Test
    void layoutDeclaresFaviconLinks() {
        loginAndNavigateTo("/");

        var svgIcon = driver.findElement(By.cssSelector("link[rel='icon'][type='image/svg+xml']"));
        assertThat(svgIcon.getAttribute("href")).as("svg favicon w <head> layoutu")
                .endsWith("/img/favicon.svg");
        assertThat(driver.findElements(By.cssSelector("link[rel='icon'][type='image/png']")).size())
                .as("PNG fallback (16 i 32 px)").isEqualTo(2);
        assertThat(driver.findElements(By.cssSelector("link[rel='apple-touch-icon']")).size())
                .as("ikona startowa iOS").isEqualTo(1);
        assertThat(driver.findElement(By.cssSelector("meta[name='theme-color']")).getAttribute("content"))
                .as("theme-color spójne z primary Pico").isEqualTo("#0172ad");
    }

    @Test
    void faviconAssetsAreServedAnonymously() throws Exception {
        // MockMvc bez sesji = anonimowy klient: pliki statyczne muszą być permitAll.
        mvc.perform(get("/favicon.ico"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("image/")));

        mvc.perform(get("/img/favicon.svg"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("image/svg+xml")));
    }

    @Test
    void faviconLoadsInRealBrowser() {
        loginAndNavigateTo("/");

        Object raw = ((JavascriptExecutor) driver).executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('GET', arguments[0], false);" +
                "xhr.send(null);" +
                "return [xhr.status, xhr.getResponseHeader('Content-Type') || ''];",
                "/favicon.ico");
        List<?> result = (List<?>) raw; // executeScript zwraca JS array jako ArrayList

        assertThat(((Number) result.get(0)).intValue()).as("status HTTP /favicon.ico").isEqualTo(200);
        String contentType = result.get(1) == null ? "" : String.valueOf(result.get(1));
        assertThat(contentType)
                .as("Content-Type przy synchronicznym żądaniu karty przeglądarki")
                .startsWith("image/");
    }
}
