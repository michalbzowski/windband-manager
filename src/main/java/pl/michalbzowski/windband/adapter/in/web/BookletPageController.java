package pl.michalbzowski.windband.adapter.in.web;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.command.booklet.BookletCommandService;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService;
import pl.michalbzowski.windband.application.query.booklet.BookletQueryService;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService;
import pl.michalbzowski.windband.application.query.booklet.BookletResolutionQueryService.MatrixCell;
import pl.michalbzowski.windband.application.query.composition.CompositionQueryService;
import pl.michalbzowski.windband.application.query.instrument.TagSuggestionQueryService;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.application.common.CrossTeamAccessDeniedException;

/**
 * Admin UI for booklets (Książeczki) — a single screen per band under
 * {@code /bands/{bandId}/booklets} with one section per booklet: presentation (name + A/B format),
 * the work list in print order (add / remove / ↑↓ reorder), the voice roles in list order, and the
 * compliance matrix (work × role) with manual decisions for ambiguous / rest cells.
 * Non-admin users never reach the controller (class-level {@code @PreAuthorize}, matching
 * {@code SystemAdminController}); band access is additionally enforced per handler
 * ({@link #requireBandAccess}) so a foreign band's id fails closed, and every read/write path stays
 * band-scoped inside the services.
 */
@Controller
@RequestMapping("/bands/{bandId}/booklets")
@PreAuthorize("hasAnyRole('ADMIN','SYSTEM_ADMIN')")
@RequiredArgsConstructor
public class BookletPageController {

    private final BookletQueryService queryService;
    private final BookletCommandService commandService;
    private final BookletResolutionQueryService resolutionService;
    private final TagSuggestionQueryService tagSuggestionQueryService;
    private final InstrumentCommandService instrumentCommandService;
    private final CompositionQueryService compositionQueryService;

    /** Renders the band's booklets (sections sorted A→…) + the suggestions pane. */
    @GetMapping
    public String page(@PathVariable Long bandId,
                       @AuthenticationPrincipal OidcUser oidcUser,
                       Model model) {
        requireBandAccess(oidcUser, bandId);
        prepareModel(model, bandId, null, null);
        return "booklets/list";
    }

    // ── Booklet CRUD ────────────────────────────────────────────────────────────────────

    /** Creates a booklet (name + width × height in mm). Duplicate/invalid input re-renders with a Polish message. */
    @PostMapping
    public String create(@PathVariable Long bandId,
                         @AuthenticationPrincipal OidcUser oidcUser,
                         @RequestParam("name") String name,
                         @RequestParam(value = "widthMm", required = false) Integer widthMm,
                         @RequestParam(value = "heightMm", required = false) Integer heightMm,
                         Model model) {
        requireBandAccess(oidcUser, bandId);
        try {
            // Blanks mean "default format": A4 fits the fixed base sheet and satisfies the
            // 10–297 mm domain range (explicit out-of-range values still fail with a PL message).
            int w = widthMm == null || widthMm <= 0 ? 210 : widthMm;
            int h = heightMm == null || heightMm <= 0 ? 297 : heightMm;
            commandService.createBooklet(name, w, h, bandId);
        } catch (RuntimeException ex) {
            prepareModel(model, bandId, message(ex), null);
            return "booklets/list";
        }
        prepareModel(model, bandId, null, "Utworzono książeczkę „" + name.trim() + "\"");
        return "booklets/list";
    }

    /** Renames / resizes one booklet (updatePresentation semantics — content is untouched). */
    @PostMapping("/{id}/edit")
    public String edit(@PathVariable Long bandId,
                       @PathVariable("id") Long bookletId,
                       @AuthenticationPrincipal OidcUser oidcUser,
                       @RequestParam("name") String name,
                       @RequestParam(value = "widthMm", required = false) Integer widthMm,
                       @RequestParam(value = "heightMm", required = false) Integer heightMm,
                       Model model) {
        requireBandAccess(oidcUser, bandId);
        try {
            commandService.updateBooklet(bookletId, name, widthMm, heightMm, bandId);
        } catch (RuntimeException ex) {
            prepareModel(model, bandId, message(ex), null);
            return "booklets/list";
        }
        prepareModel(model, bandId, null, "Zapisano zmianę prezentacji bookletu");
        return "booklets/list";
    }

