package pl.michalbzowski.windband.adapter.in.web;

import java.util.Map;
import java.util.Objects;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import pl.michalbzowski.windband.domain.composition.ScoreFile;
import pl.michalbzowski.windband.application.command.composition.AddPartCommand;
import pl.michalbzowski.windband.application.command.composition.UpdateCompositionCommand;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.command.composition.CompositionCommandService;
import pl.michalbzowski.windband.application.command.composition.CreateCompositionCommand;
import pl.michalbzowski.windband.application.query.booklet.BookletQueryService;
import pl.michalbzowski.windband.application.query.composition.CompositionQueryService;
import pl.michalbzowski.windband.application.query.composition.ScoreFileListQueryService;
import pl.michalbzowski.windband.application.query.instrument.InstrumentQueryService;
import pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionStatus;
import pl.michalbzowski.windband.application.common.CrossTeamAccessDeniedException;

@Controller
@RequestMapping("/bands/{bandId}/compositions")
@RequiredArgsConstructor
public class CompositionPageController {

    private final CompositionQueryService queryService;
    private final CompositionCommandService commandService;
    private final ScoreFileListQueryService scoreFileListQueryService;
    private final ScoreAnalysisQueryService analysisQueryService;
    private final InstrumentQueryService instrumentQueryService;
    private final BookletQueryService bookletQueryService;
    private final pl.michalbzowski.windband.application.query.composition.CompositionTreeQueryService treeQueryService;
    private final pl.michalbzowski.windband.application.command.composition.VoiceMergeCommandService voiceMergeService;

