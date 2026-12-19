package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #353 — surowe błędy Java w komunikatach UI: pełna łańcuchowa weryfikacja HTTP
 * (ekwiwalent curla z QA) dla deserializacji ciała JSON i path-parametrów.
 *
 * <p>Wcześniejsze zachowanie (QA prod 11.12.2026, app.bandmanager.pl):
 * {@code POST /api/members} z datą "61101-02-20" wpadało do catch-all
 * {@code GlobalExceptionHandler.handleGeneral} → 500 z ciałem
 * {@code "error":"JSON parse error: Cannot deserialize value of type `java.time.LocalDate` ..."}
 * — nazwy klas i indeksy Jacksona trafiały dosłownie do toastu/inline boxa formularza.
 *
 * <p>Kontrakt po fixie: błędne WEJŚCIA = 400 z jednolitą wiadomością PL; ciała odpowiedzi
 * NIGDY nie niosą nazw klas / ścieżek Java (stack pozostaje wyłącznie w logach serwera).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class RawErrorLeakContractTest {

    @LocalServerPort
    private int port;

    private final java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
            .build();

    /** Stan "przeglądarki": najnowsze ciasteczka z ostatnich odpowiedzi serwera. */
    private final List<String> cookies = new ArrayList<>();

    record Resp(int status, String body) {}

    // ── KA2: symptom 1:1 z issue — JSON z niepoprawną datą (rok 5-cyfrowy) ─────────

    @Test
    void invalidDateInJsonBody_isPolish400_withoutJavaClassNames() throws Exception {
        login();

        String body = """
                {"firstName":"Test","lastName":"SurowaData",
                 "dateOfBirth":"61101-02-20"}""";
        Resp out = call("POST", "/api/members", "application/json", body);

        assertThat(out.status())
                .as("#353: błędna data w ciele JSON = błąd klienta (400), nie 500")
                .isEqualTo(400);
        System.out.println("[#353] invalidDateInJsonBody -> " + out.body());

        // Jednolita warstwa tłumaczenia: PL komunikat BEZ wewnętrzności Java.
        assertThat(out.body())
                .as("błąd musi być czytelną wiadomością po polsku")
                .containsIgnoringCase("format danych");
        assertThat(out.body()).doesNotContain("LocalDate");
        assertThat(out.body()).doesNotContain("java.time");
        assertThat(out.body()).doesNotContain("DateTimeParseException");
        assertThat(out.body()).doesNotContain("JSON parse error");
        assertThat(out.body()).doesNotContain("index 0");
    }

    // ── KA4: ten sam antywzór po stronie path-parametrów (PUT /api/members/{id}) ──

    @Test
    void invalidPathParameter_isPolish400_withoutConversionText() throws Exception {
        login();

        Resp out = call("PUT", "/api/members/abc", "application/json",
                "{\"firstName\":\"A\",\"lastName\":\"B\"}");

        assertThat(out.status())
                .as("#353: zły path-parameter = błąd klienta (400), nie 500")
                .isEqualTo(400);
        System.out.println("[#353] invalidPathParameter -> " + out.body());

        assertThat(out.body()).doesNotContain("java.lang.String");
        assertThat(out.body()).doesNotContain("Failed to convert");
        assertThat(out.body()).doesNotContain("IllegalArgumentException");
    }

    // ── infra: klient sesji ciasteczkowego + CSRF (wzorzec #352, rozszerzony o PUT) ──

    private Resp call(String method, String path, String contentType, String body) throws Exception {
        Map<String, String> latest = new LinkedHashMap<>();
        cookies.forEach(c -> putCookie(latest, c));
        String xsrf = latest.getOrDefault("XSRF-TOKEN", "");
        boolean mutating = "POST".equals(method) || "PUT".equals(method);
        if (mutating && !xsrf.isEmpty()) {
            // CsrfTokenRequestAttributeHandler (PLAIN, celowy) czyta token z parametru _csrf;
            // nagłówek x-xsrf-token idzie dodatkowo dla klienta JS.
            String sep = path.contains("?") ? "&" : "?";
            path = path + sep + "_csrf=" + urlenc(xsrf);
        }
        java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(30));
        if (!latest.isEmpty()) {
            b.header("Cookie", cookieHeaderOf(latest));
        }
        if (mutating && !xsrf.isEmpty()) {
            b.header("x-xsrf-token", xsrf);
        }
        String payloadBody = body == null ? "" : body;
        if ("POST".equals(method) && "application/x-www-form-urlencoded".equals(contentType) && !xsrf.isEmpty()) {
            payloadBody = payloadBody + "&_csrf=" + urlenc(xsrf);
        }
        if (mutating) {
            b.header("Content-Type", contentType == null ? "application/x-www-form-urlencoded" : contentType);
            if ("POST".equals(method)) {
                b.POST(java.net.http.HttpRequest.BodyPublishers.ofString(payloadBody));
            } else {
                b.method("PUT", java.net.http.HttpRequest.BodyPublishers.ofString(payloadBody));
            }
        } else {
            b.GET();
        }
        var r = client.send(b.build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        refreshCookies(r);
        return new Resp(r.statusCode(), r.body() == null ? "" : r.body());
    }

    private void refreshCookies(java.net.http.HttpResponse<String> r) {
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

    /** Logowanie testowe: admin/admin (profil testowy), potem wymiana tokena CSRF po autoryzacji. */
    private void login() throws Exception {
        call("GET", "/login", null, null);
        Resp r = call("POST", "/api/auth/login", "application/x-www-form-urlencoded",
                "username=admin&password=admin");
        assertThat(r.status()).as("logowanie testowe (admin/admin)")
                .describedAs("body=" + r.body())
                .isEqualTo(302);
        // Replaced CSRF Token: nowy XSRF-TOKEN dociera ciasteczkiem na PIERWSZEJ
        // odpowiedzi po logowaniu — bez tego kolejne POST-y padają na CsrfFilter → 403.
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
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
