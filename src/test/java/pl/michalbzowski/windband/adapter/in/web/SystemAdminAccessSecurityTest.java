package pl.michalbzowski.windband.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

/**
 * Issue #350 — wyciek listy administratorów systemu.
 *
 * <p>Strona /admin/system-admins oraz API /api/admin/system-admins (w tym grant/revoke
 * roli SYSTEM_ADMIN) są widoczne wyłącznie dla użytkowników z rolą SYSTEM_ADMIN.
 * Rola ADMIN nadana przy tworzeniu zespołu NIE daje tu dostępu — w produkcji do naprawy
 * każdy właściciel bandu widział tabelę adminów systemu i mógł nadać sobie rolę.
 *
 * <p>Test idzie surowym HTTP przez łańcuch TestSecurityConfig, który musi lustrować
 * reguły SecurityConfig (profil produkcyjny nie ładuje się w testach).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SystemAdminAccessSecurityTest {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    /** Stan sesji po form-loginie: nagłówek Cookie i surowy token CSRF do kolejnych POST-ów. */
    private record Login(String cookieHeader, String xsrfToken) {
    }

    // ------------------------------------------------------------------
    // Scenariusze (kryteria akceptacji: openspec/changes/2026-12-350-system-admin-access):
    //  A: SYSTEM_ADMIN → strona 200 + API 200 + grant/revoke zmieniają stan.
    //  B: ADMIN (właściciel bandu) → strona niedostępna, API 403, grant 403.
    //  C: MEMBER → to samo co B.
    // ------------------------------------------------------------------

    @Test
    void systemAdminCanOpenPageAndApi() throws Exception {
        Login login = login("admin", "admin");

        HttpResponse<String> page = get(login, "/admin/system-admins");
        assertThat(page.statusCode())
                .as("strona /admin/system-admins dla SYSTEM_ADMIN (body=%s)", abbrev(page.body()))
                .isEqualTo(200);
        assertThat(page.body()).contains("Administratorzy systemu");

        HttpResponse<String> api = get(login, "/api/admin/system-admins");
        String body = api.body() == null ? "" : api.body().trim();
        assertThat(api.statusCode())
                .as("API /api/admin/system-admins dla SYSTEM_ADMIN (body=%s)", abbrev(body))
                .isEqualTo(200);
        assertThat(body.startsWith("[") && body.endsWith("]"))
                .as("odpowiedź API to tablica JSON: %s", abbrev(body))
                .isTrue();
    }

    @Test
    void teamAdminCannotOpenSystemAdminsPageOrApi() throws Exception {
        Login login = login("teamadmin", "teamadmin");

        HttpResponse<String> api = get(login, "/api/admin/system-admins");
        assertThat(api.statusCode())
                .as("API dla ADMINa bez SYSTEM_ADMIN (body=%s)", abbrev(api.body()))
                .isEqualTo(403);

        HttpResponse<String> page = get(login, "/admin/system-admins");
        assertThat(page.statusCode())
                .as("strona dla ADMINa bez SYSTEM_ADMIN nie zwraca 200")
                .isNotEqualTo(200);
        assertThat(page.body()).doesNotContain("Administratorzy systemu");
    }

    @Test
    void plainMemberCannotOpenSystemAdminsPageOrApi() throws Exception {
        Login login = login("member", "member");

        HttpResponse<String> api = get(login, "/api/admin/system-admins");
        assertThat(api.statusCode())
                .as("API dla zwykłego MEMBERA (body=%s)", abbrev(api.body()))
                .isEqualTo(403);

        HttpResponse<String> page = get(login, "/admin/system-admins");
        assertThat(page.statusCode()).isNotEqualTo(200);
        assertThat(page.body()).doesNotContain("Administratorzy systemu");
    }

    @Test
    void grantAndRevokeAreProtectedAndKeepStateConsistent() throws Exception {
        Login teamAdmin = login("teamadmin", "teamadmin");
        Login sysAdmin = login("admin", "admin");

        // 1) ADMIN bez SYSTEM_ADMIN: grant ODRZUCANY, nawet z poprawnym tokenem CSRF.
        HttpResponse<String> denied = post("/api/admin/system-admins/users/2/grant", teamAdmin);
        assertThat(denied.statusCode())
                .as("grant roli przez ADMINa bez SYSTEM_ADMIN (body=%s)", abbrev(denied.body()))
                .isEqualTo(403);
        HttpResponse<String> listAfterDeny = get(sysAdmin, "/api/admin/system-admins");
        assertThat(listAfterDeny.body()).as("nieudany grant nic nie zmienił").doesNotContain("multiuser");

        // 2) SYSTEM_ADMIN: grant działa i zmiana widoczna jest w liście.
        HttpResponse<String> granted = post("/api/admin/system-admins/users/2/grant", sysAdmin);
        assertThat(granted.statusCode())
                .as("grant roli przez SYSTEM_ADMIN (body=%s)", abbrev(granted.body()))
                .isEqualTo(200);
        assertThat(granted.body()).containsIgnoringCase("granted");
        HttpResponse<String> listAfterGrant = get(sysAdmin, "/api/admin/system-admins");
        assertThat(listAfterGrant.statusCode()).isEqualTo(200);
        assertThat(listAfterGrant.body())
                .as("nadany admin systemu pojawia się w liście: %s", abbrev(listAfterGrant.body()))
                .contains("multiuser");

        // 3) Revoke przywraca stan (czystość bazy testowej + pokrycie endpointu).
        HttpResponse<String> revoked = post("/api/admin/system-admins/users/2/revoke", sysAdmin);
        assertThat(revoked.statusCode()).isEqualTo(200);
        assertThat(revoked.body()).containsIgnoringCase("revoked");
        HttpResponse<String> listAfterRevoke = get(sysAdmin, "/api/admin/system-admins");
        assertThat(listAfterRevoke.body()).doesNotContain("multiuser");
    }

    @Test
    void systemInsightsDashboardsAreSystemAdminOnly() throws Exception {
        Login sysAdmin = login("admin", "admin");
        Login teamAdmin = login("teamadmin", "teamadmin");

        java.util.Map<String, String> pages = java.util.Map.of(
                "/admin/insights/uzytkownicy", "Użytkownicy i uprawnienia",
                "/admin/insights/integracje", "Zdrowie integracji",
                "/admin/insights/zespoly", "Porównanie zespołów");

        for (java.util.Map.Entry<String, String> page : pages.entrySet()) {
            HttpResponse<String> allowed = get(sysAdmin, page.getKey());
            assertThat(allowed.statusCode())
                    .as("dashboard systemowy %s dla SYSTEM_ADMIN (body=%s)",
                            page.getKey(), abbrev(allowed.body()))
                    .isEqualTo(200);
            assertThat(allowed.body()).contains(page.getValue());

            HttpResponse<String> denied = get(teamAdmin, page.getKey());
            assertThat(denied.statusCode())
                    .as("dashboard systemowy %s dla ADMINa bez SYSTEM_ADMIN", page.getKey())
                    .isNotEqualTo(200);
            assertThat(denied.body()).doesNotContain(page.getValue());
        }
    }

    // ------------------------------------------------------------------
    // Pomocniki HTTP — form login + ciasteczka jak w przeglądarce (bez Selenium)
    // ------------------------------------------------------------------

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private List<String> allSetCookies(HttpResponse<?> response) {
        for (java.util.Map.Entry<String, List<String>> entry : response.headers().map().entrySet()) {
            if (entry.getKey().equalsIgnoreCase("Set-Cookie")) {
                return List.copyOf(entry.getValue());
            }
        }
        return List.of();
    }

    private static String cookieValue(List<String> setCookies, String name) {
        String value = "";
        for (String c : setCookies) {
            if (c.startsWith(name + "=")) {
                int end = c.indexOf(';');
                end = end >= 0 ? end : c.length();
                value = c.substring(name.length() + 1, end);
            }
        }
        return value;
    }

    private static String cookieHeader(List<String> setCookies) {
        StringBuilder sb = new StringBuilder();
        for (String name : List.of("JSESSIONID", "XSRF-TOKEN")) {
            String v = cookieValue(setCookies, name);
            if (!v.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append("; ");
                }
                sb.append(name).append('=').append(v);
            }
        }
        return sb.toString();
    }

    private HttpResponse<String> get(Login login, String path) {
        try {
            return client.send(
                    HttpRequest.newBuilder(uri(path))
                            .header("Cookie", login.cookieHeader())
                            .timeout(Duration.ofSeconds(20))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException("GET " + path + " nieudane", e);
        }
    }

    private HttpResponse<String> post(String path, Login login) {
        try {
            return client.send(
                    HttpRequest.newBuilder(uri(path))
                            .header("Cookie", login.cookieHeader())
                            .header("x-xsrf-token", login.xsrfToken())
                            .timeout(Duration.ofSeconds(20))
                            .POST(HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException("POST " + path + " nieudane", e);
        }
    }

    private Login login(String username, String password) throws Exception {
        List<String> setCookies = new ArrayList<>();

        HttpResponse<Void> page = client.send(
                HttpRequest.newBuilder(uri("/login")).timeout(Duration.ofSeconds(20)).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(page.statusCode()).as("GET /login").isEqualTo(200);
        allSetCookies(page).forEach(setCookies::add);

        String xsrf = cookieValue(setCookies, "XSRF-TOKEN");
        assertThat(xsrf).as("ciasteczko XSRF-TOKEN po GET /login").isNotEmpty();

        HttpResponse<String> res = client.send(
                HttpRequest.newBuilder(uri("/api/auth/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Cookie", cookieHeader(setCookies))
                        .header("x-xsrf-token", xsrf)
                        .timeout(Duration.ofSeconds(30))
                        .POST(HttpRequest.BodyPublishers.ofString("username=" + username
                                + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        allSetCookies(res).forEach(setCookies::add);

        String location = res.headers().firstValue("Location").orElse("");
        assertThat(res.statusCode())
                .as("form login jako %s — location=%s body=%s", username, location, abbrev(res.body()))
                .isIn(302, 303, 307, 308);
        assertThat(location)
                .as("kierunek po logowaniu (błędny login ląduje na /login?error): %s", location)
                .doesNotContain("error");

        // Logowanie czyści stary CSRF cookie (Max-Age=0) — świeży token wraca z kolejnym
        // żądaniem strony, bo szablony renderują ${_csrf.token} (jak robi to przeglądarka).
        String warmupPath = location;
        if (warmupPath.startsWith("http://localhost:" + port)) {
            warmupPath = warmupPath.substring(("http://localhost:" + port).length());
        }
        if (warmupPath.isEmpty()) {
            warmupPath = "/";
        }
        HttpResponse<Void> warmup = client.send(
                HttpRequest.newBuilder(uri(warmupPath))
                        .header("Cookie", cookieHeader(setCookies))
                        .timeout(Duration.ofSeconds(20))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.discarding());
        allSetCookies(warmup).forEach(setCookies::add);
        if (warmup.statusCode() >= 300 && warmup.statusCode() < 400) {
            String loc = warmup.headers().firstValue("Location").orElse("/");
            if (loc.startsWith("http://localhost:" + port)) {
                loc = loc.substring(("http://localhost:" + port).length());
            }
            HttpResponse<Void> warmup2 = client.send(
                    HttpRequest.newBuilder(uri(loc))
                            .header("Cookie", cookieHeader(setCookies))
                            .timeout(Duration.ofSeconds(20))
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.discarding());
            allSetCookies(warmup2).forEach(setCookies::add);
        }

        String finalXsrf = cookieValue(setCookies, "XSRF-TOKEN");
        assertThat(finalXsrf)
                .as("token CSRF po logowaniu; cookies=%s", String.join(" | ", setCookies))
                .isNotEmpty();
        return new Login(cookieHeader(setCookies), finalXsrf);
    }

    private static String abbrev(String s) {
        if (s == null) {
            return "";
        }
        String flat = s.replaceAll("\\s+", " ");
        return flat.length() <= 160 ? flat : flat.substring(0, 157) + "...";
    }
}
