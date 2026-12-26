package pl.michalbzowski.windband.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.command.team.TeamRegistrationService;
import pl.michalbzowski.windband.application.query.team.TeamQueryService;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Regresja do issue #389: zalogowany przez Keycloak użytkownik bez zespoułu
 * nie dostaje 500 (a HTTP 200 z hasTeam=false); gałąź awaryjna (fallback) OidcUser
 * z nullowymi preferred_username/email też nie rzuca NPE w Map.of.
 */
class AuthControllerMeNoTeamRegressionTest {

    private final TeamQueryService teamQueryService = mock(TeamQueryService.class);
    private final AuthController controller = new AuthController(
            mock(TeamRegistrationService.class), teamQueryService);

    @Test
    void windbandUserWithoutTeam_getMe_returns200AndHasTeamFalse() {
        WindbandOidcUser wu = new WindbandOidcUser(bareOidcUser(), 7L, "jan", "jan@example.com",
                true, false, null, null, null, List.of());
        when(teamQueryService.getUserTeams(7L)).thenReturn(List.of());

        ResponseEntity<?> resp = controller.me(wu, new MockHttpSession());

        assertThat(resp).isNotNull();
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) resp.getBody();
        assertThat(body).extracting(
                "hasTeam",
                "activeTeamId",
                "activeTeamSlug",
                "activeTeamRole"
        ).containsExactly(false, null, null, null);
        assertThat((List<?>) body.get("teams")).isEmpty();
    }

    @Test
    void fallbackOidcUserWithNullClaims_getMe_returns200AndHasTeamFalseWithoutNpe() {
        OidcUser bare = bareOidcUser();
        // Warunek wyjściowy: użytkownik bez zespołu — preferred_username/email w Keycloak = null
        // => domyślne getPreferredUsername()/getEmail() zwracają null.
        assertThat(bare.getPreferredUsername()).as("wyjściowy preferred_username").isNull();
        assertThat(bare.getEmail()).as("wyjściowy email").isNull();

        ResponseEntity<?> resp = controller.me(bare, new MockHttpSession());

        assertThat(resp).isNotNull();
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) resp.getBody();
        assertThat(body).containsKey("hasTeam");
        assertThat(body.get("hasTeam")).isEqualTo(false);
        assertThat((List<?>) body.get("teams")).isEmpty();
    }

    /**
     * Goły OidcUser bez zespołu i bez atrybutów (preferred_username i email = null),
     * tak jak może go zwrócić Keycloak dla konta bez tych atrybutów.
     */
    private static OidcUser bareOidcUser() {
        return new OidcUser() {
            @Override
            public Map<String, Object> getClaims() {
                return Map.of();
            }

            @Override
            public OidcUserInfo getUserInfo() {
                return null;
            }

            @Override
            public OidcIdToken getIdToken() {
                return null;
            }

            @Override
            public Map<String, Object> getAttributes() {
                return Map.of();
            }

            @Override
            public Collection<? extends GrantedAuthority> getAuthorities() {
                return List.of();
            }

            @Override
            public String getName() {
                return "anon";
            }
        };
    }
}
