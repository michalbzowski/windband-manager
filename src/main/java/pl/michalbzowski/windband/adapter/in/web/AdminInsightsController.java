package pl.michalbzowski.windband.adapter.in.web;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.query.dashboard.AdminInsightsQueryService;
import pl.michalbzowski.windband.application.query.dashboard.AttendanceHeatmapQueryService;
import pl.michalbzowski.windband.application.query.dashboard.ConsentCoverageQueryService;
import pl.michalbzowski.windband.application.query.dashboard.EquipmentRegistryQueryService;
import pl.michalbzowski.windband.application.query.dashboard.ScoreLibraryFlowQueryService;
import pl.michalbzowski.windband.application.query.meeting.MeetingQueryService;
import pl.michalbzowski.windband.application.query.team.TeamQueryService;

/**
 * Admin insight dashboards: Puls zespołu, Wpływy i rozliczenia,
 * Kalendarz operacyjny, Frekwencja prób, Zgodności i RODO,
 * Biblioteka nut — przepływ, Ewidencja sprzętu. Access is gated by the
 * existing /admin/** rule in SecurityConfig (ADMIN, SYSTEM_ADMIN).
 * Scope = user's active team.
 */
@Controller
@RequestMapping("/admin/insights")
@RequiredArgsConstructor
public class AdminInsightsController {

    private final AdminInsightsQueryService insightsQueryService;
    private final MeetingQueryService meetingQueryService;
    private final TeamQueryService teamQueryService;
    private final AttendanceHeatmapQueryService attendanceHeatmapQueryService;
    private final ConsentCoverageQueryService consentCoverageQueryService;
    private final ScoreLibraryFlowQueryService scoreLibraryFlowQueryService;
    private final EquipmentRegistryQueryService equipmentRegistryQueryService;

    @GetMapping
    public String index(@AuthenticationPrincipal OidcUser oidcUser,
                        HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("isSystemAdmin",
                oidcUser instanceof WindbandOidcUser windbandUser && windbandUser.isSystemAdmin());
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/index";
    }

    @GetMapping("/puls")
    public String puls(@AuthenticationPrincipal OidcUser oidcUser,
                       HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("puls", insightsQueryService.buildPuls(teamId));
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/puls";
    }

    @GetMapping("/wplywy")
    public String wplywy(@AuthenticationPrincipal OidcUser oidcUser,
                         HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("wplywy", insightsQueryService.buildWplywy(teamId));
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/wplywy";
    }

    @GetMapping("/kalendarz")
    public String kalendarz(@AuthenticationPrincipal OidcUser oidcUser,
                            HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        if (teamId != null) {
            model.addAttribute("calendar", meetingQueryService.getUpcomingMeetings(teamId));
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/kalendarz";
    }

    @GetMapping("/frekwencja")
    public String frekwencja(@AuthenticationPrincipal OidcUser oidcUser,
                             HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("frekwencja", attendanceHeatmapQueryService.buildFrekwencja(teamId));
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/frekwencja";
    }

    @GetMapping("/zgodnosci")
    public String zgodnosci(@AuthenticationPrincipal OidcUser oidcUser,
                            HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("zgodnosci", consentCoverageQueryService.buildZgodnosci(teamId));
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/zgodnosci";
    }

    @GetMapping("/nuty")
    public String nuty(@AuthenticationPrincipal OidcUser oidcUser,
                       HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("nuty", scoreLibraryFlowQueryService.buildNuty(teamId));
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/nuty";
    }

    @GetMapping("/sprzet")
    public String sprzet(@AuthenticationPrincipal OidcUser oidcUser,
                         HttpSession session, Model model) {
        Long teamId = resolveActiveTeamId(oidcUser, session);
        model.addAttribute("hasTeam", teamId != null);
        model.addAttribute("sprzet", equipmentRegistryQueryService.buildSprzet(teamId));
        if (teamId != null) {
            model.addAttribute("teamName",
                    teamQueryService.getBandName(teamId).orElse("—"));
        }
        return "admin/insights/sprzet";
    }

    /**
     * Same resolution as DashboardController: session override wins, but only
     * when the user still belongs to that team (frozen principal may be stale).
     */
    private Long resolveActiveTeamId(OidcUser oidcUser, HttpSession session) {
        if (!(oidcUser instanceof WindbandOidcUser wu)) {
            return null;
        }
        Long sessionTeamId = (Long) session.getAttribute("activeTeamId");
        if (sessionTeamId != null) {
            boolean stillBelongs = teamQueryService.getUserTeam(wu.getUserId(), sessionTeamId).isPresent();
            if (stillBelongs) {
                return sessionTeamId;
            }
        }
        return wu.getActiveTeamId();
    }
}