package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.user.AppUser;
import pl.michalbzowski.windband.domain.user.AppUserRepository;
import pl.michalbzowski.windband.domain.user.UserTeamRole;
import pl.michalbzowski.windband.domain.user.UserTeamRoleRepository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Aggregation backend for the "Użytkownicy i uprawnienia" system dashboard (#8):
 * user-base hygiene — who is active, when they last logged in, what roles they hold,
 * and excess-access counters. System-level view: iterates the whole AppUser table.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserAccessQueryService {

    /** A last login older than this many days counts as stale (hygiene counter). */
    static final int STALE_LOGIN_DAYS = 90;
    private static final DateTimeFormatter LOGIN_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final AppUserRepository appUserRepository;
    private final UserTeamRoleRepository userTeamRoleRepository;

    /** One user row — flat DTO for the template. */
    public record UserRow(String username, String email, boolean active, boolean systemAdmin,
                          boolean emailVerified, String lastLoginAt, Long daysSinceLogin,
                          int teamRoleCount, String teamRoles) {}

    /** Flat view for the uzytkownicy template. */
    public record UserAccessView(List<UserRow> rows, long totalUsers, long inactiveUsers,
                                 long systemAdmins, long neverLoggedIn, long staleLogins) {

        public static UserAccessView empty() {
            return new UserAccessView(List.of(), 0, 0, 0, 0, 0);
        }
    }

    public UserAccessView buildUserAccess() {
        List<AppUser> users = appUserRepository.findAll();
        if (users.isEmpty()) {
            return UserAccessView.empty();
        }
        Map<Long, List<UserTeamRole>> rolesByUser = userTeamRoleRepository.findAll().stream()
                .collect(Collectors.groupingBy(role -> role.getUser().getId()));

        List<UserRow> rows = users.stream()
                .map(user -> toRow(user, rolesByUser.getOrDefault(user.getId(), List.of())))
                .sorted(Comparator.comparing(UserRow::username,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());

        long inactiveUsers = users.stream().filter(user -> !user.isActive()).count();
        long systemAdmins = users.stream().filter(AppUser::isSystemAdmin).count();
        long neverLoggedIn = users.stream().filter(user -> user.getLastLoginAt() == null).count();
        long staleLogins = users.stream()
                .filter(user -> user.getLastLoginAt() != null)
                .filter(user -> daysSinceLogin(user.getLastLoginAt()) > STALE_LOGIN_DAYS)
                .count();

        return new UserAccessView(rows, users.size(), inactiveUsers, systemAdmins,
                neverLoggedIn, staleLogins);
    }

    private UserRow toRow(AppUser user, List<UserTeamRole> roles) {
        String teamRoles = roles.stream()
                .map(role -> role.getTeam().getName() + ": " + role.getRole())
                .sorted()
                .collect(Collectors.joining("; "));
        LocalDateTime lastLogin = user.getLastLoginAt();
        return new UserRow(user.getUsername(), user.getEmail(), user.isActive(),
                user.isSystemAdmin(), user.isEmailVerified(),
                lastLogin == null ? null : LOGIN_FORMAT.format(lastLogin),
                lastLogin == null ? null : daysSinceLogin(lastLogin),
                roles.size(), teamRoles);
    }

    private static long daysSinceLogin(LocalDateTime lastLogin) {
        return ChronoUnit.DAYS.between(lastLogin.toLocalDate(), LocalDate.now());
    }
}