package pl.michalbzowski.windband.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Issue #351 — przycisk „Zaloguj (DB)" na /login trafiał na POST do ścieżki, która nie
 * istniała → 500 wraz z surowym JSON błędu. Realna, działająca ścieżka to formLogin z
 * {@code loginProcessingUrl = /api/auth/login} (SecurityConfig, lustro w TestSecurityConfig).
 * Ten test zamraża kontrakt:
 *
 * <ol>
 *   <li>wyrenderowany formularz celuje dokładnie do tego endpointu i dostaje pole CSRF;</li>
 *   <li>sam endpoint akceptuje POST (błędne poświadczenia → przekierowanie z error, nie 500/405);</li>
 *   <li>POST na /login jest odrzucany jawnie (4xx) — nie prowadzi do wewnętrznego błędu.</li>
 * </ol>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class LoginFormContractTest {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /** Odpowiedź + surowe Set-Cookie (HttpClient ma listę na nagłówek Set-Cookie). */
    private record Resp(int status, String body, List<String> setCookies, String location) {
    }

    @Test
    void loginFormTargetsWorkingProcessingUrlWithCsrfField() {
        Resp page = get("/login");
        assertThat(page.status()).as("GET /login").isEqualTo(200);
        assertThat(page.body())
                .as("formularz musi celować do /api/auth/login (loginProcessingUrl), a nie POST /login")
                .contains("action=\"/api/auth/login\"");
        assertThat(page.body())
                .as("Thymeleaf auto-wstrzykuje ukryte pole _csrf dla formularza z th:action")
                .contains("name=\"_csrf\"");
    }

    @Test
    void processingUrlAcceptsPostAndRedirectsOnBadCredentials() {
        Resp p = get("/login");
        String token = xsrfToken(p.setCookies());
        assertThat(token).as("ciasteczko XSRF-TOKEN po GET /login").isNotEmpty();

        Resp bad = formPost("/api/auth/login", p.setCookies(), token, "username=nieistniejacy&password=blerne");
        assertThat(bad.status())
                .as("POST /api/auth/login z błędnymi poświadczeniami: przekierowanie (a nie 500/405/401). "
                        + "wysłane cookies=%s token=%s body=%s", p.setCookies(), abbrev(token), abbrev(bad.body()))
                .isIn(302, 303);
        assertThat(bad.location())
                .as("kierunek po błędnym logowaniu to /login (parametr ?error)")
                .contains("/login");
    }

    @Test
    void postToLoginPathIsRejectedExplicitly() {
        // Issue #351: przycisk „Zaloguj (DB)" z historycznym action=/login kończył się 500 +
        // surowym JSON GlobalExceptionHandler. Metoda POST dla ścieżki /login musi być
        // odrzucana jawnie jako 405 (a nie maskowana jako błąd wewnętrzny).
        Resp p = get("/login");
        String token = xsrfToken(p.setCookies());
        Resp r = formPost("/login", p.setCookies(), token, "username=x&password=y");
        assertThat(r.status())
                .as("POST /login: jawne 405 Method Not Allowed (nie 500 z surowym JSON). body=" + abbrev(r.body()))
                .isEqualTo(405);
    }

    @Test
    void unknownPathForAuthenticatedUserReturnsClean404() {
        // Anonimowe żądanie nieznanej ścieżki ląduje na przekierowaniu do logowania
        // (warstwa bezpieczeństwa — prawidłowe). Regresja z #351 dotyczy użytkownika
        // zalogowanego: NoHandlerFoundException wpadał do catch-all Exception →
        // 500 + surowy JSON. Po naprawie: czytelny 404.
        Resp p = get("/login");
        String token = xsrfToken(p.setCookies());
        Resp login = formPost("/api/auth/login", p.setCookies(), token, "username=admin&password=admin");
        assertThat(login.status()).as("logowanie admin/admin (kontekst testowy) body=" + abbrev(login.body())).isIn(302, 303);

        List<String> session = mergeCookies(p.setCookies(), login.setCookies());
        Resp p2 = getWith("/login", session);
        session = mergeCookies(session, p2.setCookies());
        Resp r = getWith("/ten-rozdzial-na-pewno-nie-istnieje", session);
        assertThat(r.status()).as("nieznana ścieżka (użytkownik zalogowany): 404, nie 500. body=" + abbrev(r.body()))
                .isEqualTo(404);
    }

    // ------------------------------------------------------------------
    // Pomocniki HTTP — ciasteczka jak w przeglądarce (bez Selenium)
    // ------------------------------------------------------------------

    private Resp get(String path) {
        return exchange(path, List.of(), "", null, "GET");
    }

    private Resp getWith(String path, List<String> cookies) {
        return exchange(path, cookies, "", null, "GET");
    }

    /** Scalanie list Set-Cookie: ciasteczko o tej samej nazwie z `b` nadpisuje z `a`. */
    private static List<String> mergeCookies(List<String> a, List<String> b) {
        List<String> merged = new ArrayList<>(a);
        for (String c : b) {
            int eq = c.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = c.substring(0, eq).trim();
            merged.removeIf(x -> x.startsWith(name + "="));
            merged.add(c);
        }
        return merged;
    }

    private Resp formPost(String path, List<String> priorCookies, String token, String body) {
        return exchange(path, priorCookies, token, body, "POST");
    }

    private Resp exchange(String path, List<String> cookies, String xsrf, String formBody, String method) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(30));
            if (!cookies.isEmpty()) {
                Map<String, String> latest = new LinkedHashMap<>();
                cookies.forEach(c -> putCookie(latest, c));
                b.header("Cookie", cookieHeaderOf(latest));
            }
            if (xsrf != null && !xsrf.isEmpty()) {
                b.header("x-xsrf-token", xsrf);
            }
            if ("GET".equals(method)) {
                b.GET();
            } else {
                b.header("Content-Type", "application/x-www-form-urlencoded");
                String body = formBody == null ? "" : formBody;
                // Formularze Thymeleaf dodają ukryte pole _csrf — wysyłamy identyczny token
                // także jako parametr (jakość kandydata zgodna z zachowaniem przeglądarki).
                if (xsrf != null && !xsrf.isEmpty()) {
                    body = (body.isEmpty() ? "" : body + "&") + "_csrf=" + xsrf;
                }
                b.POST(HttpRequest.BodyPublishers.ofString(body));
            }
            HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
            List<String> setCookies = r.headers().map().entrySet().stream()
                    .filter(e -> e.getKey().equalsIgnoreCase("Set-Cookie"))
                    .findFirst()
                    .map(e -> List.copyOf(e.getValue()))
                    .orElse(List.of());
            return new Resp(r.statusCode(), r.body() == null ? "" : r.body(), setCookies,
                    r.headers().firstValue("Location").orElse(""));
        } catch (Exception e) {
            throw new IllegalStateException(method + " " + path + " nieudane", e);
        }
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

    private static String xsrfToken(List<String> setCookies) {
        Map<String, String> latest = new LinkedHashMap<>();
        setCookies.forEach(c -> putCookie(latest, c));
        return latest.getOrDefault("XSRF-TOKEN", "");
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String abbrev(String s) {
        if (s == null) {
            return "";
        }
        String flat = s.replaceAll("\\s+", " ");
        return flat.length() <= 160 ? flat : flat.substring(0, 157) + "...";
    }
}
