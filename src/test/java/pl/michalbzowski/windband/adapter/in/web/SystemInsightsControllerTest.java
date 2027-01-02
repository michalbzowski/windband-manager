package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ui.Model;
import pl.michalbzowski.windband.application.query.dashboard.BandComparisonQueryService;
import pl.michalbzowski.windband.application.query.dashboard.IntegrationHealthQueryService;
import pl.michalbzowski.windband.application.query.dashboard.UserAccessQueryService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-system (T6) — controller contract: each system page
 * exposes the aggregated view under the "view" model attribute and resolves
 * to its template.
 */
class SystemInsightsControllerTest {

    private final UserAccessQueryService userAccessQueryService = mock(UserAccessQueryService.class);
    private final IntegrationHealthQueryService integrationHealthQueryService =
            mock(IntegrationHealthQueryService.class);
    private final BandComparisonQueryService bandComparisonQueryService =
            mock(BandComparisonQueryService.class);
    private final SystemInsightsController controller = new SystemInsightsController(
            userAccessQueryService, integrationHealthQueryService, bandComparisonQueryService);

    private Model model;

    @BeforeEach
    void setUp() {
        model = mock(Model.class);
    }

    @Test
    void uzytkownicyExposesUserAccessView() {
        UserAccessQueryService.UserAccessView view = UserAccessQueryService.UserAccessView.empty();
        when(userAccessQueryService.buildUserAccess()).thenReturn(view);

        String template = controller.uzytkownicy(model);

        assertThat(template).isEqualTo("admin/insights/uzytkownicy");
        verify(model).addAttribute("view", view);
    }

    @Test
    void integracjeExposesIntegrationHealthView() {
        IntegrationHealthQueryService.IntegrationHealthView view =
                IntegrationHealthQueryService.IntegrationHealthView.empty();
        when(integrationHealthQueryService.buildIntegrationHealth()).thenReturn(view);

        String template = controller.integracje(model);

        assertThat(template).isEqualTo("admin/insights/integracje");
        verify(model).addAttribute("view", view);
    }

    @Test
    void zespolyExposesBandComparisonView() {
        BandComparisonQueryService.BandComparisonView view =
                BandComparisonQueryService.BandComparisonView.empty();
        when(bandComparisonQueryService.buildComparison()).thenReturn(view);

        String template = controller.zespoly(model);

        assertThat(template).isEqualTo("admin/insights/zespoly");
        verify(model).addAttribute("view", view);
    }
}