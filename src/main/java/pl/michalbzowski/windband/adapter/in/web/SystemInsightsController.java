package pl.michalbzowski.windband.adapter.in.web;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import pl.michalbzowski.windband.application.query.dashboard.BandComparisonQueryService;
import pl.michalbzowski.windband.application.query.dashboard.IntegrationHealthQueryService;
import pl.michalbzowski.windband.application.query.dashboard.UserAccessQueryService;

/**
 * System-level admin dashboards: Użytkownicy i uprawnienia (#8),
 * Zdrowie integracji (#9), Porównanie zespołów (#10). Narrower than the
 * band-level /admin/insights/* pages: SYSTEM_ADMIN only — cross-band
 * user, integration and finance data must not leak to a single-band admin.
 */
@Controller
@RequestMapping("/admin/insights")
@RequiredArgsConstructor
@PreAuthorize("hasRole('SYSTEM_ADMIN')")
public class SystemInsightsController {

    private final UserAccessQueryService userAccessQueryService;
    private final IntegrationHealthQueryService integrationHealthQueryService;
    private final BandComparisonQueryService bandComparisonQueryService;

    @GetMapping("/uzytkownicy")
    public String uzytkownicy(Model model) {
        model.addAttribute("view", userAccessQueryService.buildUserAccess());
        return "admin/insights/uzytkownicy";
    }

    @GetMapping("/integracje")
    public String integracje(Model model) {
        model.addAttribute("view", integrationHealthQueryService.buildIntegrationHealth());
        return "admin/insights/integracje";
    }

    @GetMapping("/zespoly")
    public String zespoly(Model model) {
        model.addAttribute("view", bandComparisonQueryService.buildComparison());
        return "admin/insights/zespoly";
    }
}