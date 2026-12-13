package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.ui.Model;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.command.booklet.BookletCommandService;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService;
import pl.michalbzowski.windband.application.query.booklet.BookletQueryService;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService;
import pl.michalbzowski.windband.application.query.composition.CompositionQueryService;
import pl.michalbzowski.windband.application.query.instrument.TagSuggestionQueryService;
import pl.michalbzowski.windband.application.common.CrossTeamAccessDeniedException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 2026-12-ksiazeczki (T4) — band-access contract for the Książeczki controller, in the shape of
 * {@link InstrumentRoleMapPageControllerTest}: real {@link WindbandOidcUser} principals, mocked
 * application services. The class-level admin role gate is enforced by Spring Security at request
 * time; here we pin the per-request {@code requireBandAccess} fail-closed behaviour and the model
 * contract of the empty page.
 */
class BookletPageControllerTest {

    private final BookletQueryService queryService = mock(BookletQueryService.class);
    private final BookletCommandService commandService = mock(BookletCommandService.class);
    private final BookletResolutionQueryService resolutionService = mock(BookletResolutionQueryService.class);
    private final TagSuggestionQueryService tagSuggestions = mock(TagSuggestionQueryService.class);
    private final InstrumentCommandService instrumentCommands = mock(InstrumentCommandService.class);
    private final CompositionQueryService compositionService = mock(CompositionQueryService.class);
    private final BookletPageController controller = new BookletPageController(
            queryService, commandService, resolutionService, tagSuggestions,
            instrumentCommands, compositionService);

    private WindbandOidcUser band1Admin;
    private WindbandOidcUser band2Admin;
    private Model model;

    @BeforeEach
    void setUp() {
        model = mock(Model.class);
        band1Admin = new WindbandOidcUser(
                mock(OidcUser.class), 100L, "admin1", "a1@example.com",
                true, false, 1L, "one", "ADMIN", List.of(1L));
        band2Admin = new WindbandOidcUser(
                mock(OidcUser.class), 101L, "admin2", "a2@example.com",
                true, false, 2L, "two", "ADMIN", List.of(2L));
    }

    @Test
    void pageForOwningBandRendersTheListWithAnEmptySectionState() {
        Mockito.lenient().when(queryService.listBooklets(1L)).thenReturn(List.of());
        Mockito.lenient().when(compositionService.listByBand(1L, null)).thenReturn(List.of());
        Mockito.lenient().when(queryService.tagsForSelection(1L)).thenReturn(List.of());
        Mockito.lenient().when(tagSuggestions.suggestForBand(1L)).thenReturn(List.of());

        String view = controller.page(1L, band1Admin, model);

        assertThat(view).isEqualTo("booklets/list");
        verify(model).addAttribute("sections", List.of());
        verify(model).addAttribute("bandId", 1L);
    }

    @Test
    void foreignBandFailsClosedBeforeAnyServiceIsRead() {
        assertThatThrownBy(() -> controller.page(1L, band2Admin, model))
                .isInstanceOf(CrossTeamAccessDeniedException.class)
                .hasMessageContaining("not accessible");
        verifyNoInteractions(queryService, compositionService, tagSuggestions);
    }

    @Test
    void foreignBandCannotCreateABooklet() {
        assertThatThrownBy(() -> controller.create(1L, band2Admin, "Nowa", 210, 297, model))
                .isInstanceOf(CrossTeamAccessDeniedException.class)
                .hasMessageContaining("not accessible");
        verifyNoInteractions(commandService);
    }

    @Test
    void createFailureReRendersWithTheDomainsPolishMessage() {
        when(commandService.createBooklet(anyString(), anyInt(), anyInt(), anyLong()))
                .thenThrow(new IllegalStateException("Książeczka o tej nazwie już istnieje"));

        String view = controller.create(1L, band1Admin, "Dubel", 210, 297, model);

        assertThat(view).isEqualTo("booklets/list");
        verify(model).addAttribute("error", "Książeczka o tej nazwie już istnieje");
    }
}
