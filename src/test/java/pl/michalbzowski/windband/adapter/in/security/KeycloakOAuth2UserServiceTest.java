package pl.michalbzowski.windband.adapter.in.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.AppUserRepository;
import pl.michalbzowski.windband.domain.user.UserTeamRoleRepository;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-system (T2) — every successful OIDC login stamps
 * AppUser.lastLoginAt; the dashboard #8 hygiene counters depend on it.
 */
class KeycloakOAuth2UserServiceTest {

    private AppUserRepository appUserRepository;
    private UserTeamRoleRepository userTeamRoleRepository;
    private KeycloakOAuth2UserService service;

    @BeforeEach
    void setUp() {
        appUserRepository = mock(AppUserRepository.class);
        userTeamRoleRepository = mock(UserTeamRoleRepository.class);
        service = new KeycloakOAuth2UserService(appUserRepository, userTeamRoleRepository);
    }

    @Test
    void loadUserStampsLastLoginForExistingUser() {
        OidcUserRequest request = oidcRequest();
        AppUser existing = AppUser.create("anna", "anna@example.com", "hash");
        when(appUserRepository.findByExternalId("kc-subject")).thenReturn(Optional.of(existing));
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

        OidcUser result = service.loadUser(request);

        ArgumentCaptor<AppUser> captor = ArgumentCaptor.forClass(AppUser.class);
        verify(appUserRepository).save(captor.capture());
        assertThat(captor.getValue().getLastLoginAt()).isNotNull();
        assertThat(((WindbandOidcUser) result).getWbUsername()).isEqualTo("anna");
    }

    @Test
    void loadUserAutoProvisionsNewUserWithLastLogin() {
        OidcUserRequest request = oidcRequest();
        when(appUserRepository.findByExternalId("kc-subject")).thenReturn(Optional.empty());
        when(appUserRepository.findByEmail("anna@example.com")).thenReturn(Optional.empty());
        when(appUserRepository.findByUsername("anna")).thenReturn(Optional.empty());
        when(appUserRepository.save(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

        service.loadUser(request);

        ArgumentCaptor<AppUser> captor = ArgumentCaptor.forClass(AppUser.class);
        verify(appUserRepository).save(captor.capture());
        assertThat(captor.getValue().getUsername()).isEqualTo("anna");
        assertThat(captor.getValue().getLastLoginAt()).isNotNull();
    }

    private OidcUserRequest oidcRequest() {
        OidcUserRequest request = mock(OidcUserRequest.class);
        OidcIdToken idToken = mock(OidcIdToken.class);
        when(request.getIdToken()).thenReturn(idToken);
        when(idToken.getSubject()).thenReturn("kc-subject");
        when(idToken.getEmail()).thenReturn("anna@example.com");
        when(idToken.getPreferredUsername()).thenReturn("anna");
        when(idToken.getClaims()).thenReturn(Map.of("sub", "kc-subject"));
        return request;
    }
}