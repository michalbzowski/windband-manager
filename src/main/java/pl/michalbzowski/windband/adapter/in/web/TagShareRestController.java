package pl.michalbzowski.windband.adapter.in.web;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pl.michalbzowski.windband.application.command.composition.TagShareTokenCommandService;
import pl.michalbzowski.windband.application.query.band.BandQueryService;

/**
 * Authenticated surface of the TAG-level share feature (drzewo tag → głosy).
 *
 * <p>Endpoints (all require a logged-in band member; the PUBLIC anonymous read lives in
 * {@link PublicTagLinkRestController}):
 * <ul>
 *   <li>{@code GET  .../tags/{instrumentId}/token} — the tag group's live share token, minted
 *       on first call (idempotent, one live token per (composition, tag)).</li>
 *   <li>{@code POST .../tags/{instrumentId}/token/rotate} — revoke &amp; re-mint; the previously
 *       distributed link stops resolving immediately.</li>
 * </ul>
 *
 * Band isolation: {@link BandQueryService#getRequiredBand} (unknown band → 400) plus the tag's
 * own band check inside the command service (foreign tag → 400, uniform message).
 */
@RestController
@RequestMapping("/bands/{bandId}/compositions/{compositionId}/tags")
public class TagShareRestController {

    private final TagShareTokenCommandService tokenService;
    private final BandQueryService bandQueryService;

    public TagShareRestController(TagShareTokenCommandService tokenService,
                                  BandQueryService bandQueryService) {
        this.tokenService     = tokenService;
        this.bandQueryService = bandQueryService;
    }

    /** Returns {"token": "..."} for the share modal; idempotent (mints once, then stable). */
    @GetMapping("/{instrumentId}/token")
    public ResponseEntity<Map<String, Object>> shareToken(@PathVariable("bandId") long bandId,
                                                          @PathVariable("compositionId") long compositionId,
                                                          @PathVariable("instrumentId") long instrumentId) {
        bandQueryService.getRequiredBand(bandId);   // layer 1 → 400
        UUID token = tokenService.tokenFor(bandId, compositionId, instrumentId, "band:" + bandId);
        return ResponseEntity.ok(Map.of("token", token.toString()));
    }

    /** Revoke & re-mint: the previously distributed tag link stops resolving immediately. */
    @PostMapping("/{instrumentId}/token/rotate")
    public ResponseEntity<Map<String, Object>> rotateToken(@PathVariable("bandId") long bandId,
                                                           @PathVariable("compositionId") long compositionId,
                                                           @PathVariable("instrumentId") long instrumentId) {
        bandQueryService.getRequiredBand(bandId);   // layer 1 → 400
        UUID token = tokenService.rotate(bandId, compositionId, instrumentId, "band:" + bandId);
        return ResponseEntity.ok(Map.of("token", token.toString()));
    }
}
