package pl.michalbzowski.windband.adapter.in.security;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.AppUserRepository;
import pl.michalbzowski.windband.domain.user.TeamRole;
import pl.michalbzowski.windband.domain.user.UserTeamRole;
import pl.michalbzowski.windband.domain.user.UserTeamRoleRepository;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Custom OAuth2UserService that bridges Keycloak OIDC authentication
 * with windband-manager's domain model.
 *
 * On first login from Keycloak:
 *  1. Looks up AppUser by Keycloak subject ID (stored as "externalId")
 *  2. Falls back to lookup by email
 *  3. If not found, creates a new AppUser (auto-provisioning)
 *
 * Loads team roles from windband-manager's database.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class KeycloakOAuth2UserService extends OidcUserService {

    private final AppUserRepository appUserRepository;
    private final UserTeamRoleRepository userTeamRoleRepository;

    @Value("${spring.security.oauth2.client.provider.keycloak.user-info-uri}")
    private String userInfoUri;

    @Value("${spring.security.oauth2.client.registration.keycloak.client-id}")
    private String clientId;

    @Override
    @Transactional
    public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
        log.info("KeycloakOAuth2UserService.loadUser called for client: {}", clientId);

        // Extract user info from ID Token
        OidcIdToken idToken = userRequest.getIdToken();
        String subjectId = idToken.getSubject();
        String email = idToken.getEmail();
        String username = idToken.getPreferredUsername();
        if (username == null) {
            username = email;
        }
        String firstName = idToken.getGivenName();
        String lastName = idToken.getFamilyName();

        OidcUser oidcUser;
        try {
            // Find or create AppUser first (needed for team role lookup)
            AppUser appUser = findOrCreateAppUser(subjectId, email, username, firstName, lastName);

            // Load team roles
            var teamRoles = userTeamRoleRepository.findByUserId(appUser.getId());

            // Build OidcUser from ID Token only — skip userinfo endpoint
            OidcUserInfo userInfo = new OidcUserInfo(idToken.getClaims());
            oidcUser = new DefaultOidcUser(authoritiesFor(appUser, teamRoles), idToken, userInfo);

            log.info("OIDC user loaded: subject={}, email={}, admin={}", oidcUser.getSubject(), oidcUser.getEmail(),
                    teamRoles.stream().anyMatch(r -> r.getRole() == TeamRole.ADMIN));

            // Build enriched OidcUser that also carries our domain data
            return enrich(oidcUser, appUser, teamRoles);
        } catch (Exception e) {
            log.error("Error building OidcUser from ID Token: {}", e.getMessage(), e);
            throw new OAuth2AuthenticationException(
                    new org.springframework.security.oauth2.core.OAuth2Error("load_user_error", e.getMessage(), null), e);
        }
    }

    /**
     * Role authorities shared by session logins and Bearer-token API calls:
     * always ROLE_USER, plus ROLE_ADMIN when the user is ADMIN in any team,
     * plus ROLE_SYSTEM_ADMIN for system admins.
     */
    static Set<SimpleGrantedAuthority> authoritiesFor(AppUser appUser, List<UserTeamRole> teamRoles) {
        Set<SimpleGrantedAuthority> authorities = new HashSet<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
        boolean isAdmin = teamRoles.stream().anyMatch(r -> r.getRole() == TeamRole.ADMIN);
        if (isAdmin) {
            authorities.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        }
        if (appUser.isSystemAdmin()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_SYSTEM_ADMIN"));
        }
        return authorities;
    }

    /**
     * Wraps a base OidcUser with windband-domain team data (active team, roles,
     * team ids). Shared by the session-login path and
     * {@link BearerOidcUserConverter}; behaviour identical to the pre-refactor
     * inline logic in {@code loadUser}.
     */
    static WindbandOidcUser enrich(OidcUser base, AppUser appUser, List<UserTeamRole> teamRoles) {
        Long activeTeamId = teamRoles.stream()
                .filter(UserTeamRole::isAdmin)
                .map(r -> r.getTeam().getId())
                .findFirst()
                .orElseGet(() -> teamRoles.stream()
                        .map(r -> r.getTeam().getId())
                        .findFirst()
                        .orElse(null));

        String activeTeamSlug = null;
        String activeTeamRole = null;

        if (activeTeamId != null) {
            var role = teamRoles.stream()
                    .filter(r -> r.getTeam().getId().equals(activeTeamId))
                    .findFirst();
            if (role.isPresent()) {
                activeTeamSlug = role.get().getTeam().getSlug();
                activeTeamRole = role.get().getRole().name();
            }
        }

        List<Long> teamIds = teamRoles.stream()
                .map(r -> r.getTeam().getId())
                .toList();

        return new WindbandOidcUser(
                base,
                appUser.getId(),
                appUser.getUsername(),
                base.getEmail(),
                appUser.isActive(),
                appUser.isSystemAdmin(),
                activeTeamId,
                activeTeamSlug,
                activeTeamRole,
                teamIds
        );
    }

    private AppUser findOrCreateAppUser(String subjectId, String email, String username,
                                         String firstName, String lastName) {
        // 1. Try by external ID (Keycloak subject)
        var byExternalId = appUserRepository.findByExternalId(subjectId);
        if (byExternalId.isPresent()) {
            AppUser user = byExternalId.get();
            user.updateLastLogin();
            return appUserRepository.save(user);
        }

        // 2. Try by email
        var byEmail = appUserRepository.findByEmail(email);
        if (byEmail.isPresent()) {
            AppUser user = byEmail.get();
            // Link to Keycloak subject for future logins
            user.setExternalId(subjectId);
            user.updateLastLogin();
            appUserRepository.save(user);
            return user;
        }

        // 3. Try by username
        var byUsername = appUserRepository.findByUsername(username);
        if (byUsername.isPresent()) {
            AppUser user = byUsername.get();
            user.updateLastLogin();
            return appUserRepository.save(user);
        }

        // 4. Auto-provision: create new AppUser
        // User exists in Keycloak but not in windband-manager yet.
        // They'll need to create a team after first login.
        // Mark as inactive until team is created.
        log.info("Auto-provisioning AppUser from Keycloak: {} (subject: {})", username, subjectId);
        AppUser newUser = AppUser.createExternalUser(username, email, subjectId, firstName, lastName);
        newUser.updateLastLogin();
        return appUserRepository.save(newUser);
    }
}
