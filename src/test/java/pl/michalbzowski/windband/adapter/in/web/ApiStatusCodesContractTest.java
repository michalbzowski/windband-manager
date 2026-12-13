package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Issue #352 — kontrakty kodów statusu API (QA produkcyjna 11.12.2026):
 * <ul>
 *   <li>odmowa dostępu do obcego zespołu → 403 (wcześniej: IllegalStateException w controlerach
 *       stron → mapowanie ISE → 409);</li>
 *   <li>walidacja brakującego imienia → 400 (wcześniej: NPE z konstruktora domeny {@code Member}
 *       → catch-all Exception → 500 + surowy JSON "firstName required").</li>
 * </ul>
 * Punkty "nieznana ścieżka → 404" i "metoda nieobsługiwana → 405" są zamrożone w
 * LoginFormContractTest (#351) — ta sama rodzina wad w GlobalExceptionHandler.
 *
 * <p>Stil: prosty klient HTTP bez Selenium; ciasteczka niosę jak przeglądarka (pary nazwa=wartość),
 * token CSRF idzie w nagłówku {@code x-xsrf-token} i parametrze {@code _csrf} — wymaga tego
 * CsrfFilter (CsrfTokenRequestAttributeHandler czyta parametry/nagłówek, nie ciasteczka).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ApiStatusCodesContractTest {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** Stan "przeglądarki": najnowsze ciasteczka z ostatnich odpowiedzi serwera. */
    private final List<String> cookies = new ArrayList<>();

    record Resp(int status, String body, String location) {}

    private Resp call(String method, String path, String contentType, String body) throws Exception {
        Map<String, String> latest = new LinkedHashMap<>();
        cookies.forEach(c -> putCookie(latest, c));
        String xsrf = latest.getOrDefault("XSRF-TOKEN", "");
        if ("POST".equals(method) && !xsrf.isEmpty()) {
            // CsrfTokenRequestAttributeHandler (PLAIN, celowy) czyta token z parametru _csrf;
            // naglowek x-xsrf-token idzie dodatkowo dla klienta JS; przy wezwaniach JSON
            // parametr musi byc widoczny dla getParameter() - stąd dodatek w query stringu.
            String sep = path.contains("?") ? "&" : "?";
            path = path + sep + "_csrf=" + urlenc(xsrf);
        }
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30));
        if (!latest.isEmpty()) {
            b.header("Cookie", cookieHeaderOf(latest));
        }
        if ("POST".equals(method)) {
            if (!xsrf.isEmpty()) {
                b.header("x-xsrf-token", xsrf);
            }
            if ("application/x-www-form-urlencoded".equals(contentType) && !xsrf.isEmpty()) {
                // Parametr _csrf obok nagłówka: tak to czyta CsrfTokenRequestAttributeHandler.
                body = (body == null ? "" : body) + "&_csrf=" + urlenc(xsrf);
            }
            b.header("Content-Type", contentType == null ? "application/x-www-form-urlencoded" : contentType);
            b.POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        } else {
            b.GET();
        }
        HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
        refreshCookies(r);
        return new Resp(r.statusCode(), r.body() == null ? "" : r.body(),
                r.headers().firstValue("Location").orElse(""));
    }

    private void refreshCookies(HttpResponse<String> r) {
        List<String> set = r.headers().map().entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase("Set-Cookie"))
                .findFirst()
                .map(e -> List.copyOf(e.getValue()))
                .orElse(List.of());
        for (String c : set) {
            int eq = c.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = c.substring(0, eq);
            cookies.removeIf(x -> x.startsWith(name + "="));
            cookies.add(c);
        }
    }

    /** Logowanie testowe: TestSecurityConfig wymienia principal na mock przynależny do bandu 1. */
    private void login() throws Exception {
        Resp page = call("GET", "/login", null, null);
        assertEquals(200, page.status(), "GET /login ma zwracać formularz");
        Resp r = call("POST", "/api/auth/login",
                "application/x-www-form-urlencoded", "username=admin&password=admin");
        assertEquals(302, r.status(), "logowanie ma przekierowywać; body=" + abbrev(r.body()));
        assertFalse(r.location().endsWith("/login?error"),
                "poświadczenia testowe nie przeszły (Location: " + r.location() + ")");
        // Replaced CSRF Token po udanej autoryzacji: nowy XSRF-TOKEN dociera ciasteczkiem
        // na PIERWSZEJ odpowiedzi po logowaniu (przeglądarka po prostu idzie za 302).
        // Bez tego kroku kolejne POST-y padają na CsrfFilter → MissingCsrfTokenException
        // (dziedziczy po AccessDeniedException) → ten sam 403.
        call("GET", "/", null, null);
    }

    private static void putCookie(Map<String, String> map, String cookie) {
        int eq = cookie.indexOf('=');
        if (eq <= 0) {
            return;
        }
        String name = cookie.substring(0, eq);
        String value = cookie.substring(eq + 1);
        int end = value.indexOf(';');
        if (end >= 0) {
            value = value.substring(0, end);
        }
        map.put(name, value);
    }

    private static String cookieHeaderOf(Map<String, String> latest) {
        StringBuilder sb = new StringBuilder();
        latest.forEach((k, v) -> {
            if (sb.length() > 0) {
                sb.append("; ");
            }
            sb.append(k).append('=').append(v);
        });
        return sb.toString();
    }

    private static String urlenc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String abbrev(String s) {
        String flat = s == null ? "" : s.replaceAll("\\s+", " ");
        return flat.length() <= 400 ? flat : flat.substring(0, 397) + "...";
    }

    // ------------------------------------------------------------------
    // Testy — #352 (punkty 1 i 3)
    // ------------------------------------------------------------------

    /** #352 pkt 1: dostęp do obcego zespołu → 403 (wcześniej ISE → 409). */
    @Test
    void crossTeamBandAccessIsForbidden403notConflict409() throws Exception {
        login();
        // Mock należy do bandu 1 (data.sql); band 8 jest mu obcy. requireBandAccess() rzuca
        // wyjątek PRZED odczytem z bazy — wynik zależy wyłącznie od semantyki mapowania błędu.
        Resp r = call("GET", "/bands/8/compositions", null, null);
        assertEquals(403, r.status(),
                "odmowa dostępu do obcego zespołu ma być 403; status=" + r.status() + " body=" + abbrev(r.body()));
    }

    /** #352 pkt 3: walidacja brakującego imienia → 400 (wcześniej NPE → 500 + surowy JSON). */
    @Test
    void createMemberWithoutNameIsBadRequest400notServerError500() throws Exception {
        login();
        // QA: POST /api/members {} → 500 "firstName required" (requireNonNull w konstruktorze Member).
        Resp r = call("POST", "/api/members", "application/json", "{}");
        assertEquals(400, r.status(),
                "walidacja brakującego imienia ma być 400; status=" + r.status() + " body=" + abbrev(r.body()));
    }
}
