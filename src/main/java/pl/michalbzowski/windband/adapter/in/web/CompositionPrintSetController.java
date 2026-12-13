package pl.michalbzowski.windband.adapter.in.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;

import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.query.printset.PrintSetQueryService;
import pl.michalbzowski.windband.application.common.CrossTeamAccessDeniedException;

/**
 * 2026-12-zestaw-druku — endpoint pobrania zestawu PDF ("Przygotuj do druku zestaw dla książki"):
 * sekcje A→F w formacie poszczególnych książeczek, głosy pocięte z plików nut, fail-closed 422
 * z PL listą braków (GlobalExceptionHandler).
 */
@RestController
@RequestMapping("/bands/{bandId}/compositions")
@RequiredArgsConstructor
public class CompositionPrintSetController {

    private final PrintSetQueryService printSetQueryService;

    @GetMapping("/{compositionId}/print-set")
    public ResponseEntity<byte[]> download(@PathVariable Long bandId,
                                           @PathVariable Long compositionId,
                                           @AuthenticationPrincipal OidcUser oidcUser) {
        requireBandAccess(oidcUser, bandId);
        byte[] pdf = printSetQueryService.buildPdf(bandId, compositionId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/pdf"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"zestaw-druku-utwor-" + compositionId + ".pdf\"")
                .body(pdf);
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
