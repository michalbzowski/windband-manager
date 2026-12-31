package pl.michalbzowski.windband.adapter.in.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kontrakt CSRF dla surowych {@code fetch()} mutujących naprawionych w audycie
 * 2026-12-31: {@code doLogout()} (layout.html), zapis atrybutów członka
 * (members/form.html) i trzy DELETE (events/detail.html: usuwanie utworu z
 * programu wydarzenia, usuwanie wydarzenia, usuwanie spotkania).
 *
 * <p><b>Root cause jednej przyczyny.</b> CSRF został włączony globalnie
 * 2026-10-27 (ff82d82c, PR #302, pentest P1/A01) — te surowe fetche
 * powstały wcześniejs (czerwiec–sierpień 2026) i nikt nie domknął ich o
 * nagłówek {@code X-XSRF-TOKEN}. Od tamtego dnia CsrfFilter odrzucał je
 * z 403 na produkcji (potwierdzone probą 2026-12-31: POST /api/auth/logout
 * bez sesji → 403). Kody oparte o {@code fetchWithToast} / per-page
 * {@code csrfTokenHeaders()} dostały token automatycznie; surowe fetch() nie.
 *
 * <p><b>Dlaczego test statyczny, a nie Selenium.</b> {@code UiTestBase}
 * dokleja {@code X-XSRF-TOKEN} interceptorem w profilu testowym, więc
 * UI-testy nigdy nie zobaczą brakującego nagłówka (ten sam wniosek co w
 * {@link AiAnalysisCsrfContractTest}). Ten test pilnuje, by każdy z pięciu
 * miejsc wołał globalny helper {@code csrfHeaders()} z windband-utils.js
 * (dokleja token z ciasteczka XSRF-TOKEN).
 */
class RawFetchCsrfContractTest {

    private static String resource(String path) {
        try (InputStream in = RawFetchCsrfContractTest.class.getResourceAsStream(path)) {
            assertThat(in).as("zasób %s musi być w classpath (resource packaging!)", path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Okno tekstu zaczynające się na pierwszym wystąpieniu markera. */
    private static String window(String source, String marker, int length) {
        int idx = source.indexOf(marker);
        assertThat(idx).as("marker %s nie znaleziony w źródle", marker).isNotNegative();
        return source.substring(idx, Math.min(idx + length, source.length()));
    }

    @Test
    @DisplayName("globalny helper csrfHeaders() czyta cookie XSRF-TOKEN i jest eksportowany")
    void helperSendsXsrfHeader() {
        String src = resource("/static/js/windband-utils.js");
        String block = window(src, "function csrfHeaders(extra)", 400);
        assertThat(block)
                .as("helper musi czytać cookie XSRF-TOKEN i ustawiać nagłówek X-XSRF-TOKEN")
                .contains("getCookie('XSRF-TOKEN')")
                .contains("X-XSRF-TOKEN");
        assertThat(src)
                .as("helper musi być eksportowany globalnie (używają go szablony)")
                .contains("global.csrfHeaders = csrfHeaders;");
    }

    @Test
    @DisplayName("doLogout() wysyła token CSRF — bez niego sesja przeżywa 'wylogowanie'")
    void logoutFetchSendsCsrf() {
        String block = window(resource("/templates/fragments/layout.html"), "'/api/auth/logout'", 400);
        assertThat(block)
                .as("POST /api/auth/logout musi używać csrfHeaders() — bez X-XSRF-TOKEN CsrfFilter")
                .contains("csrfHeaders()");
    }

    @Test
    @DisplayName("zapis atrybutów członka (members/form.html) wysyła token CSRF")
    void memberAttributeFetchSendsCsrf() {
        String block = window(resource("/templates/members/form.html"), "/attribute-defs/", 500);
        assertThat(block)
                .as("POST atrybutów członka musi używać csrfHeaders() — ciche 403 (Promise.all bez .catch)")
                .contains("csrfHeaders(");
    }

    @Test
    @DisplayName("trzy DELETE w events/detail.html wysyłają token CSRF")
    void eventDetailDeletesSendCsrf() {
        String src = resource("/templates/events/detail.html");
        assertThat(window(src, "'/events/' + eventId + '/compositions/' + pendingCid", 300))
                .as("usuwanie utworu z programu wydarzenia musi używać csrfHeaders()")
                .contains("csrfHeaders()");
        assertThat(window(src, "`/api/events/${eventId}`", 300))
                .as("usuwanie wydarzenia musi używać csrfHeaders()")
                .contains("csrfHeaders(");
        assertThat(window(src, "`/api/rehearsals/${rehearsalId}`", 300))
                .as("usuwanie spotkania musi używać csrfHeaders()")
                .contains("csrfHeaders(");
    }
}
