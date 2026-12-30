package pl.michalbzowski.windband.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Issue #390: pierwsze żądanie zmieniające stan po zalogowaniu zwraca 403, bo
 * Spring Security 6 leniwie materializuje token CSRF — strony bez formularza
 * th:action (np. /register) nigdy go nie dotykają, więc ciasteczko XSRF-TOKEN
 * nie istnieje przed pierwszym POST-em.
 *
 * <p>Kontrakt: każdy render strony materializuje token (Set-Cookie: XSRF-TOKEN),
 * więc pierwszy POST po logowaniu zawsze niesie poprawny nagłówek. Fix: A
 * (serwerowy filtr materializujący) + B (clientowy retry przy 403).</p>
 *
 * <p>Testy łączą się dokładnie tak, jak produkcyjny przeglądarkowy JS: ciasteczko
 * XSRF-TOKEN + nagłówek X-XSRF-TOKEN. Świadomie nie używają postprocessora
 * {@code csrf()} z spring-security-test: ten refleksyjnie podmienia pole
 * {@code tokenRepository} singletonu CsrfFilter na repozytorium sesyjne
 * (nagłówek X-CSRF-TOKEN), co trwale psuje kontrakt ciasteczkowy w całym
 * kontekście. {@link DirtiesContext} (BEFORE_CLASS) izoluje kontekst tej klasy,
 * żeby kolejność klas testowych nie miała znaczenia.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class CsrfFirstPostIssue390Test {

    @Autowired
    private MockMvc mvc;

    @Test
    void stronaBezFormularzaThymeleafMaterializujeCiasteczkoCsrf() throws Exception {
        // given: zalogowany przez form-login wzorem przeglądarki
        MockHttpSession session = loginAsBrowser();

        // when: GET /register — strona bez formularza th:action (fetch-based)
        // then: odpowiedź ustawia ciasteczko XSRF-TOKEN (token zmaterializowany przy renderze)
        mvc.perform(get("/register").session(session))
                .andExpect(cookie().exists("XSRF-TOKEN"));
    }

    @Test
    void pierwszyPOSTPoStronieBezFormularzaPrzechodziOchronaCSRF() throws Exception {
        // given: zalogowany + GET /register zmaterializował ciasteczko XSRF-TOKEN
        MockHttpSession session = loginAsBrowser();
        var registerPage = mvc.perform(get("/register").session(session))
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn();
        String csrfToken = registerPage.getResponse().getCookie("XSRF-TOKEN").getValue();

        // when: pierwszy POST zmieniający stan z nagłówkiem odczytanym z ciasteczka
        // (dokładnie ten, który zgłasza issue #390 — wcześniej zwracał 403)
        var response = mvc.perform(post("/api/auth/teams").session(session)
                        .cookie(new Cookie("XSRF-TOKEN", csrfToken))
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Test QA CSRF\"}"))
                .andReturn();

        // then: ochrona CSRF przepuszcza żądanie (brak 403) — treść bywa odrzucona
        // walidacją lub tworzona, ale 403 (AccessDeniedException z CsrfFilter) już nie
        assertThat(response.getResponse().getStatus()).isNotEqualTo(403);
    }

    /**
     * Logowanie wzorem przeglądarki: GET strony wyciąga ciasteczko XSRF-TOKEN
     * (filtr materializujący), a form-login POST niesie je z powrotem jako
     * nagłówek X-XSRF-TOKEN — dokładnie ten kontrakt, który ma produkcyjny JS.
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
