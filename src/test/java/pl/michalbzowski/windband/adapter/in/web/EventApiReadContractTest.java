package pl.michalbzowski.windband.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kontrakt JSON readów wydarzeń (issue #333, 2026-12-14).
 *
 * Przed naprawą GET /api/events i GET /api/events/{id} kończyły się HTTP 500:
 * Jackson serializował leniwą kolekcję BandEvent.participations po zamknięciu
 * sesji JPA (LazyInitializationException), bo kontroler zwracał surowe encje.
 *
 * Obecny kontrakt (propozycja OpenSpec 2026-12-events-api-dto):
 * - GET /api/events -> 200, tablica modeli odczytu EventDetailDto
 *   (bez encji JPA i leniwych kolekcji) — tylko wydarzenia aktywnego zespołu.
 * - GET /api/events/{id} -> 200 + ten sam model; 404 dla nieistniejącego,
 *   409 dla wydarzenia cudzego zespołu (guard multi-tenant), 400 bez aktywnego zespołu.
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class EventApiReadContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void getApiEvents_returns200WithFullReadModelForBaselineEvents() throws Exception {
        MockHttpSession session = loginAsAdmin();
        JsonNode root = readJson(mvc.perform(get("/api/events").session(session)), 200);

        assertThat(root.isArray()).isTrue();
        assertThat(root.size()).isGreaterThanOrEqualTo(2);
        boolean foundSeeded = false;
        for (JsonNode event : root) {
            assertThat(event.has("id")).isTrue();
            assertThat(event.path("name").isTextual()).isTrue();
            assertThat(event.has("date")).isTrue();
            assertThat(event.has("eventType")).isTrue();
            assertThat(event.has("paymentType")).isTrue();
            assertThat(event.get("participations").isArray()).isTrue();
            if ("Koncert Noworoczny".equals(event.path("name").asText())) {
                foundSeeded = true;
            }
        }
        assertThat(foundSeeded).as("seeded baseline event must be visible in /api/events").isTrue();
    }

    @Test
    void getApiEventsByEventId_returns200WithFullReadModel() throws Exception {
        MockHttpSession session = loginAsAdmin();
        JsonNode list = readJson(mvc.perform(get("/api/events").session(session)), 200);
        Long eventId = null;
        for (JsonNode event : list) {
            if ("Koncert Noworoczny".equals(event.path("name").asText())) {
                eventId = event.get("id").asLong();
                break;
            }
        }
        assumeTrue(eventId != null, "seeded baseline event missing");

        JsonNode event = readJson(mvc.perform(get("/api/events/" + eventId).session(session)), 200);
        assertThat(event.has("participations")).isTrue();
        assertThat(event.get("participations").isArray()).isTrue();
        assertThat(event.has("instrumentSummary")).isTrue();
        assertThat(event.has("allGroups")).isTrue();
    }

    @Test
    void getApiEventsByUnknownId_returns404Json() throws Exception {
        MockHttpSession session = loginAsAdmin();
        mvc.perform(get("/api/events/999999").session(session))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Content-Type", containsString("application/json")));
    }

    @Test
    void getApiEventsFromAnotherBand_isExcludedAndReturns409() throws Exception {
        Long otherBandId = jdbcTemplate.queryForObject(
                "SELECT id FROM bands WHERE slug = 'other-band'", Long.class);
        assumeTrue(otherBandId != null, "baseline band #2 missing");

        Long eventId = null;
        try {
            jdbcTemplate.update(
                    "INSERT INTO band_events (name, date, start_time, location, event_type, payment_type, "
                            + "payment_amount, notes, band_id) VALUES ('API Cross-Band', CURRENT_DATE + 120, "
                            + "'18:30', 'Scena', 'CONCERT', 'FREE', NULL, 'cross-band', ?)",
                    otherBandId);
            eventId = jdbcTemplate.queryForObject("SELECT MAX(id) FROM band_events", Long.class);

            MockHttpSession session = loginAsAdmin();
            String body = mvc.perform(get("/api/events").session(session))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode list = MAPPER.readTree(body);
            boolean leaked = false;
            for (JsonNode event : list) {
                if ("API Cross-Band".equals(event.path("name").asText())) {
                    leaked = true;
                }
            }
            assertThat(leaked).as("foreign-band event must not appear in /api/events").isFalse();

            mvc.perform(get("/api/events/" + eventId).session(session))
                    .andExpect(status().isConflict())
                    .andExpect(header().string("Content-Type", containsString("application/json")));
        } finally {
            if (eventId != null) {
                jdbcTemplate.update("DELETE FROM band_events WHERE id = ?", eventId);
            }
        }
    }

    @Test
    void getApiEvents_noActiveTeam_returns400Json() throws Exception {
        MockHttpSession session = new MockHttpSession();
        var ghost = buildWindbandOidcUser(null);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        var principalAuth = new UsernamePasswordAuthenticationToken(
                ghost, "N/A", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        context.setAuthentication(principalAuth);
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);

        mvc.perform(get("/api/events").session(session))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", containsString("application/json")));
    }

    private JsonNode readJson(ResultActions actions, int expectedStatus) throws Exception {
        MvcResult result = actions.andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(expectedStatus);
        return MAPPER.readTree(result.getResponse().getContentAsString());
    }

    private WindbandOidcUser buildWindbandOidcUser(Long activeTeamId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "ghost-subject");
        claims.put("preferred_username", "ghost");
        claims.put("email", "ghost@test.com");
        claims.put("name", "ghost");
        OidcIdToken idToken = new OidcIdToken(
                "mock-token", Instant.now(), Instant.now().plusSeconds(3600), claims);
        DefaultOidcUser delegate = new DefaultOidcUser(
                List.of(new SimpleGrantedAuthority("ROLE_USER")), idToken);
        return new WindbandOidcUser(delegate, 1L, "ghost", "ghost@test.com",
                true, false, activeTeamId, null, null, List.of());
    }

    private MockHttpSession loginAsAdmin() throws Exception {
        MvcResult loginResult = mvc.perform(post("/api/auth/login")
                        .param("username", "admin")
                        .param("password", "admin")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        return (MockHttpSession) loginResult.getRequest().getSession();
    }
}
