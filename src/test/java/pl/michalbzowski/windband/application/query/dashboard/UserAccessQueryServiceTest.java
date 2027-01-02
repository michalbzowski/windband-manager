package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.AppUserRepository;
import pl.michalbzowski.windband.domain.user.UserTeamRole;
import pl.michalbzowski.windband.domain.user.UserTeamRoleRepository;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-system (T3) — contract of the "Użytkownicy i
 * uprawnienia" dashboard (#8): per-user rows (activity, last login, roles)
 * and the five hygiene counters.
 */
class UserAccessQueryServiceTest {

    private AppUserRepository appUserRepository;
    private UserTeamRoleRepository userTeamRoleRepository;
    private UserAccessQueryService service;
    private long nextId;

    @BeforeEach
    void setUp() {
        appUserRepository = mock(AppUserRepository.class);
        userTeamRoleRepository = mock(UserTeamRoleRepository.class);
        service = new UserAccessQueryService(appUserRepository, userTeamRoleRepository);
        nextId = 1000L;
    }

    @Test
    void buildUserAccessReturnsEmptyViewWhenNoUsers() {
        when(appUserRepository.findAll()).thenReturn(List.of());

        UserAccessQueryService.UserAccessView view = service.buildUserAccess();

        assertThat(view.rows()).isEmpty();
        assertThat(view.totalUsers()).isZero();
        assertThat(view.inactiveUsers()).isZero();
        assertThat(view.systemAdmins()).isZero();
        assertThat(view.neverLoggedIn()).isZero();
        assertThat(view.staleLogins()).isZero();
    }

    @Test
    void buildUserAccessBuildsRowsAndHygieneCounters() {
        Band one = newBand("One Band");
        Band two = newBand("Two Band");

        AppUser anna = AppUser.create("anna", "anna@example.com", "hash");
        assignId(anna, "id", ++nextId);
        anna.updateLastLogin();

        AppUser jan = AppUser.create("jan", "jan@example.com", "hash");
        assignId(jan, "id", ++nextId);
        jan.deactivate();
        ReflectionTestUtils.setField(jan, "lastLoginAt", LocalDateTime.now().minusDays(120));

        AppUser petro = AppUser.create("petro", "petro@example.com", "hash");
        assignId(petro, "id", ++nextId);
        petro.setSystemAdmin(true);

        when(appUserRepository.findAll()).thenReturn(List.of(anna, jan, petro));
        when(userTeamRoleRepository.findAll()).thenReturn(List.of(
                UserTeamRole.createAdmin(anna, one),
                UserTeamRole.createMember(anna, two)));

        UserAccessQueryService.UserAccessView view = service.buildUserAccess();

        assertThat(view.totalUsers()).isEqualTo(3);
        assertThat(view.inactiveUsers()).isEqualTo(1);
        assertThat(view.systemAdmins()).isEqualTo(1);
        assertThat(view.neverLoggedIn()).isEqualTo(1);
        assertThat(view.staleLogins()).isEqualTo(1);

        assertThat(view.rows()).extracting(UserAccessQueryService.UserRow::username)
                .containsExactly("anna", "jan", "petro");

        UserAccessQueryService.UserRow annaRow = view.rows().get(0);
        assertThat(annaRow.active()).isTrue();
        assertThat(annaRow.systemAdmin()).isFalse();
        assertThat(annaRow.lastLoginAt()).isNotNull();
        assertThat(annaRow.daysSinceLogin()).isZero();
        assertThat(annaRow.teamRoleCount()).isEqualTo(2);
        assertThat(annaRow.teamRoles()).isEqualTo("One Band: ADMIN; Two Band: MEMBER");

        UserAccessQueryService.UserRow janRow = view.rows().get(1);
        assertThat(janRow.active()).isFalse();
        assertThat(janRow.lastLoginAt()).isNotNull();
        assertThat(janRow.daysSinceLogin()).isEqualTo(120);
        assertThat(janRow.teamRoleCount()).isZero();
        assertThat(janRow.teamRoles()).isEmpty();

        UserAccessQueryService.UserRow petroRow = view.rows().get(2);
        assertThat(petroRow.systemAdmin()).isTrue();
        assertThat(petroRow.lastLoginAt()).isNull();
        assertThat(petroRow.daysSinceLogin()).isNull();
        assertThat(petroRow.teamRoles()).isEmpty();
    }

    private Band newBand(String name) {
        Band band = Band.create(name, "slug-" + (++nextId));
        assignId(band, "id", nextId);
        return band;
    }

    /**
     * Unsaved entities carry id == null; assign deterministic ids the way
     * persistence would (same pattern as the other dashboard tests).
     */
    private static void assignId(Object entity, String fieldName, Long id) {
        try {
            java.lang.reflect.Field field = entity.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}