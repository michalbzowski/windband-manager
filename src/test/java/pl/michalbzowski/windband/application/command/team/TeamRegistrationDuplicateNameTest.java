package pl.michalbzowski.windband.application.command.team;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.UserTeamRole;
import pl.michalbzowski.windband.domain.user.UserTeamRoleRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regresja (prod 2026-12-19, C5 issue #366): duplikat NAZwy zespołu (kolumna
 * {@code bands.name} UNIQUE) przebijano przez {@code DataIntegrityViolationException}
 * i klienci widzieli generyczny 409 „kolizja z równoległą akceptacją partii” zamiast
 * komunikatu o zajętej nazwie. Konwencja repo: walidacja unikalności przed insertem →
 * {@code IllegalArgumentException} → 400 z czytelnym komunikatem (patrz slug).
 */
class TeamRegistrationDuplicateNameTest {

    private static final Long USER_ID = 1L;
    private static final String TAKEN_NAME = "Orkiestra Dęta Testowa";

    private BandRepository bandRepository;
    private pl.michalbzowski.windband.domain.user.AppUserRepository appUserRepository;
    private UserTeamRoleRepository userTeamRoleRepository;
    private TeamRegistrationService service;

    @BeforeEach
    void setUp() {
        bandRepository = mock(BandRepository.class);
        appUserRepository = mock(pl.michalbzowski.windband.domain.user.AppUserRepository.class);
        userTeamRoleRepository = mock(UserTeamRoleRepository.class);
        PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

        service = new TeamRegistrationService(
                bandRepository, appUserRepository, userTeamRoleRepository, passwordEncoder);
    }

    private AppUser existingUser() {
        AppUser user = AppUser.create("jan_kowalski", "jan@example.com", "hash");
        ReflectionTestUtils.setField(user, "id", USER_ID);
        return user;
    }

    @Test
    @DisplayName("C1: /teams — nazwa już zajęta → IAE „Nazwa zespołu już istnieje”, zero insertów")
    void createTeamForExistingUser_duplicateName_rejectedBeforeInsert() {
        when(bandRepository.existsBySlug("slug-wolny")).thenReturn(false);
        when(bandRepository.existsByName(TAKEN_NAME)).thenReturn(true);
        when(appUserRepository.findById(USER_ID)).thenReturn(java.util.Optional.of(existingUser()));

        assertThatThrownBy(() -> service.createTeamForExistingUser(USER_ID, TAKEN_NAME, "slug-wolny"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Nazwa zespołu już istnieje");

        verify(bandRepository, never()).save(any(Band.class));
    }

    @Test
    @DisplayName("C2: /teams — nowa nazwa + nowy slug → zespół tworzony jak wcześniej")
    void createTeamForExistingUser_newName_succeeds() {
        when(bandRepository.existsBySlug("slug-orkiestra")).thenReturn(false);
        when(bandRepository.existsByName("Orkiestra Sinfonietta")).thenReturn(false);
        when(appUserRepository.findById(USER_ID)).thenReturn(java.util.Optional.of(existingUser()));

        Band created = Band.create("Orkiestra Sinfonietta", "slug-orkiestra");
        ReflectionTestUtils.setField(created, "id", 42L);
        when(bandRepository.save(any(Band.class))).thenReturn(created);
        when(userTeamRoleRepository.save(any(UserTeamRole.class))).thenAnswer(inv -> inv.getArgument(0));

        var result = service.createTeamForExistingUser(USER_ID, "Orkiestra Sinfonietta", "slug-orkiestra");

        assertThat(result.teamId()).isEqualTo(42L);
        assertThat(result.teamSlug()).isEqualTo("slug-orkiestra");
        assertThat(result.adminUserId()).isEqualTo(USER_ID);
        verify(userTeamRoleRepository).save(any(UserTeamRole.class));
    }

    @Test
    @DisplayName("C3: /register-team — duplikat nazwy → ten sam czytelny błąd, zero insertów")
    void registerTeam_duplicateName_rejectedBeforeInsert() {
        when(bandRepository.existsBySlug("slug-nowy")).thenReturn(false);
        when(bandRepository.existsByName(TAKEN_NAME)).thenReturn(true);

        assertThatThrownBy(() -> service.registerTeam(command(TAKEN_NAME, "slug-nowy-xx")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Nazwa zespołu już istnieje");

        verify(bandRepository, never()).save(any(Band.class));
    }

    @Test
    @DisplayName("C4: unikalność nazwy wrażliwa na case — „Orkiestra” vs „orkiestra” NIE koliduje")
    void duplicateNameIsCaseSensitiveLikeTheConstraint() {
        // Constraint UNIQUE (bez collation CI) odróżnia wielkość liter; pre-check musi też.
        when(bandRepository.existsBySlug("slug-orki")).thenReturn(false);
        when(bandRepository.existsByName(TAKEN_NAME)).thenReturn(true);   // dokładny przełącznik
        when(bandRepository.existsByName("ORKESTRA DĘTA TESTOWA")).thenReturn(false);

        assertThatThrownBy(() -> service.createTeamForExistingUser(USER_ID, TAKEN_NAME, "slug-orki"))
                .isInstanceOf(IllegalArgumentException.class);

        // Różny case = nowy dozwolony wiersz wg constraintu — pre-check nie może odrzucić.
        when(bandRepository.existsBySlug("slug-orki-ci")).thenReturn(false);
        AppUser user = existingUser();
        when(appUserRepository.findById(USER_ID)).thenReturn(java.util.Optional.of(user));
        when(bandRepository.save(any(Band.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userTeamRoleRepository.save(any(UserTeamRole.class))).thenAnswer(inv -> inv.getArgument(0));

        var result = service.createTeamForExistingUser(USER_ID, "ORKESTRA DĘTA TESTOWA", "slug-orki-ci");
        assertThat(result.teamSlug()).isEqualTo("slug-orki-ci");
    }

    private RegisterTeamCommand command(String name, String slug) {
        var cmd = new RegisterTeamCommand();
        cmd.setTeamName(name);
        cmd.setTeamSlug(slug);
        cmd.setAdminUsername("admin_user");
        cmd.setAdminEmail("admin@example.com");
        cmd.setAdminPassword("x");
        return cmd;
    }
}
