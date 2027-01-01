package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.ui.Model;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.query.dashboard.AdminInsightsQueryService;
import pl.michalbzowski.windband.application.query.dashboard.AttendanceHeatmapQueryService;
import pl.michalbzowski.windband.application.query.dashboard.ConsentCoverageQueryService;
import pl.michalbzowski.windband.application.query.dashboard.EquipmentRegistryQueryService;
import pl.michalbzowski.windband.application.query.dashboard.ScoreLibraryFlowQueryService;
import pl.michalbzowski.windband.application.query.meeting.MeetingQueryService;
import pl.michalbzowski.windband.application.query.team.TeamQueryService;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-admin-dashboards (T6) + 2027-01-01-dashboards-band (T6) —
 * controller model contract: every page exposes hasTeam, the aggregated
 * view, and resolves the active team from the principal (session override
 * is a controller-internal concern covered by the session-based tests of
 * the team switcher).
 */
class AdminInsightsControllerTest {

    private final AdminInsightsQueryService insightsQueryService = mock(AdminInsightsQueryService.class);
    private final MeetingQueryService meetingQueryService = mock(MeetingQueryService.class);
    private final TeamQueryService teamQueryService = mock(TeamQueryService.class);
    private final AttendanceHeatmapQueryService attendanceHeatmapQueryService =
            mock(AttendanceHeatmapQueryService.class);
    private final ConsentCoverageQueryService consentCoverageQueryService =
            mock(ConsentCoverageQueryService.class);
    private final ScoreLibraryFlowQueryService scoreLibraryFlowQueryService =
            mock(ScoreLibraryFlowQueryService.class);
    private final EquipmentRegistryQueryService equipmentRegistryQueryService =
            mock(EquipmentRegistryQueryService.class);
    private final AdminInsightsController controller = new AdminInsightsController(
            insightsQueryService, meetingQueryService, teamQueryService,
            attendanceHeatmapQueryService, consentCoverageQueryService,
            scoreLibraryFlowQueryService, equipmentRegistryQueryService);

    private Model model;
    private WindbandOidcUser admin;

    @BeforeEach
    void setUp() {
        model = mock(Model.class);
        admin = new WindbandOidcUser(
                mock(OidcUser.class), 100L, "admin1", "a1@example.com",
                true, false, 1L, "one", "ADMIN", List.of(1L));
        when(teamQueryService.getBandName(1L)).thenReturn(Optional.of("One Band"));
    }

    @Test
    void indexExposesHasTeamAndTeamName() {
        String view = controller.index(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/index");
        verifyModelAttribute("hasTeam", true);
        verifyModelAttribute("teamName", "One Band");
    }

    @Test
    void indexWithoutTeamFlagsHasTeamFalse() {
        WindbandOidcUser noTeam = new WindbandOidcUser(
                mock(OidcUser.class), 101L, "u2", "u2@example.com",
                true, false, null, null, null, List.of());

        String view = controller.index(noTeam, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/index");
        verifyModelAttribute("hasTeam", false);
    }

    @Test
    void pulsPassesAggregatedViewToModel() {
        AdminInsightsQueryService.PulsView pulsView = AdminInsightsQueryService.PulsView.empty();
        when(insightsQueryService.buildPuls(1L)).thenReturn(pulsView);

        String view = controller.puls(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/puls");
        verifyModelAttribute("puls", pulsView);
        verifyModelAttribute("hasTeam", true);
    }

    @Test
    void wplywyPassesAggregatedViewToModel() {
        AdminInsightsQueryService.WplywyView wplywyView = AdminInsightsQueryService.WplywyView.empty();
        when(insightsQueryService.buildWplywy(1L)).thenReturn(wplywyView);

        String view = controller.wplywy(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/wplywy");
        verifyModelAttribute("wplywy", wplywyView);
    }

    @Test
    void kalendarzPassesUpcomingMeetingsToModel() {
        when(meetingQueryService.getUpcomingMeetings(1L)).thenReturn(List.of());

        String view = controller.kalendarz(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/kalendarz");
        verifyModelAttribute("hasTeam", true);
    }

    @Test
    void kalendarzWithoutTeamDoesNotQueryMeetings() {
        WindbandOidcUser noTeam = new WindbandOidcUser(
                mock(OidcUser.class), 101L, "u2", "u2@example.com",
                true, false, null, null, null, List.of());

        String view = controller.kalendarz(noTeam, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/kalendarz");
        verifyModelAttribute("hasTeam", false);
        verifyNoInteractions(meetingQueryService);
    }

    @Test
    void frekwencjaPassesAggregatedViewToModel() {
        AttendanceHeatmapQueryService.FrekwencjaView frekwencjaView =
                AttendanceHeatmapQueryService.FrekwencjaView.empty();
        when(attendanceHeatmapQueryService.buildFrekwencja(1L)).thenReturn(frekwencjaView);

        String view = controller.frekwencja(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/frekwencja");
        verifyModelAttribute("frekwencja", frekwencjaView);
        verifyModelAttribute("hasTeam", true);
        verifyModelAttribute("teamName", "One Band");
    }

    @Test
    void frekwencjaWithoutTeamPassesEmptyView() {
        WindbandOidcUser noTeam = new WindbandOidcUser(
                mock(OidcUser.class), 101L, "u2", "u2@example.com",
                true, false, null, null, null, List.of());
        when(attendanceHeatmapQueryService.buildFrekwencja(null))
                .thenReturn(AttendanceHeatmapQueryService.FrekwencjaView.empty());

        String view = controller.frekwencja(noTeam, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/frekwencja");
        verifyModelAttribute("hasTeam", false);
    }

    @Test
    void zgodnosciPassesAggregatedViewToModel() {
        ConsentCoverageQueryService.ZgodnosciView zgodnosciView =
                ConsentCoverageQueryService.ZgodnosciView.empty();
        when(consentCoverageQueryService.buildZgodnosci(1L)).thenReturn(zgodnosciView);

        String view = controller.zgodnosci(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/zgodnosci");
        verifyModelAttribute("zgodnosci", zgodnosciView);
        verifyModelAttribute("hasTeam", true);
    }

    @Test
    void nutyPassesAggregatedViewToModel() {
        ScoreLibraryFlowQueryService.NutyView nutyView = ScoreLibraryFlowQueryService.NutyView.empty();
        when(scoreLibraryFlowQueryService.buildNuty(1L)).thenReturn(nutyView);

        String view = controller.nuty(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/nuty");
        verifyModelAttribute("nuty", nutyView);
        verifyModelAttribute("hasTeam", true);
    }

    @Test
    void sprzetPassesAggregatedViewToModel() {
        EquipmentRegistryQueryService.SprzetView sprzetView =
                EquipmentRegistryQueryService.SprzetView.empty();
        when(equipmentRegistryQueryService.buildSprzet(1L)).thenReturn(sprzetView);

        String view = controller.sprzet(admin, mockSession(), model);

        assertThat(view).isEqualTo("admin/insights/sprzet");
        verifyModelAttribute("sprzet", sprzetView);
        verifyModelAttribute("hasTeam", true);
    }

    private void verifyModelAttribute(String name, Object expected) {
        verify(model).addAttribute(name, expected);
    }

    private static org.springframework.mock.web.MockHttpSession mockSession() {
        return new org.springframework.mock.web.MockHttpSession();
    }
}