    /** Removes a booklet (cascades its parts / roles / decisions) and returns to the list. */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long bandId,
                         @PathVariable("id") Long bookletId,
                         @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        commandService.deleteBooklet(bookletId, bandId);
        return "redirect:/bands/" + bandId + "/booklets";
    }

    // ── Works in a booklet (print order) ────────────────────────────────────────────────

    /** Adds a work to the booklet; duplicates fail closed with the domain's Polish message. */
    @PostMapping("/{id}/compositions")
    public String addComposition(@PathVariable Long bandId,
                                 @PathVariable("id") Long bookletId,
                                 @AuthenticationPrincipal OidcUser oidcUser,
                                 @RequestParam("compositionId") Long compositionId,
                                 Model model) {
        requireBandAccess(oidcUser, bandId);
        try {
            commandService.addCompositionToBooklet(bookletId, compositionId, bandId);
        } catch (RuntimeException ex) {
            prepareModel(model, bandId, message(ex), null);
            return "booklets/list";
        }
        prepareModel(model, bandId, null, "Dodano utwór do bookleta");
        return "booklets/list";
    }

    /** Removes a work from the booklet. */
    @PostMapping("/{id}/compositions/{cid}/remove")
    public String removeComposition(@PathVariable Long bandId,
                                    @PathVariable("id") Long bookletId,
                                    @PathVariable("cid") Long compositionId,
                                    @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        commandService.removeCompositionFromBooklet(bookletId, compositionId, bandId);
        return "redirect:/bands/" + bandId + "/booklets";
    }

    /** Reorders a work (dir = up | down in print order). Edges are no-ops (buttons disabled client-side). */
    @PostMapping("/{id}/compositions/{cid}/move")
    public String moveComposition(@PathVariable Long bandId,
                                  @PathVariable("id") Long bookletId,
                                  @PathVariable("cid") Long compositionId,
                                  @RequestParam("dir") String dir,
                                  @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        List<Long> order = queryService.listBooklets(bandId).stream()
                .filter(b -> b.getId().equals(bookletId))
                .findFirst()
                .map(b -> b.compositionsInPrintOrder().stream()
                        .map(bc -> bc.getComposition().getId())
                        .toList())
                .orElse(List.of());
        int pos = order.indexOf(compositionId);
        int target = "up".equals(dir) ? pos - 1 : pos + 1;
        if (pos >= 0 && target >= 0 && target < order.size()) {
            commandService.moveCompositionInBooklet(bookletId, compositionId, target, bandId);
        }
        return "redirect:/bands/" + bandId + "/booklets";
    }

    // ── Voice roles in a booklet (list order) ───────────────────────────────────────────

    /** Adds a voice role (band tag) to the booklet; duplicates fail closed. */
    @PostMapping("/{id}/instruments")
    public String addInstrument(@PathVariable Long bandId,
                                @PathVariable("id") Long bookletId,
                                @AuthenticationPrincipal OidcUser oidcUser,
                                @RequestParam("instrumentId") Long instrumentId,
                                Model model) {
        requireBandAccess(oidcUser, bandId);
        try {
            commandService.addInstrumentToBooklet(bookletId, instrumentId, bandId);
        } catch (RuntimeException ex) {
            prepareModel(model, bandId, message(ex), null);
            return "booklets/list";
        }
        prepareModel(model, bandId, null, "Dodano rolę głosu do bookleta");
        return "booklets/list";
    }

    /** Removes a voice role from the booklet (decisions on its cells are removed with it). */
    @PostMapping("/{id}/instruments/{iid}/remove")
    public String removeInstrument(@PathVariable Long bandId,
                                   @PathVariable("id") Long bookletId,
                                   @PathVariable("iid") Long instrumentId,
                                   @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        commandService.removeInstrumentFromBooklet(bookletId, instrumentId, bandId);
        return "redirect:/bands/" + bandId + "/booklets";
    }

    /** Reorders a voice role (dir = up | down in list order). */
    @PostMapping("/{id}/instruments/{iid}/move")
    public String moveInstrument(@PathVariable Long bandId,
                                 @PathVariable("id") Long bookletId,
                                 @PathVariable("iid") Long instrumentId,
                                 @RequestParam("dir") String dir,
                                 @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        List<Long> order = queryService.listBooklets(bandId).stream()
                .filter(b -> b.getId().equals(bookletId))
                .findFirst()
                .map(b -> b.instrumentsInListOrder().stream()
                        .map(bi -> bi.getInstrument().getId())
                        .toList())
                .orElse(List.of());
        int pos = order.indexOf(instrumentId);
        int target = "up".equals(dir) ? pos - 1 : pos + 1;
        if (pos >= 0 && target >= 0 && target < order.size()) {
            commandService.moveInstrumentInBooklet(bookletId, instrumentId, target, bandId);
        }
        return "redirect:/bands/" + bandId + "/booklets";
    }

    // ── Manual decisions (matrix cells) ─────────────────────────────────────────────────

    /** Sets the decision for one cell: {@code partId>0} = that voice plays, empty = „brak w utworze”. */
    @PostMapping("/{id}/decisions")
    public String setDecision(@PathVariable Long bandId,
                              @PathVariable("id") Long bookletId,
                              @AuthenticationPrincipal OidcUser oidcUser,
                              @RequestParam("compositionId") Long compositionId,
                              @RequestParam("instrumentId") Long instrumentId,
                              @RequestParam(value = "partId", required = false) Long partId,
                              Model model) {
        requireBandAccess(oidcUser, bandId);
        try {
            commandService.setOverride(bookletId, compositionId, instrumentId,
                    partId != null && partId > 0 ? partId : null, bandId);
        } catch (RuntimeException ex) {
            prepareModel(model, bandId, message(ex), null);
            return "booklets/list";
        }
        prepareModel(model, bandId, null, "Zapisano decyzję głosową");
        return "booklets/list";
    }

    /** Clears the decision for one cell — back to role-name resolution. */
    @PostMapping("/{id}/decisions/clear")
    public String clearDecision(@PathVariable Long bandId,
                                @PathVariable("id") Long bookletId,
                                @AuthenticationPrincipal OidcUser oidcUser,
                                @RequestParam("compositionId") Long compositionId,
                                @RequestParam("instrumentId") Long instrumentId,
                                Model model) {
        requireBandAccess(oidcUser, bandId);
        commandService.clearOverride(bookletId, compositionId, instrumentId);
        prepareModel(model, bandId, null, "Usunięto ręczną decyzję — wracamy do dopasowania po roli");
        return "booklets/list";
    }

    // ── Sub-tag suggestions ──────────────────────────────────────────────────────────────

    /** Applies one chip: parent tag for the sub-instrument (Instrument.parentTag). */
    @PostMapping("/suggestions/apply")
    public String applySuggestion(@PathVariable Long bandId,
                                  @AuthenticationPrincipal OidcUser oidcUser,
                                  @RequestParam("childId") Long childId,
                                  @RequestParam("parentId") Long parentId,
                                  Model model) {
        requireBandAccess(oidcUser, bandId);
        try {
            instrumentCommandService.updateParentTag(childId, parentId, bandId);
        } catch (RuntimeException ex) {
            prepareModel(model, bandId, message(ex), null);
            return "booklets/list";
        }
        prepareModel(model, bandId, null, "Przyznano tag nadrzędny — sugestie się zaktualizują");
        return "booklets/list";
    }

    // ── View model assembly ─────────────────────────────────────────────────────────────

    private void prepareModel(Model model, Long bandId, String error, String success) {
        List<Composition> all = compositionQueryService.listByBand(bandId, null);
        List<Option> allWorks = all.stream()
                .map(c -> new Option(c.getId(), c.getTitle()))
                .toList();
        List<Option> allVoiceRoles = queryService.tagsForSelection(bandId).stream()
                .map(i -> new Option(i.getId(), i.getName()))
                .toList();

        List<BookletSection> sections = queryService.listBooklets(bandId).stream()
                .map(b -> toSection(b, bandId, allWorks, allVoiceRoles))
                .sorted(Comparator.comparing((BookletSection s) -> s.name(), String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Comparator.comparing(BookletSection::id)))
                .toList();

        model.addAttribute("sections", sections);
        model.addAttribute("suggestions", tagSuggestionQueryService.suggestForBand(bandId));
        model.addAttribute("bandId", bandId);
        if (error != null) {
            model.addAttribute("error", error);
        }
        if (success != null) {
            model.addAttribute("success", success);
        }
    }

    private BookletSection toSection(Booklet booklet, Long bandId,
                                     List<Option> allWorks, List<Option> allVoiceRoles) {
        List<MatrixCell> cells = resolutionService.matrix(booklet.getId(), bandId);
        // parts of the work for REST decisions: composition title + its voices.
        Map<Long, Composition> worksById = new LinkedHashMap<>();
        for (var bc : booklet.compositionsInPrintOrder()) {
            worksById.put(bc.getComposition().getId(), bc.getComposition());
        }

        List<CompositionColumn> works = booklet.compositionsInPrintOrder().stream()
                .map(bc -> new CompositionColumn(bc.getComposition().getId(),
                        bc.getComposition().getTitle()))
                .toList();

        List<VoiceRoleRow> voiceRows = booklet.instrumentsInListOrder().stream()
                .map(bi -> {
                    Instrument instrument = bi.getInstrument();
                    Long roleId = instrument.getId();
                    List<DecisionCell> rowCells = cells.stream()
                            .filter(c -> c.instrumentId().equals(roleId))
                            .map(c -> toDecisionCell(c, worksById.get(c.compositionId())))
                            .sorted(Comparator.comparingInt(DecisionCell::compositionIndex)
                                    .thenComparing(DecisionCell::compositionId))
                            .toList();
                    return new VoiceRoleRow(roleId, instrument.getName(), rowCells);
                })
                .toList();

        Set<Long> ownWorks = new HashSet<>();
        works.forEach(w -> ownWorks.add(w.id()));
        List<Option> availableWorks = allWorks.stream()
                .filter(o -> !ownWorks.contains(o.id()))
                .toList();
        Set<Long> ownRoles = new HashSet<>();
        voiceRows.forEach(r -> ownRoles.add(r.id()));
        List<Option> availableVoiceRoles = allVoiceRoles.stream()
                .filter(o -> !ownRoles.contains(o.id()))
                .toList();

        return new BookletSection(booklet.getId(), booklet.getName(),
                booklet.getWidthMm(), booklet.getHeightMm(), works, voiceRows,
                availableWorks, availableVoiceRoles);
    }

    private DecisionCell toDecisionCell(MatrixCell c, Composition work) {
        List<Option> options = new ArrayList<>();
        boolean decidable;
        if (c.state() == BookletResolutionQueryService.State.AMBIGUOUS) {
            decidable = true;
            for (var cand : c.candidates()) {
                options.add(new Option(cand.partId(), cand.role()));
            }
        } else if (c.state() == BookletResolutionQueryService.State.REST && work != null) {
            decidable = true;
            for (var part : work.getParts()) {
                options.add(new Option(part.getId(), part.getInstrumentRole()));
            }
        } else {
            decidable = false;
        }
        return new DecisionCell(c.compositionIndex(), c.compositionId(),
                stateKey(c.state()), c.state().label(), tone(c.state()), c.resolvedRole(),
                options, c.resolvedPartId(), decidable);
    }

    private static String stateKey(BookletResolutionQueryService.State state) {
        return switch (state) {
            case MATCHED -> "matched";
            case AMBIGUOUS -> "ambiguous";
            case MISSING -> "missing";
            case OVERRIDDEN_ROLE -> "overridden";
            case REST -> "rest";
        };
    }

    private static String tone(BookletResolutionQueryService.State state) {
        return switch (state) {
            case MATCHED -> "ok";
            case OVERRIDDEN_ROLE -> "info";
            case AMBIGUOUS -> "warn";
            case MISSING, REST -> "muted";
        };
    }

    private static String message(RuntimeException ex) {
        String m = ex.getMessage();
        return (m == null || m.isBlank()) ? "Nie udało się wykonać operacji — spróbuj ponownie" : m;
    }

    private void requireBandAccess(OidcUser oidcUser, Long bandId) {
        if (oidcUser instanceof WindbandOidcUser wu && wu.belongsToTeam(bandId)) {
            return;
        }
        // #352: odmowa dostępu do obcego zespołu to 403 (CrossTeamAccessDeniedException),
        // nie 409 — IllegalStateException sygnalizuje kolizję stanu, nie brak uprawnień.
        Long active = oidcUser instanceof WindbandOidcUser wu ? wu.getActiveTeamId() : null;
        throw new CrossTeamAccessDeniedException(bandId, active);
    }

    // ── View contracts (flat, template-friendly; no lazy domain leaks) ───────────────────

    /** One booklet card: presentation + works (columns) + voice roles (rows of the matrix). */
    public record BookletSection(Long id, String name, int widthMm, int heightMm,
                                 List<CompositionColumn> works, List<VoiceRoleRow> voiceRows,
                                 List<Option> availableWorks, List<Option> availableVoiceRoles) {}

    /** One work column header (print order position = list index). */
    public record CompositionColumn(Long id, String title) {}

    /** One matrix row (voice role); cells align 1:1 with the section's works. */
    public record VoiceRoleRow(Long id, String name, List<DecisionCell> cells) {}

    /** A resolved cell for the template: state + PL label + decision options when editable. */
    public record DecisionCell(int compositionIndex, Long compositionId,
                               String stateKey, String labelPl, String tone,
                               String resolvedRole, List<Option> options,
                               Long selectedPartId, boolean decidable) {}

    /** Generic id/label option (works, voice roles, candidates). */
    public record Option(Long id, String label) {}
}