    @GetMapping
    public String list(@PathVariable Long bandId,
                       @AuthenticationPrincipal OidcUser oidcUser,
                       @RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "20") int size,
                       @RequestParam(name = "title", required = false) String titleFilter,
                       @RequestParam(name = "composer", required = false) String composerFilter,
                       @RequestParam(name = "arranger", required = false) String arrangerFilter,
                       @RequestParam(name = "status", required = false) CompositionStatus statusFilter,
                       @RequestAttribute(name = HtmxRequestInterceptor.HTMX_REQUEST_ATTRIBUTE, required = false) Boolean isHtmx,
                       Model model) {
        requireBandAccess(oidcUser, bandId);
        Pageable pageable = PageRequest.of(page, size);
        boolean hasFilters = (titleFilter != null && !titleFilter.isBlank())
                || (composerFilter != null && !composerFilter.isBlank())
                || (arrangerFilter != null && !arrangerFilter.isBlank())
                || statusFilter != null;
        var compositionsPage = hasFilters
                ? queryService.listByBand(bandId,
                        titleFilter == null || titleFilter.isBlank() ? null : titleFilter.trim(),
                        composerFilter == null || composerFilter.isBlank() ? null : composerFilter.trim(),
                        arrangerFilter == null || arrangerFilter.isBlank() ? null : arrangerFilter.trim(),
                        statusFilter, pageable)
                : queryService.listByBand(bandId, null, pageable);
        model.addAttribute("compositions", compositionsPage.getContent());
        model.addAttribute("page", compositionsPage);
        model.addAttribute("bandId", bandId);
        // Echo the active filters back into the template so the form pre-fills
        // whatever the user already set (GET requests preserve state via query
        // string, and HTMX partial refreshes re-render the same <form>).
        model.addAttribute("filterTitle", titleFilter == null ? "" : titleFilter);
        model.addAttribute("filterComposer", composerFilter == null ? "" : composerFilter);
        model.addAttribute("filterArranger", arrangerFilter == null ? "" : arrangerFilter);
        model.addAttribute("filterStatus", statusFilter == null ? "" : statusFilter.name());
        if (Boolean.TRUE.equals(isHtmx)) {
            return "compositions/list :: #compositions-content";
        }
        return "compositions/list";
    }

    @GetMapping("/new")
    public String createForm(@PathVariable Long bandId,
                             @AuthenticationPrincipal OidcUser oidcUser,
                             @RequestAttribute(name = HtmxRequestInterceptor.HTMX_REQUEST_ATTRIBUTE, required = false) Boolean isHtmx,
                             Model model) {
        requireBandAccess(oidcUser, bandId);
        prepareForm(model, bandId, new CreateCompositionCommand(), null);
        if (Boolean.TRUE.equals(isHtmx)) {
            return "compositions/form :: #compositions-content";
        }
        return "compositions/form";
    }

    @PostMapping
    public String create(@PathVariable Long bandId,
                         @AuthenticationPrincipal OidcUser oidcUser,
                         @Valid @ModelAttribute CreateCompositionCommand command,
                         BindingResult bindingResult,
                         Model model) {
        requireBandAccess(oidcUser, bandId);
        if (bindingResult.hasErrors()) {
            String error = bindingResult.getFieldErrors().stream()
                    .map(fe -> fe.getDefaultMessage())
                    .findFirst()
                    .orElse("Błąd walidacji formularza");
            prepareForm(model, bandId, command, error);
            return "compositions/form";
        }
        try {
            Composition composition = commandService.create(command, bandId);
            return "redirect:/bands/" + bandId + "/compositions/" + composition.getId();
        } catch (IllegalArgumentException exception) {
            prepareForm(model, bandId, command, validationMessage(exception));
            return "compositions/form";
        }
    }

    // ---- edit form (US-3.4) ---------------------------------------------

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long bandId, @PathVariable Long id,
                           @AuthenticationPrincipal OidcUser oidcUser,
                           Model model) {
        requireBandAccess(oidcUser, bandId);
        Composition composition = queryService.get(id, bandId);
        UpdateCompositionCommand command = new UpdateCompositionCommand();
        command.setTitle(composition.getTitle());
        command.setDescription(composition.getDescription());
        command.setComposer(composition.getComposer());
        command.setArranger(composition.getArranger());
        prepareEditForm(model, bandId, id, command, null);
        return "compositions/edit";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable Long bandId, @PathVariable Long id,
                         @AuthenticationPrincipal OidcUser oidcUser,
                         @Valid @ModelAttribute UpdateCompositionCommand command,
                         BindingResult bindingResult,
                         Model model) {
        requireBandAccess(oidcUser, bandId);
        if (bindingResult.hasErrors()) {
            String error = firstFieldError(bindingResult);
            prepareEditForm(model, bandId, id, command, error);
            return "compositions/edit";
        }
        try {
            commandService.update(id, command, bandId);
        } catch (IllegalArgumentException exception) {
            // Domain validation on update (e.g. blank title). Re-render form with message.
            prepareEditForm(model, bandId, id, command, validationMessage(exception));
            return "compositions/edit";
        }
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    private void prepareEditForm(Model model, Long bandId, Long compositionId, UpdateCompositionCommand command, String error) {
        model.addAttribute("command", command);
        model.addAttribute("bandId", bandId);
        model.addAttribute("compositionId", compositionId);
        model.addAttribute("error", error);
    }

    // ---- archive / restore / delete (US-3.5) -----------------------------

    /**
     * US-3.5 — archive a DRAFT/READY composition (ARCHIVED → ARCHIVED is idempotent;
     * the domain sets the status field once, so re-clicking is a harmless no-op that
     * still returns 302 to the detail page). Band isolation and ownership are enforced
     * by {@code commandService.archive} via the same {@code requireOwned(id, bandId)}
     * path every other mutating method uses ({@code IllegalStateException} → 409 on
     * cross-band access — fail-closed: no row is read or touched).
     */
    @PostMapping("/{id}/archive")
    public String archive(@PathVariable Long bandId,
                          @PathVariable Long id,
                          @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        commandService.archive(id, bandId);
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    /**
     * US-3.5 — restore an archived composition to DRAFT so the user can re-map parts /
     * run the READY-gate flow again (see {@code Composition#restore()}: the status is set
     * unconditionally to DRAFT, so calling this for a non-archived row is a safe
     * no-op that leaves the row in DRAFT — it does not throw). Cross-band access still
     * fails closed: unknown or foreign ids never resolve through {@code requireOwned}
     * and surface as 409 via {@code IllegalStateException}.
     */
    @PostMapping("/{id}/restore")
    public String restore(@PathVariable Long bandId,
                          @PathVariable Long id,
                          @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        commandService.restore(id, bandId);
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    /**
     * US-3.5 — hard delete the composition and (via V35/V38 FK {@code ON DELETE CASCADE})
     * every dependent row in a single transaction. The confirmation dialog is mandatory
     * on the client side before this endpoint fires (see detail.html) so an accidental
     * keystroke never reaches this method; cross-band access and missing rows both fail
     * closed with {@code IllegalStateException} → 409 without touching any row in another
     * band's space.
     */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long bandId,
                         @PathVariable Long id,
                         @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        commandService.deleteComposition(id, bandId);
        return "redirect:/bands/" + bandId + "/compositions";
    }

    /**
     * US-7.16 — the verification gate in the UI: the only legal way for an operator to
     * promote a DRAFT composition to READY. Stamps every part row with the current
     * user's {@code verified_by}/{@code verified_at} audit pair (US-3.03 semantics,
     * service unchanged) and flips the status — the domain invariant READY ⇒ all
     * voices verified now has an in-app path, which the manual distribution (US-6.4)
     * was built on but never had.
     *
     * <p>The zero-parts guard lives HERE, not in the service:
     * {@link CompositionCommandService#verifyCompositionParts} promotes vacuously, so
     * without the guard a click on an empty composition would produce a "READY with no
     * parts at all" — silently skipped by distribution. Fail closed instead: the flash
     * banner tells the operator what is missing.</p>
     */
    @PostMapping("/{id}/verify")
    public String verifyParts(@PathVariable Long bandId,
                              @PathVariable Long id,
                              @AuthenticationPrincipal OidcUser oidcUser,
                              RedirectAttributes redirectAttributes) {
        requireBandAccess(oidcUser, bandId);
        var parts = scoreFileListQueryService.partsFor(id, bandId);
        if (parts.isEmpty()) {
            redirectAttributes.addFlashAttribute("verifyPartsError",
                    "Utwór nie ma żadnych głosów — dodaj i oznacz przynajmniej jeden głos przed weryfikacją.");
            return "redirect:/bands/" + bandId + "/compositions/" + id;
        }
        try {
            commandService.verifyCompositionParts(id, bandId, resolveVerifier(oidcUser));
            redirectAttributes.addFlashAttribute("verifyPartsResult",
                    "Zweryfikowano " + parts.size() + " głosów — utwór jest teraz Gotowy i wejdzie do rozdawania głosów.");
        } catch (IllegalArgumentException | IllegalStateException exception) {
            redirectAttributes.addFlashAttribute("verifyPartsError", exception.getMessage());
        }
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    /**
     * Verifier identity for the audit stamp: e-mail first (Keycloak claim), falling back
     * to the principal name so a login profile without an e-mail claim still produces a
     * non-blank {@code verified_by} instead of failing the gate with a 400.
     */
    private static String resolveVerifier(OidcUser oidcUser) {
        if (oidcUser instanceof WindbandOidcUser wu && wu.getWbEmail() != null && !wu.getWbEmail().isBlank()) {
            return wu.getWbEmail();
        }
        if (oidcUser.getEmail() != null && !oidcUser.getEmail().isBlank()) {
            return oidcUser.getEmail();
        }
        return oidcUser.getName();
    }

    /**
     * US-7.1 — "Oznacz głosy na stronach nut" (manual entry): add one {@code CompositionInstrument}
     * part mapping to this composition. The form in {@code compositions/detail.html} collects
     * the instrument id, the role (free-form text), and a page range (from…to inclusive).
     *
     * <p>On success the browser is redirected back to the detail page, where the new row
     * appears in the "Pliki nuty / Oznacz głosy" table (rendered from
     * {@code scoreFileListQueryService.partsFor(id, bandId)}). On Bean-Validation failure
     * the form is re-rendered with a Polish error message — no cross-band or unknown-id
     * paths are exercised here: {@code requireBandAccess} + the service's band-scoped lookup
     * fail-closed (409/400) before any row is touched.</p>
     */
    @PostMapping("/{id}/parts")
    public String addPart(@PathVariable Long bandId, @PathVariable Long id,
                          @AuthenticationPrincipal OidcUser oidcUser,
                          @Valid @ModelAttribute AddPartCommand cmd,
                          BindingResult bindingResult) {
        requireBandAccess(oidcUser, bandId);
        if (bindingResult.hasErrors()) {
            String error = bindingResult.getFieldErrors().stream()
                    .map(fe -> fe.getDefaultMessage())
                    .findFirst()
                    .orElse("Błąd walidacji formularza");
            throw new IllegalArgumentException(error);
        }
        commandService.addPart(id, cmd.getInstrumentId(), cmd.getRole(),
                cmd.getPageFrom(), cmd.getPageTo(), null, cmd.getScoreFileId(), bandId);
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    /**
     * Issue #241 — edit an existing part mapping. Same form payload as {@link #addPart}
     * (see the "Dodaj głos" modal, which the front-end reuses in edit mode), addressed by
     * the part id: {@code POST /bands/{bandId}/compositions/{id}/parts/{partId}}. The command
     * service proves the part belongs to this composition of this band and re-runs every
     * creation invariant, so an unknown/foreign {@code partId} fails closed (409) instead of
     * silently editing another band's row.
     */
    @PostMapping("/{id}/parts/{partId}")
    public String updatePart(@PathVariable Long bandId, @PathVariable Long id,
                             @PathVariable Long partId,
                             @AuthenticationPrincipal OidcUser oidcUser,
                             @Valid @ModelAttribute AddPartCommand cmd,
                             BindingResult bindingResult) {
        requireBandAccess(oidcUser, bandId);
        if (bindingResult.hasErrors()) {
            throw new IllegalArgumentException(firstFieldError(bindingResult));
        }
        commandService.updatePart(partId, id, cmd.getInstrumentId(), cmd.getRole(),
                cmd.getPageFrom(), cmd.getPageTo(), cmd.getScoreFileId(), bandId);
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    /**
     * Drzewo tag → głosy (K6) — the EXPLICIT merge of two key-variant voices into one
     * („Puzon 1 (Kl. Wiol)" + „Puzon 1" → „Puzon 1"). JSON body: {partAId, partBId, targetRole}.
     * The page reloads on success so the tree re-renders from the new single row.
     */
    @PostMapping("/{id}/parts/merge")
    public String mergeVoices(@PathVariable Long bandId, @PathVariable Long id,
                              @AuthenticationPrincipal OidcUser oidcUser,
                              @org.springframework.web.bind.annotation.RequestBody Map<String, Object> body) {
        requireBandAccess(oidcUser, bandId);
        long partAId = toLong(body.get("partAId"));
        long partBId = toLong(body.get("partBId"));
        String targetRole = body.get("targetRole") == null ? "" : String.valueOf(body.get("targetRole"));
        String actor = oidcUser != null && oidcUser.getName() != null
                ? oidcUser.getName()
                : (oidcUser != null && oidcUser.getSubject() != null ? oidcUser.getSubject() : "band:" + bandId);
        voiceMergeService.merge(bandId, id, partAId, partBId, targetRole, actor);
        return "redirect:/bands/" + bandId + "/compositions/" + id;
    }

    private static long toLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value).trim());
            } catch (NumberFormatException ignored) {
                // fall through to the friendly error below
            }
        }
        throw new IllegalArgumentException("Nieprawidłowy identyfikator głosu.");
    }

    private String firstFieldError(BindingResult bindingResult) {
        return bindingResult.getFieldErrors().stream()
                .map(fe -> fe.getDefaultMessage())
                .findFirst()
                .orElse("Błąd walidacji formularza");
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long bandId, @PathVariable Long id,
                         @AuthenticationPrincipal OidcUser oidcUser,
                         @RequestAttribute(name = HtmxRequestInterceptor.HTMX_REQUEST_ATTRIBUTE, required = false) Boolean isHtmx,
                         Model model) {
        requireBandAccess(oidcUser, bandId);
        var composition = queryService.get(id, bandId);
        // US-4.3 — the "Analizuj utwór" modal needs a stable snapshot of this composition's
        // uploaded score files (one must be picked before the analyze button enables).
        // Reading files() INSIDE the service transaction avoids LazyInitializationException on
        // render after Hibernate closes the session.
        var scoreFiles = scoreFileListQueryService.listByComposition(id, bandId);
        model.addAttribute("scoreFiles", scoreFiles);
        // US-7.9 — max page count across this composition's score files, used to validate
        // the part-form's "strona do" field against the actual PDF bounds.
        Integer serverMaxPageCount = scoreFiles
                .stream().map(ScoreFile::getPageCount).filter(Objects::nonNull).max(Integer::compareTo).orElse(null);
        model.addAttribute("serverMaxPageCount", serverMaxPageCount);
        var latest = analysisQueryService.latestFor(id, bandId);
        model.addAttribute("latestAnalysisId",     latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::id).orElse(null));
        model.addAttribute("latestPhase",          latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::phase).orElse(null));
        model.addAttribute("latestRunnerRef",      latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::runnerRef).orElse(null));
        model.addAttribute("latestErrorMessage",   latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::errorMessage).orElse(null));
        model.addAttribute("latestArrangementJsonPath",      latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::arrangementJsonPath).orElse(null));
        model.addAttribute("latestArrangementMusicxmlPath",  latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::arrangementMusicxmlPath).orElse(null));
        model.addAttribute("latestArrangementMidPath",       latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::arrangementMidPath).orElse(null));
        model.addAttribute("latestValidationTxtPath",        latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::validationTxtPath).orElse(null));
        model.addAttribute("latestStartedAt",     latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::startedAt).orElse(null));
        model.addAttribute("latestFinishedAt",    latest.map(pl.michalbzowski.windband.application.query.scoreanalysis.ScoreAnalysisQueryService.LatestScoreAnalysisDto::finishedAt).orElse(null));
        // US-7.1 — "Oznacz głosy na stronach nut" panel: the mapping of pages → instruments
        // for this composition, plus the band roster's instrument list for the picker dropdown.
        model.addAttribute("parts", scoreFileListQueryService.partsFor(id, bandId));
        model.addAttribute("bandInstruments", instrumentQueryService.findAll(bandId));
        // Drzewo tag → głosy (K1/K3): the same voices grouped under their tag, in the band's
        // defined order — the read model behind the tree UI on this page.
        model.addAttribute("tree", treeQueryService.build(
                scoreFileListQueryService.partsFor(id, bandId), instrumentQueryService.findAll(bandId)));
        model.addAttribute("composition", composition);
        model.addAttribute("bandId", bandId);
        // 2026-12-zestaw-druku — przycisk zestawu do druku tylko gdy zespół ma zdefiniowane książeczki.
        model.addAttribute("hasBooklets", !bookletQueryService.listBooklets(bandId).isEmpty());
        if (Boolean.TRUE.equals(isHtmx)) {
            return "compositions/detail :: #compositions-content";
        }
        return "compositions/detail";
    }

    private void prepareForm(Model model, Long bandId, CreateCompositionCommand command, String error) {
        model.addAttribute("command", command);
        model.addAttribute("bandId", bandId);
        model.addAttribute("error", error);
    }

    private String validationMessage(IllegalArgumentException exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return "Tytuł jest wymagany";
        }
        // Backend (commandService) already returns Polish messages for create;
        // domain layer returns English for update — accept both for now.
        return message;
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
}
