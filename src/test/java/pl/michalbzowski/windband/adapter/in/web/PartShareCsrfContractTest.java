package pl.michalbzowski.windband.adapter.in.web;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import pl.michalbzowski.windband.application.command.composition.PartShareByEmailCommandService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kontrakt CSRF dla fetcha okienka udziału ({@code templates/compositions/detail.html} —
 * handler sendBtn): POST {@code /bands/{band}/compositions/{comp}/parts/{part}/share}
 * to mutacja poza /api, więc obejmuje ją globalna ochrona CSRF.
 *
 * <p>Bez nagłówka {@code X-XSRF-TOKEN} Spring Security odrzuca żądanie: w produkcji
 * (ścieżki nie-/api) przekierowaniem 302 → /, które fetch podąża — więc {@code resp.ok = true}
 * i okienko pokazywało fałszywe „✓ zlecenie przyjęte”, a żaden e-mail nie odlatywał
 * (ten sam kształt błędu co w dialogu analizy AI — patrz {@link AiAnalysisCsrfContractTest}).
 * Test przypina obie strony wzorca przeglądarki: bez tokenu → 403, ciasteczko + nagłówek → 204.
 *
 * <p>Świadomie bez postprocessora {@code csrf()} z spring-security-test: podmienia on
 * repozytorium tokenu CsrfFilter i trwale psuje kontrakt ciasteczkowy w całym kontekście
 * (skill workflow, „CSRF contract regressions”). {@link PartShareByEmailCommandService}
 * jest mockowany: badany kontrakt to warstwa bezpieczeństwa, nie wysyłka e-maili —
 * tę pokrywa {@link PartLinkRestControllerTest}.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PartShareCsrfContractTest {

    private static final String SHARE_URL = "/bands/1/compositions/1/parts/1/share";
    private static final String BODY = "{\"recipientsCsv\":\"test@example.com\"}";

    @Autowired
    private MockMvc mvc;

    @MockBean
    private PartShareByEmailCommandService shareByEmail;

    @Test
    @DisplayName("POST /parts/{id}/share bez tokenu CSRF → 403, kontroler nietknięty")
    void shareWithoutCsrfTokenIsRejected() throws Exception {
        MockHttpSession session = loginAsBrowser();

        mvc.perform(post(SHARE_URL)
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden());

        verify(shareByEmail, never()).share(anyLong(), anyLong(), anyLong(), any(), anyList());
    }

    @Test
    @DisplayName("POST /parts/{id}/share z ciasteczkiem XSRF-TOKEN + nagłówkiem → 204")
    void shareWithCookieTokenIsAccepted() throws Exception {
        MockHttpSession session = loginAsBrowser();
        // Przeglądarka czyta token z ciasteczka (window.getCookie) — dokładnie ten kontrakt,
        // którego używa produkcyjny JS (csrfHeader() w detail.html).
        var sharePage = mvc.perform(get("/login").session(session))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn();
        String token = sharePage.getResponse().getCookie("XSRF-TOKEN").getValue();

        mvc.perform(post(SHARE_URL)
                        .session(session)
                        .cookie(new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isNoContent());

        verify(shareByEmail).share(anyLong(), anyLong(), anyLong(), any(), anyList());
    }

    /**
     * Logowanie wzorem przeglądarki (jak w {@link CsrfFirstPostIssue390Test}):
     * GET /login materializuje ciasteczko XSRF-TOKEN, a form-login POST niesie je
     * z powrotem jako nagłówek X-XSRF-TOKEN — ten sam kontrakt, co produkcyjny JS.
     */
    private MockHttpSession loginAsBrowser() throws Exception {
        var loginPage = mvc.perform(get("/login"))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn();
        String token = loginPage.getResponse().getCookie("XSRF-TOKEN").getValue();
        var login = mvc.perform(post("/api/auth/login")
                        .cookie(new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token)
                        .param("username", "admin")
                        .param("password", "admin"))
                .andReturn();
        return (MockHttpSession) login.getRequest().getSession();
    }
}
